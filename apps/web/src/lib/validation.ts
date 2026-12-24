import type { PersonDiscipline } from './types';

export const MOVIE_LIMITS = {
  TITLE_MAX: 200,
  SYNOPSIS_MAX: 4000,
  YEAR_MIN: 1888,
  YEAR_MAX: 2035,
  RUNTIME_MIN: 1,
  RUNTIME_MAX: 1440,
  GENRES_MAX: 8,
} as const;

export const PERSON_LIMITS = {
  NAME_MAX: 160,
  BIOGRAPHY_MAX: 4000,
  BIRTH_YEAR_MIN: 1850,
  BIRTH_YEAR_MAX: 2030,
} as const;

export const AUTH_LIMITS = {
  DISPLAY_NAME_MIN: 2,
  DISPLAY_NAME_MAX: 80,
  PASSWORD_MIN: 8,
  PASSWORD_MAX_BYTES: 72,
} as const;

export interface MovieDraft {
  title: string;
  synopsis: string;
  releaseYear: string | number | null;
  runtimeMinutes: string | number | null;
  genresText: string;
  rating: string | number | null;
}

export interface PersonDraft {
  name: string;
  biography: string;
  birthYear: string | number | null;
  disciplines: PersonDiscipline[];
}

export type ValidationErrors<T extends string> = Partial<Record<T, string>>;

export function toTrimmedString(value: string | number | null | undefined): string {
  return String(value ?? '').trim();
}

export function normalizeSearchText(value: string): string {
  return value
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .toLowerCase();
}

export function validateMovieDraft(draft: MovieDraft): ValidationErrors<keyof MovieDraft> {
  const errors: ValidationErrors<keyof MovieDraft> = {};

  const title = toTrimmedString(draft.title);
  if (!title) errors.title = 'Film title is required.';
  else if (title.length > MOVIE_LIMITS.TITLE_MAX) {
    errors.title = `Title must be ${MOVIE_LIMITS.TITLE_MAX} characters or fewer.`;
  }

  const synopsis = toTrimmedString(draft.synopsis);
  if (synopsis.length > MOVIE_LIMITS.SYNOPSIS_MAX) {
    errors.synopsis = `Synopsis must be ${MOVIE_LIMITS.SYNOPSIS_MAX} characters or fewer.`;
  }

  const yearStr = toTrimmedString(draft.releaseYear);
  const year = Number(yearStr);
  if (
    !yearStr ||
    !Number.isInteger(year) ||
    year < MOVIE_LIMITS.YEAR_MIN ||
    year > MOVIE_LIMITS.YEAR_MAX
  ) {
    errors.releaseYear = `Enter a release year between ${MOVIE_LIMITS.YEAR_MIN} and ${MOVIE_LIMITS.YEAR_MAX}.`;
  }

  const runtimeStr = toTrimmedString(draft.runtimeMinutes);
  const runtime = Number(runtimeStr);
  if (
    !runtimeStr ||
    !Number.isInteger(runtime) ||
    runtime < MOVIE_LIMITS.RUNTIME_MIN ||
    runtime > MOVIE_LIMITS.RUNTIME_MAX
  ) {
    errors.runtimeMinutes = `Runtime must be between ${MOVIE_LIMITS.RUNTIME_MIN} and ${MOVIE_LIMITS.RUNTIME_MAX} minutes.`;
  }

  const genres = Array.from(
    new Set(
      draft.genresText
        .split(',')
        .map((g) => g.trim())
        .filter(Boolean),
    ),
  );
  if (genres.length === 0) {
    errors.genresText = 'Add at least one genre (e.g. Drama, Indie).';
  } else if (genres.length > MOVIE_LIMITS.GENRES_MAX) {
    errors.genresText = `A movie can have at most ${MOVIE_LIMITS.GENRES_MAX} genres.`;
  }

  const ratingStr = toTrimmedString(draft.rating);
  if (ratingStr !== '') {
    const rating = Number(ratingStr);
    if (Number.isNaN(rating) || rating < 0 || rating > 10) {
      errors.rating = 'Rating must be between 0.0 and 10.0.';
    }
  }

  return errors;
}

export function validatePersonDraft(draft: PersonDraft): ValidationErrors<keyof PersonDraft> {
  const errors: ValidationErrors<keyof PersonDraft> = {};

  const name = toTrimmedString(draft.name);
  if (!name) errors.name = 'Full name is required.';
  else if (name.length > PERSON_LIMITS.NAME_MAX) {
    errors.name = `Name must be ${PERSON_LIMITS.NAME_MAX} characters or fewer.`;
  }

  const biography = toTrimmedString(draft.biography);
  if (biography.length > PERSON_LIMITS.BIOGRAPHY_MAX) {
    errors.biography = `Biography must be ${PERSON_LIMITS.BIOGRAPHY_MAX} characters or fewer.`;
  }

  const birthStr = toTrimmedString(draft.birthYear);
  if (birthStr !== '') {
    const year = Number(birthStr);
    if (
      !Number.isInteger(year) ||
      year < PERSON_LIMITS.BIRTH_YEAR_MIN ||
      year > PERSON_LIMITS.BIRTH_YEAR_MAX
    ) {
      errors.birthYear = `Birth year must be between ${PERSON_LIMITS.BIRTH_YEAR_MIN} and ${PERSON_LIMITS.BIRTH_YEAR_MAX}.`;
    }
  }

  if (draft.disciplines.length === 0) {
    errors.disciplines = 'Select at least one discipline (Cast or Creator).';
  }

  return errors;
}

const ALLOWED_ARTWORK_TYPES = new Set(['image/jpeg', 'image/png', 'image/webp']);
const MAX_ARTWORK_BYTES = 10 * 1024 * 1024;

export function validateArtworkFile(file: File): string | null {
  if (file.type === 'image/svg+xml' || file.name.toLowerCase().endsWith('.svg')) {
    return 'SVG artwork is blocked for security (XSS protection). Choose a JPEG, PNG, or WebP poster.';
  }
  if (!ALLOWED_ARTWORK_TYPES.has(file.type)) {
    return 'Unsupported format. Please choose a JPEG, PNG, or WebP poster.';
  }
  if (file.size <= 0) {
    return 'Selected file is empty.';
  }
  if (file.size > MAX_ARTWORK_BYTES) {
    return 'Poster exceeds the 10 MB upload limit.';
  }
  return null;
}
