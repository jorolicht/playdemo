import scala.sys.process._ 

// Global / scalaJSStage := FullOptStage

def getAppEnv: String = {
  sys.props.get("app.env").orElse(sys.env.get("APP_ENV")).getOrElse("prod")
}

def getDockerDir(base: File, env: String): File = {
  if (env == "prod" || env == "prod_rolicht") base / "docker" / "prod"
  else base / "docker" / "dev"
}

/**
 * Liest einen Wert aus der Umgebung bzw. aus server/docker/<env>/.env (inkl. ${VAR}-Interpolation).
 *
 * @param base Projekt-Wurzelverzeichnis
 */
def getEnvValue(base: File, key: String, defaultVal: String): String = {
  sys.env.get(key).orElse {
    val env = getAppEnv
    val envFile = getDockerDir(base / "server", env) / ".env"
    if (envFile.exists()) {
      val lines = IO.readLines(envFile)
      val envMap = lines.flatMap { line =>
        val trimmed = line.trim
        if (trimmed.nonEmpty && !trimmed.startsWith("#")) {
          val parts = trimmed.split("=", 2)
          if (parts.length == 2) {
            val k = parts(0).trim.stripPrefix("export ").trim
            val v = parts(1).trim.stripPrefix("\"").stripSuffix("\"").stripPrefix("'").stripSuffix("'")
            Some(k -> v)
          } else None
        } else None
      }.toMap

      envMap.get(key).map { rawVal =>
        envMap.foldLeft(rawVal) { case (acc, (k, v)) =>
          acc.replace(s"$${$k}", v)
        }
      }
    } else None
  }.getOrElse(defaultVal)
}

val projectRootDir         = file(".")
// Diagnose-Konsole (client/src/main/scala/addon) einbinden: APP_ADDON=true|false, Default an mit APP_ENV=dev, sonst aus
val includeAddon: Boolean  = getEnvValue(projectRootDir, "APP_ADDON", if (getAppEnv == "dev") "true" else "false").trim.toLowerCase == "true"
// main.js im Plugin-ZIP (packageWp/publishWp) mit terser minimieren: APP_MINIFY=true|false, Default an
val minifyJs: Boolean      = getEnvValue(projectRootDir, "APP_MINIFY", "true").trim.toLowerCase == "true"
// terser-Version für die Minimierung (über npx, wird beim ersten Aufruf geladen; Voraussetzung: Node.js/npx im PATH)
val terserVersion          = "5.31.0"
val appOrganization        = getEnvValue(projectRootDir, "APP_ORGANIZATION", "org.jorolicht")
val appVersion             = getEnvValue(projectRootDir, "APP_VERSION", "1.5.60")
val appDate                = getEnvValue(projectRootDir, "APP_DATE", "2026-11-18")
val appMaintainer          = getEnvValue(projectRootDir, "APP_MAINTAINER", "Robert Lichtenegger <robert.lichtenegger@gmail.com>")
// Plugin-Variante: true = Full Web Site (Header/Footer + pages), false = eingebettet (ohne Header/Footer und pages)
val fws: Boolean           = getEnvValue(projectRootDir, "APP_FWS", "true").trim.toLowerCase == "true"

/**
 * Minimiert die von Scala.js (fullLinkJS) erzeugte main.js im Verzeichnis jsDir mit terser.
 * Die Source-Map wird weitergeführt und zeigt weiterhin auf die .scala-Quellen.
 *
 * @param jsDir Verzeichnis mit main.js (und optional main.js.map)
 * @param log   sbt-Logger
 */
def minifyMainJs(jsDir: File, log: Logger): Unit = {
  val js      = jsDir / "main.js"
  val map     = jsDir / "main.js.map"
  val tmpJs   = jsDir / "main.min.js"
  val tmpMap  = jsDir / "main.min.js.map"
  val before  = js.length
  val mapArgs = if (map.exists) Seq("--source-map", "content='main.js.map',url='main.js.map'") else Seq()
  val cmd     = Seq("npx", "--yes", s"terser@$terserVersion", "main.js", "--module", "--compress", "--mangle") ++ mapArgs ++ Seq("-o", tmpJs.getName)
  val exit    = Process(cmd, jsDir).!(ProcessLogger(line => log.info(line), line => log.warn(line)))
  if (exit != 0 || !tmpJs.exists)
    throw new sbt.internal.util.MessageOnlyException(s"Minimierung von main.js fehlgeschlagen (exit $exit): ${cmd.mkString(" ")}")
  IO.move(tmpJs, js)
  if (tmpMap.exists) IO.move(tmpMap, map)
  log.info(s"main.js minimiert (terser $terserVersion): ${before / 1024} KB -> ${js.length / 1024} KB")
}

/**
 * Schreibt die Plugin-Konfiguration includes/config.php mit der Konstante TOURNEY_FWS.
 *
 * @param pluginDir Wurzelverzeichnis des (kopierten) WordPress-Plugins
 */
def writeWpConfig(pluginDir: File): Unit =
  IO.write(pluginDir / "includes" / "config.php",
    s"""<?php
       |// Automatisch beim Build erzeugt (APP_FWS) - nicht manuell bearbeiten.
       |if ( ! defined( 'ABSPATH' ) ) {
       |    exit; // Kein direkter Aufruf
       |}
       |define('TOURNEY_FWS', ${fws});
       |""".stripMargin)

/**
 * Dateien, die nur die Full Web Site (APP_FWS=true) braucht und die nicht ins Embed-ZIP gehören:
 * PHP-Module in includes/fws/, statische Seiten (pages/), Downloads der Excel-Seite (download/),
 * Bilder für SEO, PWA und Preisseite, die mitgelieferten Übersetzungen (languages/: das Embed-Plugin bekommt sie von
 * translate.wordpress.org) sowie die Composer-Bibliotheken (vendor/: nur WebAuthn für Passkeys der Website;
 * Web Push kommt ohne Bibliothek aus, includes/webpush.php). img/pwa-192.png bleibt als Symbol der Push-Nachrichten.
 */
val fwsOnlyPaths: Seq[String] = Seq(
  "includes/fws/", "pages/", "download/", "vendor/", "languages/",
  "img/contact.gif", "img/favicon.ico", "img/og-image.jpg", "img/pwa-512.png",
  "img/shop.png", "img/shop_fun.png"
)

/**
 * Prüft, ob eine Plugin-Datei nur zur Full Web Site gehört (siehe fwsOnlyPaths).
 *
 * @param relPath Pfad relativ zum Plugin-Verzeichnis, z. B. "includes/fws/pwa.php"
 * @return true, wenn die Datei im Embed-ZIP fehlen soll
 */
def isFwsOnlyFile(relPath: String): Boolean = {
  val p = relPath.replace('\\', '/')
  fwsOnlyPaths.exists(x => if (x.endsWith("/")) p.startsWith(x) else p == x)
}

