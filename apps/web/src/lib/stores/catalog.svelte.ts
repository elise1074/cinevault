import {
  ADD_MOVIE_CREDIT_MUTATION,
  ADD_TO_WATCHLIST_MUTATION,
  CREATE_MOVIE_MUTATION,
  CREATE_PERSON_MUTATION,
  DELETE_MOVIE_MUTATION,
  DELETE_PERSON_MUTATION,
  GET_MOVIE_QUERY,
  LIST_MOVIES_QUERY,
  LIST_PEOPLE_QUERY,
  LOGIN_MUTATION,
  MY_WATCHLIST_QUERY,
  REGISTER_MUTATION,
  REMOVE_FROM_WATCHLIST_MUTATION,
  REMOVE_MOVIE_CREDIT_MUTATION,
  UNIFIED_SEARCH_QUERY,
  UPDATE_MOVIE_MUTATION,
  UPDATE_PERSON_MUTATION,
} from '$lib/api/documents';
import { CineVaultClient, GraphQLRequestError } from '$lib/api/graphqlClient';
import type {
  AuthPayload,
  AuthUser,
  CreditRole,
  FilmographyEntry,
  Movie,
  MovieConnection,
  MovieCredit,
  MovieSortField,
  Person,
  PersonConnection,
  PersonDiscipline,
  SortDirection,
  UnifiedSearchResult,
  UploadTask,
} from '$lib/types';

export interface ToastItem {
  id: string;
  message: string;
  tone: 'success' | 'info' | 'error';
}

export interface InitialCatalogPayload {
  initialTab: 'movies' | 'people' | 'watchlist';
  initialQuery: string;
  moviesConnection: MovieConnection | null;
  peopleConnection: PersonConnection | null;
  searchResult: UnifiedSearchResult | null;
}

const WATCHLIST_FETCH_LIMIT = 50;

export class CatalogStore {
  activeTab = $state<'movies' | 'people' | 'watchlist'>('movies');
  searchQuery = $state('');
  searching = $state(false);
  searchResult = $state<UnifiedSearchResult | null>(null);

  movies = $state<Movie[]>([]);
  moviesTotal = $state(0);
  moviesHasNext = $state(false);
  moviesEndCursor: string | null = null;
  moviesLoading = $state(false);
  genreFilter = $state('');
  knownGenres = $state<string[]>([]);
  movieSortBy = $state<MovieSortField>('UPDATED_AT');
  movieSortDir = $state<SortDirection>('DESC');

  people = $state<Person[]>([]);
  allPeople = $state<Person[]>([]);
  peopleTotal = $state(0);
  peopleHasNext = $state(false);
  peopleEndCursor: string | null = null;
  peopleLoading = $state(false);
  disciplineFilter = $state<PersonDiscipline | ''>('');

  watchlist = $state<Movie[]>([]);
  watchlistLoading = $state(false);
  inspectedMovie = $state<Movie | null>(null);

  user = $state<AuthUser | null>(null);
  accessToken: string | null = null;

  uploads = $state<UploadTask[]>([]);
  toasts = $state<ToastItem[]>([]);

  private searchAbort: AbortController | null = null;
  private searchDebounce: ReturnType<typeof setTimeout> | null = null;
  private moviesAbort: AbortController | null = null;
  private moviesReqSeq = 0;
  private peopleAbort: AbortController | null = null;
  private peopleReqSeq = 0;
  private watchlistAbort: AbortController | null = null;
  private watchlistReqSeq = 0;
  private authEpoch = 0;
  private watchlistPendingMovieIds: string[] = [];
  readonly client: CineVaultClient;

