import { fireEvent, render, screen, waitFor } from '@testing-library/svelte';
import { describe, expect, it, vi } from 'vitest';
import { CineVaultClient } from '$lib/api/graphqlClient';
import MovieDrawer from '$lib/components/MovieDrawer.svelte';
import { CatalogStore } from '$lib/stores/catalog.svelte';
import type { Movie, Person } from '$lib/types';

function makeMovie(): Movie {
  return {
    id: 'm-1',
    title: 'Stillwater',
    synopsis: 'A sound recordist returns to her childhood lake.',
    releaseYear: 2025,
    runtimeMinutes: 114,
    genres: ['Drama'],
    rating: 8.4,
    artwork: null,
    credits: [],
    inWatchlist: false,
    version: 1,
    createdBy: 'curator@cinevault.club',
    updatedBy: 'curator@cinevault.club',
    createdAt: '2025-01-01T00:00:00Z',
    updatedAt: '2025-01-01T00:00:00Z',
  };
}

function makePerson(id: string, name: string): Person {
  return {
    id,
    name,
    biography: 'Bio',
    birthYear: 1990,
    disciplines: ['CAST'],
    archived: false,
    version: 1,
    createdBy: 'curator@cinevault.club',
    updatedBy: 'curator@cinevault.club',
    createdAt: '2025-01-01T00:00:00Z',
    updatedAt: '2025-01-01T00:00:00Z',
  };
}

describe('MovieDrawer credit linking edge cases', () => {
  it('clears hidden selection and blocks credit submission when filter matches zero people', async () => {
    const alice = makePerson('p-alice', 'Alice Mercer');
    const fetchMock = vi
      .fn()
      .mockResolvedValue(
        new Response(JSON.stringify({ data: { searchCatalog: { people: [] } } }), { status: 200 }),
      );
    const client = new CineVaultClient({
      endpoint: '/graphql',
      fetchImpl: fetchMock as unknown as typeof fetch,
    });
    const movie = makeMovie();
    const store = new CatalogStore(
      {
        initialTab: 'movies',
        initialQuery: '',
        moviesConnection: {
          edges: [{ node: movie, cursor: 'c1' }],
          pageInfo: { hasNextPage: false, endCursor: 'c1' },
          totalCount: 1,
        },
        peopleConnection: {
          edges: [{ node: alice, cursor: 'p1' }],
          pageInfo: { hasNextPage: false, endCursor: 'p1' },
          totalCount: 1,
        },
        searchResult: null,
      },
      client,
    );
    store.user = {
      id: 'u-1',
      email: 'curator@cinevault.club',
      displayName: 'Elise',
      role: 'CURATOR',
      createdAt: '2025-01-01T00:00:00Z',
    };
    const addCreditSpy = vi.spyOn(store, 'addMovieCredit');

    render(MovieDrawer, {
      props: {
        store,
        movie,
        mode: 'edit',
        onClose: vi.fn(),
        onOpenAuth: vi.fn(),
      },
    });

    const filterInput = screen.getByLabelText('Filter talent for credit');
    await fireEvent.input(filterInput, { target: { value: 'Nonexistent Person' } });

    const linkBtn = screen.getByRole('button', { name: /\+ Link/i });
    expect(linkBtn).toBeDisabled();

    // Even a programmatic form submit (e.g., pressing Enter) must not submit Alice's hidden ID
    const form = linkBtn.closest('form');
    expect(form).not.toBeNull();
    await fireEvent.submit(form!);
    expect(addCreditSpy).not.toHaveBeenCalled();
  });

  it('finds unloaded talent via server-side searchCatalog and links the matched person', async () => {
    const alice = makePerson('p-alice', 'Alice Mercer');
    const clara = makePerson('p-clara', 'Clara Vance');
    const fetchMock = vi
      .fn()
      .mockResolvedValueOnce(
        new Response(
          JSON.stringify({
            data: {
              searchCatalog: {
                people: [
                  { id: clara.id, name: clara.name, disciplines: ['CREATOR'], archived: false },
                ],
              },
            },
          }),
          { status: 200 },
        ),
      )
      .mockResolvedValueOnce(
        new Response(
          JSON.stringify({
            data: {
              addMovieCredit: {
                id: 'cred-1',
                movieId: 'm-1',
                personId: clara.id,
                role: 'ACTOR',
                characterName: null,
                billingOrder: 0,
                person: {
                  id: clara.id,
                  name: clara.name,
                  disciplines: ['CREATOR'],
                  archived: false,
                },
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
    const movie = makeMovie();
    const store = new CatalogStore(
      {
        initialTab: 'movies',
        initialQuery: '',
        moviesConnection: {
          edges: [{ node: movie, cursor: 'c1' }],
          pageInfo: { hasNextPage: false, endCursor: 'c1' },
          totalCount: 1,
        },
        peopleConnection: {
          edges: [{ node: alice, cursor: 'p1' }],
          pageInfo: { hasNextPage: true, endCursor: 'p1' },
          totalCount: 40,
        },
        searchResult: null,
      },
      client,
    );
    store.user = {
      id: 'u-1',
      email: 'curator@cinevault.club',
      displayName: 'Elise',
      role: 'CURATOR',
      createdAt: '2025-01-01T00:00:00Z',
    };
    const addCreditSpy = vi.spyOn(store, 'addMovieCredit');

    render(MovieDrawer, {
      props: {
        store,
        movie,
        mode: 'edit',
        onClose: vi.fn(),
        onOpenAuth: vi.fn(),
      },
    });

    const filterInput = screen.getByLabelText('Filter talent for credit');
    await fireEvent.input(filterInput, { target: { value: 'Clara' } });

    await waitFor(() => {
      expect(screen.getByRole('option', { name: 'Clara Vance' })).toBeInTheDocument();
    });

    const linkBtn = screen.getByRole('button', { name: /\+ Link/i });
    expect(linkBtn).not.toBeDisabled();
    await fireEvent.click(linkBtn);

    await waitFor(() => {
      expect(addCreditSpy).toHaveBeenCalledWith('m-1', 'p-clara', 'ACTOR', '');
    });
  });
});
