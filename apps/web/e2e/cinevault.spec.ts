import { expect, test } from '@playwright/test';

// Minimal valid 1x1 PNG binary (68 bytes)
const TINY_PNG = Buffer.from(
  'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==',
  'base64',
);

test.describe('CineVault Catalog E2E', () => {
  test('renders seeded movies with S3 Edge CDN artwork, authenticates as Admin, and runs full Movie + Artwork + Person + Watchlist E2E', async ({
    page,
  }) => {
    await page.goto('/');

    // 1. Seeded movie grid renders with Stillwater & Citrus Days
    await expect(page.getByRole('heading', { name: /CineVault/i })).toBeVisible();
    await expect(page.getByText('Stillwater')).toBeVisible();
    await expect(page.getByText('Citrus Days')).toBeVisible();

    // 2. Unified search across movies
    const searchInput = page.getByTestId('unified-search-input');
    await searchInput.fill('Stillwater');
    await expect(page.getByText('Stillwater')).toBeVisible();
    await searchInput.fill('');

    // 3. Authenticate with 1-click Demo Admin login (RBAC)
    await page.getByTestId('sign-in-btn').click();
    await page.getByTestId('demo-login-admin').click();
    await expect(page.getByTestId('auth-user-pill')).toContainText('ADMIN');

    // 4. Create a Person, edit birth year, then archive via two-step confirm
    const uniquePerson = `E2E Talent ${Date.now()}`;
    await page.getByTestId('add-person-btn').click();
    await page.getByLabel(/Full name/i).fill(uniquePerson);
    await page.getByLabel(/Birth year/i).fill('1984');
    await page.getByRole('button', { name: /Create person/i }).click();

    await page.getByTestId('tab-people').click();
    const peopleSection = page.getByLabel('Cast and creators directory');
    await searchInput.fill(uniquePerson);
    await expect(peopleSection.getByRole('heading', { name: uniquePerson })).toBeVisible();
    await searchInput.fill('');
    await expect(peopleSection.getByRole('heading', { name: uniquePerson })).toBeVisible();

    await page.getByRole('button', { name: `Edit ${uniquePerson}` }).click();
    await page.getByLabel(/Birth year/i).fill('1985');
    await page.getByRole('button', { name: /Save profile/i }).click();
    await expect(peopleSection.getByText(/b\. 1985/)).toBeVisible();

    await page.getByRole('button', { name: `Delete ${uniquePerson}` }).click();
    await page.getByRole('button', { name: /^Confirm$/i }).click();
    await expect(peopleSection.getByRole('heading', { name: uniquePerson })).toHaveCount(0);

    await page.getByTestId('tab-movies').click();

    // 5. Create a new movie, inspect it, and update title + rating
    const uniqueTitle = `E2E Nocturne ${Date.now()}`;
    const updatedTitle = `${uniqueTitle} Revised`;
    await page.getByTestId('add-movie-btn').click();
    await page.getByLabel(/Title/i).fill(uniqueTitle);
    await page.getByLabel(/Year/i).fill('2025');
    await page.getByLabel(/Runtime/i).fill('104');
    await page.getByLabel(/Rating/i).fill('8.7');
    await page.getByLabel(/Genres/i).fill('Noir, Mystery');
    await page.getByRole('button', { name: /Create film/i }).click();

    const movieGrid = page.getByLabel('Movie catalog grid');
    const createdFrame = movieGrid
      .locator('[data-testid^="movie-frame-"]', { hasText: uniqueTitle })
      .first();
    await expect(createdFrame).toBeVisible();
    await createdFrame.click();

    await page.getByLabel(/Title/i).fill(updatedTitle);
    await page.getByLabel(/Rating/i).fill('9.2');
    await page.getByRole('button', { name: /Save changes/i }).click();
    await expect(page.getByRole('heading', { name: updatedTitle })).toBeVisible();

    // 6. Toggle Watchlist from drawer, verify Watchlist tab, then unbookmark
    await Promise.all([
      page.waitForResponse(
        (res) =>
          res.url().includes('/graphql') &&
          (res.request().postData()?.includes('AddToWatchlist') ?? false),
      ),
      page.getByRole('button', { name: /^Watchlist$/i }).click(),
    ]);
    await expect(page.getByRole('button', { name: /^Saved$/i })).toBeVisible();
    await Promise.all([
      page.waitForResponse(
        (res) =>
          res.url().includes('/graphql') &&
          (res.request().postData()?.includes('RemoveFromWatchlist') ?? false),
      ),
      page.getByRole('button', { name: /^Saved$/i }).click(),
    ]);
    await expect(page.getByRole('button', { name: /^Watchlist$/i })).toBeVisible();

    // 7. Reject SVG XSS artwork upload cleanly
    const fileInput = page.getByTestId('artwork-file-input');
    await fileInput.setInputFiles({
      name: 'evil.svg',
      mimeType: 'image/svg+xml',
      buffer: Buffer.from('<svg><script>alert(1)</script></svg>'),
    });
    await expect(page.getByText(/SVG artwork is blocked/i)).toBeVisible();

    // 8. Upload real PNG artwork via S3 Direct + Worker pipeline & see upload dock complete
    await fileInput.setInputFiles({
      name: 'e2e-poster.png',
      mimeType: 'image/png',
      buffer: TINY_PNG,
    });
    await expect(page.getByTestId('upload-dock')).toBeVisible();
    await expect(page.getByText(/Uploaded · artwork verified/i)).toBeVisible({ timeout: 20_000 });

    // 9. Link a temporary person, verify PERSON_REFERENCED force-detach prompt, and archive cleanly
    const creditedPerson = `E2E Credited ${Date.now()}`;
    await page.getByRole('button', { name: 'Close drawer' }).click();
    await page.getByTestId('add-person-btn').click();
    await page.getByLabel(/Full name/i).fill(creditedPerson);
    await page.getByRole('button', { name: /Create person/i }).click();

    await movieGrid
      .locator('[data-testid^="movie-frame-"]', { hasText: updatedTitle })
      .first()
      .click();
    await page.getByLabel('Filter talent for credit').fill(creditedPerson);
    await page.getByRole('button', { name: /\+ Link/i }).click();
    await expect(page.getByRole('button', { name: `Remove ${creditedPerson}` })).toBeVisible();
    await page.getByRole('button', { name: 'Close drawer' }).click();

    await page.getByTestId('tab-people').click();
    await page.getByRole('button', { name: `Delete ${creditedPerson}` }).click();
    await page.getByRole('button', { name: /^Confirm$/i }).click();
    await expect(page.getByText(/is still credited in/i)).toBeVisible();
    await page.getByRole('button', { name: /Unlink credits & archive/i }).click();
    await expect(peopleSection.getByRole('heading', { name: creditedPerson })).toHaveCount(0);

    // 10. Clean up E2E film
    await page.getByTestId('tab-movies').click();
    await movieGrid
      .locator('[data-testid^="movie-frame-"]', { hasText: updatedTitle })
      .first()
      .click();
    await page.getByRole('button', { name: /Delete film/i }).click();
    await page.getByRole('button', { name: /Confirm delete/i }).click();
    await expect(movieGrid.getByText(updatedTitle)).toHaveCount(0);
  });
});
