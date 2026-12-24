<script lang="ts">
  import { SEARCH_PEOPLE_FOR_CREDIT_QUERY } from '$lib/api/documents';
  import { GraphQLRequestError } from '$lib/api/graphqlClient';
  import { formatBytes, formatRoleLabel, formatRoleShort } from '$lib/formatters';
  import type { CatalogStore } from '$lib/stores/catalog.svelte';
  import type { CreditRole, Movie, MovieCreditPerson } from '$lib/types';
  import {
    MOVIE_LIMITS,
    normalizeSearchText,
    toTrimmedString,
    validateArtworkFile,
    validateMovieDraft,
  } from '$lib/validation';
  import Dialog from './Dialog.svelte';
  import Icon from './icons/Icon.svelte';

  const CREDIT_ROLES: CreditRole[] = ['ACTOR', 'DIRECTOR', 'WRITER', 'PRODUCER', 'CINEMATOGRAPHER'];

  let {
    store,
    movie,
    mode = 'edit',
    onClose,
    onOpenAuth,
  }: {
    store: CatalogStore;
    movie: Movie | null;
    mode?: 'create' | 'edit';
    onClose: () => void;
    onOpenAuth: () => void;
  } = $props();

  let liveMovie = $derived(mode === 'edit' && movie ? (store.findMovie(movie.id) ?? movie) : null);

  let title = $state('');
  let synopsis = $state('');
  let releaseYear = $state(2025);
  let runtimeMinutes = $state(110);
  let genresText = $state('Drama, Noir');
  let ratingText = $state<string | number | null>('8.4');
  let expectedVersion = $state(1);

  let saving = $state(false);
  let errorMessage = $state<string | null>(null);
  let conflictDetected = $state(false);
  let fileError = $state<string | null>(null);
  let dragActive = $state(false);
  let confirmDelete = $state(false);

  let creditPersonId = $state('');
  let creditRole = $state<CreditRole>('ACTOR');
  let creditCharacter = $state('');
  let talentFilter = $state('');
  let creditBusy = $state(false);
  let talentSearching = $state(false);
  let remoteTalent = $state<{ query: string; people: MovieCreditPerson[] } | null>(null);

  let hydratedId = $state<string | null>(null);
  let baseMeta = $state<{
    title: string;
    synopsis: string;
    releaseYear: number;
    runtimeMinutes: number;
    genresKey: string;
    ratingKey: string;
  } | null>(null);

  function movieMetaSnapshot(m: Movie) {
    return {
      title: m.title,
      synopsis: m.synopsis,
      releaseYear: m.releaseYear,
      runtimeMinutes: m.runtimeMinutes,
      genresKey: m.genres.join(', '),
      ratingKey: m.rating != null ? String(m.rating) : '',
    };
  }

  let peopleCatalog = $derived(store.allPeople.length > 0 ? store.allPeople : store.people);
  let filteredPeople = $derived.by<MovieCreditPerson[]>(() => {
    const needle = normalizeSearchText(talentFilter.trim());
    if (!needle) return peopleCatalog;
    const local = peopleCatalog.filter((p) => normalizeSearchText(p.name).includes(needle));
    const remote =
      remoteTalent && normalizeSearchText(remoteTalent.query) === needle ? remoteTalent.people : [];
    if (remote.length === 0) return local;
    const localIds = local.map((p) => p.id);
    return [...local, ...remote.filter((p) => !p.archived && !localIds.includes(p.id))];
  });
  let selectedCreditPersonId = $derived(
    filteredPeople.some((p) => p.id === creditPersonId) ? creditPersonId : '',
  );
  let canSubmitCredit = $derived(!creditBusy && Boolean(selectedCreditPersonId));

  let uploadingThisMovie = $derived(
    Boolean(
      liveMovie &&
      store.uploads.some(
        (u) => u.movieId === liveMovie.id && (u.stage === 'UPLOADING' || u.stage === 'PROCESSING'),
      ),
    ),
  );

  $effect(() => {
    const targetId = mode === 'create' ? '__create__' : (liveMovie?.id ?? null);
    if (targetId === hydratedId) return;
    hydratedId = targetId;
    errorMessage = null;
    conflictDetected = false;
    fileError = null;
    confirmDelete = false;
    talentFilter = '';
    creditCharacter = '';
    remoteTalent = null;
    if (mode === 'edit' && liveMovie) {
      title = liveMovie.title;
      synopsis = liveMovie.synopsis;
      releaseYear = liveMovie.releaseYear;
      runtimeMinutes = liveMovie.runtimeMinutes;
      genresText = liveMovie.genres.join(', ');
      ratingText = liveMovie.rating != null ? String(liveMovie.rating) : '';
      expectedVersion = liveMovie.version;
      baseMeta = movieMetaSnapshot(liveMovie);
    } else {
      title = '';
      synopsis = '';
      releaseYear = new Date().getFullYear();
      runtimeMinutes = 110;
      genresText = 'Drama';
      ratingText = '';
      expectedVersion = 1;
      baseMeta = null;
    }
  });

  let isDirty = $derived(
    mode === 'edit' && liveMovie
      ? title !== liveMovie.title ||
          synopsis !== liveMovie.synopsis ||
          Number(releaseYear) !== liveMovie.releaseYear ||
          Number(runtimeMinutes) !== liveMovie.runtimeMinutes ||
          genresText !== liveMovie.genres.join(', ') ||
          toTrimmedString(ratingText) !== (liveMovie.rating != null ? String(liveMovie.rating) : '')
      : false,
  );

  $effect(() => {
    if (mode === 'edit' && liveMovie && liveMovie.version > expectedVersion && !conflictDetected) {
      const currentMeta = movieMetaSnapshot(liveMovie);
      const onlyArtworkChanged =
        baseMeta !== null &&
        currentMeta.title === baseMeta.title &&
        currentMeta.synopsis === baseMeta.synopsis &&
        currentMeta.releaseYear === baseMeta.releaseYear &&
        currentMeta.runtimeMinutes === baseMeta.runtimeMinutes &&
        currentMeta.genresKey === baseMeta.genresKey &&
        currentMeta.ratingKey === baseMeta.ratingKey;
      if (!isDirty || onlyArtworkChanged) {
        expectedVersion = liveMovie.version;
        baseMeta = currentMeta;
      }
    }
  });

  $effect(() => {
    if (filteredPeople.length === 0) {
      if (creditPersonId !== '') creditPersonId = '';
    } else if (!filteredPeople.some((p) => p.id === creditPersonId)) {
      creditPersonId = filteredPeople[0].id;
    }
  });

  $effect(() => {
    const query = talentFilter.trim().slice(0, 100);
    if (mode !== 'edit' || !store.canEdit || !query) {
      talentSearching = false;
      remoteTalent = null;
      return;
    }
    const controller = new AbortController();
    talentSearching = true;
    const timer = setTimeout(() => {
      void store.client
        .request<{ searchCatalog: { people: MovieCreditPerson[] } }>(
          SEARCH_PEOPLE_FOR_CREDIT_QUERY,
          { query, limit: 25 },
          controller.signal,
        )
        .then(({ searchCatalog }) => {
          if (controller.signal.aborted) return;
          remoteTalent = { query, people: searchCatalog.people };
        })
        .catch(() => {
          // Keep local filtered matches if server talent lookup fails or aborts
        })
        .finally(() => {
          if (!controller.signal.aborted) {
            talentSearching = false;
          }
        });
    }, 180);
    return () => {
      clearTimeout(timer);
      controller.abort();
      talentSearching = false;
    };
  });

  async function handleSave(e: SubmitEvent) {
    e.preventDefault();
    if (!store.canEdit) {
      onOpenAuth();
      return;
    }
    const errors = validateMovieDraft({
      title,
      synopsis,
      releaseYear,
      runtimeMinutes,
      genresText,
      rating: ratingText,
    });
    const firstErr = Object.values(errors)[0];
    if (firstErr) {
      errorMessage = firstErr;
      return;
    }
    const rawGenres = genresText
      .split(',')
      .map((g) => g.trim())
      .filter(Boolean);
    const genres = rawGenres.filter((g, idx) => rawGenres.indexOf(g) === idx);
    const normalizedRating = toTrimmedString(ratingText);
    const parsedRating = normalizedRating ? Number(normalizedRating) : null;

    saving = true;
    errorMessage = null;
    conflictDetected = false;
    try {
      if (mode === 'create') {
        await store.createMovie({
          title: title.trim(),
          synopsis: synopsis.trim(),
          releaseYear: Number(releaseYear),
          runtimeMinutes: Number(runtimeMinutes),
          genres,
          rating: parsedRating,
        });
        onClose();
      } else if (liveMovie) {
        const updated = await store.updateMovie(liveMovie.id, {
          title: title.trim(),
          synopsis: synopsis.trim(),
          releaseYear: Number(releaseYear),
          runtimeMinutes: Number(runtimeMinutes),
          genres,
          rating: parsedRating,
          expectedVersion,
        });
        genresText = updated.genres.join(', ');
        expectedVersion = updated.version;
        baseMeta = movieMetaSnapshot(updated);
      }
    } catch (err) {
      if (
        err instanceof GraphQLRequestError &&
        (err.code === 'CONFLICT' || err.code === 'VERSION_CONFLICT')
      ) {
        conflictDetected = true;
      }
      errorMessage = err instanceof Error ? err.message : 'Unable to save film.';
    } finally {
      saving = false;
    }
  }

  async function handleReloadConflict() {
    if (!liveMovie) return;
    const latest = await store.refreshMovie(liveMovie.id);
    if (latest) {
      title = latest.title;
      synopsis = latest.synopsis;
      releaseYear = latest.releaseYear;
      runtimeMinutes = latest.runtimeMinutes;
      genresText = latest.genres.join(', ');
      ratingText = latest.rating != null ? String(latest.rating) : '';
      expectedVersion = latest.version;
      baseMeta = movieMetaSnapshot(latest);
      conflictDetected = false;
      errorMessage = null;
    }
  }

  async function handleDelete() {
    if (!liveMovie || !store.canDelete) return;
    saving = true;
    errorMessage = null;
    try {
      await store.deleteMovie(liveMovie.id, liveMovie.version);
      onClose();
    } catch (err) {
      errorMessage = err instanceof Error ? err.message : 'Unable to delete film.';
    } finally {
      saving = false;
    }
  }

  function handleChosenFile(file: File | undefined) {
    if (!file || !liveMovie || uploadingThisMovie) return;
    if (!store.canEdit) {
      onOpenAuth();
      return;
    }
    const err = validateArtworkFile(file);
    if (err) {
      fileError = err;
      return;
    }
    fileError = null;
    store.startArtworkUpload(liveMovie, file);
  }

  function handleDrop(event: DragEvent) {
    event.preventDefault();
    dragActive = false;
    handleChosenFile(event.dataTransfer?.files?.[0]);
  }

  async function handleAddCredit(e: SubmitEvent) {
    e.preventDefault();
    if (!liveMovie || !selectedCreditPersonId || !store.canEdit || creditBusy) return;
    creditBusy = true;
    errorMessage = null;
    try {
      await store.addMovieCredit(liveMovie.id, selectedCreditPersonId, creditRole, creditCharacter);
      creditCharacter = '';
    } catch (err) {
      errorMessage = err instanceof Error ? err.message : 'Unable to link credit.';
    } finally {
      creditBusy = false;
    }
  }

  async function handleRemoveCredit(creditId: string) {
    if (!liveMovie || !store.canEdit) return;
    creditBusy = true;
    try {
      await store.removeMovieCredit(liveMovie.id, creditId);
    } catch (err) {
      errorMessage = err instanceof Error ? err.message : 'Unable to remove credit.';
    } finally {
      creditBusy = false;
    }
  }