  constructor(initial?: InitialCatalogPayload, client?: CineVaultClient) {
    this.client =
      client ??
      new CineVaultClient({
        getToken: () => this.accessToken,
        onRefreshToken: (payload) => this.applyAuthPayload(payload),
      });

    if (initial) {
      this.activeTab = initial.initialTab;
      this.searchQuery = initial.initialQuery;
      if (initial.moviesConnection) {
        this.movies = initial.moviesConnection.edges.map((e) => e.node);
        this.moviesTotal = initial.moviesConnection.totalCount;
        this.moviesHasNext = initial.moviesConnection.pageInfo.hasNextPage;
        this.moviesEndCursor = initial.moviesConnection.pageInfo.endCursor ?? null;
        this.mergeKnownGenres(this.movies);
      }
      if (initial.peopleConnection) {
        this.people = initial.peopleConnection.edges.map((e) => e.node);
        this.allPeople = [...this.people];
        this.peopleTotal = initial.peopleConnection.totalCount;
        this.peopleHasNext = initial.peopleConnection.pageInfo.hasNextPage;
        this.peopleEndCursor = initial.peopleConnection.pageInfo.endCursor ?? null;
      }
      if (initial.searchResult) {
        this.searchResult = initial.searchResult;
      }
    }
  }

  get canEdit(): boolean {
    return this.user?.role === 'CURATOR' || this.user?.role === 'ADMIN';
  }

  get canDelete(): boolean {
    return this.user?.role === 'ADMIN';
  }

  pushToast(message: string, tone: ToastItem['tone'] = 'info') {
    const id = `${Date.now()}-${Math.random().toString(36).slice(2, 7)}`;
    this.toasts = [...this.toasts, { id, message, tone }];
    setTimeout(() => {
      this.toasts = this.toasts.filter((t) => t.id !== id);
    }, 3600);
  }

  applyAuthPayload(payload: AuthPayload | null) {
    const prevUserId = this.user?.id ?? null;
    const nextUserId = payload?.user.id ?? null;
    this.accessToken = payload?.accessToken ?? null;
    this.user = payload?.user ?? null;
    if (!payload || (prevUserId && prevUserId !== nextUserId)) {
      this.watchlistAbort?.abort();
      this.watchlistPendingMovieIds = [];
      this.watchlist = [];
      this.movies = this.movies.map((m) => (m.inWatchlist ? { ...m, inWatchlist: false } : m));
      if (this.searchResult?.movies) {
        this.searchResult = {
          ...this.searchResult,
          movies: this.searchResult.movies.map((m) =>
            m.inWatchlist ? { ...m, inWatchlist: false } : m,
          ),
        };
      }
      if (this.inspectedMovie?.inWatchlist) {
        this.inspectedMovie = { ...this.inspectedMovie, inWatchlist: false };
      }
    }
  }

  findMovie(id: string): Movie | undefined {
    return (
      this.movies.find((m) => m.id === id) ??
      this.watchlist.find((m) => m.id === id) ??
      this.searchResult?.movies.find((m) => m.id === id) ??
      (this.inspectedMovie?.id === id ? this.inspectedMovie : undefined)
    );
  }

  setMovieSort(sortBy: MovieSortField) {
    this.movieSortBy = sortBy;
    this.movieSortDir = sortBy === 'TITLE' ? 'ASC' : 'DESC';
  }

  async restoreSession() {
    const epoch = this.authEpoch;
    await this.client.refreshAccessToken();
    if (epoch !== this.authEpoch || !this.user) return;
    await this.loadWatchlist();
    if (epoch !== this.authEpoch || !this.user) return;
    // If user has >= 50 watchlisted items, refresh SSR-loaded lists so @BatchMapping resolves exact flags
    if (this.watchlist.length >= WATCHLIST_FETCH_LIMIT) {
      const tasks: Promise<void>[] = [];
      if (this.movies.length > 0) tasks.push(this.loadMovies(true));
      if (this.searchQuery.trim()) tasks.push(this.runSearch(this.searchQuery.trim()));
      await Promise.all(tasks);
    }
  }

  async login(email: string, password: string): Promise<void> {
    const { login } = await this.client.request<{ login: AuthPayload }>(
      LOGIN_MUTATION,
      { input: { email, password } },
      undefined,
      false,
      true,
    );
    this.authEpoch += 1;
    this.client.invalidateSession();
    this.applyAuthPayload(login);
    this.pushToast(`Welcome back, ${login.user.displayName} (${login.user.role})`, 'success');
    const tasks: Promise<void>[] = [this.loadMovies(true), this.loadWatchlist()];
    if (this.searchQuery.trim()) {
      tasks.push(this.runSearch(this.searchQuery.trim()));
    }
    await Promise.all(tasks);
  }

