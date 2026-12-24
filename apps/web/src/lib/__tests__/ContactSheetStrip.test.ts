import { fireEvent, render, screen } from '@testing-library/svelte';
import { describe, expect, it, vi } from 'vitest';
import ContactSheetStrip from '$lib/components/ContactSheetStrip.svelte';
import type { Movie } from '$lib/types';

const sampleMovie: Movie = {
  id: '20000000-0000-4000-8000-000000000001',
  title: 'Stillwater',
  synopsis: 'A sound recordist returns to her childhood lake.',
  releaseYear: 2025,
  runtimeMinutes: 114,
  genres: ['Drama', 'Indie'],
  rating: 8.4,
  artwork: {
    id: 'art-1',
    originalUrl: '/artwork/originals/stillwater.png',
    thumbnailUrl: '/artwork/thumbs/stillwater.jpg',
    contentType: 'image/png',
    width: 640,
    height: 800,
    sizeBytes: 42000,
    sha256: 'abc123',
    createdAt: '2025-02-01T18:00:00Z',
  },
  credits: [
    {
      id: 'cred-1',
      movieId: '20000000-0000-4000-8000-000000000001',
      personId: '10000000-0000-4000-8000-000000000007',
      role: 'DIRECTOR',
      characterName: null,
      billingOrder: 0,
      person: {
        id: '10000000-0000-4000-8000-000000000007',
        name: 'Theo Lindqvist',
        disciplines: ['CREATOR'],
        archived: false,
      },
    },
  ],
  inWatchlist: false,
  version: 1,
  createdBy: 'seed',
  updatedBy: 'seed',
  createdAt: '2025-02-01T18:00:00Z',
  updatedAt: '2025-02-01T18:00:00Z',
};

describe('ContactSheetStrip', () => {
  it('renders movie grid with Edge CDN artwork and triggers select & watchlist callbacks', async () => {
    const onSelect = vi.fn();
    const onToggleWatchlist = vi.fn();

    render(ContactSheetStrip, {
      props: {
        movies: [sampleMovie],
        selectedMovieId: null,
        onSelect,
        onToggleWatchlist,
      },
    });

    expect(screen.getByText('Stillwater')).toBeInTheDocument();
    expect(screen.getByText(/DIR · T\. Lindqvist/)).toBeInTheDocument();

    const img = screen.getByAltText('Poster for Stillwater');
    expect(img).toHaveAttribute('src', '/artwork/thumbs/stillwater.jpg');

    await fireEvent.click(screen.getByTestId(`movie-frame-${sampleMovie.id}`));
    expect(onSelect).toHaveBeenCalledWith(sampleMovie);

    await fireEvent.click(screen.getByTestId(`watchlist-btn-${sampleMovie.id}`));
    expect(onToggleWatchlist).toHaveBeenCalledWith(sampleMovie);
  });

  it('shows upload progress overlay during active upload', () => {
    const onSelect = vi.fn();
    render(ContactSheetStrip, {
      props: {
        movies: [sampleMovie],
        selectedMovieId: sampleMovie.id,
        activeUpload: {
          id: 'u1',
          movieId: sampleMovie.id,
          movieTitle: sampleMovie.title,
          fileName: 'poster.png',
          stage: 'UPLOADING',
          progress: 64,
          loadedBytes: 6400,
          totalBytes: 10000,
          bytesPerSecond: 3200,
          file: new File(['x'], 'poster.png', { type: 'image/png' }),
        },
        onSelect,
      },
    });

    expect(screen.getByText('64%')).toBeInTheDocument();
  });
});