/**
 * Prüft, ob eine Plugin-Datei in keinem ZIP ausgeliefert wird: Test-Dateien der Composer-Bibliotheken
 * (z. B. vendor/lbuchs/webauthn/_test mit Testseiten und Zertifikaten, vom Plugin nicht verwendet).
 *
 * @param relPath Pfad relativ zum Plugin-Verzeichnis
 * @return true, wenn die Datei nicht ins ZIP gehört
 */
def isNeverShippedFile(relPath: String): Boolean = {
  val p = relPath.replace('\\', '/')
  p.startsWith("vendor/") && p.contains("/_test/")
}

/**
 * Entfernt den Verweis auf die Source-Map (`//# sourceMappingURL=...`) aus einer JavaScript-Datei. Die Plugin-ZIPs
 * enthalten keine main.js.map; ohne den Verweis fragen die Entwicklerwerkzeuge des Browsers sie nicht an.
 *
 * @param js JavaScript-Datei
 */
def stripSourceMapUrl(js: File): Unit = {
  val src = IO.read(js)
  val out = src.linesIterator.filterNot(_.trim.startsWith("//# sourceMappingURL=")).mkString("\n")
  if (out != src) IO.write(js, out + "\n")
}

ThisBuild / scalaVersion := "3.3.7"
ThisBuild / organization := appOrganization
ThisBuild / version      := appVersion
server / maintainer      := appMaintainer

def getDockerWpPluginDir(base: File, env: String): File = {
  getDockerDir(base, env) / "wp_data" / "wp-content" / "plugins" / "tourney"
}

val dockerHubUser = "jorolich"
val dockerPlatform = "linux/amd64"

val dockerBuildPlaysrv = taskKey[Unit]("Builds playsrv-image Docker image for linux/amd64 and tags for Docker Hub user jorolich")
val dockerPushPlaysrv  = taskKey[Unit]("Pushes playsrv-image Docker image to Docker Hub for user jorolich")

val dockerBuildWpCli   = taskKey[Unit]("Builds wp-cli-image Docker image for linux/amd64 and tags for Docker Hub user jorolich")
val dockerPushWpCli    = taskKey[Unit]("Pushes wp-cli-image Docker image to Docker Hub for user jorolich")

val dockerBuildWpGmp   = taskKey[Unit]("Builds wp-gmp-image Docker image for linux/amd64 and tags for Docker Hub user jorolich")
val dockerPushWpGmp    = taskKey[Unit]("Pushes wp-gmp-image Docker image to Docker Hub for user jorolich")

val dockerBuildImages  = taskKey[Unit]("Builds playsrv-image, wp-cli-image, and wp-gmp-image Docker images for linux/amd64")
val dockerPushImages   = taskKey[Unit]("Pushes playsrv-image, wp-cli-image, and wp-gmp-image Docker images to Docker Hub for user jorolich")

lazy val root = (project in file("."))
  .aggregate(server, client, shared.jvm, shared.js)
  .settings(
    packageWpPlugin := (server / packageWpPlugin).value,
    publishWpPlugin := (server / publishWpPlugin).value
  )

val genMsgFiles = taskKey[Unit]("Generate Message Files")  
val convertMessagesToJson = taskKey[Seq[File]]("Converts message files to JSON")

lazy val syncClientWpFiles = taskKey[Unit]("Copies main.js and main.js.map to wordpress")
val packageWpPlugin = taskKey[File]("Generates an installable WordPress plugin ZIP archive with SemVer version (tourney-<version>.zip)")
val publishWpPlugin = taskKey[File]("Copies the plugin ZIP (APP_FWS=false only) into the public download area server/docker/<env>/downloads (tourney-embed-<version>.zip and tourney-embed-latest.zip)")