  async register(email: string, displayName: string, password: string): Promise<void> {
    const { register } = await this.client.request<{ register: AuthPayload }>(
      REGISTER_MUTATION,
      { input: { email, displayName, password } },
      undefined,
      false,
      true,
    );
    this.authEpoch += 1;
    this.client.invalidateSession();
    this.applyAuthPayload(register);
    this.pushToast(`Account created for ${register.user.displayName}`, 'success');
    await this.loadWatchlist();
  }

  async logout(): Promise<void> {
    this.authEpoch += 1;
    this.watchlistAbort?.abort();
    this.client.invalidateSession();
    try {
      await this.client.logout();
    } catch {
      // Ignore network hiccup on logout
    }
    this.applyAuthPayload(null);
    this.pushToast('Signed out cleanly.', 'info');
  }

  async loadMovies(reset = true): Promise<void> {
    if (!reset && (this.moviesLoading || !this.moviesHasNext || !this.moviesEndCursor)) {
      return;
    }
    if (reset) {
      this.moviesAbort?.abort();
    }
    const controller = new AbortController();
    this.moviesAbort = controller;
    const seq = ++this.moviesReqSeq;
    const afterCursor = reset ? null : this.moviesEndCursor;
    this.moviesLoading = true;
    try {
      const { movies } = await this.client.request<{ movies: MovieConnection }>(
        LIST_MOVIES_QUERY,
        {
          first: 20,
          after: afterCursor,
          genre: this.genreFilter || null,
          sortBy: this.movieSortBy,
          direction: this.movieSortDir,
        },
        controller.signal,
      );
      if (controller.signal.aborted || seq !== this.moviesReqSeq) return;
      const incoming = movies.edges.map((e) => e.node);
      if (reset) {
        this.movies = incoming;
      } else {
        const existingIds = this.movies.map((m) => m.id);
        this.movies = [...this.movies, ...incoming.filter((m) => !existingIds.includes(m.id))];
      }
      this.mergeKnownGenres(incoming);
      this.moviesTotal = movies.totalCount;
      this.moviesHasNext = movies.pageInfo.hasNextPage;
      this.moviesEndCursor = movies.pageInfo.endCursor ?? null;
    } catch (err) {
      if (controller.signal.aborted || seq !== this.moviesReqSeq) return;
      this.pushToast(err instanceof Error ? err.message : 'Failed to load movies', 'error');
    } finally {
      if (seq === this.moviesReqSeq) {
        this.moviesLoading = false;
      }
    }
  }

  async loadPeople(reset = true): Promise<void> {
    if (!reset && (this.peopleLoading || !this.peopleHasNext || !this.peopleEndCursor)) {
      return;
    }
    if (reset) {
      this.peopleAbort?.abort();
    }
    const controller = new AbortController();
    this.peopleAbort = controller;
    const seq = ++this.peopleReqSeq;
    const afterCursor = reset ? null : this.peopleEndCursor;
    const discipline = this.disciplineFilter || null;
    this.peopleLoading = true;
    try {
      const { people } = await this.client.request<{ people: PersonConnection }>(
        LIST_PEOPLE_QUERY,
        {
          first: 24,
          after: afterCursor,
          discipline,
          includeArchived: false,
          sortBy: 'NAME',
          direction: 'ASC',
        },
        controller.signal,
      );
      if (controller.signal.aborted || seq !== this.peopleReqSeq) return;
      const incoming = people.edges.map((e) => e.node);
      if (reset) {
        this.people = incoming;
      } else {
        const existingIds = this.people.map((p) => p.id);
        this.people = [...this.people, ...incoming.filter((p) => !existingIds.includes(p.id))];
      }
      if (!discipline) {
        this.allPeople = reset ? [...incoming] : this.mergePeopleList(this.allPeople, incoming);
      } else {
        this.allPeople = this.mergePeopleList(this.allPeople, incoming);
      }
      this.peopleTotal = people.totalCount;
      this.peopleHasNext = people.pageInfo.hasNextPage;
      this.peopleEndCursor = people.pageInfo.endCursor ?? null;
    } catch (err) {
      if (controller.signal.aborted || seq !== this.peopleReqSeq) return;
      this.pushToast(
        err instanceof Error ? err.message : 'Failed to load cast & creators',
        'error',
      );
    } finally {
      if (seq === this.peopleReqSeq) {
        this.peopleLoading = false;
      }
    }
  }

