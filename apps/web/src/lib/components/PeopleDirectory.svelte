<script lang="ts">
  import { formatRoleShort } from '$lib/formatters';
  import type { FilmographyEntry, Person, PersonDiscipline } from '$lib/types';
  import Icon from './icons/Icon.svelte';

  const DISCIPLINE_FILTERS: { label: string; value: PersonDiscipline | '' }[] = [
    { label: 'All Talent', value: '' },
    { label: 'Cast', value: 'CAST' },
    { label: 'Creators', value: 'CREATOR' },
  ];

  let {
    people,
    loading = false,
    hasMore = false,
    canEdit = false,
    canDelete = false,
    deletingPersonId = null,
    disciplineFilter = '',
    referencedDeletePrompt = null,
    onDisciplineFilterChange,
    onEdit,
    onDelete,
    onForceDelete,
    onCancelForceDelete,
    onOpenMovie,
    onLoadMore,
  }: {
    people: Person[];
    loading?: boolean;
    hasMore?: boolean;
    canEdit?: boolean;
    canDelete?: boolean;
    deletingPersonId?: string | null;
    disciplineFilter: PersonDiscipline | '';
    referencedDeletePrompt?: {
      person: Person;
      movieCount: number;
      movieTitles: string[];
    } | null;
    onDisciplineFilterChange: (value: PersonDiscipline | '') => void;
    onEdit: (person: Person) => void;
    onDelete: (person: Person) => void;
    onForceDelete: (person: Person) => void;
    onCancelForceDelete: () => void;
    onOpenMovie: (movieId: string) => void;
    onLoadMore?: () => void;
  } = $props();

  let confirmDeleteId = $state<string | null>(null);

  function groupFilmography(entries: FilmographyEntry[] | undefined) {
    const byMovie: Record<
      string,
      { movieId: string; title: string; releaseYear: number; roles: string[] }
    > = {};
    for (const entry of entries ?? []) {
      const roleShort = formatRoleShort(entry.role);
      const existing = byMovie[entry.movieId];
      if (existing) {
        if (!existing.roles.includes(roleShort)) existing.roles.push(roleShort);
      } else {
        byMovie[entry.movieId] = {
          movieId: entry.movieId,
          title: entry.movieTitle,
          releaseYear: entry.releaseYear,
          roles: [roleShort],
        };
      }
    }
    return Object.values(byMovie);
  }

  let enrichedPeople = $derived(
    people.map((person) => ({
      person,
      groupedFilms: groupFilmography(person.filmography),
    })),
  );
</script>