</script>

<Dialog
  variant="drawer"
  label={mode === 'create' ? 'Add new movie' : `Inspect ${liveMovie?.title ?? 'movie'}`}
  {onClose}
>
  <!-- Drawer header -->
  <div class="flex items-start justify-between gap-4 border-b border-[var(--dk-border)] pb-4">
    <div>
      <div class="font-mono-dk text-[11px] tracking-[0.18em] text-[var(--dk-safelight)] uppercase">
        {mode === 'create' ? 'New Movie' : `Rev v${liveMovie?.version ?? 1}`}
      </div>
      <h2 class="font-display-dk mt-1 text-2xl italic text-[var(--dk-cream)]">
        {mode === 'create' ? 'Add Movie' : liveMovie?.title}
      </h2>
    </div>
    <div class="flex items-center gap-2">
      {#if mode === 'edit' && liveMovie}
        <button
          type="button"
          aria-pressed={liveMovie.inWatchlist}
          onclick={() => {
            if (!store.user) {
              onOpenAuth();
              return;
            }
            void store.toggleWatchlist(liveMovie);
          }}
          class={`font-mono-dk inline-flex min-h-[34px] cursor-pointer items-center gap-1.5 rounded-[2px] border px-2.5 py-1 text-[11px] tracking-[0.1em] uppercase transition-colors ${
            liveMovie.inWatchlist
              ? 'border-[var(--dk-safelight)] bg-[var(--dk-safelight-btn)]/30 text-[var(--dk-cream)]'
              : 'border-[var(--dk-border)] text-[var(--dk-cream-soft)] hover:border-[var(--dk-amber)] hover:text-[var(--dk-amber)]'
          }`}
        >
          <Icon name="bookmark" size={13} />
          <span>{liveMovie.inWatchlist ? 'Saved' : 'Watchlist'}</span>
        </button>
      {/if}
      <button
        type="button"
        onclick={onClose}
        aria-label="Close drawer"
        class="flex h-10 w-10 cursor-pointer items-center justify-center rounded-[2px] border border-[var(--dk-border)] text-[var(--dk-muted)] hover:border-[var(--dk-cream)] hover:text-[var(--dk-cream)] sm:h-8 sm:w-8"
      >
        <Icon name="x" size={16} />
      </button>
    </div>
  </div>

  {#if !store.canEdit}
    <div
      class="font-mono-dk mt-4 flex items-center justify-between gap-3 rounded-[3px] border border-[var(--dk-amber)]/40 bg-[var(--dk-amber)]/10 px-3 py-2.5 text-xs text-[var(--dk-amber)]"
    >
      <span>Read-only mode. Sign in as Curator or Admin to edit or upload artwork.</span>
      <button
        type="button"
        onclick={onOpenAuth}
        class="min-h-[32px] shrink-0 cursor-pointer rounded-[2px] border border-[var(--dk-amber)] px-2.5 py-1 text-[11px] uppercase hover:bg-[var(--dk-amber)] hover:text-[var(--dk-base)]"
      >
        Sign in
      </button>
    </div>
  {/if}

  {#if conflictDetected}
    <div
      class="mt-4 flex items-center justify-between gap-3 rounded-[3px] border border-[var(--dk-amber)]/60 bg-[var(--dk-amber)]/10 px-3 py-2.5 text-xs text-[var(--dk-amber)]"
      role="alert"
    >
      <span class="font-mono-dk">
        This film was modified since you opened it. Reload the latest version before saving?
      </span>
      <button
        type="button"
        onclick={() => void handleReloadConflict()}
        class="font-mono-dk min-h-[36px] cursor-pointer rounded-[2px] border border-[var(--dk-amber)] px-3 py-1 text-[11px] uppercase hover:bg-[var(--dk-amber)] hover:text-[var(--dk-base)]"
      >
        Reload
      </button>
    </div>
  {/if}

  {#if errorMessage}
    <div
      class="font-mono-dk mt-4 rounded-[3px] border border-[var(--dk-safelight)]/60 bg-[var(--dk-safelight)]/10 px-3 py-2.5 text-xs text-[#f6b199]"
      role="alert"
    >
      {errorMessage}
    </div>
  {/if}

  <!-- Artwork dropzone (Edit mode) -->
  {#if mode === 'edit' && liveMovie}
    <section class="mt-5 border-b border-[var(--dk-border)] pb-5">
      <div class="mb-2 flex items-center justify-between">
        <span class="font-mono-dk text-[11px] tracking-[0.14em] text-[var(--dk-muted)] uppercase">
          Poster artwork
        </span>
        {#if liveMovie.artwork}
          <span class="font-mono-dk tabular-nums-dk text-[11px] text-[var(--dk-muted)]">
            {liveMovie.artwork.width}&times;{liveMovie.artwork.height} &middot; {formatBytes(
              liveMovie.artwork.sizeBytes,
            )}
          </span>
        {/if}
      </div>

      <div
        role="region"
        aria-label="Artwork upload dropzone"
        ondragover={(e) => {
          e.preventDefault();
          dragActive = true;
        }}
        ondragleave={(e) => {
          if (!e.currentTarget.contains(e.relatedTarget as Node | null)) {
            dragActive = false;
          }
        }}
        ondrop={handleDrop}
        class={`flex items-center gap-4 rounded-[3px] border border-dashed p-3 transition-colors ${
          dragActive
            ? 'border-[var(--dk-safelight)] bg-[rgba(217,93,57,0.12)]'
            : 'border-[var(--dk-border-strong)] bg-[var(--dk-base)]/60'
        }`}
      >
        <div
          class="h-24 w-20 flex-none overflow-hidden rounded-[2px] border border-[var(--dk-border)] bg-[#1c1917]"
        >
          {#if liveMovie.artwork?.thumbnailUrl}
            <img
              src={liveMovie.artwork.thumbnailUrl}
              alt={`Current poster for ${liveMovie.title}`}
              class="h-full w-full object-cover"
            />
          {/if}
        </div>
        <div class="flex-1 space-y-2">
          <p class="text-xs text-[var(--dk-cream-soft)]">
            Drop a JPEG, PNG, or WebP poster (max 10 MB) or choose a file.
          </p>
          <label
            class={`font-mono-dk inline-flex min-h-[36px] items-center gap-1.5 rounded-[2px] border border-[var(--dk-border-strong)] bg-[var(--dk-surface-2)] px-3 py-1.5 text-[11px] tracking-[0.12em] text-[var(--dk-cream)] uppercase transition-colors ${
              store.canEdit && !uploadingThisMovie
                ? 'cursor-pointer hover:border-[var(--dk-amber)] hover:text-[var(--dk-amber)]'
                : 'cursor-not-allowed opacity-50'
            }`}
          >
            <Icon name="upload" size={14} />
            <span>{uploadingThisMovie ? 'Uploading…' : 'Upload artwork'}</span>
            <input
              type="file"
              accept="image/jpeg,image/png,image/webp"
              disabled={!store.canEdit || uploadingThisMovie}
              onchange={(e) => {
                const input = e.currentTarget;
                handleChosenFile(input.files?.[0]);
                input.value = '';
              }}
              class="sr-only"
              data-testid="artwork-file-input"
            />
          </label>
          {#if fileError}
            <p class="font-mono-dk text-[11px] text-[#f2a487]" role="alert">{fileError}</p>
          {/if}
        </div>
      </div>
    </section>
  {/if}

  <!-- Movie metadata form -->
  <form onsubmit={handleSave} novalidate class="mt-5 space-y-3.5">
    <label class="block">
      <span class="font-mono-dk text-[11px] tracking-[0.12em] text-[var(--dk-muted)] uppercase">
        Title *
      </span>
      <input
        type="text"
        bind:value={title}
        disabled={!store.canEdit}
        required
        maxlength={MOVIE_LIMITS.TITLE_MAX}
        placeholder="e.g. Night Exposures"
        class="mt-1 w-full rounded-[2px] border border-[var(--dk-border)] bg-[var(--dk-base)] px-3 py-2 text-sm text-[var(--dk-cream)] focus:border-[var(--dk-amber)] focus:outline-none disabled:opacity-60"
      />
    </label>

    <div class="grid grid-cols-3 gap-3">
      <label class="block">
        <span class="font-mono-dk text-[11px] tracking-[0.12em] text-[var(--dk-muted)] uppercase">
          Year *
        </span>
        <input
          type="number"
          bind:value={releaseYear}
          disabled={!store.canEdit}
          min={MOVIE_LIMITS.YEAR_MIN}
          max={MOVIE_LIMITS.YEAR_MAX}
          required
          class="font-mono-dk tabular-nums-dk mt-1 w-full rounded-[2px] border border-[var(--dk-border)] bg-[var(--dk-base)] px-2.5 py-2 text-sm text-[var(--dk-cream)] focus:border-[var(--dk-amber)] focus:outline-none disabled:opacity-60"
        />
      </label>

      <label class="block">
        <span class="font-mono-dk text-[11px] tracking-[0.12em] text-[var(--dk-muted)] uppercase">
          Runtime (m) *
        </span>
        <input
          type="number"
          bind:value={runtimeMinutes}
          disabled={!store.canEdit}
          min={MOVIE_LIMITS.RUNTIME_MIN}
          max={MOVIE_LIMITS.RUNTIME_MAX}
          required
          class="font-mono-dk tabular-nums-dk mt-1 w-full rounded-[2px] border border-[var(--dk-border)] bg-[var(--dk-base)] px-2.5 py-2 text-sm text-[var(--dk-cream)] focus:border-[var(--dk-amber)] focus:outline-none disabled:opacity-60"
        />
      </label>

      <label class="block">
        <span class="font-mono-dk text-[11px] tracking-[0.12em] text-[var(--dk-muted)] uppercase">
          Rating (0–10)
        </span>
        <input
          type="number"
          step="0.1"
          min={0}
          max={10}
          bind:value={ratingText}
          disabled={!store.canEdit}
          placeholder="8.5"
          class="font-mono-dk tabular-nums-dk mt-1 w-full rounded-[2px] border border-[var(--dk-border)] bg-[var(--dk-base)] px-2.5 py-2 text-sm text-[var(--dk-cream)] focus:border-[var(--dk-amber)] focus:outline-none disabled:opacity-60"
        />
      </label>
    </div>

    <label class="block">
      <span class="font-mono-dk text-[11px] tracking-[0.12em] text-[var(--dk-muted)] uppercase">
        Genres (comma-separated) *
      </span>
      <input
        type="text"
        bind:value={genresText}
        disabled={!store.canEdit}
        required
        placeholder="Noir, Drama, Mystery"
        class="mt-1 w-full rounded-[2px] border border-[var(--dk-border)] bg-[var(--dk-base)] px-3 py-2 text-sm text-[var(--dk-cream)] focus:border-[var(--dk-amber)] focus:outline-none disabled:opacity-60"
      />
    </label>

    <label class="block">
      <span class="font-mono-dk text-[11px] tracking-[0.12em] text-[var(--dk-muted)] uppercase">
        Synopsis
      </span>
      <textarea
        bind:value={synopsis}
        disabled={!store.canEdit}
        rows={3}
        maxlength={MOVIE_LIMITS.SYNOPSIS_MAX}
        placeholder="Brief synopsis…"
        class="mt-1 w-full rounded-[2px] border border-[var(--dk-border)] bg-[var(--dk-base)] px-3 py-2 text-sm text-[var(--dk-cream)] focus:border-[var(--dk-amber)] focus:outline-none disabled:opacity-60"
      ></textarea>
    </label>

    {#if store.canEdit}
      <div class="flex items-center justify-between gap-3 pt-2">
        <button
          type="submit"
          disabled={saving}
          class="font-mono-dk min-h-[40px] cursor-pointer rounded-[2px] bg-[var(--dk-safelight-btn)] px-4 py-2 text-xs tracking-[0.14em] text-[var(--dk-cream)] uppercase transition-colors hover:bg-[var(--dk-safelight)] disabled:opacity-50"
        >
          {saving ? 'Saving…' : mode === 'create' ? 'Create film' : 'Save changes'}
        </button>

        {#if mode === 'edit' && liveMovie && store.canDelete}
          {#if !confirmDelete}
            <button
              type="button"
              onclick={() => (confirmDelete = true)}
              class="font-mono-dk inline-flex min-h-[40px] cursor-pointer items-center gap-1.5 rounded-[2px] border border-[var(--dk-border)] px-3 py-2 text-[11px] tracking-[0.12em] text-[var(--dk-muted)] uppercase hover:border-[var(--dk-safelight)] hover:text-[var(--dk-safelight)]"
            >
              <Icon name="trash" size={14} />
              <span>Delete film</span>
            </button>
          {:else}
            <div class="flex items-center gap-2">
              <button
                type="button"
                onclick={() => void handleDelete()}
                disabled={saving}
                class="font-mono-dk min-h-[40px] cursor-pointer rounded-[2px] border border-[var(--dk-safelight)] bg-[var(--dk-safelight)]/20 px-3 py-1.5 text-[11px] tracking-[0.12em] text-[#f6b199] uppercase"
              >
                Confirm delete
              </button>
              <button
                type="button"
                onclick={() => (confirmDelete = false)}
                class="font-mono-dk min-h-[40px] cursor-pointer px-1 text-[11px] text-[var(--dk-muted)] underline"
              >
                Cancel
              </button>
            </div>
          {/if}
        {/if}
      </div>
    {/if}
  </form>

  <!-- Cast & Creators Credits Section (Edit mode) -->
  {#if mode === 'edit' && liveMovie}
    <section class="mt-6 border-t border-[var(--dk-border)] pt-5">
      <h3 class="font-mono-dk text-[11px] tracking-[0.16em] text-[var(--dk-muted)] uppercase">
        Cast &amp; Creators Credits ({liveMovie.credits.length})
      </h3>

      <ul class="mt-3 space-y-2">
        {#each liveMovie.credits as credit (credit.id)}
          <li
            class="flex items-center justify-between gap-2 rounded-[2px] border border-[var(--dk-border)] bg-[var(--dk-base)]/60 px-3 py-2"
          >
            <div class="min-w-0">
              <div class="truncate text-sm text-[var(--dk-cream)]">
                {credit.person.name}
                {#if credit.person.archived}
                  <span
                    class="font-mono-dk ml-1 text-[10px] tracking-[0.08em] text-[var(--dk-muted)] uppercase"
                  >
                    (Archived)
                  </span>
                {/if}
                {#if credit.characterName}
                  <span class="italic text-[var(--dk-muted)]"> — {credit.characterName}</span>
                {/if}
              </div>
              <div class="font-mono-dk mt-0.5 text-[11px] tracking-[0.08em] text-[var(--dk-amber)]">
                {formatRoleShort(credit.role)} &middot; {formatRoleLabel(credit.role)}
              </div>
            </div>
            {#if store.canEdit}
              <button
                type="button"
                disabled={creditBusy}
                onclick={() => void handleRemoveCredit(credit.id)}
                aria-label={`Remove ${credit.person.name}`}
                class="flex h-9 w-9 cursor-pointer items-center justify-center rounded-[2px] text-[var(--dk-muted)] hover:text-[var(--dk-safelight)] disabled:opacity-40"
              >
                <Icon name="x" size={14} />
              </button>
            {/if}
          </li>
        {:else}
          <li class="font-mono-dk text-xs text-[var(--dk-muted)]">
            No cast or creators linked yet.
          </li>
        {/each}
      </ul>

      {#if store.canEdit}
        <form
          onsubmit={handleAddCredit}
          class="mt-4 space-y-2.5 rounded-[3px] border border-[var(--dk-border)] bg-[var(--dk-base)]/40 p-3"
        >
          <div class="font-mono-dk text-[11px] tracking-[0.12em] text-[var(--dk-muted)] uppercase">
            Link cast or creator (multi-role supported)
          </div>
          <input
            type="text"
            bind:value={talentFilter}
            placeholder="Filter talent directory…"
            aria-label="Filter talent for credit"
            class="w-full rounded-[2px] border border-[var(--dk-border)] bg-[var(--dk-surface)] px-2.5 py-2 text-xs text-[var(--dk-cream)] placeholder:text-[var(--dk-muted)] focus:border-[var(--dk-amber)] focus:outline-none"
          />
          <div class="grid grid-cols-1 gap-2 sm:grid-cols-2">
            <select
              bind:value={creditPersonId}
              aria-label="Choose person"
              disabled={filteredPeople.length === 0}
              class="min-h-[38px] rounded-[2px] border border-[var(--dk-border)] bg-[var(--dk-surface)] px-2.5 py-1.5 text-xs text-[var(--dk-cream)]"
            >
              {#if filteredPeople.length === 0}
                <option value=""
                  >{talentSearching ? 'Searching talent…' : 'No matching talent'}</option
                >
              {:else}
                {#each filteredPeople as p (p.id)}
                  <option value={p.id}>{p.name}</option>
                {/each}
              {/if}
            </select>
            <select
              bind:value={creditRole}
              aria-label="Choose role"
              class="min-h-[38px] rounded-[2px] border border-[var(--dk-border)] bg-[var(--dk-surface)] px-2.5 py-1.5 text-xs text-[var(--dk-cream)]"
            >
              {#each CREDIT_ROLES as role (role)}
                <option value={role}>{formatRoleLabel(role)}</option>
              {/each}
            </select>
          </div>
          <div class="flex gap-2">
            <input
              type="text"
              bind:value={creditCharacter}
              placeholder="Character name (optional, for cast)"
              class="flex-1 rounded-[2px] border border-[var(--dk-border)] bg-[var(--dk-surface)] px-2.5 py-2 text-xs text-[var(--dk-cream)]"
            />
            <button
              type="submit"
              disabled={!canSubmitCredit}
              class="font-mono-dk min-h-[38px] cursor-pointer rounded-[2px] border border-[var(--dk-amber)]/60 px-3.5 py-1.5 text-[11px] tracking-[0.12em] text-[var(--dk-amber)] uppercase hover:bg-[var(--dk-amber)]/15 disabled:opacity-40"
            >
              + Link
            </button>
          </div>
        </form>
      {/if}
    </section>
  {/if}
</Dialog>