  async loadWatchlist(): Promise<void> {
    const activeUser = this.user;
    if (!activeUser) {
      this.watchlist = [];
      return;
    }
    this.watchlistAbort?.abort();
    const controller = new AbortController();
    this.watchlistAbort = controller;
    const seq = ++this.watchlistReqSeq;
    const epoch = this.authEpoch;
    this.watchlistLoading = true;
    try {
      const { myWatchlist } = await this.client.request<{ myWatchlist: Movie[] }>(
        MY_WATCHLIST_QUERY,
        { first: WATCHLIST_FETCH_LIMIT },
        controller.signal,
      );
      if (
        controller.signal.aborted ||
        seq !== this.watchlistReqSeq ||
        epoch !== this.authEpoch ||
        this.user?.id !== activeUser.id
      ) {
        return;
      }
      this.watchlist = myWatchlist;
      const watchlistedIds = myWatchlist.map((m) => m.id);
      // Only treat the response as exhaustive when fewer than WATCHLIST_FETCH_LIMIT items are returned.
      // Beyond 50 items, preserve server-computed @BatchMapping inWatchlist=true flags.
      const isComplete = myWatchlist.length < WATCHLIST_FETCH_LIMIT;
      const syncFlag = (m: Movie): Movie => ({
        ...m,
        inWatchlist: isComplete
          ? watchlistedIds.includes(m.id)
          : m.inWatchlist || watchlistedIds.includes(m.id),
      });
      this.movies = this.movies.map(syncFlag);
      if (this.searchResult?.movies) {
        this.searchResult = {
          ...this.searchResult,
          movies: this.searchResult.movies.map(syncFlag),
        };
      }
      if (this.inspectedMovie) {
        this.inspectedMovie = syncFlag(this.inspectedMovie);
      }
    } catch {
      // keep existing watchlist
    } finally {
      if (seq === this.watchlistReqSeq) {
        this.watchlistLoading = false;
      }
    }
  }

  scheduleSearch(query: string) {
    this.searchQuery = query;
    if (this.searchDebounce) clearTimeout(this.searchDebounce);

    const trimmed = query.trim();
    if (!trimmed) {
      this.searchAbort?.abort();
      this.searchResult = null;
      this.searching = false;
      if (this.movies.length === 0 && !this.moviesLoading) {
        void this.loadMovies(true);
      }
      return;
    }

    this.searching = true;
    this.searchDebounce = setTimeout(() => {
      void this.runSearch(trimmed);
    }, 220);
  }

  async runSearch(query: string): Promise<void> {
    this.searchAbort?.abort();
    const controller = new AbortController();
    this.searchAbort = controller;
    this.searching = true;

    try {
      const { searchCatalog } = await this.client.request<{ searchCatalog: UnifiedSearchResult }>(
        UNIFIED_SEARCH_QUERY,
        { query, limit: 12 },
        controller.signal,
      );
      if (controller.signal.aborted) return;
      this.searchResult = searchCatalog;
    } catch (err) {
      if (controller.signal.aborted) return;
      this.pushToast(err instanceof Error ? err.message : 'Search failed', 'error');
    } finally {
      if (!controller.signal.aborted) {
        this.searching = false;
      }
    }
  }

  async createMovie(input: {
    title: string;
    synopsis: string;
    releaseYear: number;
    runtimeMinutes: number;
    genres: string[];
    rating: number | null;
  }): Promise<Movie> {
    const { createMovie } = await this.client.request<{ createMovie: Movie }>(
      CREATE_MOVIE_MUTATION,
      { input },
    );
    this.mergeKnownGenres([createMovie]);
    if (!this.genreFilter || createMovie.genres.includes(this.genreFilter)) {
      this.movies = [createMovie, ...this.movies.filter((m) => m.id !== createMovie.id)];
      this.moviesTotal += 1;
    }
    this.pushToast(`Added "${createMovie.title}" to CineVault`, 'success');
    return createMovie;
  }

