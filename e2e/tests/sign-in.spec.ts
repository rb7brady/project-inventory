import { expect } from '@playwright/test';
import { addSampleDiscs, removeAllDiscs } from '../database.js';
import {
  expectControlsToBeLargeEnough,
  expectNoAccessibilityProblems,
  expectToFit,
  signIn,
  test,
} from '../helpers.js';
import { ANOTHER, OWNER } from '../stand-in-google.js';

// Worked out separately, with: printf '' | shasum -a 256
const FINGERPRINT_OF_NOTHING = 'e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855';

test.beforeEach(async () => {
  await removeAllDiscs();
  await addSampleDiscs();
});

test('the owner signs in, sees the discs and signs out, and Back shows nothing', async ({
  page,
}) => {
  const askedForDiscs: number[] = [];
  page.on('response', (response) => {
    if (response.url().includes('/api/discs')) {
      askedForDiscs.push(response.status());
    }
  });

  await signIn(page);
  await expect(page).toHaveTitle('Discs');
  await expect(page.getByTestId('disc-list-row')).toHaveCount(5);
  expect(askedForDiscs).toEqual([200]);

  const signOuts: number[] = [];
  page.on('response', (response) => {
    if (response.url().endsWith('/api/sign-out')) {
      signOuts.push(response.status());
    }
  });
  const request = page.waitForRequest('**/api/sign-out');
  await page.getByTestId('sign-out-button').click();
  expect((await request).headers()['x-amz-content-sha256']).toBe(FINGERPRINT_OF_NOTHING);

  await expect(page.getByTestId('sign-in-page-google-link')).toBeVisible();
  // At the first try: a refused page token would show here as 403 before it.
  expect(signOuts).toEqual([204]);
  await expect(page.getByTestId('disc-list-row')).toHaveCount(0);
  await page.goBack();
  await expect(page.locator('body')).not.toContainText('F-175-Bu');
  await page.goto('/');
  await expect(page.getByTestId('sign-in-page-google-link')).toBeVisible();
  await expect(page.locator('body')).not.toContainText('F-175-Bu');
  expect(askedForDiscs).toEqual([200]);
});

test('another account is turned away by name, and the owner can still get in', async ({ page }) => {
  await page.goto('/');
  await page.getByTestId('sign-in-page-google-link').click();
  await page.getByRole('link', { name: ANOTHER }).click();

  await expect(page).toHaveURL('/no-access');
  await expect(page.getByTestId('no-access-page-message')).toHaveText(
    "This Google account doesn't have access.",
  );
  await expect(page.getByTestId('no-access-page-account')).toHaveText(ANOTHER);
  await expect(page.getByTestId('disc-list-rows')).toHaveCount(0);
  await expectToFit(page);
  await expectControlsToBeLargeEnough(page, 2);
  await expectNoAccessibilityProblems(page);

  await page.getByTestId('no-access-page-another-account-link').click();
  await expect(page.locator('#prompt')).toHaveText('Asked to choose');
  await page.getByRole('link', { name: OWNER }).click();

  await expect(page.getByTestId('disc-list-row')).toHaveCount(5);
});

test('cancelling at Google leads back to the sign-in page, which says so', async ({ page }) => {
  await page.goto('/');
  await page.getByTestId('sign-in-page-google-link').click();
  await page.getByRole('link', { name: 'Cancel' }).click();

  await expect(page.getByTestId('sign-in-page-failed')).toHaveText(
    "Sign-in didn't work. Try again.",
  );
  await expectToFit(page);
  await expectControlsToBeLargeEnough(page, 2);
  await expectNoAccessibilityProblems(page);

  await page.getByTestId('sign-in-page-google-link').click();
  await page.getByRole('link', { name: OWNER }).click();

  await expect(page.getByTestId('disc-list-row')).toHaveCount(5);
  await expect(page).toHaveURL('/');
});

test('the pages about signing in can be opened directly', async ({ page }) => {
  for (const address of ['/sign-in', '/no-access']) {
    const answer = await page.goto(address);

    expect(answer?.status()).toBe(200);
    await expect(page.getByTestId('sign-in-page-google-link')).toBeVisible();
    await expect(page.getByTestId('sign-in-page-failed')).toHaveCount(0);
  }
  await expectToFit(page);
  await expectNoAccessibilityProblems(page);

  await signIn(page);
  await page.goto('/sign-in');

  await expect(page.getByTestId('disc-list-row')).toHaveCount(5);
  await expect(page).toHaveURL('/');
});

test('signing in and out works with the keyboard alone', async ({ page }) => {
  await page.goto('/');
  const google = page.getByTestId('sign-in-page-google-link');
  await expect(google).toBeVisible();

  await page.keyboard.press('Tab');
  await expect(page.getByTestId('app-skip-link')).toBeFocused();
  await page.keyboard.press('Tab');
  await expect(google).toBeFocused();
  const outline = await google.evaluate((link) => getComputedStyle(link).outlineWidth);
  expect(parseFloat(outline)).toBeGreaterThanOrEqual(2);
  await page.keyboard.press('Enter');
  await page.getByRole('link', { name: OWNER }).press('Enter');
  const signOut = page.getByTestId('sign-out-button');
  await expect(signOut).toBeVisible();

  await page.keyboard.press('Tab');
  await page.keyboard.press('Tab');
  await expect(signOut).toBeFocused();
  await page.keyboard.press('Enter');

  await expect(google).toBeVisible();
  await expect(page.getByTestId('app-heading')).toBeFocused();
});

test('a failed sign-out says so, and the owner is still signed in', async ({ page }) => {
  await signIn(page);
  await page.route('**/api/sign-out', (route) => route.abort());

  await page.getByTestId('sign-out-button').click();

  await expect(page.getByTestId('sign-out-button-failed')).toHaveText(
    "Couldn't sign out. Try again.",
  );
  await expect(page.getByTestId('disc-list-row')).toHaveCount(5);
  await expectToFit(page);
  await expectNoAccessibilityProblems(page);
});

test('the sign-in cannot be read by scripts, and nothing about it is stored', async ({ page }) => {
  await signIn(page);

  const seen = await page.evaluate(() => ({
    cookies: document.cookie,
    stored: localStorage.length + sessionStorage.length,
  }));

  expect(seen.cookies).toMatch(/^XSRF-TOKEN=[^;]+$/);
  expect(seen.stored).toBe(0);
  const session = (await page.context().cookies()).find((cookie) => cookie.name === 'session');
  expect(session?.httpOnly).toBe(true);
});
