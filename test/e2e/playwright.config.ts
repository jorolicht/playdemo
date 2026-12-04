import { defineConfig, devices } from '@playwright/test';
import dotenv from 'dotenv';
import path from 'path';

// Read environment variables from .env file
dotenv.config({ path: path.resolve(__dirname, '.env') });

export default defineConfig({
  testDir: './tests',
  fullyParallel: true,
  forbidOnly: !!process.env.CI,
  retries: process.env.CI ? 2 : 0,
  workers: process.env.CI ? 1 : undefined,
  reporter: [
    ['html', { outputFolder: 'playwright-report', open: 'never' }],
    ['list']
  ],
  use: {
    baseURL: process.env.WP_URL || 'https://localhost',
    ignoreHTTPSErrors: true,
    trace: 'on-first-retry',
    screenshot: 'only-on-failure',
    video: 'retain-on-failure',
  },
  projects: [
    // Einmalige Anmeldung des Administrators (tests/auth.setup.ts, helpers/adminAuth.ts)
    { name: 'setup', testMatch: /auth\.setup\.ts/ },
    {
      name: 'chromium',
      use: { ...devices['Desktop Chrome'] },
      dependencies: ['setup'],
    },
    {
      name: 'firefox',
      use: { ...devices['Desktop Firefox'] },
      dependencies: ['setup'],
      // langsamer im Parallellauf: Klicks direkt nach dem Seitenaufbau gehen gelegentlich verloren; ein Versuch mehr,
      // Playwright meldet solche Tests als "flaky" (Chromium bleibt der strenge Hauptlauf ohne Wiederholung)
      retries: process.env.CI ? 2 : 1,
    },
    {
      name: 'webkit',
      use: { ...devices['Desktop Safari'] },
      dependencies: ['setup'],
      // langsamer im Parallellauf: Klicks direkt nach dem Seitenaufbau gehen gelegentlich verloren; ein Versuch mehr,
      // Playwright meldet solche Tests als "flaky" (Chromium bleibt der strenge Hauptlauf ohne Wiederholung)
      retries: process.env.CI ? 2 : 1,
    },
  ],
});