  async updateMovie(
    id: string,
    input: {
      title: string;
      synopsis: string;
      releaseYear: number;
      runtimeMinutes: number;
      genres: string[];
      rating: number | null;
      expectedVersion: number;
    },
  ): Promise<Movie> {
    const { updateMovie } = await this.client.request<{ updateMovie: Movie }>(
      UPDATE_MOVIE_MUTATION,
      { id, input },
    );
    this.mergeKnownGenres([updateMovie]);
    this.replaceMovieInState(updateMovie);
    this.syncFilmographyForMovieMetadata(updateMovie);
    this.pushToast(`Saved updates to "${updateMovie.title}"`, 'success');
    return updateMovie;
  }

  async refreshMovie(id: string): Promise<Movie | null> {
    const { movie } = await this.client.request<{ movie: Movie | null }>(GET_MOVIE_QUERY, { id });
    if (movie) {
      this.inspectedMovie = movie;
      this.replaceMovieInState(movie);
    }
    return movie;
  }

  async deleteMovie(id: string, expectedVersion: number): Promise<void> {
    await this.client.request(DELETE_MOVIE_MUTATION, { id, expectedVersion });
    const wasInCurrentList = this.movies.some((m) => m.id === id);
    this.movies = this.movies.filter((m) => m.id !== id);
    this.watchlist = this.watchlist.filter((m) => m.id !== id);
    if (this.inspectedMovie?.id === id) {
      this.inspectedMovie = null;
    }
    if (this.searchResult?.movies) {
      this.searchResult = {
        ...this.searchResult,
        movies: this.searchResult.movies.filter((m) => m.id !== id),
      };
    }
    const pruneFilmography = (list: Person[]) =>
      list.map((p) =>
        p.filmography ? { ...p, filmography: p.filmography.filter((f) => f.movieId !== id) } : p,
      );
    this.people = pruneFilmography(this.people);
    this.allPeople = pruneFilmography(this.allPeople);
    if (this.searchResult?.people) {
      this.searchResult = {
        ...this.searchResult,
        people: pruneFilmography(this.searchResult.people),
      };
    }
    if (wasInCurrentList || !this.genreFilter) {
      this.moviesTotal = Math.max(0, this.moviesTotal - 1);
    }
    this.pushToast('Film removed from catalog.', 'info');
  }

  async addMovieCredit(
    movieId: string,
    personId: string,
    role: CreditRole,
    characterName: string,
  ): Promise<MovieCredit> {
    const currentMovie = this.findMovie(movieId);
    const nextBillingOrder =
      currentMovie && currentMovie.credits.length > 0
        ? Math.max(...currentMovie.credits.map((c) => c.billingOrder)) + 1
        : 0;
    const { addMovieCredit } = await this.client.request<{ addMovieCredit: MovieCredit }>(
      ADD_MOVIE_CREDIT_MUTATION,
      {
        movieId,
        input: {
          personId,
          role,
          characterName: characterName.trim() || null,
          billingOrder: nextBillingOrder,
        },
      },
    );
    const apply = (list: Movie[]) =>
      list.map((m) => (m.id === movieId ? { ...m, credits: [...m.credits, addMovieCredit] } : m));
    this.movies = apply(this.movies);
    this.watchlist = apply(this.watchlist);
    if (this.searchResult?.movies) {
      this.searchResult = { ...this.searchResult, movies: apply(this.searchResult.movies) };
    }
    if (this.inspectedMovie?.id === movieId) {
      this.inspectedMovie = {
        ...this.inspectedMovie,
        credits: [...this.inspectedMovie.credits, addMovieCredit],
      };
    }
    const targetMovie = this.findMovie(movieId);
    if (targetMovie) {
      const entry: FilmographyEntry = {
        movieId: targetMovie.id,
        movieTitle: targetMovie.title,
        releaseYear: targetMovie.releaseYear,
        artworkThumbnailUrl: targetMovie.artwork?.thumbnailUrl ?? null,
        role: addMovieCredit.role,
        characterName: addMovieCredit.characterName ?? null,
      };
      this.updatePeopleCollections((p) =>
        p.id === personId ? { ...p, filmography: [entry, ...(p.filmography ?? [])] } : p,
      );
    }
    this.pushToast('Credit linked to film.', 'success');
    return addMovieCredit;
  }

