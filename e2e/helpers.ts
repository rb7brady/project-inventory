import AxeBuilder from '@axe-core/playwright';
import { expect, Page, test as base } from '@playwright/test';
import { OWNER } from './stand-in-google.js';

const SMALLEST_TARGET = 44;

/** Every test also fails if the browser had to block something, or a script failed. */
export const test = base.extend<{ nothingBlocked: void }>({
  nothingBlocked: [
    async ({ page }, use) => {
      const problems: string[] = [];
      page.on('pageerror', (error) => problems.push(error.message));
      page.on('console', (message) => {
        if (/content.security.policy|refused to/i.test(message.text())) {
          problems.push(message.text());
        }
      });
      await use();
      expect(problems).toEqual([]);
    },
    { auto: true },
  ],
});

/** Signs in as the owner in the ordinary way, and waits until the disc list has loaded. */
export async function signIn(page: Page): Promise<void> {
  await page.goto('/');
  await page.getByTestId('sign-in-page-google-link').click();
  await page.getByRole('link', { name: OWNER }).click();
  await expect(
    page.getByTestId('disc-list-count').or(page.getByTestId('disc-list-empty')),
  ).toBeVisible();
}

export async function expectNoAccessibilityProblems(page: Page): Promise<void> {
  const scan = await new AxeBuilder({ page })
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa'])
    .analyze();
  expect(scan.passes.length).toBeGreaterThan(0);
  expect(scan.violations).toEqual([]);
}

export async function expectToFit(page: Page): Promise<void> {
  const widths = await page.evaluate(() => ({
    page: document.documentElement.scrollWidth,
    screen: document.documentElement.clientWidth,
    content: document.querySelector('main')?.getBoundingClientRect().width,
  }));
  expect(widths.page).toBeLessThanOrEqual(widths.screen);
  expect(widths.content).toBeLessThanOrEqual(1200);
}

export async function expectControlsToBeLargeEnough(page: Page, atLeast: number): Promise<void> {
  const controls = await page.locator('a, button, input, select, [role="button"]').all();
  expect(controls.length).toBeGreaterThanOrEqual(atLeast);
  for (const control of controls) {
    const box = await control.boundingBox();
    expect(box?.width).toBeGreaterThanOrEqual(SMALLEST_TARGET);
    expect(box?.height).toBeGreaterThanOrEqual(SMALLEST_TARGET);
  }
}
