<script lang="ts">
  import { onMount } from 'svelte';
  import { GraphQLRequestError } from '$lib/api/graphqlClient';
  import AuthModal from '$lib/components/AuthModal.svelte';
  import ContactSheetStrip from '$lib/components/ContactSheetStrip.svelte';
  import MovieDrawer from '$lib/components/MovieDrawer.svelte';
  import PeopleDirectory from '$lib/components/PeopleDirectory.svelte';
  import PersonDrawer from '$lib/components/PersonDrawer.svelte';
  import ToastStack from '$lib/components/ToastStack.svelte';
  import UploadDock from '$lib/components/UploadDock.svelte';
  import Icon from '$lib/components/icons/Icon.svelte';
  import { CatalogStore } from '$lib/stores/catalog.svelte';
  import type { Movie, Person, PersonDiscipline } from '$lib/types';
  import type { PageData } from './$types';

  let { data }: { data: PageData } = $props();

  // Initialize normalized store synchronously from SSR PageServerLoad data (zero skeleton flash)
  // svelte-ignore state_referenced_locally
  const store = new CatalogStore(data);

  let authOpen = $state(false);
  let movieDrawerOpen = $state(false);
  let movieDrawerMode = $state<'create' | 'edit'>('edit');
  let selectedMovie = $state<Movie | null>(null);

  let personModalOpen = $state(false);
  let personModalMode = $state<'create' | 'edit'>('edit');
  let selectedPerson = $state<Person | null>(null);

  let deletingPersonId = $state<string | null>(null);
  let referencedDeletePrompt = $state<{
    person: Person;
    movieCount: number;
    movieTitles: string[];
  } | null>(null);

  let isSearchActive = $derived(store.searchQuery.trim().length > 0);
  let displayedMovies = $derived(
    isSearchActive ? (store.searchResult?.movies ?? []) : store.movies,
  );
  let displayedPeople = $derived(
    isSearchActive ? (store.searchResult?.people ?? []) : store.people,
  );
  let activeUpload = $derived(
    store.uploads.find((u) => u.stage === 'UPLOADING' || u.stage === 'PROCESSING') ??
      store.uploads[0] ??
      null,
  );

  const TAB_ORDER: ('movies' | 'people' | 'watchlist')[] = ['movies', 'people', 'watchlist'];

  function handleTabKeydown(event: KeyboardEvent, current: 'movies' | 'people' | 'watchlist') {
    const idx = TAB_ORDER.indexOf(current);
    let nextIdx = -1;
    if (event.key === 'ArrowRight') nextIdx = (idx + 1) % TAB_ORDER.length;
    else if (event.key === 'ArrowLeft') nextIdx = (idx - 1 + TAB_ORDER.length) % TAB_ORDER.length;
    else if (event.key === 'Home') nextIdx = 0;
    else if (event.key === 'End') nextIdx = TAB_ORDER.length - 1;
    if (nextIdx === -1) return;
    event.preventDefault();
    const nextTab = TAB_ORDER[nextIdx];
    store.activeTab = nextTab;
    if (nextTab === 'people' && store.people.length === 0) void store.loadPeople(true);
    if (nextTab === 'watchlist' && store.user) void store.loadWatchlist();
    document.getElementById(`tab-${nextTab}`)?.focus();
  }

  onMount(() => {
    void store.restoreSession();
    if (store.people.length === 0) {
      void store.loadPeople(true);
    }
    if (store.movies.length === 0 && !isSearchActive) {
      void store.loadMovies(true);
    }
  });

  function openCreateMovie() {
    if (!store.canEdit) {
      authOpen = true;
      return;
    }
    selectedMovie = null;
    movieDrawerMode = 'create';
    movieDrawerOpen = true;
  }

  function openMovieInspector(movie: Movie) {
    selectedMovie = movie;
    movieDrawerMode = 'edit';
    movieDrawerOpen = true;
  }

  async function openMovieById(movieId: string) {
    const local = store.findMovie(movieId);
    if (local) {
      openMovieInspector(local);
      return;
    }
    const fetched = await store.refreshMovie(movieId);
    if (fetched) {
      openMovieInspector(fetched);
    }
  }

  function openCreatePerson() {
    if (!store.canEdit) {
      authOpen = true;
      return;
    }
    selectedPerson = null;
    personModalMode = 'create';
    personModalOpen = true;
  }

  function openEditPerson(person: Person) {
    if (!store.canEdit) {
      authOpen = true;
      return;
    }
    selectedPerson = person;
    personModalMode = 'edit';
    personModalOpen = true;
  }

  async function handleDeletePerson(person: Person, forceDetach: boolean) {
    deletingPersonId = person.id;
    referencedDeletePrompt = null;
    try {
      await store.deletePerson(person.id, person.version, forceDetach);
    } catch (err) {
      if (
        err instanceof GraphQLRequestError &&
        (err.code === 'PERSON_REFERENCED' || err.code === 'PRECONDITION_FAILED')
      ) {
        const ext = err.errors[0]?.extensions;
        referencedDeletePrompt = {
          person,
          movieCount: Number(ext?.referencedMovieCount ?? 1),
          movieTitles: Array.isArray(ext?.referencedMovieTitles)
            ? (ext.referencedMovieTitles as string[])
            : [],
        };
      } else {
        store.pushToast(err instanceof Error ? err.message : 'Unable to archive person.', 'error');
      }
    } finally {
      deletingPersonId = null;
    }
  }

  function handleDisciplineChange(discipline: PersonDiscipline | '') {
    store.disciplineFilter = discipline;
    if (!isSearchActive) {
      void store.loadPeople(true);
    }
  }