  async removeMovieCredit(movieId: string, creditId: string): Promise<void> {
    const existingMovie = this.findMovie(movieId);
    const removedCredit = existingMovie?.credits.find((c) => c.id === creditId) ?? null;
    await this.client.request(REMOVE_MOVIE_CREDIT_MUTATION, { movieId, creditId });
    const apply = (list: Movie[]) =>
      list.map((m) =>
        m.id === movieId ? { ...m, credits: m.credits.filter((c) => c.id !== creditId) } : m,
      );
    this.movies = apply(this.movies);
    this.watchlist = apply(this.watchlist);
    if (this.searchResult?.movies) {
      this.searchResult = { ...this.searchResult, movies: apply(this.searchResult.movies) };
    }
    if (this.inspectedMovie?.id === movieId) {
      this.inspectedMovie = {
        ...this.inspectedMovie,
        credits: this.inspectedMovie.credits.filter((c) => c.id !== creditId),
      };
    }
    if (removedCredit) {
      this.updatePeopleCollections((p) => {
        if (p.id !== removedCredit.personId || !p.filmography) return p;
        let removedOne = false;
        const nextFilmography = p.filmography.filter((f) => {
          if (
            !removedOne &&
            f.movieId === movieId &&
            f.role === removedCredit.role &&
            (f.characterName ?? '') === (removedCredit.characterName ?? '')
          ) {
            removedOne = true;
            return false;
          }
          return true;
        });
        return { ...p, filmography: nextFilmography };
      });
    }
    this.pushToast('Credit removed.', 'info');
  }

  async createPerson(input: {
    name: string;
    biography: string;
    birthYear: number | null;
    disciplines: PersonDiscipline[];
  }): Promise<Person> {
    const { createPerson } = await this.client.request<{ createPerson: Person }>(
      CREATE_PERSON_MUTATION,
      { input },
    );
    this.allPeople = [createPerson, ...this.allPeople.filter((p) => p.id !== createPerson.id)];
    if (!this.disciplineFilter || createPerson.disciplines.includes(this.disciplineFilter)) {
      this.people = [createPerson, ...this.people.filter((p) => p.id !== createPerson.id)];
      this.peopleTotal += 1;
    }
    this.pushToast(`Added ${createPerson.name} to directory`, 'success');
    return createPerson;
  }

  async updatePerson(
    id: string,
    input: {
      name: string;
      biography: string;
      birthYear: number | null;
      disciplines: PersonDiscipline[];
      expectedVersion: number;
    },
  ): Promise<Person> {
    const { updatePerson } = await this.client.request<{ updatePerson: Person }>(
      UPDATE_PERSON_MUTATION,
      { id, input },
    );
    this.updatePeopleCollections((p) => (p.id === id ? updatePerson : p));
    const syncCreditPerson = (list: Movie[]) =>
      list.map((m) => ({
        ...m,
        credits: m.credits.map((c) =>
          c.personId === id
            ? {
                ...c,
                person: {
                  id: updatePerson.id,
                  name: updatePerson.name,
                  disciplines: updatePerson.disciplines,
                  archived: updatePerson.archived,
                },
              }
            : c,
        ),
      }));
    this.movies = syncCreditPerson(this.movies);
    this.watchlist = syncCreditPerson(this.watchlist);
    if (this.searchResult?.movies) {
      this.searchResult = {
        ...this.searchResult,
        movies: syncCreditPerson(this.searchResult.movies),
      };
    }
    if (this.inspectedMovie) {
      this.inspectedMovie = syncCreditPerson([this.inspectedMovie])[0];
    }
    this.pushToast(`Updated ${updatePerson.name}`, 'success');
    return updatePerson;
  }

  async deletePerson(id: string, expectedVersion: number, forceDetach = false): Promise<void> {
    await this.client.request(DELETE_PERSON_MUTATION, { id, expectedVersion, forceDetach });
    const wasInCurrentList = this.people.some((p) => p.id === id);
    this.people = this.people.filter((p) => p.id !== id);
    this.allPeople = this.allPeople.filter((p) => p.id !== id);
    if (this.searchResult?.people) {
      this.searchResult = {
        ...this.searchResult,
        people: this.searchResult.people.filter((p) => p.id !== id),
      };
    }
    if (forceDetach) {
      const stripCredits = (list: Movie[]) =>
        list.map((m) => ({ ...m, credits: m.credits.filter((c) => c.personId !== id) }));
      this.movies = stripCredits(this.movies);
      this.watchlist = stripCredits(this.watchlist);
      if (this.searchResult?.movies) {
        this.searchResult = {
          ...this.searchResult,
          movies: stripCredits(this.searchResult.movies),
        };
      }
      if (this.inspectedMovie) {
        this.inspectedMovie = stripCredits([this.inspectedMovie])[0];
      }
    }
    if (wasInCurrentList || !this.disciplineFilter) {
      this.peopleTotal = Math.max(0, this.peopleTotal - 1);
    }
    this.pushToast('Person archived from active directory.', 'info');
  }

