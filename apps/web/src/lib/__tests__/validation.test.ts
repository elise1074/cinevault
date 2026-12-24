import { describe, expect, it } from 'vitest';
import {
  normalizeSearchText,
  toTrimmedString,
  validateArtworkFile,
  validateMovieDraft,
  validatePersonDraft,
} from '$lib/validation';

describe('validation edge cases', () => {
  it('handles Svelte 5 numeric inputs (number | null) safely without .trim crashes', () => {
    expect(toTrimmedString(null)).toBe('');
    expect(toTrimmedString(undefined)).toBe('');
    expect(toTrimmedString(2025)).toBe('2025');
    expect(toTrimmedString('  8.4  ')).toBe('8.4');
  });

  it('validates movie draft bounds (blank title, out-of-range year, runtime, rating, empty genres)', () => {
    const errs = validateMovieDraft({
      title: '   ',
      synopsis: 'Note',
      releaseYear: 1800,
      runtimeMinutes: 0,
      genresText: ' , ',
      rating: 11.2,
    });

    expect(errs.title).toBeDefined();
    expect(errs.releaseYear).toBeDefined();
    expect(errs.runtimeMinutes).toBeDefined();
    expect(errs.genresText).toBeDefined();
    expect(errs.rating).toBeDefined();
  });

  it('accepts a valid movie draft including empty optional rating', () => {
    const errs = validateMovieDraft({
      title: 'Stillwater',
      synopsis: 'A sound recordist returns to her childhood lake.',
      releaseYear: 2025,
      runtimeMinutes: 114,
      genresText: 'Drama, Indie',
      rating: null,
    });
    expect(Object.keys(errs)).toHaveLength(0);
  });

  it('validates person draft birthYear bounds and required disciplines', () => {
    const errs = validatePersonDraft({
      name: '',
      biography: 'Bio',
      birthYear: 1700,
      disciplines: [],
    });
    expect(errs.name).toBeDefined();
    expect(errs.birthYear).toBeDefined();
    expect(errs.disciplines).toBeDefined();
  });

  it('rejects SVG, empty, and oversized >10MB artwork files while accepting PNG/JPEG/WebP', () => {
    const svg = new File(['<svg></svg>'], 'evil.svg', { type: 'image/svg+xml' });
    expect(validateArtworkFile(svg)).toContain('SVG artwork is blocked');

    const empty = new File([], 'empty.png', { type: 'image/png' });
    expect(validateArtworkFile(empty)).toContain('empty');

    const oversized = new File(['x'], 'huge.jpg', { type: 'image/jpeg' });
    Object.defineProperty(oversized, 'size', { value: 11 * 1024 * 1024 });
    expect(validateArtworkFile(oversized)).toContain('10 MB');

    const validPng = new File([new Uint8Array(1024)], 'poster.png', { type: 'image/png' });
    expect(validateArtworkFile(validPng)).toBeNull();

    const validJpg = new File([new Uint8Array(1024)], 'poster.jpg', { type: 'image/jpeg' });
    expect(validateArtworkFile(validJpg)).toBeNull();

    const validWebp = new File([new Uint8Array(1024)], 'poster.webp', { type: 'image/webp' });
    expect(validateArtworkFile(validWebp)).toBeNull();
  });

  it('enforces backend max synopsis (4000) and max genres (8) bounds', () => {
    const errs = validateMovieDraft({
      title: 'Stillwater',
      synopsis: 'a'.repeat(4001),
      releaseYear: 2025,
      runtimeMinutes: 114,
      genresText: 'A, B, C, D, E, F, G, H, I',
      rating: 8.5,
    });
    expect(errs.synopsis).toContain('4000');
    expect(errs.genresText).toContain('8');
  });

  it('normalizes accented talent names for accent-insensitive filtering', () => {
    expect(normalizeSearchText('Amélie Laurent')).toBe('amelie laurent');
    expect(normalizeSearchText('Amélie Laurent').includes(normalizeSearchText('Amelie'))).toBe(
      true,
    );
    expect(normalizeSearchText('Amélie Laurent').includes(normalizeSearchText('AMÉLIE'))).toBe(
      true,
    );
  });
});