lazy val server = project
  .settings(
    Universal / stage := {
      val stageDir = (Universal / stage).value   // erzeugt target/universal/stage

      val log = streams.value.log
      val env = getAppEnv
      log.info(s"Staging for environment: $env")

      val dockerDir = getDockerDir(baseDirectory.value, env)
      val targetDir = dockerDir / "playsrv" / "stage"

      // Zielverzeichnis sauber neu anlegen
      IO.delete(targetDir)
      IO.createDirectory(targetDir)

      // komplettes stage-Verzeichnis kopieren
      IO.copyDirectory(stageDir, targetDir, overwrite = true, preserveLastModified = true)

      log.info(s"Copied staged distribution to ${targetDir.getAbsolutePath}")

      stageDir
    },
    commands ++= Seq(hello, buildMsg, lockSports),
    genMsgFiles := {
      val msgFileDe = baseDirectory.value  / "conf" / "messages.de"
      val msgFileEn = baseDirectory.value  / "conf" / "messages.en"
      val infoDe = baseDirectory.value  / "conf" / "messages" / "de" / "00_info.de"
      val infoEn = baseDirectory.value  / "conf" / "messages" / "en" / "00_info.en"
      IO.write(infoDe, s"""
                        |app.version = ${appVersion}
                        |app.date    = ${appDate}
                        |app.lang    = DE
                        |\n""".stripMargin)
      IO.write(infoEn, s"""
                        |app.version = ${appVersion}
                        |app.date    = ${appDate}
                        |app.lang    = EN
                        |\n""".stripMargin)
      val filesDe = (baseDirectory.value / "conf" / "messages" / "de" ** "*.de").get.sortBy(_.getName)
      val filesEn = (baseDirectory.value / "conf" / "messages" / "en" ** "*.en").get.sortBy(_.getName)
      IO.write(msgFileDe, filesDe.map(IO.read(_)).reduceLeft(_ ++ _))
      IO.write(msgFileEn, filesEn.map(IO.read(_)).reduceLeft(_ ++ _))
      println(s"Message files generated")
    },
    convertMessagesToJson := {
      genMsgFiles.value // run genMsgFiles task first
      val log = streams.value.log
      val confDir = baseDirectory.value / "conf"
      val targetDir = (Compile / resourceManaged).value / "messages"
      IO.createDirectory(targetDir)
      
      val msgFiles = Seq(confDir / "messages.de", confDir / "messages.en")
      
      msgFiles.map { msgFile =>
        log.info(s"Converting ${msgFile.getAbsolutePath} to JSON...")
        val sortedJsonContent = playMessagesToJson(IO.readLines(msgFile, IO.utf8))
        
        val lang = msgFile.name.split('.').last
        val targetFileSrv  = baseDirectory.value / ".." / "server" / "public" / "data" / ("msgs_" + lang + ".json")
        val targetFileWp   = baseDirectory.value / ".." / "wp-plugin" / "data" / ("msgs_" + lang + ".json")
        val env            = getAppEnv
        val targetFileDk   = getDockerWpPluginDir(baseDirectory.value, env) / "data" / ("msgs_" + lang + ".json")

        IO.createDirectory(targetFileWp.getParentFile)
        IO.createDirectory(targetFileSrv.getParentFile)
        IO.createDirectory(targetFileDk.getParentFile)

        IO.write(targetFileWp, sortedJsonContent)
        IO.write(targetFileSrv, sortedJsonContent)
        IO.write(targetFileDk, sortedJsonContent)
        
        log.info(s"Generated sorted JSON files at:")
        log.info(s"  - ${targetFileWp.getAbsolutePath}")
        log.info(s"  - ${targetFileSrv.getAbsolutePath}")
        log.info(s"  - ${targetFileDk.getAbsolutePath}")
        
        targetFileSrv
      }
    },
    Compile / resourceGenerators += convertMessagesToJson.taskValue,
    watchSources ++= (baseDirectory.value / "conf" / "messages" / "de" ** "*.de").get,
    watchSources ++= (baseDirectory.value / "conf" / "messages" / "en" ** "*.en").get,
    scalaJSProjects := Seq(client),
    Assets / pipelineStages  := Seq(scalaJSPipeline),
    pipelineStages := Seq(digest, gzip),
    Compile / compile := ((Compile / compile) dependsOn (scalaJSPipeline, syncClientWpFiles)).value,
    
    libraryDependencies += guice,
    libraryDependencies += jdbc,
    libraryDependencies += ws,
    libraryDependencies += evolutions,
    libraryDependencies += "com.mysql" % "mysql-connector-j" % "8.3.0",
    libraryDependencies += "org.playframework.anorm" %% "anorm" % "2.7.0",
    libraryDependencies += "com.vmunier" %% "scalajs-scripts" % "1.3.0",
    libraryDependencies += "com.lihaoyi" %% "upickle" % "3.3.1",
    libraryDependencies += "com.google.api-client" % "google-api-client" % "2.4.0",
    libraryDependencies += "org.playframework" %% "play-mailer" % "10.0.0",
    libraryDependencies += "org.playframework" %% "play-mailer-guice" % "10.0.0",
    libraryDependencies += "org.typelevel" %% "cats-core" % "2.12.0",
    libraryDependencies += "org.apache.pekko" %% "pekko-stream-typed" % "1.0.2",
    libraryDependencies += "com.lihaoyi" %% "sourcecode" % "0.4.2",
    syncClientWpFiles := {
      (client / Compile / fastLinkJS).value
      (client / Compile / fullLinkJS).value

      val log = streams.value.log
      val clientTargetDir = (client / Compile / fastLinkJS / scalaJSLinkerOutputDirectory).value
      val clientCssSource = file("server/public/css") 

      val wpJsDestination = file("wp-plugin/js")
      val wpCssDestination = file("wp-plugin/css")
      val env = getAppEnv
      val dockerWpPluginDir = getDockerWpPluginDir(baseDirectory.value, env)

      val wpJsDestination2 = dockerWpPluginDir / "js"
      val wpCssDestination2 = dockerWpPluginDir / "css"

      val wpPluginDir = baseDirectory.value / ".." / "wp-plugin"
      val siteContentDir = baseDirectory.value / ".." / "site" / "content"
      val siteDownloadDir = baseDirectory.value / ".." / "site" / "download"

      if (siteContentDir.exists()) {
        IO.copyDirectory(siteContentDir, wpPluginDir / "pages")
      }
      if (siteDownloadDir.exists()) {
        IO.copyDirectory(siteDownloadDir, wpPluginDir / "download")
      }

      IO.copyDirectory(clientTargetDir, wpJsDestination)
      IO.copyDirectory(clientCssSource, wpCssDestination)
      writeScopedCss(baseDirectory.value / "..", wpCssDestination)   // Embed-Plugin: Bootstrap/main.css nur in der App
      IO.copyDirectory(clientTargetDir, wpJsDestination2)
      IO.copyDirectory(wpCssDestination, wpCssDestination2)

      IO.copyFile(wpPluginDir / "tourney.php", dockerWpPluginDir / "tourney.php")
      IO.copyFile(wpPluginDir / "uninstall.php", dockerWpPluginDir / "uninstall.php")
      // Übersetzungen (.pot/.po/.mo, ohne update.sh)
      IO.delete(dockerWpPluginDir / "languages")
      IO.copy((wpPluginDir / "languages" * ("*.pot" || "*.po" || "*.mo")).get().map(f => f -> dockerWpPluginDir / "languages" / f.getName))
      IO.copyDirectory(wpPluginDir / "includes", dockerWpPluginDir / "includes")
      writeWpConfig(dockerWpPluginDir)
      if (fws) IO.copyDirectory(wpPluginDir / "pages", dockerWpPluginDir / "pages")
      else IO.delete(dockerWpPluginDir / "pages")
      if ((wpPluginDir / "img").exists()) {
        IO.copyDirectory(wpPluginDir / "img", dockerWpPluginDir / "img")
      }
      if ((wpPluginDir / "font").exists()) {
        IO.copyDirectory(wpPluginDir / "font", dockerWpPluginDir / "font")
      }
      // lokal ausgelieferte Bibliotheken (Bootstrap, Bootstrap Icons, qrcodejs) statt CDN
      IO.copyDirectory(wpPluginDir / "lib", dockerWpPluginDir / "lib")
      if ((wpPluginDir / "download").exists()) {
        IO.copyDirectory(wpPluginDir / "download", dockerWpPluginDir / "download")
      }
      syncVendor(wpPluginDir / "vendor", dockerWpPluginDir / "vendor")
      if ((wpPluginDir / "composer.json").exists()) {
        IO.copyFile(wpPluginDir / "composer.json", dockerWpPluginDir / "composer.json")
      }
      if ((wpPluginDir / "composer.lock").exists()) {
        IO.copyFile(wpPluginDir / "composer.lock", dockerWpPluginDir / "composer.lock")
      }
      if ((wpPluginDir / "readme.txt").exists()) {
        IO.copyFile(wpPluginDir / "readme.txt", dockerWpPluginDir / "readme.txt")
      }
      copySportFiles(baseDirectory.value / "..")
      copyDemoFiles(baseDirectory.value / "..")
      if ((wpPluginDir / "data").exists()) {
        IO.copyDirectory(wpPluginDir / "data", dockerWpPluginDir / "data")
        IO.copyDirectory(wpPluginDir / "data", baseDirectory.value / ".." / "server" / "public" / "data")
      }

      log.info(s"Copied files to wordpress (fws=$fws, including php, includes${if (fws) " and pages" else ""})")
    },
    packageWpPlugin := {
      // 1. Abhängigkeiten auflösen: Messages konvertieren und FullOpt Scala.js kompilieren
      convertMessagesToJson.value
      (client / Compile / fullLinkJS).value

      val log = streams.value.log
      val rootDir = baseDirectory.value / ".."
      val wpPluginDir = rootDir / "wp-plugin"
      val clientOptDir = (client / Compile / fullLinkJS / scalaJSLinkerOutputDirectory).value
      val clientCssSource = rootDir / "server" / "public" / "css"

      // 2. Temporäres Staging-Verzeichnis vorbereiten (unter target/wordpress/stage/<ordner>): Website "tourney",
      //    Embed-Plugin "joroli-tournament-organizer" (= Slug und Text-Domain auf WordPress.org)
      val stageBase = baseDirectory.value / "target" / "wordpress" / "stage"
      val stageTourneyDir = stageBase / (if (fws) "tourney" else "joroli-tournament-organizer")

      IO.delete(stageBase)
      IO.createDirectory(stageTourneyDir)

      // PHP-Bibliotheken (Passkey, Push) genau nach composer.lock; ohne sie bräche das Plugin auf dem Server
      ensureComposerVendor(wpPluginDir, log)

      // 3. PHP-, Konfigurations- und Dokumentationsdateien kopieren
      IO.copyFile(wpPluginDir / "tourney.php", stageTourneyDir / "tourney.php")
      IO.copyFile(wpPluginDir / "uninstall.php", stageTourneyDir / "uninstall.php")
      // Übersetzungen (.pot/.po/.mo, ohne update.sh)
      IO.delete(stageTourneyDir / "languages")
      IO.copy((wpPluginDir / "languages" * ("*.pot" || "*.po" || "*.mo")).get().map(f => f -> stageTourneyDir / "languages" / f.getName))
      if ((wpPluginDir / "readme.txt").exists()) {
        IO.copyFile(wpPluginDir / "readme.txt", stageTourneyDir / "readme.txt")
      }
      if ((wpPluginDir / "composer.json").exists()) {
        IO.copyFile(wpPluginDir / "composer.json", stageTourneyDir / "composer.json")
      }
      if ((wpPluginDir / "composer.lock").exists()) {
        IO.copyFile(wpPluginDir / "composer.lock", stageTourneyDir / "composer.lock")
      }

      // 4. Verzeichnisse kopieren
      IO.copyDirectory(wpPluginDir / "includes", stageTourneyDir / "includes")
      writeWpConfig(stageTourneyDir)
      // pages direkt aus site/content, da wp-plugin/pages erst bei sbt compile aktualisiert wird
      if (fws) IO.copyDirectory(rootDir / "site" / "content", stageTourneyDir / "pages")
      if ((wpPluginDir / "img").exists()) {
        IO.copyDirectory(wpPluginDir / "img", stageTourneyDir / "img")
      }
      if ((wpPluginDir / "font").exists()) {
        IO.copyDirectory(wpPluginDir / "font", stageTourneyDir / "font")
      }
      IO.copyDirectory(wpPluginDir / "lib", stageTourneyDir / "lib")
      if ((wpPluginDir / "download").exists()) {
        IO.copyDirectory(wpPluginDir / "download", stageTourneyDir / "download")
      }
      IO.copyDirectory(wpPluginDir / "vendor", stageTourneyDir / "vendor")

      // 5. CSS & Stylesheets einbinden
      val stageCssDir = stageTourneyDir / "css"
      IO.createDirectory(stageCssDir)
      if (clientCssSource.exists()) {
        IO.copyDirectory(clientCssSource, stageCssDir)
      }
      if ((wpPluginDir / "css").exists()) {
        IO.copyDirectory(wpPluginDir / "css", stageCssDir)
      }
      writeScopedCss(rootDir, stageCssDir)

      // 6. Produktions-optimiertes JavaScript (fullLinkJS) einbinden
      val stageJsDir = stageTourneyDir / "js"
      IO.createDirectory(stageJsDir)
      IO.copyDirectory(clientOptDir, stageJsDir)
      // keine Source-Map im ZIP (rund 5 MB, nur für die Fehlersuche); Entwicklung nutzt die Kopie aus syncClientWpFiles
      IO.delete(stageJsDir / "main.js.map")
      if (minifyJs) minifyMainJs(stageJsDir, log)
      stripSourceMapUrl(stageJsDir / "main.js")
      log.info(s"Client: Diagnose-Konsole ${if (includeAddon) "enthalten" else "nicht enthalten"} (APP_ADDON), minimiert: $minifyJs (APP_MINIFY)")

      // 7. Übersetzungen und Wertungssysteme (JSON) einbinden
      copySportFiles(rootDir)
      copyDemoFiles(rootDir)
      val stageDataDir = stageTourneyDir / "data"
      IO.createDirectory(stageDataDir)
      if ((wpPluginDir / "data").exists()) {
        IO.copyDirectory(wpPluginDir / "data", stageDataDir)
      }

      // 8. Bereinigung: Ausschluss von Entwicklungs- und OS-Artefakten (.DS_Store, ~, tmp, .git);
      //    und Test-Dateien der Bibliotheken; im Embed-ZIP (APP_FWS=false) außerdem alles, was nur die Full Web Site braucht
      val allFiles = (stageTourneyDir ** "*").get.filter(_.isFile)
        .filterNot { f =>
          val name = f.getName
          name == ".DS_Store" || name.endsWith("~") || name.endsWith(".tmp") || name.startsWith(".git")
        }
        .filterNot(f => isNeverShippedFile(IO.relativize(stageTourneyDir, f).getOrElse("")))
        .filterNot(f => !fws && isFwsOnlyFile(IO.relativize(stageTourneyDir, f).getOrElse("")))

      // 9. ZIP-Archiv unter target/wordpress/tourney-<version>.zip erzeugen
      val outDir = rootDir / "target" / "wordpress"
      val rootTargetDir = rootDir / "target"
      IO.createDirectory(outDir)
      IO.createDirectory(rootTargetDir)

      val zipBase = if (fws) "tourney" else "tourney-embed"
      val versionedZip = outDir / s"$zipBase-$appVersion.zip"
      val unversionedZip = outDir / s"$zipBase.zip"
      val rootVersionedZip = rootTargetDir / s"$zipBase-$appVersion.zip"

      val zipMappings = allFiles.map { f =>
        (f, IO.relativize(stageBase, f).get)
      }

      IO.delete(versionedZip)
      IO.zip(zipMappings, versionedZip)
      IO.copyFile(versionedZip, unversionedZip)
      IO.copyFile(versionedZip, rootVersionedZip)

      log.info(s"Created installable WordPress plugin ZIP archive (Version: $appVersion, fws: $fws):")
      log.info(s"  - ${versionedZip.getAbsolutePath}")
      log.info(s"  - ${rootVersionedZip.getAbsolutePath}")
      log.info(s"  - ${unversionedZip.getAbsolutePath}")

      versionedZip
    },
    publishWpPlugin := Def.taskDyn {
      // Nur die Plugin-Variante (APP_FWS=false) gehört in den öffentlichen Download-Bereich
      // (Service "downloads", URL /downloads/); taskDyn, damit bei fws=true gar nicht erst gepackt wird
      if (fws) Def.task[File] {
        throw new sbt.internal.util.MessageOnlyException("publishWpPlugin: Download-Bereich nur für die Plugin-Variante, bitte mit APP_FWS=false aufrufen")
      } else Def.task[File] {
        val versionedZip = packageWpPlugin.value
        val log = streams.value.log
        val downloadDir = getDockerDir(baseDirectory.value, getAppEnv) / "downloads"
        val latestZip = downloadDir / "tourney-embed-latest.zip"

        IO.createDirectory(downloadDir)
        IO.copyFile(versionedZip, downloadDir / versionedZip.getName)
        IO.copyFile(versionedZip, latestZip)

        log.info(s"Published plugin to download area ${downloadDir.getAbsolutePath}:")
        log.info(s"  - /downloads/${versionedZip.getName}")
        log.info(s"  - /downloads/${latestZip.getName}")

        latestZip
      }
    }.value,
    Universal / dist := {
      val zipFile = (Universal / packageBin).value

      val log = streams.value.log
      val env = getAppEnv
      val targetDir = getDockerDir(baseDirectory.value, env) / "playsrv"
      IO.createDirectory(targetDir)

      val targetFile = targetDir / zipFile.getName
      IO.copyFile(zipFile, targetFile)

      log.info(s"Copied ${zipFile.getName} to ${targetDir}")
      zipFile
    },
    dockerBuildPlaysrv := {
      (Universal / stage).value
      val log = streams.value.log
      val env = getAppEnv
      val dockerDir = getDockerDir(baseDirectory.value, env)
      val versionTag = s"$dockerHubUser/playsrv-image:$appVersion"
      val latestTag = s"$dockerHubUser/playsrv-image:latest"

      log.info(s"Building Docker image $versionTag for platform $dockerPlatform...")
      val buildCmd = Process(
        Seq(
          "docker", "build",
          "--platform", dockerPlatform,
          "-t", versionTag,
          "-t", latestTag,
          "-f", (dockerDir / "playsrv" / "Dockerfile").getAbsolutePath,
          (dockerDir / "playsrv").getAbsolutePath
        )
      )
      if (buildCmd.! != 0) {
        sys.error(s"Docker build failed for $versionTag")
      }
      log.info(s"Successfully built $versionTag and $latestTag")
    },
    dockerPushPlaysrv := {
      dockerBuildPlaysrv.value
      val log = streams.value.log
      val versionTag = s"$dockerHubUser/playsrv-image:$appVersion"
      val latestTag = s"$dockerHubUser/playsrv-image:latest"

      log.info(s"Pushing $versionTag to Docker Hub...")
      if (Process(Seq("docker", "push", versionTag)).! != 0) {
        sys.error(s"Docker push failed for $versionTag")
      }
      log.info(s"Pushing $latestTag to Docker Hub...")
      if (Process(Seq("docker", "push", latestTag)).! != 0) {
        sys.error(s"Docker push failed for $latestTag")
      }
      log.info(s"Successfully pushed $versionTag and $latestTag")
    },
    dockerBuildWpCli := {
      val log = streams.value.log
      val env = getAppEnv
      val dockerDir = getDockerDir(baseDirectory.value, env)
      val versionTag = s"$dockerHubUser/wp-cli-image:$appVersion"
      val latestTag = s"$dockerHubUser/wp-cli-image:latest"
      val dockerfile = dockerDir / "wp-cli" / "Dockerfile"

      log.info(s"Building Docker image $versionTag for platform $dockerPlatform...")
      val buildCmd = Process(
        Seq(
          "docker", "build",
          "--platform", dockerPlatform,
          "-t", versionTag,
          "-t", latestTag,
          "-f", dockerfile.getAbsolutePath,
          dockerfile.getParentFile.getAbsolutePath
        )
      )
      if (buildCmd.! != 0) {
        sys.error(s"Docker build failed for $versionTag")
      }
      log.info(s"Successfully built $versionTag and $latestTag")
    },
    dockerPushWpCli := {
      dockerBuildWpCli.value
      val log = streams.value.log
      val versionTag = s"$dockerHubUser/wp-cli-image:$appVersion"
      val latestTag = s"$dockerHubUser/wp-cli-image:latest"

      log.info(s"Pushing $versionTag to Docker Hub...")
      if (Process(Seq("docker", "push", versionTag)).! != 0) {
        sys.error(s"Docker push failed for $versionTag")
      }
      log.info(s"Pushing $latestTag to Docker Hub...")
      if (Process(Seq("docker", "push", latestTag)).! != 0) {
        sys.error(s"Docker push failed for $latestTag")
      }
      log.info(s"Successfully pushed $versionTag and $latestTag")
    },
    dockerBuildWpGmp := {
      val log = streams.value.log
      val env = getAppEnv
      val dockerDir = getDockerDir(baseDirectory.value, env)
      val versionTag = s"$dockerHubUser/wp-gmp-image:$appVersion"
      val latestTag = s"$dockerHubUser/wp-gmp-image:latest"
      val dockerfile = dockerDir / "wordpress" / "Dockerfile"

      log.info(s"Building Docker image $versionTag for platform $dockerPlatform...")
      val buildCmd = Process(
        Seq(
          "docker", "build",
          "--platform", dockerPlatform,
          "-t", versionTag,
          "-t", latestTag,
          "-f", dockerfile.getAbsolutePath,
          dockerfile.getParentFile.getAbsolutePath
        )
      )
      if (buildCmd.! != 0) {
        sys.error(s"Docker build failed for $versionTag")
      }
      log.info(s"Successfully built $versionTag and $latestTag")
    },
    dockerPushWpGmp := {
      dockerBuildWpGmp.value
      val log = streams.value.log
      val versionTag = s"$dockerHubUser/wp-gmp-image:$appVersion"
      val latestTag = s"$dockerHubUser/wp-gmp-image:latest"

      log.info(s"Pushing $versionTag to Docker Hub...")
      if (Process(Seq("docker", "push", versionTag)).! != 0) {
        sys.error(s"Docker push failed for $versionTag")
      }
      log.info(s"Pushing $latestTag to Docker Hub...")
      if (Process(Seq("docker", "push", latestTag)).! != 0) {
        sys.error(s"Docker push failed for $latestTag")
      }
      log.info(s"Successfully pushed $versionTag and $latestTag")
    },
    dockerBuildImages := {
      dockerBuildPlaysrv.value
      dockerBuildWpCli.value
      dockerBuildWpGmp.value
    },
    dockerPushImages := {
      dockerPushPlaysrv.value
      dockerPushWpCli.value
      dockerPushWpGmp.value
    }
  )
  .enablePlugins(PlayScala)
  .enablePlugins(SbtWeb)
  .dependsOn(shared.jvm)

