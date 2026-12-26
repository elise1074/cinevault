<script lang="ts">
  import { formatRoleShort, formatShortName } from '$lib/formatters';
  import type { Movie, UploadTask } from '$lib/types';
  import Icon from './icons/Icon.svelte';

  let {
    movies,
    selectedMovieId = null,
    loading = false,
    activeUpload = null,
    emptyTitle = 'No movies match this filter.',
    emptyHint = 'Adjust your search query or add a new movie to the catalog.',
    emptyActionLabel,
    onEmptyAction,
    onSelect,
    onToggleWatchlist,
  }: {
    movies: Movie[];
    selectedMovieId?: string | null;
    loading?: boolean;
    activeUpload?: UploadTask | null;
    emptyTitle?: string;
    emptyHint?: string;
    emptyActionLabel?: string;
    onEmptyAction?: () => void;
    onSelect: (movie: Movie) => void;
    onToggleWatchlist?: (movie: Movie) => void;
  } = $props();

  let enrichedMovies = $derived(
    movies.map((movie, index) => {
      const directorCredit = movie.credits.find((c) => c.role === 'DIRECTOR') ?? null;
      const leadCredit =
        movie.credits.find((c) => c.role === 'ACTOR') ??
        movie.credits.find((c) => c.id !== directorCredit?.id) ??
        null;
      const isUploading =
        activeUpload !== null &&
        activeUpload.movieId === movie.id &&
        (activeUpload.stage === 'UPLOADING' || activeUpload.stage === 'PROCESSING');
      return {
        movie,
        index,
        isSelected: selectedMovieId === movie.id,
        isUploading,
        directorCredit,
        leadCredit,
      };
    }),
  );
</script>

<section
  class="rounded-[4px] bg-[var(--dk-base)] p-3 shadow-[inset_0_0_0_1px_rgba(239,236,228,0.08),0_24px_48px_-24px_#000] sm:p-4"
  aria-label="Movie catalog grid"
