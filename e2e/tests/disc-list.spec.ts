import AxeBuilder from '@axe-core/playwright';
import { expect, Page, test } from '@playwright/test';
import { addManyDiscs, addSampleDiscs, removeAllDiscs, setDatabaseReachable } from '../database.js';

const SMALLEST_TARGET = 44;

test.beforeEach(removeAllDiscs);

async function expectNoAccessibilityProblems(page: Page): Promise<void> {
  const scan = await new AxeBuilder({ page })
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa'])
    .analyze();
  expect(scan.passes.length).toBeGreaterThan(0);
  expect(scan.violations).toEqual([]);
}

async function expectToFit(page: Page): Promise<void> {
  const widths = await page.evaluate(() => ({
    page: document.documentElement.scrollWidth,
    screen: document.documentElement.clientWidth,
    content: document.querySelector('main')?.getBoundingClientRect().width,
  }));
  expect(widths.page).toBeLessThanOrEqual(widths.screen);
  expect(widths.content).toBeLessThanOrEqual(1200);
}

async function expectControlsToBeLargeEnough(page: Page, atLeast: number): Promise<void> {
  const controls = await page.locator('a, button, input, select, [role="button"]').all();
  expect(controls.length).toBeGreaterThanOrEqual(atLeast);
  for (const control of controls) {
    const box = await control.boundingBox();
    expect(box?.width).toBeGreaterThanOrEqual(SMALLEST_TARGET);
    expect(box?.height).toBeGreaterThanOrEqual(SMALLEST_TARGET);
  }
}

test('shows the discs in order, saying what is missing', async ({ page }) => {
  await addSampleDiscs();

  await page.goto('/');

  await expect(page).toHaveTitle('Discs');
  await expect(page.getByTestId('disc-list-count')).toHaveText('5 discs');
  await expect(page.getByRole('list').getByRole('listitem')).toHaveText([
    /Crave.*alpha Example Discs.*Neutron, 148 g.*N-148-WGn/s,
    /A mold with quite a long name.*Beta Example Discs.*170 g.*Z-170-Xx/s,
    /Trail.*Beta Example Discs.*Fission, 175 g.*F-175-Bu/s,
    /Envy.*No plastic, 172 g.*No key/s,
    /No mold.*No plastic, No weight.*No key/s,
  ]);
});

test('adds more discs with the keyboard alone', async ({ page }) => {
  await addManyDiscs(60);
  await page.goto('/');
  const rows = page.getByTestId('disc-list-row');
  await expect(rows).toHaveCount(50);

  await page.keyboard.press('Tab');
  await expect(page.getByTestId('app-skip-link')).toBeFocused();
  await page.keyboard.press('Tab');
  const showMore = page.getByTestId('disc-list-show-more-button');
  await expect(showMore).toBeFocused();
  const outline = await showMore.evaluate((button) => getComputedStyle(button).outlineWidth);
  expect(parseFloat(outline)).toBeGreaterThanOrEqual(2);
  await page.keyboard.press('Enter');

  await expect(rows).toHaveCount(60);
  await expect(rows.nth(50)).toBeFocused();
  await expect(rows.nth(50)).toContainText('K-051');
  const keys = await page.getByTestId('disc-row-key').allTextContents();
  expect(new Set(keys).size).toBe(60);
  await expect(showMore).toHaveCount(0);
});

test('fits the screen, with controls large enough to tap', async ({ page }) => {
  await addSampleDiscs();
  await page.goto('/');
  await expect(page.getByTestId('disc-list-row')).toHaveCount(5);
  await expectToFit(page);

  await removeAllDiscs();
  await addManyDiscs(60);
  await page.reload();
  await expect(page.getByTestId('disc-list-show-more-button')).toBeVisible();
  await expectToFit(page);
  await expectControlsToBeLargeEnough(page, 2);
});

test('has no accessibility problems', async ({ page }) => {
  await addSampleDiscs();
  await page.goto('/');
  await expect(page.getByTestId('disc-list-row')).toHaveCount(5);
  await expectNoAccessibilityProblems(page);

  await removeAllDiscs();
  await addManyDiscs(60);
  await page.reload();
  await expect(page.getByTestId('disc-list-show-more-button')).toBeVisible();
  await expectNoAccessibilityProblems(page);
});

test('says when there are no discs', async ({ page }) => {
  await page.goto('/');

  await expect(page.getByTestId('disc-list-empty')).toHaveText('No discs yet.');
  await expectToFit(page);
  await expectNoAccessibilityProblems(page);
});

test('says when loading failed, and works again once the database is back', async ({ page }) => {
  await addSampleDiscs();
  const statuses: number[] = [];
  page.on('response', (response) => {
    if (response.url().includes('/api/discs')) {
      statuses.push(response.status());
    }
  });
  await setDatabaseReachable(false);
  try {
    await page.goto('/');

    await expect(page.getByTestId('failed-view-message')).toHaveText("Couldn't load your discs.");
    expect(statuses).toEqual([503, 503]);
    await expectToFit(page);
    await expectControlsToBeLargeEnough(page, 2);
    await expectNoAccessibilityProblems(page);
  } finally {
    await setDatabaseReachable(true);
  }

  await page.getByTestId('failed-view-try-again-button').click();

  await expect(page.getByTestId('disc-list-row')).toHaveCount(5);
});
