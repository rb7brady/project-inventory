import { defineConfig } from '@playwright/test';

const phone = { viewport: { width: 360, height: 740 }, isMobile: true, hasTouch: true };
const computer = { viewport: { width: 1440, height: 900 } };

// Started by scripts/e2e.sh, which says where the app is.
export default defineConfig({
  testDir: 'tests',
  globalSetup: ['./stand-in-google.ts', './wait-for-app.ts'],
  // Every test changes the same database, so they take turns.
  workers: 1,
  fullyParallel: false,
  forbidOnly: true,
  retries: 0,
  reporter: 'list',
  use: {
    baseURL: process.env['APP_ADDRESS'],
    screenshot: 'only-on-failure',
  },
  projects: [
    { name: 'chromium-phone', use: { browserName: 'chromium', ...phone } },
    { name: 'chromium-computer', use: { browserName: 'chromium', ...computer } },
    { name: 'webkit-phone', use: { browserName: 'webkit', ...phone } },
    { name: 'webkit-computer', use: { browserName: 'webkit', ...computer } },
  ],
});
