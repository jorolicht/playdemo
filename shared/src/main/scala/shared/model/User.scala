package shared.model

import shared.basic.Pickle.{ReadWriter => RW, macroRW, *}

case class User(id:               (String, Int),  // (UUID (e.g. from google), wordpress user id)
                var username:     String = "",
                var email:        String, 
                var firstname:    String="", 
                var lastname:     String="",
                var password:     String="",
                var org:          String = "",
                var picUrl:       String = "", 
                var description:  String = "",
                var roles:        List[String] = Nil,
                var locale:       String = "", 
                var verified:     Boolean = false,
                var entryTime:    Long = 0L,
                var hasPasskey:   Boolean = false,
                var shortname:    String = "",       // Kurzname (Adresse der Turniere ohne Verein)
                var orgMaster:    Boolean = false,   // Vereins-Admin (darf Mitglieder aufnehmen/entfernen)
                var canCreate:    Boolean = false,   // Kontingent oder Lizenz für neue Cloud-Turniere
                var needsShortname: Boolean = false): // Kurzname fehlt noch (Google-Login)

  def verifyInfo = write[((String, Int), String, Long)]((id, email, entryTime))
  def name = if firstname != "" || lastname != "" then s"$firstname $lastname" else if username != "" then username else email

  /** Veranstalter für neue Turniere: Verein, sonst Kurzname, sonst Benutzername. */
  def defaultOrganizer: String = if org.nonEmpty then org else if shortname.nonEmpty then shortname else username

  def isTurnierAdmin: Boolean = roles.exists(r => List("administrator", "editor", "turnier_admin", "tourney_master", "tourney_admin", "author", "subscriber").contains(r))


object User:
  implicit val rw: RW[User] = macroRW
  def apply(id: (String, Int), email: String, entryTime:Long) = 
    new User(id, "", email, "", "", "", "", "", "", Nil, "", false, entryTime, false)

case class Purchase(
  date: String,  // Format yyyymmddhhmm
  count: Int,    // number of tourneys
  price: Double  // purchase price
)

object Purchase:
  implicit val rw: RW[Purchase] = macroRW

case class UserProfile(
  available: Int = 0,
  executed:  Int = 0,
  history:   List[Purchase] = Nil
)

object UserProfile:
  implicit val rw: RW[UserProfile] = macroRW

case class UserInfo(
  username: String,
  user_id: Int,
  email: String,
  club: String,
  user_profile: Option[UserProfile] = None,
  allowed_tourneys: Option[Int] = None,
  firstname: String = "",
  lastname: String = "",
  description: String = "",
  avatar_url: String = "",
  roles: List[String] = Nil,
  has_passkey: Boolean = false,
  quota_owner: String = "user",       // "club": Kontingent und Lizenz des Vereins
  license_until: String = "",
  shortname: String = "",
  needs_shortname: Boolean = false,   // Kurzname fehlt noch (Google-Login)
  org_master: Boolean = false,
  can_create: Boolean = false,        // Kontingent oder Lizenz vorhanden
  time: String
)

object UserInfo:
  implicit val rw: RW[UserInfo] = macroRW

case class AdminUserInfo(
  user_id: Int,
  username: String,
  email: String,
  club: String = "",
  roles: List[String] = Nil,
  user_profile: UserProfile = UserProfile(),
  allowed_tourneys: Int = 0,
  license_until: String = "",
  quota_owner: String = "user",   // "club": Kontingent und Lizenz gelten für den Verein
  org_master: Boolean = false,
  shortname: String = "",
  own_available: Int = 0          // Mitglied: eigenes Restkontingent (Altbestand vor dem Verein)
)

object AdminUserInfo:
  implicit val rw: RW[AdminUserInfo] = macroRW

/** Verein (Parent-Post) mit gemeinsamem Kontingent und Lizenz (Management, Administrator). */
case class ClubInfo(
  id: Int,
  name: String,
  slug: String,
  members: Int = 0,
  user_profile: UserProfile = UserProfile(),
  license_until: String = ""
)

object ClubInfo:
  implicit val rw: RW[ClubInfo] = macroRW

/** Mitglied des eigenen Vereins (Seite „Mein Verein“ des Vereins-Admins). */
case class OrgMember(
  user_id: Int,
  username: String,
  email: String,
  master: Boolean = false
)

object OrgMember:
  implicit val rw: RW[OrgMember] = macroRW

case class UnmatchedPurchase(
  email: String,
  count: Int,
  price: Double,
  date: String,
  product_name: String = ""
)

object UnmatchedPurchase:
  implicit val rw: RW[UnmatchedPurchase] = macroRW

case class AssignPayload(
  target_user_id: Int,
  email: String,
  index: Int
)

object AssignPayload:
  implicit val rw: RW[AssignPayload] = macroRW