lazy val client = project
  .settings(
    (Compile / unmanagedSources / excludeFilter) := {         
      val baseFilter = HiddenFileFilter || "*~" || "*.tmp"
    
      if (includeAddon) {
        baseFilter
      } else {
        baseFilter || new SimpleFileFilter(file =>
          file.getAbsolutePath.contains("src/main/scala/addon")
        )
      }
    },

    Compile / sourceGenerators += Def.task {
      val out = (Compile / sourceManaged).value / "AddonConfig.scala"
      val code =
        if (includeAddon)
          """package addon
            |object Console { 
            |  val enabled = true
            |  def start() = DebugConsole.start()
            |  def genDemoResults(): String = TestResult.genDemoResults().merge
            |}
            |""".stripMargin          

        else
          """package addon
            |object Console { 
            |  val enabled = false
            |  def start() = println("debug console not available")
            |  def genDemoResults(): String = "genDemoResults not available (APP_ADDON=false)"
            |}
            |""".stripMargin          

      IO.write(out, code)
      Seq(out)
    },

    scalaJSUseMainModuleInitializer := false,
    scalaJSLinkerConfig ~= { _.withModuleKind(ModuleKind.ESModule) }, 
    libraryDependencies += "org.scala-js" %%% "scalajs-dom" % "2.8.0",
    libraryDependencies += "com.lihaoyi" %%% "upickle" % "3.3.1",
    libraryDependencies += "org.rogach"  %%% "scallop" % "5.1.0",
    libraryDependencies += "org.typelevel" %%% "cats-core" % "2.12.0",
    libraryDependencies += "com.lihaoyi" %%% "sourcecode" % "0.4.2"
  )
  .enablePlugins(ScalaJSPlugin, ScalaJSWeb)
  .dependsOn(shared.js)
  .enablePlugins(SbtTwirl)