  async toggleWatchlist(movie: Movie): Promise<void> {
    if (!this.user) {
      this.pushToast('Sign in to save films to your watchlist.', 'info');
      return;
    }
    if (this.watchlistPendingMovieIds.includes(movie.id)) {
      return;
    }
    this.watchlistPendingMovieIds = [...this.watchlistPendingMovieIds, movie.id];
    const epoch = this.authEpoch;
    const prevInWatchlist = movie.inWatchlist;
    const prevWatchlist = this.watchlist;
    const nextState = !prevInWatchlist;

    // Optimistic UI update
    this.setMovieWatchlistFlag(movie.id, nextState);
    if (nextState) {
      if (!this.watchlist.some((w) => w.id === movie.id)) {
        this.watchlist = [{ ...movie, inWatchlist: true }, ...this.watchlist];
      }
    } else {
      this.watchlist = this.watchlist.filter((w) => w.id !== movie.id);
    }

    try {
      if (nextState) {
        await this.client.request(ADD_TO_WATCHLIST_MUTATION, { movieId: movie.id });
        if (epoch === this.authEpoch) {
          this.pushToast(`Saved "${movie.title}" to Watchlist`, 'success');
        }
      } else {
        await this.client.request(REMOVE_FROM_WATCHLIST_MUTATION, { movieId: movie.id });
        if (epoch === this.authEpoch) {
          this.pushToast(`Removed "${movie.title}" from Watchlist`, 'info');
        }
      }
    } catch (err) {
      if (epoch === this.authEpoch) {
        // Synchronous snapshot rollback: works offline and never clobbers >50th saved items
        this.setMovieWatchlistFlag(movie.id, prevInWatchlist);
        this.watchlist = prevWatchlist;
        this.pushToast(err instanceof Error ? err.message : 'Watchlist update failed', 'error');
      }
    } finally {
      this.watchlistPendingMovieIds = this.watchlistPendingMovieIds.filter((id) => id !== movie.id);
    }
  }

  startArtworkUpload(movie: Movie, file: File): UploadTask {
    const taskId = `${Date.now()}-${Math.random().toString(36).slice(2, 6)}`;
    const task: UploadTask = {
      id: taskId,
      movieId: movie.id,
      movieTitle: movie.title,
      fileName: file.name,
      stage: 'UPLOADING',
      progress: 0,
      loadedBytes: 0,
      totalBytes: file.size,
      bytesPerSecond: 0,
      file,
    };

    const active = this.uploads.filter((u) => u.stage === 'UPLOADING' || u.stage === 'PROCESSING');
    const settled = this.uploads
      .filter((u) => u.stage !== 'UPLOADING' && u.stage !== 'PROCESSING')
      .slice(0, Math.max(0, 4 - active.length));
    this.uploads = [task, ...active, ...settled];

    const patchTask = (patch: Partial<UploadTask>) => {
      this.uploads = this.uploads.map((t) => (t.id === taskId ? { ...t, ...patch } : t));
    };

    const { promise, abort } = this.client.uploadMovieArtworkPresigned(movie.id, file, {
      onProgress: (pct, info) =>
        patchTask({
          progress: pct,
          loadedBytes: info?.loadedBytes ?? Math.round((pct / 100) * file.size),
          totalBytes: info?.totalBytes ?? file.size,
          bytesPerSecond: info?.bytesPerSecond ?? 0,
        }),
      onStage: (stage) => patchTask({ stage }),
    });
    patchTask({ abort });
    promise
      .then(({ movie: refreshed, artwork, durationMs }) => {
        patchTask({
          stage: 'COMPLETED',
          progress: 100,
          loadedBytes: file.size,
          totalBytes: file.size,
          durationMs,
          abort: undefined,
        });
        if (refreshed) {
          this.replaceMovieInState(refreshed);
        } else {
          this.updateMovieArtworkInState(movie.id, artwork);
        }
        this.pushToast(`Artwork uploaded for "${movie.title}" (${durationMs}ms)`, 'success');
      })
      .catch((err) => {
        const cancelled = err instanceof GraphQLRequestError && err.code === 'CANCELLED';
        patchTask({
          stage: cancelled ? 'CANCELLED' : 'FAILED',
          error: cancelled ? undefined : err instanceof Error ? err.message : 'Upload failed',
          abort: undefined,
        });
        if (!cancelled) {
          this.pushToast(err instanceof Error ? err.message : 'Artwork upload failed', 'error');
        }
      });

    return task;
  }