>
  {#if loading && movies.length === 0}
    <div class="grid grid-cols-2 gap-3.5 sm:grid-cols-3 lg:grid-cols-4">
      {#each [1, 2, 3, 4] as slot (slot)}
        <div class="space-y-2">
          <div class="dk-skeleton aspect-[4/5] w-full rounded-[2px]"></div>
          <div class="dk-skeleton h-4 w-3/4 rounded-[2px]"></div>
          <div class="dk-skeleton h-3 w-1/2 rounded-[2px]"></div>
        </div>
      {/each}
    </div>
  {:else if movies.length === 0}
    <div class="py-16 text-center">
      <p class="font-display-dk text-xl italic text-[var(--dk-cream)]">
        {emptyTitle}
      </p>
      <p class="font-mono-dk mt-2 text-xs text-[var(--dk-muted)]">
        {emptyHint}
      </p>
      {#if emptyActionLabel && onEmptyAction}
        <button
          type="button"
          onclick={onEmptyAction}
          class="font-mono-dk mt-4 cursor-pointer rounded-[2px] border border-[var(--dk-amber)]/60 px-3.5 py-2 text-[11px] tracking-[0.14em] text-[var(--dk-amber)] uppercase hover:bg-[var(--dk-amber)]/10"
        >
          {emptyActionLabel}
        </button>
      {/if}
    </div>
  {:else}
    <div class="grid grid-cols-2 gap-4 sm:grid-cols-3 lg:grid-cols-4">
      {#each enrichedMovies as { movie, index, isSelected, isUploading, directorCredit, leadCredit } (movie.id)}
        <figure class="group relative m-0">
          {#if onToggleWatchlist}
            <button
              type="button"
              onclick={(e) => {
                e.stopPropagation();
                onToggleWatchlist(movie);
              }}
              aria-label={movie.inWatchlist
                ? `Remove ${movie.title} from watchlist`
                : `Add ${movie.title} to watchlist`}
              aria-pressed={movie.inWatchlist}
              data-testid={`watchlist-btn-${movie.id}`}
              class={`absolute top-2 right-2 z-30 flex h-8 w-8 cursor-pointer items-center justify-center rounded-[2px] border backdrop-blur-xs transition-colors ${
                movie.inWatchlist
                  ? 'border-[var(--dk-safelight)] bg-[var(--dk-safelight-btn)]/90 text-[var(--dk-cream)]'
                  : 'border-[var(--dk-border)] bg-[var(--dk-base)]/75 text-[var(--dk-cream-soft)] opacity-85 hover:border-[var(--dk-amber)] hover:text-[var(--dk-amber)]'
              }`}
            >
              <Icon name="bookmark" size={14} />
            </button>
          {/if}

          <button
            type="button"
            aria-current={isSelected ? 'true' : undefined}
            onclick={() => onSelect(movie)}
            data-testid={`movie-frame-${movie.id}`}
            class="block w-full cursor-pointer rounded-[2px] text-left focus:outline-none focus-visible:ring-2 focus-visible:ring-[var(--dk-safelight)]"
          >
            <div
              class={`relative aspect-[4/5] overflow-hidden rounded-[2px] bg-[#1c1917] transition-shadow ${
                isSelected ? 'ring-2 ring-[var(--dk-safelight)]' : ''
              }`}
              style:box-shadow="inset 0 0 0 1px rgba(239, 236, 228, 0.1)"
            >
              {#if movie.artwork?.thumbnailUrl}
                <img
                  src={movie.artwork.thumbnailUrl}
                  alt={`Poster for ${movie.title}`}
                  width="480"
                  height="600"
                  loading={index < 4 ? 'eager' : 'lazy'}
                  fetchpriority={index < 4 ? 'high' : 'auto'}
                  decoding="async"
                  class="h-full w-full object-cover transition-transform duration-300 group-hover:scale-[1.03]"
                />
              {:else}
                <div
                  class="flex h-full w-full flex-col items-center justify-center p-4 text-center"
                >
                  <span
                    class="font-mono-dk text-[11px] tracking-[0.14em] text-[var(--dk-muted)] uppercase"
                  >
                    No artwork
                  </span>
                  <span class="font-display-dk mt-2 text-lg italic text-[var(--dk-cream)]/80">
                    {movie.title}
                  </span>
                </div>
              {/if}

              {#if isUploading && activeUpload}
                <div
                  class="dk-developing-veil z-10"
                  style:height={`${Math.max(8, 100 - activeUpload.progress)}%`}
                ></div>
                <span
                  class="font-mono-dk tabular-nums-dk absolute right-1.5 bottom-1.5 z-20 rounded-[2px] border border-[var(--dk-amber)]/60 bg-[var(--dk-base)]/85 px-1.5 py-0.5 text-[11px] tracking-[0.08em] text-[var(--dk-amber)]"
                >
                  {activeUpload.stage === 'PROCESSING' ? 'PROCESSING' : `${activeUpload.progress}%`}
                </span>
              {/if}
            </div>

            <div class="px-0.5 pt-2.5 pb-1">
              <div class="flex items-baseline justify-between gap-2">
                <div
                  class="truncate text-[15px] leading-tight italic text-[var(--dk-cream)] transition-colors group-hover:text-[var(--dk-amber)]"
                >
                  {movie.title}
                </div>
                {#if movie.rating != null}
                  <span
                    class="font-mono-dk tabular-nums-dk shrink-0 text-[11px] text-[var(--dk-amber)]"
                  >
                    ★ {movie.rating.toFixed(1)}
                  </span>
                {/if}
              </div>
              <div class="font-mono-dk tabular-nums-dk mt-1 text-[11px] text-[var(--dk-muted)]">
                {movie.releaseYear} &middot; {movie.runtimeMinutes} min
              </div>
              <div class="font-mono-dk mt-2 flex flex-wrap gap-1.5">
                {#if directorCredit}
                  <span
                    class="rounded-[2px] border border-[var(--dk-safelight)]/65 px-1.5 py-0.5 text-[11px] tracking-[0.04em] text-[#f2a487]"
                  >
                    {formatRoleShort(directorCredit.role)} &middot; {directorCredit.person.archived
                      ? 'ARCHIVED'
                      : formatShortName(directorCredit.person.name)}
                  </span>
                {/if}
                {#if leadCredit}
                  <span
                    class="rounded-[2px] border border-[var(--dk-cream)]/20 px-1.5 py-0.5 text-[11px] tracking-[0.04em] text-[var(--dk-cream-soft)]"
                  >
                    {formatRoleShort(leadCredit.role)} &middot; {leadCredit.person.archived
                      ? 'ARCHIVED'
                      : formatShortName(leadCredit.person.name)}
                  </span>
                {/if}
              </div>
            </div>
          </button>
        </figure>
      {/each}
    </div>
  {/if}
</section>