lazy val shared = crossProject(JSPlatform, JVMPlatform)
  .crossType(CrossType.Pure).in(file("shared"))
  .settings(
     name := "shared",
     Compile / sourceGenerators += Def.task {
       val file = (Compile / sourceManaged).value / "shared" / "AppVersion.scala"
       val parts = appVersion.split('.')
       val maj = if (parts.length > 0) scala.util.Try(parts(0).toInt).getOrElse(1) else 1
       val min = if (parts.length > 1) scala.util.Try(parts(1).toInt).getOrElse(0) else 0
       val pat = if (parts.length > 2) scala.util.Try(parts(2).toInt).getOrElse(0) else 0
       IO.write(file,
         s"""package shared
            |
            |/**
            | * Automatisch generierte Versionsinformationen gemäß SemVer MAJOR.MINOR.PATCH.
            | */
            |object AppVersion:
            |  val major: Int = $maj
            |  val minor: Int = $min
            |  val patch: Int = $pat
            |  val version: String = "${appVersion}"
            |""".stripMargin
       )
       Seq(file)
     },
     // Wertungssysteme der Sportarten (shared/sports/*.json) als Quelltext einbetten,
     // damit Client (Scala.js) und Server dieselbe Konfiguration synchron lesen.
     Compile / sourceGenerators += Def.task {
       val srcDir = baseDirectory.value / ".." / "sports"
       val file   = (Compile / sourceManaged).value / "shared" / "sport" / "SportFiles.scala"
       val jsons  = (srcDir * "*.json").get.sortBy(_.getName)
       checkSportLock(srcDir, streams.value.log)
       val q3     = "\"\"\""
       val entries = jsons.map { f =>
         val content = IO.read(f)
         require(!content.contains(q3), s"${f.getName} must not contain triple quotes")
         s"""    "${f.getName}" -> ${q3}${content}${q3}"""
       }
       val header =
         """package shared.sport
           |
           |/**
           | * Automatisch generiert aus shared/sports: Dateiname -> JSON-Inhalt.
           | */
           |object SportFiles:
           |  val files: Seq[(String, String)] = Seq(
           |""".stripMargin
       IO.write(file, header + entries.mkString(",\n") + "\n  )\n")
       Seq(file)
     },
     watchSources ++= ((baseDirectory.value / ".." / "sports") * "*.json").get,
     watchSources += baseDirectory.value / ".." / "sports" / "versions.lock",
     libraryDependencies ++= Seq(
       "com.lihaoyi" %%% "upickle" % "3.3.1",
       "com.lihaoyi" %% "upickle" % "3.3.1",
       "org.typelevel" %%% "shapeless3-deriving" % "3.4.0",
       "com.lihaoyi" %%% "sourcecode" % "0.4.2",
       "com.lihaoyi" %% "sourcecode" % "0.4.2",
       "org.typelevel" %%% "cats-core" % "2.13.0",
       // Unit-Tests des gemeinsamen Codes (sbt sharedJVM/test)
       "org.scalameta" %%% "munit" % "1.0.0" % Test
     ),
     // Suiten nacheinander: Sports.using setzt einen globalen Kontext, parallele Suiten würden ihn sich gegenseitig ändern
     Test / parallelExecution := false
   )
  .jsConfigure(_.enablePlugins(ScalaJSWeb))