</script>

<main class="mx-auto max-w-6xl px-4 py-6 sm:px-6 sm:py-8">
  <header class="flex flex-wrap items-center justify-between gap-4">
    <h1
      class="font-display-dk text-4xl leading-none tracking-[-0.025em] italic text-[var(--dk-cream)] sm:text-5xl"
    >
      Cine<span class="not-italic text-[var(--dk-safelight)]">Vault</span>
    </h1>

    <div class="flex flex-wrap items-center gap-2">
      <button
        type="button"
        onclick={openCreateMovie}
        data-testid="add-movie-btn"
        class="font-mono-dk inline-flex min-h-[40px] cursor-pointer items-center gap-1.5 rounded-[2px] bg-[var(--dk-safelight-btn)] px-3.5 py-2 text-[11px] tracking-[0.12em] text-[var(--dk-cream)] uppercase transition-colors hover:bg-[var(--dk-safelight)]"
      >
        <Icon name="plus" size={14} />
        <span>Add Movie</span>
      </button>

      <button
        type="button"
        onclick={openCreatePerson}
        data-testid="add-person-btn"
        class="font-mono-dk inline-flex min-h-[40px] cursor-pointer items-center gap-1.5 rounded-[2px] border border-[var(--dk-border-strong)] px-3.5 py-2 text-[11px] tracking-[0.12em] text-[var(--dk-cream)] uppercase transition-colors hover:border-[var(--dk-amber)] hover:text-[var(--dk-amber)]"
      >
        <Icon name="plus" size={14} />
        <span>Add Talent</span>
      </button>

      {#if store.user}
        <div
          class="font-mono-dk inline-flex min-h-[40px] items-center gap-2 rounded-[2px] border border-[var(--dk-border)] bg-[var(--dk-surface)] px-3 py-1.5 text-[11px]"
          data-testid="auth-user-pill"
        >
          <span class="text-[var(--dk-amber)]">{store.user.role}</span>
          <span class="hidden text-[var(--dk-cream-soft)] sm:inline">{store.user.displayName}</span>
          <button
            type="button"
            onclick={() => void store.logout()}
            aria-label="Sign out"
            class="flex h-7 w-7 cursor-pointer items-center justify-center rounded-[2px] text-[var(--dk-muted)] hover:text-[var(--dk-safelight)]"
          >
            <Icon name="log-out" size={14} />
          </button>
        </div>
      {:else}
        <button
          type="button"
          onclick={() => (authOpen = true)}
          data-testid="sign-in-btn"
          class="font-mono-dk inline-flex min-h-[40px] cursor-pointer items-center gap-1.5 rounded-[2px] border border-[var(--dk-amber)]/60 px-3.5 py-2 text-[11px] tracking-[0.12em] text-[var(--dk-amber)] uppercase transition-colors hover:bg-[var(--dk-amber)]/15"
        >
          <Icon name="user" size={14} />
          <span>Sign In</span>
        </button>
      {/if}
    </div>
  </header>

  <!-- Search & Mode Switcher -->
  <section
    class="mt-6 flex flex-wrap items-center gap-3 border-b border-[var(--dk-border)] pb-4"
    role="search"
  >
    <div
      class="font-mono-dk flex min-h-[42px] min-w-[240px] flex-1 items-center gap-2.5 rounded-[3px] border border-[var(--dk-border)] bg-[rgba(239,236,228,0.04)] px-3 py-2 text-sm focus-within:border-[var(--dk-amber)]"
    >
      <Icon name="search" size={14} class="shrink-0 text-[var(--dk-muted)]" />
      <input
        type="text"
        inputmode="search"
        value={store.searchQuery}
        oninput={(e) => store.scheduleSearch(e.currentTarget.value)}
        onkeydown={(e) => {
          if (e.key === 'Escape' && store.searchQuery) {
            e.preventDefault();
            store.scheduleSearch('');
          }
        }}
        placeholder="Search films, directors, actors, genres…"
        aria-label="Search movies, cast and creators"
        data-testid="unified-search-input"
        class="w-full bg-transparent text-[var(--dk-cream)] placeholder:text-[var(--dk-muted)] focus:outline-none"
      />
      {#if store.searching}
        <span class="text-[11px] tracking-[0.1em] text-[var(--dk-amber)] uppercase">
          Searching…
        </span>
      {:else if store.searchQuery}
        <button
          type="button"
          onclick={() => store.scheduleSearch('')}
          aria-label="Clear search"
          class="flex h-8 w-8 cursor-pointer items-center justify-center text-[var(--dk-muted)] hover:text-[var(--dk-cream)]"
        >
          <Icon name="x" size={14} />
        </button>
      {/if}
    </div>

    <div class="font-mono-dk flex items-center gap-2" role="tablist" aria-label="Catalog views">
      <button
        id="tab-movies"
        type="button"
        role="tab"
        tabindex={store.activeTab === 'movies' ? 0 : -1}
        aria-selected={store.activeTab === 'movies'}
        aria-controls="panel-movies"
        onclick={() => (store.activeTab = 'movies')}
        onkeydown={(e) => handleTabKeydown(e, 'movies')}
        data-testid="tab-movies"
        class={`tabular-nums-dk min-h-[40px] cursor-pointer rounded-full border px-3.5 py-1.5 text-[11px] tracking-[0.06em] transition-colors sm:min-h-[36px] ${
          store.activeTab === 'movies'
            ? 'border-[var(--dk-cream)] bg-[var(--dk-cream)] text-[var(--dk-bg)]'
            : 'border-[var(--dk-border)] text-[var(--dk-cream-soft)] hover:border-[var(--dk-border-strong)]'
        }`}
      >
        Movies
        <span
          class={store.activeTab === 'movies'
            ? 'font-semibold text-[#9c3518]'
            : 'text-[var(--dk-amber)]'}
        >
          {isSearchActive ? displayedMovies.length : store.moviesTotal}
        </span>
      </button>

      <button
        id="tab-people"
        type="button"
        role="tab"
        tabindex={store.activeTab === 'people' ? 0 : -1}
        aria-selected={store.activeTab === 'people'}
        aria-controls="panel-people"
        onclick={() => {
          store.activeTab = 'people';
          if (store.people.length === 0) void store.loadPeople(true);
        }}
        onkeydown={(e) => handleTabKeydown(e, 'people')}
        data-testid="tab-people"
        class={`tabular-nums-dk min-h-[40px] cursor-pointer rounded-full border px-3.5 py-1.5 text-[11px] tracking-[0.06em] transition-colors sm:min-h-[36px] ${
          store.activeTab === 'people'
            ? 'border-[var(--dk-cream)] bg-[var(--dk-cream)] text-[var(--dk-bg)]'
            : 'border-[var(--dk-border)] text-[var(--dk-cream-soft)] hover:border-[var(--dk-border-strong)]'
        }`}
      >
        Cast &amp; Crew
        <span
          class={store.activeTab === 'people'
            ? 'font-semibold text-[#9c3518]'
            : 'text-[var(--dk-amber)]'}
        >
          {isSearchActive ? displayedPeople.length : store.peopleTotal}
        </span>
      </button>

      <button
        id="tab-watchlist"
        type="button"
        role="tab"
        tabindex={store.activeTab === 'watchlist' ? 0 : -1}
        aria-selected={store.activeTab === 'watchlist'}
        aria-controls="panel-watchlist"
        onclick={() => {
          store.activeTab = 'watchlist';
          if (store.user) void store.loadWatchlist();
        }}
        onkeydown={(e) => handleTabKeydown(e, 'watchlist')}
        data-testid="tab-watchlist"
        class={`tabular-nums-dk min-h-[40px] cursor-pointer rounded-full border px-3.5 py-1.5 text-[11px] tracking-[0.06em] transition-colors sm:min-h-[36px] ${
          store.activeTab === 'watchlist'
            ? 'border-[var(--dk-cream)] bg-[var(--dk-cream)] text-[var(--dk-bg)]'
            : 'border-[var(--dk-border)] text-[var(--dk-cream-soft)] hover:border-[var(--dk-border-strong)]'
        }`}
      >
        Watchlist
        <span
          class={store.activeTab === 'watchlist'
            ? 'font-semibold text-[#9c3518]'
            : 'text-[var(--dk-amber)]'}
        >
          {store.watchlist.length}
        </span>
      </button>
    </div>

    {#if store.activeTab === 'movies' && !isSearchActive}
      <div class="font-mono-dk flex items-center gap-2 text-[11px]">
        <select
          bind:value={store.genreFilter}
          onchange={() => void store.loadMovies(true)}
          aria-label="Filter by genre"
          class="min-h-[40px] rounded-[2px] border border-[var(--dk-border)] bg-[var(--dk-surface)] px-2.5 py-1.5 text-[var(--dk-cream-soft)] sm:min-h-[36px]"
        >
          <option value="">All genres</option>
          {#each store.knownGenres as g (g)}
            <option value={g}>{g}</option>
          {/each}
        </select>

        <select
          value={store.movieSortBy}
          onchange={(e) => {
            store.setMovieSort(e.currentTarget.value as typeof store.movieSortBy);
            void store.loadMovies(true);
          }}
          aria-label="Sort movies"
          class="min-h-[40px] rounded-[2px] border border-[var(--dk-border)] bg-[var(--dk-surface)] px-2.5 py-1.5 text-[var(--dk-cream-soft)] sm:min-h-[36px]"
        >
          <option value="UPDATED_AT">Recently Updated</option>
          <option value="RELEASE_YEAR">Year &darr;</option>
          <option value="TITLE">Title A–Z</option>
          <option value="RATING">Rating &darr;</option>
        </select>
      </div>
    {/if}
  </section>

  <!-- Main Catalog View -->
  <div class="mt-5">
    {#if store.activeTab === 'movies'}
      <div id="panel-movies" role="tabpanel" aria-labelledby="tab-movies">
        <ContactSheetStrip
          movies={displayedMovies}
          selectedMovieId={movieDrawerOpen && movieDrawerMode === 'edit'
            ? (selectedMovie?.id ?? null)
            : null}
          loading={store.moviesLoading || store.searching}
          {activeUpload}
          emptyHint={isSearchActive && displayedPeople.length > 0
            ? `Found ${displayedPeople.length} match${displayedPeople.length === 1 ? '' : 'es'} in Cast & Crew.`
            : undefined}
          emptyActionLabel={isSearchActive && displayedPeople.length > 0
            ? `View Cast & Crew (${displayedPeople.length})`
            : undefined}
          onEmptyAction={isSearchActive && displayedPeople.length > 0
            ? () => (store.activeTab = 'people')
            : undefined}
          onSelect={openMovieInspector}
          onToggleWatchlist={(movie) => {
            if (!store.user) {
              authOpen = true;
              return;
            }
            void store.toggleWatchlist(movie);
          }}
        />

        {#if !isSearchActive && store.moviesHasNext}
          <div class="mt-4 flex justify-center">
            <button
              type="button"
              disabled={store.moviesLoading}
              onclick={() => void store.loadMovies(false)}
              class="font-mono-dk min-h-[42px] cursor-pointer rounded-[2px] border border-[var(--dk-border-strong)] px-4 py-2 text-[11px] tracking-[0.14em] text-[var(--dk-cream)] uppercase hover:border-[var(--dk-amber)] hover:text-[var(--dk-amber)] disabled:opacity-50"
            >
              {store.moviesLoading ? 'Loading more…' : 'Load more movies'}
            </button>
          </div>
        {/if}
      </div>
    {:else if store.activeTab === 'people'}
      <div id="panel-people" role="tabpanel" aria-labelledby="tab-people">
        <PeopleDirectory
          people={displayedPeople}
          loading={store.peopleLoading || store.searching}
          hasMore={!isSearchActive && store.peopleHasNext}
          canEdit={store.canEdit}
          canDelete={store.canDelete}
          {deletingPersonId}
          disciplineFilter={store.disciplineFilter}
          {referencedDeletePrompt}
          onDisciplineFilterChange={handleDisciplineChange}
          onEdit={openEditPerson}
          onDelete={(p) => void handleDeletePerson(p, false)}
          onForceDelete={(p) => void handleDeletePerson(p, true)}
          onCancelForceDelete={() => (referencedDeletePrompt = null)}
          onOpenMovie={(movieId) => void openMovieById(movieId)}
          onLoadMore={() => void store.loadPeople(false)}
        />
      </div>
    {:else}
      <div id="panel-watchlist" role="tabpanel" aria-labelledby="tab-watchlist">
        {#if !store.user}
          <div
            class="rounded-[4px] border border-[var(--dk-border)] bg-[var(--dk-base)]/75 py-16 text-center"
          >
            <p class="font-display-dk text-2xl italic text-[var(--dk-cream)]">
              Sign in to manage your personal watchlist.
            </p>
            <p class="font-mono-dk mt-2 text-xs text-[var(--dk-muted)]">
              Use any demo account (Viewer, Curator, or Admin) to bookmark films across sessions.
            </p>
            <button
              type="button"
              onclick={() => (authOpen = true)}
              class="font-mono-dk mt-5 min-h-[40px] cursor-pointer rounded-[2px] bg-[var(--dk-safelight-btn)] px-4 py-2 text-[11px] tracking-[0.14em] text-[var(--dk-cream)] uppercase hover:bg-[var(--dk-safelight)]"
            >
              Sign In
            </button>
          </div>
        {:else}
          <ContactSheetStrip
            movies={store.watchlist}
            selectedMovieId={movieDrawerOpen && movieDrawerMode === 'edit'
              ? (selectedMovie?.id ?? null)
              : null}
            loading={store.watchlistLoading}
            {activeUpload}
            emptyTitle="Your watchlist is empty."
            emptyHint="Bookmark any movie to save it here."
            onSelect={openMovieInspector}
            onToggleWatchlist={(movie) => void store.toggleWatchlist(movie)}
          />
        {/if}
      </div>
    {/if}
  </div>
</main>

<UploadDock {store} />

{#if movieDrawerOpen}
  <MovieDrawer
    {store}
    movie={selectedMovie}
    mode={movieDrawerMode}
    onClose={() => (movieDrawerOpen = false)}
    onOpenAuth={() => (authOpen = true)}
  />
{/if}

{#if personModalOpen}
  <PersonDrawer
    {store}
    person={selectedPerson}
    mode={personModalMode}
    onClose={() => (personModalOpen = false)}
    onOpenAuth={() => (authOpen = true)}
  />
{/if}

{#if authOpen}
  <AuthModal {store} onClose={() => (authOpen = false)} />
{/if}

<ToastStack {store} />
