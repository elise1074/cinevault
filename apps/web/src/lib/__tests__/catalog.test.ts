import { describe, expect, it, vi } from 'vitest';
import { CineVaultClient } from '$lib/api/graphqlClient';
import { CatalogStore } from '$lib/stores/catalog.svelte';
import type { Movie } from '$lib/types';

function makeMovie(overrides: Partial<Movie> = {}): Movie {
  return {
    id: 'm-1',
    title: 'Stillwater',
    synopsis: 'Lake story',
    releaseYear: 2025,
    runtimeMinutes: 114,
    genres: ['Drama', 'Indie'],
    rating: 8.4,
    artwork: null,
    credits: [],
    inWatchlist: false,
    version: 1,
    createdBy: 'curator@cinevault.club',
    updatedBy: 'curator@cinevault.club',
    createdAt: '2025-01-01T00:00:00Z',
    updatedAt: '2025-01-01T00:00:00Z',
    ...overrides,
  };
}

describe('CatalogStore edge cases', () => {
  it('cancels stale in-flight search requests so out-of-order responses never overwrite newer results', async () => {
    let resolveFirst!: (val: Response) => void;
    let firstSignal: AbortSignal | undefined;

    const fetchMock = vi
      .fn()
      .mockImplementationOnce((_url: string, init?: RequestInit) => {
        firstSignal = init?.signal ?? undefined;
        return new Promise<Response>((res) => {
          resolveFirst = res;
        });
      })
      .mockResolvedValueOnce(
        new Response(
          JSON.stringify({
            data: {
              searchCatalog: {
                query: 'Stillwater',
                movies: [makeMovie()],
                people: [],
              },
            },
          }),
          { status: 200 },
        ),
      );

    const client = new CineVaultClient({
      endpoint: '/graphql',
      fetchImpl: fetchMock as unknown as typeof fetch,
    });
    const store = new CatalogStore(undefined, client);

    const firstPromise = store.runSearch('St');
    const secondPromise = store.runSearch('Stillwater');

    expect(firstSignal?.aborted).toBe(true);
    await secondPromise;

    // Resolve the stale first response AFTER the newer one finished
    resolveFirst(
      new Response(
        JSON.stringify({
          data: {
            searchCatalog: {
              query: 'St',
              movies: [],
              people: [],
            },
          },
        }),
        { status: 200 },
      ),
    );
    await firstPromise;

    expect(store.searchResult?.query).toBe('Stillwater');
    expect(store.searchResult?.movies).toHaveLength(1);
  });

  it('rolls back optimistic watchlist update when backend mutation fails', async () => {
    const movie = makeMovie({ inWatchlist: false });
    const fetchMock = vi
      .fn()
      // addToWatchlist fails
      .mockResolvedValueOnce(
        new Response(
          JSON.stringify({
            data: null,
            errors: [{ message: 'Backend down', extensions: { code: 'SERVICE_UNAVAILABLE' } }],
          }),
          { status: 200 },
        ),
      );

    const client = new CineVaultClient({
      endpoint: '/graphql',
      fetchImpl: fetchMock as unknown as typeof fetch,
    });
    const store = new CatalogStore(
      {
        initialTab: 'movies',
        initialQuery: '',
        moviesConnection: {
          edges: [{ node: movie, cursor: 'c1' }],
          pageInfo: { hasNextPage: false, endCursor: 'c1' },
          totalCount: 1,
        },
        peopleConnection: null,
        searchResult: null,
      },
      client,
    );
    store.user = {
      id: 'u-1',
      email: 'viewer@cinevault.club',
      displayName: 'Sam',
      role: 'VIEWER',
      createdAt: '2025-01-01T00:00:00Z',
    };

    await store.toggleWatchlist(movie);

    expect(store.movies[0].inWatchlist).toBe(false);
    expect(store.watchlist).toHaveLength(0);
  });

  it('computes RBAC permissions accurately across Guest, VIEWER, CURATOR, and ADMIN', () => {
    const store = new CatalogStore();
    expect(store.canEdit).toBe(false);
    expect(store.canDelete).toBe(false);

    store.user = {
      id: '1',
      email: 'v@c.club',
      displayName: 'V',
      role: 'VIEWER',
      createdAt: '',
    };
    expect(store.canEdit).toBe(false);
    expect(store.canDelete).toBe(false);

    store.user = { ...store.user, role: 'CURATOR' };
    expect(store.canEdit).toBe(true);
    expect(store.canDelete).toBe(false);

    store.user = { ...store.user, role: 'ADMIN' };
    expect(store.canEdit).toBe(true);
    expect(store.canDelete).toBe(true);
  });

  it('sets ASC direction for TITLE sort and DESC for numeric/date sorts', () => {
    const store = new CatalogStore();
    store.setMovieSort('TITLE');
    expect(store.movieSortBy).toBe('TITLE');
    expect(store.movieSortDir).toBe('ASC');

    store.setMovieSort('RELEASE_YEAR');
    expect(store.movieSortDir).toBe('DESC');
  });

  it('syncs inWatchlist flags across movies on loadWatchlist and clears them on sign-out', async () => {
    const movie = makeMovie({ id: 'm-1', inWatchlist: false });
    const fetchMock = vi.fn().mockResolvedValueOnce(
      new Response(JSON.stringify({ data: { myWatchlist: [{ ...movie, inWatchlist: true }] } }), {
        status: 200,
      }),
    );
    const client = new CineVaultClient({
      endpoint: '/graphql',
      fetchImpl: fetchMock as unknown as typeof fetch,
    });
    const store = new CatalogStore(
      {
        initialTab: 'movies',
        initialQuery: '',
        moviesConnection: {
          edges: [{ node: movie, cursor: 'c1' }],
          pageInfo: { hasNextPage: false, endCursor: 'c1' },
          totalCount: 1,
        },
        peopleConnection: null,
        searchResult: null,
      },
      client,
    );
    store.user = {
      id: 'u-1',
      email: 'viewer@cinevault.club',
      displayName: 'Sam',
      role: 'VIEWER',
      createdAt: '2025-01-01T00:00:00Z',
    };

    await store.loadWatchlist();
    expect(store.movies[0].inWatchlist).toBe(true);
    expect(store.watchlist).toHaveLength(1);

    // Session expiration / logout clears watchlist and resets movie bookmark flags
    store.applyAuthPayload(null);
    expect(store.watchlist).toHaveLength(0);
    expect(store.movies[0].inWatchlist).toBe(false);
  });

  it('loads movies when clearing an SSR search landing with an empty movies list', async () => {
    const movie = makeMovie({ id: 'm-1' });
    const fetchMock = vi.fn().mockResolvedValueOnce(
      new Response(
        JSON.stringify({
          data: {
            movies: {
              edges: [{ node: movie, cursor: 'c1' }],
              pageInfo: { hasNextPage: false, endCursor: 'c1' },
              totalCount: 1,
            },
          },
        }),
        { status: 200 },
      ),
    );
    const client = new CineVaultClient({
      endpoint: '/graphql',
      fetchImpl: fetchMock as unknown as typeof fetch,
    });
    const store = new CatalogStore(
      {
        initialTab: 'movies',
        initialQuery: 'Stillwater',
        moviesConnection: null,
        peopleConnection: null,
        searchResult: {
          query: 'Stillwater',
          movies: [movie],
          people: [],
        },
      },
      client,
    );

    store.scheduleSearch('');
    await vi.waitFor(() => {
      expect(store.movies).toHaveLength(1);
    });
    expect(store.moviesTotal).toBe(1);
  });

  it('prevents stale out-of-order loadMovies responses from overwriting newer filters', async () => {
    let resolveDrama!: (val: Response) => void;
    let dramaSignal: AbortSignal | undefined;

    const dramaMovie = makeMovie({ id: 'm-drama', title: 'Drama Film', genres: ['Drama'] });
    const comedyMovie = makeMovie({ id: 'm-comedy', title: 'Comedy Film', genres: ['Comedy'] });

    const fetchMock = vi
      .fn()
      .mockImplementationOnce((_url: string, init?: RequestInit) => {
        dramaSignal = init?.signal ?? undefined;
        return new Promise<Response>((res) => {
          resolveDrama = res;
        });
      })
      .mockResolvedValueOnce(
        new Response(
          JSON.stringify({
            data: {
              movies: {
                edges: [{ node: comedyMovie, cursor: 'c-comedy' }],
                pageInfo: { hasNextPage: false, endCursor: 'c-comedy' },
                totalCount: 1,
              },
            },
          }),
          { status: 200 },
        ),
      );

    const client = new CineVaultClient({
      endpoint: '/graphql',
      fetchImpl: fetchMock as unknown as typeof fetch,
    });
    const store = new CatalogStore(undefined, client);

    store.genreFilter = 'Drama';
    const dramaPromise = store.loadMovies(true);

    store.genreFilter = 'Comedy';
    const comedyPromise = store.loadMovies(true);

    expect(dramaSignal?.aborted).toBe(true);
    await comedyPromise;

    resolveDrama(
      new Response(
        JSON.stringify({
          data: {
            movies: {
              edges: [{ node: dramaMovie, cursor: 'c-drama' }],
              pageInfo: { hasNextPage: false, endCursor: 'c-drama' },
              totalCount: 1,
            },
          },
        }),
        { status: 200 },
      ),
    );
    await dramaPromise;

    expect(store.movies).toHaveLength(1);
    expect(store.movies[0].title).toBe('Comedy Film');
    expect(store.moviesLoading).toBe(false);
    expect(store.toasts.filter((t) => t.tone === 'error')).toHaveLength(0);
  });

  it('preserves server-computed inWatchlist flags beyond the 50-item watchlist response cap', async () => {
    const fiftyWatchlisted = Array.from({ length: 50 }, (_, i) =>
      makeMovie({ id: `m-w-${i}`, title: `Saved ${i}`, inWatchlist: true }),
    );
    const fiftyFirstMovie = makeMovie({ id: 'm-51', title: 'Older Saved Film', inWatchlist: true });

    const fetchMock = vi
      .fn()
      .mockResolvedValueOnce(
        new Response(JSON.stringify({ data: { myWatchlist: fiftyWatchlisted } }), { status: 200 }),
      );
    const client = new CineVaultClient({
      endpoint: '/graphql',
      fetchImpl: fetchMock as unknown as typeof fetch,
    });
    const store = new CatalogStore(
      {
        initialTab: 'movies',
        initialQuery: '',
        moviesConnection: {
          edges: [{ node: fiftyFirstMovie, cursor: 'c51' }],
          pageInfo: { hasNextPage: false, endCursor: 'c51' },
          totalCount: 1,
        },
        peopleConnection: null,
        searchResult: null,
      },
      client,
    );
    store.user = {
      id: 'u-1',
      email: 'viewer@cinevault.club',
      displayName: 'Sam',
      role: 'VIEWER',
      createdAt: '2025-01-01T00:00:00Z',
    };

    await store.loadWatchlist();

    expect(store.watchlist).toHaveLength(50);
    expect(store.movies[0].inWatchlist).toBe(true);
  });

  it('ignores in-flight loadWatchlist responses that settle after logout', async () => {
    let resolveWatchlist!: (val: Response) => void;
    const movie = makeMovie({ id: 'm-1', inWatchlist: false });

    const fetchMock = vi
      .fn()
      .mockImplementationOnce(
        () =>
          new Promise<Response>((res) => {
            resolveWatchlist = res;
          }),
      )
      .mockResolvedValueOnce(
        new Response(JSON.stringify({ data: { logout: true } }), { status: 200 }),
      );

    const client = new CineVaultClient({
      endpoint: '/graphql',
      fetchImpl: fetchMock as unknown as typeof fetch,
    });
    const store = new CatalogStore(
      {
        initialTab: 'movies',
        initialQuery: '',
        moviesConnection: {
          edges: [{ node: movie, cursor: 'c1' }],
          pageInfo: { hasNextPage: false, endCursor: 'c1' },
          totalCount: 1,
        },
        peopleConnection: null,
        searchResult: null,
      },
      client,
    );
    store.user = {
      id: 'u-1',
      email: 'viewer@cinevault.club',
      displayName: 'Sam',
      role: 'VIEWER',
      createdAt: '2025-01-01T00:00:00Z',
    };

    const loadPromise = store.loadWatchlist();
    await store.logout();

    resolveWatchlist(
      new Response(JSON.stringify({ data: { myWatchlist: [{ ...movie, inWatchlist: true }] } }), {
        status: 200,
      }),
    );
    await loadPromise;

    expect(store.user).toBeNull();
    expect(store.watchlist).toHaveLength(0);
    expect(store.movies[0].inWatchlist).toBe(false);
  });
});