Global / onLoad := (Global / onLoad).value.andThen(state => "project server" :: state)

/**
 * Kopiert die Wertungssysteme `shared/sports/<sport>_<nnn>.json` nach `wp-plugin/data/sport_<sport>_<nnn>.json` und
 * schreibt den Index `wp-plugin/data/sport_index.json` (alle Dateinamen). Der Client ergänzt damit zur Laufzeit
 * Versionen, die nicht eingebettet sind (base.SportData).
 *
 * @param rootDir Projekt-Wurzelverzeichnis
 */
def copySportFiles(rootDir: File): Unit = {
  val dataDir = rootDir / "wp-plugin" / "data"
  IO.createDirectory(dataDir)
  val jsons = ((rootDir / "shared" / "sports") * "*.json").get.sortBy(_.getName)
  jsons.foreach(f => IO.copyFile(f, dataDir / s"sport_${f.getName}"))
  IO.write(dataDir / "sport_index.json", jsons.map(f => "\"" + f.getName + "\"").mkString("[", ",", "]"))
}

/**
 * Wandelt eine Play-Nachrichtendatei (`schlüssel = text`) in ein nach Schlüsseln sortiertes JSON-Objekt um
 * (früher externes Werkzeug `msgConverter`).
 *
 * Leere Zeilen und Kommentare (`#`) entfallen, getrennt wird am ersten `=`, das nicht als `\=` geschrieben ist.
 * Im Schlüssel werden `\=` und `\\` zu `=` bzw. `\`, der Text bleibt unverändert (nur getrimmt). Bei doppelten
 * Schlüsseln gilt der letzte. Ausgabe: eine Zeile je Eintrag, zwei Leerzeichen eingerückt, Nicht-ASCII unverändert.
 *
 * @param lines Zeilen der Nachrichtendatei
 * @return JSON-Text (ohne abschließenden Zeilenumbruch)
 */
