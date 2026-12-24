import { LIST_MOVIES_QUERY, LIST_PEOPLE_QUERY, UNIFIED_SEARCH_QUERY } from '$lib/api/documents';
import { CineVaultClient } from '$lib/api/graphqlClient';
import type { InitialCatalogPayload } from '$lib/stores/catalog.svelte';
import type { MovieConnection, PersonConnection, UnifiedSearchResult } from '$lib/types';
import type { PageServerLoad } from './$types';

export const load: PageServerLoad = async ({ url }): Promise<InitialCatalogPayload> => {
  const endpoint = process.env.GATEWAY_INTERNAL_URL ?? 'http://localhost:8080/graphql';
  // Always use globalThis.fetch in SSR to avoid forwarding browser Origin/Sec-Fetch-* headers
  const client = new CineVaultClient({
    endpoint,
    fetchImpl: globalThis.fetch,
  });

  const q = url.searchParams.get('q')?.trim() ?? '';
  const tabParam = url.searchParams.get('tab');
  const initialTab: 'movies' | 'people' | 'watchlist' =
    tabParam === 'people' ? 'people' : tabParam === 'watchlist' ? 'watchlist' : 'movies';

  let moviesConnection: MovieConnection | null = null;
  let peopleConnection: PersonConnection | null = null;
  let searchResult: UnifiedSearchResult | null = null;

  try {
    if (q) {
      const data = await client.request<{ searchCatalog: UnifiedSearchResult }>(
        UNIFIED_SEARCH_QUERY,
        { query: q, limit: 12 },
      );
      searchResult = data.searchCatalog;
    } else if (initialTab === 'people') {
      const data = await client.request<{ people: PersonConnection }>(LIST_PEOPLE_QUERY, {
        first: 24,
        includeArchived: false,
        sortBy: 'NAME',
        direction: 'ASC',
      });
      peopleConnection = data.people;
    } else {
      const data = await client.request<{ movies: MovieConnection }>(LIST_MOVIES_QUERY, {
        first: 20,
        sortBy: 'UPDATED_AT',
        direction: 'DESC',
      });
      moviesConnection = data.movies;
    }
  } catch {
    // Graceful SSR fallback if gateway is not reachable during offline static check
  }

  return {
    initialTab,
    initialQuery: q,
    moviesConnection,
    peopleConnection,
    searchResult,
  };
};