<section aria-label="Cast and creators directory" class="space-y-4">
  <div class="flex flex-wrap items-center gap-2">
    {#each DISCIPLINE_FILTERS as item (item.label)}
      <button
        type="button"
        aria-pressed={disciplineFilter === item.value}
        onclick={() => onDisciplineFilterChange(item.value)}
        class={`font-mono-dk min-h-[40px] cursor-pointer rounded-full border px-3.5 py-1.5 text-[11px] tracking-[0.06em] transition-colors sm:min-h-[34px] ${
          disciplineFilter === item.value
            ? 'border-[var(--dk-cream)] bg-[var(--dk-cream)] text-[var(--dk-bg)]'
            : 'border-[var(--dk-border)] text-[var(--dk-cream-soft)] hover:border-[var(--dk-border-strong)]'
        }`}
      >
        {item.label}
      </button>
    {/each}
  </div>

  {#if referencedDeletePrompt && canDelete}
    <div
      class="rounded-[4px] border border-[var(--dk-safelight)]/70 bg-[rgba(217,93,57,0.12)] p-4"
      role="alert"
    >
      <div class="font-mono-dk text-xs text-[#f6b199]">
        <strong>{referencedDeletePrompt.person.name}</strong> is still credited in
        {referencedDeletePrompt.movieCount} film(s):
        {referencedDeletePrompt.movieTitles.join(', ')}.
      </div>
      <div class="mt-3 flex flex-wrap items-center gap-2">
        <button
          type="button"
          onclick={() => onForceDelete(referencedDeletePrompt.person)}
          class="font-mono-dk min-h-[40px] cursor-pointer rounded-[2px] bg-[var(--dk-safelight-btn)] px-3.5 py-2 text-[11px] tracking-[0.12em] text-[var(--dk-cream)] uppercase hover:bg-[var(--dk-safelight)] sm:min-h-[34px]"
        >
          Unlink credits &amp; archive
        </button>
        <button
          type="button"
          onclick={onCancelForceDelete}
          class="font-mono-dk min-h-[40px] cursor-pointer rounded-[2px] border border-[var(--dk-border)] px-3.5 py-2 text-[11px] tracking-[0.12em] text-[var(--dk-cream-soft)] uppercase sm:min-h-[34px]"
        >
          Keep person
        </button>
      </div>
    </div>
  {/if}

  {#if loading && people.length === 0}
    <div class="grid grid-cols-1 gap-3 md:grid-cols-2">
      {#each [1, 2, 3, 4] as slot (slot)}
        <div class="dk-skeleton h-36 rounded-[4px]"></div>
      {/each}
    </div>
  {:else if people.length === 0}
    <div
      class="rounded-[4px] border border-[var(--dk-border)] bg-[var(--dk-base)]/60 py-14 text-center"
    >
      <p class="font-display-dk text-xl italic text-[var(--dk-cream)]">
        No cast or creators found.
      </p>
      <p class="font-mono-dk mt-1.5 text-xs text-[var(--dk-muted)]">
        Add a director, actor, writer, or cinematographer to begin linking credits.
      </p>
    </div>
  {:else}
    <div class="grid grid-cols-1 gap-3.5 md:grid-cols-2">
      {#each enrichedPeople as { person, groupedFilms } (person.id)}
        <article
          class="flex flex-col justify-between rounded-[4px] border border-[var(--dk-border)] bg-[var(--dk-base)]/75 p-4 transition-colors hover:border-[var(--dk-border-strong)]"
          data-testid={`person-card-${person.id}`}
        >
          <div>
            <div class="flex items-start justify-between gap-3">
              <div>
                <h3 class="font-display-dk text-xl italic text-[var(--dk-cream)]">
                  {person.name}
                </h3>
                {#if person.birthYear}
                  <div
                    class="font-mono-dk tabular-nums-dk mt-0.5 text-[11px] text-[var(--dk-muted)]"
                  >
                    b. {person.birthYear}
                  </div>
                {/if}
              </div>

              {#if canEdit || canDelete}
                <div class="flex items-center gap-1.5">
                  {#if confirmDeleteId === person.id && canDelete}
                    <button
                      type="button"
                      disabled={deletingPersonId === person.id}
                      onclick={() => {
                        confirmDeleteId = null;
                        onDelete(person);
                      }}
                      class="font-mono-dk min-h-[40px] cursor-pointer rounded-[2px] border border-[var(--dk-safelight)] bg-[var(--dk-safelight)]/20 px-2.5 py-1 text-[11px] tracking-[0.08em] text-[#f6b199] uppercase disabled:opacity-40 sm:min-h-[32px]"
                    >
                      {deletingPersonId === person.id ? 'Archiving…' : 'Confirm'}
                    </button>
                    <button
                      type="button"
                      onclick={() => (confirmDeleteId = null)}
                      class="font-mono-dk min-h-[40px] cursor-pointer px-2 text-[11px] text-[var(--dk-muted)] underline sm:min-h-[32px]"
                    >
                      Cancel
                    </button>
                  {:else}
                    {#if canEdit}
                      <button
                        type="button"
                        onclick={() => onEdit(person)}
                        aria-label={`Edit ${person.name}`}
                        class="flex h-10 w-10 cursor-pointer items-center justify-center rounded-[2px] border border-[var(--dk-border)] text-[var(--dk-cream-soft)] hover:border-[var(--dk-amber)] hover:text-[var(--dk-amber)] sm:h-8 sm:w-8"
                      >
                        <Icon name="edit" size={14} />
                      </button>
                    {/if}
                    {#if canDelete}
                      <button
                        type="button"
                        disabled={deletingPersonId === person.id}
                        onclick={() => (confirmDeleteId = person.id)}
                        aria-label={`Delete ${person.name}`}
                        class="flex h-10 w-10 cursor-pointer items-center justify-center rounded-[2px] border border-[var(--dk-border)] text-[var(--dk-muted)] hover:border-[var(--dk-safelight)] hover:text-[var(--dk-safelight)] disabled:opacity-40 sm:h-8 sm:w-8"
                      >
                        <Icon name="trash" size={14} />
                      </button>
                    {/if}
                  {/if}
                </div>
              {/if}
            </div>

            <div class="font-mono-dk mt-2.5 flex flex-wrap gap-1.5">
              {#each person.disciplines as discipline (discipline)}
                <span
                  class={`rounded-[2px] border px-2 py-0.5 text-[11px] tracking-[0.04em] ${
                    discipline === 'CREATOR'
                      ? 'border-[var(--dk-safelight)]/65 text-[#f2a487]'
                      : 'border-[var(--dk-border)] text-[var(--dk-cream-soft)]'
                  }`}
                >
                  {discipline === 'CREATOR' ? 'Creator' : 'Cast'}
                </span>
              {/each}
            </div>

            {#if person.biography}
              <p class="mt-3 text-sm leading-relaxed text-[var(--dk-cream-soft)]/90">
                {person.biography}
              </p>
            {/if}
          </div>

          <div class="mt-4 border-t border-[var(--dk-border)] pt-3">
            <div
              class="font-mono-dk text-[11px] tracking-[0.14em] text-[var(--dk-muted)] uppercase"
            >
              Filmography ({groupedFilms.length})
            </div>
            {#if groupedFilms.length > 0}
              <div class="mt-2 flex flex-wrap gap-1.5">
                {#each groupedFilms as entry (entry.movieId)}
                  <button
                    type="button"
                    onclick={() => onOpenMovie(entry.movieId)}
                    class="font-mono-dk tabular-nums-dk min-h-[36px] cursor-pointer rounded-[2px] border border-[var(--dk-border)] bg-[var(--dk-surface)] px-2.5 py-1 text-[11px] text-[var(--dk-cream)] hover:border-[var(--dk-amber)] hover:text-[var(--dk-amber)] sm:min-h-[30px]"
                  >
                    {entry.title} ({entry.releaseYear}) &middot; {entry.roles.join(', ')}
                  </button>
                {/each}
              </div>
            {:else}
              <p class="font-mono-dk mt-1.5 text-[11px] text-[var(--dk-muted)]">
                No film credits linked yet.
              </p>
            {/if}
          </div>
        </article>
      {/each}
    </div>

    {#if hasMore && onLoadMore}
      <div class="mt-4 flex justify-center">
        <button
          type="button"
          disabled={loading}
          onclick={onLoadMore}
          class="font-mono-dk min-h-[42px] cursor-pointer rounded-[2px] border border-[var(--dk-border-strong)] px-4 py-2 text-[11px] tracking-[0.14em] text-[var(--dk-cream)] uppercase hover:border-[var(--dk-amber)] hover:text-[var(--dk-amber)] disabled:opacity-50"
        >
          {loading ? 'Loading more talent…' : 'Load more talent'}
        </button>
      </div>
    {/if}
  {/if}
</section>