def playMessagesToJson(lines: Seq[String]): String = {
  def esc(s: String): String = s.flatMap {
    case '"'  => "\\\""
    case '\\' => "\\\\"
    case '\b' => "\\b"
    case '\f' => "\\f"
    case '\n' => "\\n"
    case '\r' => "\\r"
    case '\t' => "\\t"
    case c if c < ' ' => f"\\u${c.toInt}%04x"
    case c => c.toString
  }
  val entries = lines.filterNot(l => l.trim.isEmpty || l.trim.startsWith("#")).flatMap { line =>
    line.indices.find(i => line(i) == '=' && (i == 0 || line(i - 1) != '\\')).map { i =>
      line.substring(0, i).trim.replace("\\=", "=").replace("\\\\", "\\") -> line.substring(i + 1).trim
    }
  }.toMap
  entries.toSeq.sortBy(_._1).map { case (k, v) => s"""  "${esc(k)}": "${esc(v)}"""" }.mkString("{\n", ",\n", "\n}")
}

/** Bereich, auf den das Embed-Plugin Bootstrap und main.css beschränkt: die App und die Dialog-Container in `<body>`. */
val cssScope = ":where(.tourney-spa-root,.tourney-bs)"

/**
 * Beschränkt ein Stylesheet auf [[cssScope]] (Embed-Plugin: Theme-Header, -Footer und übrige Seiteninhalte bleiben
 * unverändert). Jeder Selektor bekommt den Bereich vorangestellt; `:root`, `html` und `body` werden zum Bereich selbst.
 * `:where()` erhöht die Spezifität nicht, eigene Regeln (main.css) überschreiben Bootstrap daher wie bisher.
 * Unverändert bleiben @keyframes/@font-face/@property/@page, die Hintergründe von Modal und Offcanvas, die
 * Bootstrap selbst an `<body>` anhängt, und Selektoren, die schon mit `.tourney-spa-root` beginnen.
 *
 * @param css   Stylesheet (auch minimiert)
 * @param scope Selektor des Bereichs
 * @return beschränktes Stylesheet
 */
def scopeCss(css: String, scope: String = cssScope): String = {
  val out = new StringBuilder
  var i = 0
  val n = css.length

  // Ende eines Blocks ab der Position nach "{" (Klammern, Zeichenketten, Kommentare beachtet); Index nach "}"
  def blockEnd(from: Int): Int = {
    var depth = 1; var j = from
    while (j < n && depth > 0) {
      css(j) match {
        case '"' | '\'' => val q = css(j); j += 1; while (j < n && css(j) != q) { if (css(j) == '\\') j += 1; j += 1 }
        case '/' if j + 1 < n && css(j + 1) == '*' => j = css.indexOf("*/", j + 2) + 1
        case '{' => depth += 1
        case '}' => depth -= 1
        case _ =>
      }
      j += 1
    }
    j
  }
  // Selektorliste an Kommas außerhalb von Klammern trennen
  def splitSelectors(s: String): Seq[String] = {
    val parts = Seq.newBuilder[String]; var depth = 0; var start = 0
    for (k <- s.indices) s(k) match {
      case '(' | '[' => depth += 1
      case ')' | ']' => depth -= 1
      case ',' if depth == 0 => parts += s.substring(start, k); start = k + 1
      case _ =>
    }
    parts += s.substring(start)
    parts.result().map(_.trim).filter(_.nonEmpty)
  }
  def scopeSelector(sel: String): String =
    if (sel.contains("modal-backdrop") || sel.contains("offcanvas-backdrop") || sel.startsWith(".tourney-spa-root")) sel
    else """^(:root|html|body)(?![\w-])""".r.findFirstMatchIn(sel) match {
      case Some(m) => scope + sel.substring(m.end)
      case None    => s"$scope $sel"
    }
  // Folge von Regeln bis zum Ende bzw. bis zur schließenden Klammer des umgebenden @-Blocks
  def rules(until: Int): Unit = {
    while (i < until) {
      val c = css(i)
      if (c.isWhitespace || c == '}') { out += c; i += 1 }
      else if (c == '/' && i + 1 < n && css(i + 1) == '*') {
        val e = css.indexOf("*/", i + 2) + 2; out ++= css.substring(i, e); i = e
      } else {
        val brace = css.indexOf('{', i)
        val semi = css.indexOf(';', i)
        if (c == '@' && (brace < 0 || (semi >= 0 && semi < brace))) {   // @charset, @import …
          out ++= css.substring(i, semi + 1); i = semi + 1
        } else {
          val prelude = css.substring(i, brace)
          val end = blockEnd(brace + 1)
          if (c == '@') {
            val name = prelude.drop(1).takeWhile(ch => ch.isLetterOrDigit || ch == '-').toLowerCase
            if (Set("media", "supports", "container", "layer", "document")(name)) {
              out ++= prelude; out += '{'; i = brace + 1; rules(end - 1); out += '}'; i = end
            } else { out ++= css.substring(i, end); i = end }        // keyframes, font-face, property, page
          } else {
            out ++= splitSelectors(prelude).map(scopeSelector).mkString(",")
            out ++= css.substring(brace, end); i = end
          }
        }
      }
    }
  }
  rules(n)
  out.toString
}

/**
 * Schreibt die auf die App beschränkten Stylesheets des Embed-Plugins nach `cssDir`: `bootstrap.scoped.css` (aus
 * wp-plugin/lib/bootstrap) und `main.scoped.css` (aus server/public/css). Generiert, per .gitignore ausgeschlossen.
 *
 * @param rootDir Projekt-Wurzelverzeichnis
 * @param cssDir  Zielverzeichnis (css/ des Plugins)
 */
def writeScopedCss(rootDir: File, cssDir: File): Unit = {
  IO.createDirectory(cssDir)
  IO.write(cssDir / "bootstrap.scoped.css", scopeCss(IO.read(rootDir / "wp-plugin" / "lib" / "bootstrap" / "bootstrap.min.css")))
  IO.write(cssDir / "main.scoped.css", scopeCss(IO.read(rootDir / "server" / "public" / "css" / "main.css")))
}

/**
 * Kopiert die Demo-Daten aus `site/data` (demo_tourney.json, demo_competition.json; Quelle im Git) nach
 * `wp-plugin/data/`. Das Verzeichnis `wp-plugin/data` ist generiert und per .gitignore ausgeschlossen.
 *
 * @param rootDir Projekt-Wurzelverzeichnis
 */
def copyDemoFiles(rootDir: File): Unit = {
  val dataDir = rootDir / "wp-plugin" / "data"
  IO.createDirectory(dataDir)
  ((rootDir / "site" / "data") * "*.json").get.foreach(f => IO.copyFile(f, dataDir / f.getName))
}

/**
 * Stellt `wp-plugin/vendor` genau nach `wp-plugin/composer.lock` her (`composer install`; ohne Änderung schnell und
 * ohne Netz). Bricht ab, wenn composer fehlt oder danach `vendor/autoload.php` fehlt: ein Plugin-Paket ohne die
 * PHP-Bibliotheken (Passkey, Push) führt auf dem Server zu PHP-Fatal.
 *
 * @param wpPluginDir Verzeichnis wp-plugin
 * @param log         sbt-Logger
 */
def ensureComposerVendor(wpPluginDir: File, log: Logger): Unit = {
  import scala.sys.process._
  log.info("composer install (wp-plugin/vendor nach composer.lock)")
  val rc = try Process(Seq("composer", "install", "--no-dev", "--no-interaction", "--no-progress"), wpPluginDir).! catch {
    case e: Exception => sys.error(s"composer nicht gefunden (im PATH?): ${e.getMessage}")
  }
  if (rc != 0) sys.error(s"composer install fehlgeschlagen (Exit-Code $rc)")
  if (!(wpPluginDir / "vendor" / "autoload.php").exists()) sys.error("wp-plugin/vendor/autoload.php fehlt nach composer install")
  val bin = wpPluginDir / "vendor" / "bin"
  if (bin.isDirectory && bin.list().isEmpty) IO.delete(bin)
}

/**
 * Kopiert `vendor` in das Plugin der Docker-Umgebung. Haben sich die installierten Pakete geändert
 * (`vendor/composer/installed.json`) oder liegen im Ziel Paketverzeichnisse, die es in der Quelle nicht mehr gibt,
 * wird das Ziel vorher gelöscht, damit entfernte Pakete nicht liegen bleiben.
 *
 * @param src Quelle (wp-plugin/vendor)
 * @param dst Ziel im Docker-Plugin-Verzeichnis
 */
def syncVendor(src: File, dst: File): Unit = {
  if (src.exists()) {
    val srcInst = src / "composer" / "installed.json"
    val dstInst = dst / "composer" / "installed.json"
    // Paketverzeichnisse (vendor/<anbieter>/<paket>) beider Seiten; liegen im Ziel welche, die es in der Quelle nicht
    // mehr gibt (z. B. nach composer remove), wird das Ziel neu aufgebaut
    def pkgs(d: File): Set[String] = if (!d.exists()) Set() else (d * DirectoryFilter * DirectoryFilter).get.map(f => IO.relativize(d, f).getOrElse(f.getName)).toSet
    val changed = !dstInst.exists() || !srcInst.exists() || IO.read(srcInst) != IO.read(dstInst) || (pkgs(dst) -- pkgs(src)).nonEmpty
    if (changed) IO.delete(dst)
    IO.copyDirectory(src, dst)
  }
}

/** SHA-256 einer Datei als Hex-Text. */
def sha256(f: File): String =
  java.security.MessageDigest.getInstance("SHA-256").digest(IO.readBytes(f)).map("%02x".format(_)).mkString

/**
 * Liest `shared/sports/versions.lock` (Zeilen "<datei> <sha256>", # = Kommentar).
 *
 * @param srcDir Verzeichnis `shared/sports`
 * @return Dateiname -> Prüfsumme
 */
def readSportLock(srcDir: File): Map[String, String] = {
  val lock = srcDir / "versions.lock"
  if (!lock.exists) Map.empty
  else IO.readLines(lock).map(_.trim).filter(l => l.nonEmpty && !l.startsWith("#")).map { l =>
    val parts = l.split("\\s+")
    parts(0) -> parts(1)
  }.toMap
}

/**
 * Prüft, dass veröffentlichte Wertungssysteme unverändert sind: Jede Datei in `versions.lock` muss existieren und
 * dieselbe Prüfsumme haben, sonst bricht der Build ab (Regeländerung = neue Version anlegen). Dateien ohne Eintrag
 * gelten als Entwurf (Warnung); `sbt lockSports` veröffentlicht sie.
 *
 * @param srcDir Verzeichnis `shared/sports`
 * @param log    Logger
 */
def checkSportLock(srcDir: File, log: Logger): Unit = {
  val locked = readSportLock(srcDir)
  locked.foreach { case (name, hash) =>
    val f = srcDir / name
    if (!f.exists) sys.error(s"shared/sports/$name ist veröffentlicht (versions.lock) und darf nicht entfernt werden")
    if (sha256(f) != hash)
      sys.error(s"shared/sports/$name ist veröffentlicht (versions.lock) und darf nicht geändert werden - neue Version anlegen")
  }
  (srcDir * "*.json").get.map(_.getName).filterNot(locked.contains).sorted.foreach { n =>
    log.warn(s"shared/sports/$n ist noch nicht veröffentlicht (Entwurf) - mit 'sbt lockSports' festschreiben")
  }
}

/** Befehl `lockSports`: trägt alle noch nicht veröffentlichten Wertungssysteme in `shared/sports/versions.lock` ein. */
def lockSports = Command.command("lockSports") { state =>
  val srcDir = file("shared") / "sports"
  val locked = readSportLock(srcDir)
  val added  = (srcDir * "*.json").get.sortBy(_.getName).filterNot(f => locked.contains(f.getName))
  if (added.isEmpty) println("lockSports: keine neuen Versionen")
  else {
    val lock   = srcDir / "versions.lock"
    val header = if (lock.exists) "" else
      "# Veröffentlichte Wertungssysteme: <datei> <sha256>. Diese Dateien dürfen nicht mehr geändert werden.\n" +
      "# Neue Regeln = neue Datei (z. B. tt_002.json), danach 'sbt lockSports'.\n"
    IO.append(lock, header + added.map(f => s"${f.getName} ${sha256(f)}\n").mkString)
    added.foreach(f => println(s"lockSports: ${f.getName} veröffentlicht"))
  }
  state
}

def hello = Command.command("hello") { state =>
  println(s"Hello")
  state
}

def buildMsg = Command.command("buildMsg") { state =>
  println("--- Starte Nachrichten-Generierung ---")
  val state1 = Command.process("genMsgFiles", state)
  val state2 = Command.process("convertMessagesToJson", state1)
  println("--- Nachrichten-Generierung abgeschlossen ---")
  state2
}

addCommandAlias("packageWp", "packageWpPlugin")
addCommandAlias("packagePlugin", "packageWpPlugin")
addCommandAlias("publishWp", "publishWpPlugin")