  dismissUpload(taskId: string) {
    this.uploads = this.uploads.filter((t) => t.id !== taskId);
  }

  private replaceMovieInState(updated: Movie) {
    this.movies = this.movies.map((m) => (m.id === updated.id ? updated : m));
    this.watchlist = this.watchlist.map((m) => (m.id === updated.id ? updated : m));
    if (this.searchResult?.movies) {
      this.searchResult = {
        ...this.searchResult,
        movies: this.searchResult.movies.map((m) => (m.id === updated.id ? updated : m)),
      };
    }
    if (this.inspectedMovie?.id === updated.id) {
      this.inspectedMovie = updated;
    }
  }

  private updateMovieArtworkInState(movieId: string, artwork: Movie['artwork']) {
    const apply = (list: Movie[]) =>
      list.map((m) => (m.id === movieId ? { ...m, artwork, version: m.version + 1 } : m));
    this.movies = apply(this.movies);
    this.watchlist = apply(this.watchlist);
    if (this.searchResult?.movies) {
      this.searchResult = {
        ...this.searchResult,
        movies: apply(this.searchResult.movies),
      };
    }
    if (this.inspectedMovie?.id === movieId) {
      this.inspectedMovie = {
        ...this.inspectedMovie,
        artwork,
        version: this.inspectedMovie.version + 1,
      };
    }
  }

  private updatePeopleCollections(transform: (p: Person) => Person) {
    this.people = this.people.map(transform);
    this.allPeople = this.allPeople.map(transform);
    if (this.searchResult?.people) {
      this.searchResult = {
        ...this.searchResult,
        people: this.searchResult.people.map(transform),
      };
    }
  }

  private syncFilmographyForMovieMetadata(updated: Movie) {
    this.updatePeopleCollections((p) => {
      if (!p.filmography || !p.filmography.some((f) => f.movieId === updated.id)) return p;
      return {
        ...p,
        filmography: p.filmography.map((f) =>
          f.movieId === updated.id
            ? {
                ...f,
                movieTitle: updated.title,
                releaseYear: updated.releaseYear,
                artworkThumbnailUrl: updated.artwork?.thumbnailUrl ?? f.artworkThumbnailUrl,
              }
            : f,
        ),
      };
    });
  }

  private mergeKnownGenres(items: Movie[]) {
    const merged = [...this.knownGenres];
    for (const m of items) {
      for (const g of m.genres) {
        const clean = g.trim();
        if (clean && !merged.includes(clean)) merged.push(clean);
      }
    }
    this.knownGenres = merged.sort();
  }

  private mergePeopleList(existing: Person[], incoming: Person[]): Person[] {
    const byId: Record<string, Person> = {};
    for (const p of existing) byId[p.id] = p;
    for (const p of incoming) byId[p.id] = p;
    return Object.values(byId);
  }

  private setMovieWatchlistFlag(movieId: string, inWatchlist: boolean) {
    this.movies = this.movies.map((m) => (m.id === movieId ? { ...m, inWatchlist } : m));
    if (this.searchResult?.movies) {
      this.searchResult = {
        ...this.searchResult,
        movies: this.searchResult.movies.map((m) => (m.id === movieId ? { ...m, inWatchlist } : m)),
      };
    }
    if (this.inspectedMovie?.id === movieId) {
      this.inspectedMovie = { ...this.inspectedMovie, inWatchlist };
    }
  }
}
