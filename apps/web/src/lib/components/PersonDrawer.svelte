<script lang="ts">
  import type { CatalogStore } from '$lib/stores/catalog.svelte';
  import type { Person, PersonDiscipline } from '$lib/types';
  import { PERSON_LIMITS, toTrimmedString, validatePersonDraft } from '$lib/validation';
  import Dialog from './Dialog.svelte';
  import Icon from './icons/Icon.svelte';

  let {
    store,
    person,
    mode = 'edit',
    onClose,
    onOpenAuth,
  }: {
    store: CatalogStore;
    person: Person | null;
    mode?: 'create' | 'edit';
    onClose: () => void;
    onOpenAuth: () => void;
  } = $props();

  let name = $state('');
  let biography = $state('');
  let birthYearText = $state<string | number | null>('');
  let disciplines = $state<PersonDiscipline[]>(['CAST']);
  let expectedVersion = $state(1);
  let saving = $state(false);
  let errorMessage = $state<string | null>(null);

  $effect(() => {
    if (mode === 'edit' && person) {
      name = person.name;
      biography = person.biography;
      birthYearText = person.birthYear != null ? String(person.birthYear) : '';
      disciplines = [...person.disciplines];
      expectedVersion = person.version;
    } else {
      name = '';
      biography = '';
      birthYearText = '';
      disciplines = ['CAST'];
      expectedVersion = 1;
    }
    errorMessage = null;
  });

  function toggleDiscipline(d: PersonDiscipline) {
    if (disciplines.includes(d)) {
      disciplines = disciplines.filter((x) => x !== d);
    } else {
      disciplines = [...disciplines, d];
    }
  }

  async function handleSave(e: SubmitEvent) {
    e.preventDefault();
    if (!store.canEdit) {
      onOpenAuth();
      return;
    }
    const errors = validatePersonDraft({
      name,
      biography,
      birthYear: birthYearText,
      disciplines,
    });
    const firstErr = Object.values(errors)[0];
    if (firstErr) {
      errorMessage = firstErr;
      return;
    }
    const normalizedBirth = toTrimmedString(birthYearText);
    const birthYear = normalizedBirth ? Number(normalizedBirth) : null;

    saving = true;
    errorMessage = null;
    try {
      if (mode === 'create') {
        await store.createPerson({
          name: name.trim(),
          biography: biography.trim(),
          birthYear,
          disciplines,
        });
      } else if (person) {
        await store.updatePerson(person.id, {
          name: name.trim(),
          biography: biography.trim(),
          birthYear,
          disciplines,
          expectedVersion,
        });
      }
      onClose();
    } catch (err) {
      errorMessage = err instanceof Error ? err.message : 'Unable to save person.';
    } finally {
      saving = false;
    }
  }
</script>

<Dialog
  variant="modal"
  label={mode === 'create' ? 'Add cast or creator' : `Edit ${person?.name ?? 'person'}`}
  {onClose}
>
  <div class="flex items-start justify-between border-b border-[var(--dk-border)] pb-3">
    <div>
      <div class="font-mono-dk text-[11px] tracking-[0.18em] text-[var(--dk-safelight)] uppercase">
        {mode === 'create' ? 'Talent Profile' : `Profile · Rev v${person?.version ?? 1}`}
      </div>
      <h2 class="font-display-dk mt-1 text-2xl italic text-[var(--dk-cream)]">
        {mode === 'create' ? 'Add Cast or Creator' : person?.name}
      </h2>
    </div>
    <button
      type="button"
      onclick={onClose}
      aria-label="Close modal"
      class="flex h-10 w-10 cursor-pointer items-center justify-center rounded-[2px] border border-[var(--dk-border)] text-[var(--dk-muted)] hover:text-[var(--dk-cream)] sm:h-8 sm:w-8"
    >
      <Icon name="x" size={16} />
    </button>
  </div>

  {#if errorMessage}
    <div
      class="font-mono-dk mt-3 rounded-[2px] border border-[var(--dk-safelight)]/60 bg-[var(--dk-safelight)]/10 px-3 py-2 text-xs text-[#f6b199]"
      role="alert"
    >
      {errorMessage}
    </div>
  {/if}

  <form onsubmit={handleSave} novalidate class="mt-4 space-y-3.5">
    <label class="block">
      <span class="font-mono-dk text-[11px] tracking-[0.12em] text-[var(--dk-muted)] uppercase">
        Full name *
      </span>
      <input
        type="text"
        bind:value={name}
        required
        maxlength={PERSON_LIMITS.NAME_MAX}
        placeholder="e.g. Clara Vance"
        class="mt-1 w-full rounded-[2px] border border-[var(--dk-border)] bg-[var(--dk-base)] px-3 py-2 text-sm text-[var(--dk-cream)] focus:border-[var(--dk-amber)] focus:outline-none"
      />
    </label>

    <label class="block">
      <span class="font-mono-dk text-[11px] tracking-[0.12em] text-[var(--dk-muted)] uppercase">
        Birth year
      </span>
      <input
        type="number"
        bind:value={birthYearText}
        min={PERSON_LIMITS.BIRTH_YEAR_MIN}
        max={PERSON_LIMITS.BIRTH_YEAR_MAX}
        placeholder="1978"
        class="font-mono-dk tabular-nums-dk mt-1 w-full rounded-[2px] border border-[var(--dk-border)] bg-[var(--dk-base)] px-3 py-2 text-sm text-[var(--dk-cream)] focus:border-[var(--dk-amber)] focus:outline-none"
      />
    </label>

    <div>
      <span class="font-mono-dk text-[11px] tracking-[0.12em] text-[var(--dk-muted)] uppercase">
        Disciplines (select one or more) *
      </span>
      <div class="mt-2 flex flex-wrap gap-1.5">
        {#each ['CAST', 'CREATOR'] as PersonDiscipline[] as d (d)}
          <button
            type="button"
            aria-pressed={disciplines.includes(d)}
            onclick={() => toggleDiscipline(d)}
            class={`font-mono-dk min-h-[38px] cursor-pointer rounded-[2px] border px-3 py-1 text-[11px] tracking-[0.06em] uppercase transition-colors sm:min-h-[32px] ${
              disciplines.includes(d)
                ? 'border-[var(--dk-safelight)] bg-[var(--dk-safelight)]/25 text-[var(--dk-cream)]'
                : 'border-[var(--dk-border)] text-[var(--dk-muted)] hover:border-[var(--dk-border-strong)]'
            }`}
          >
            {d === 'CAST' ? 'Cast' : 'Creator'}
          </button>
        {/each}
      </div>
    </div>

    <label class="block">
      <span class="font-mono-dk text-[11px] tracking-[0.12em] text-[var(--dk-muted)] uppercase">
        Biography
      </span>
      <textarea
        bind:value={biography}
        rows={3}
        maxlength={PERSON_LIMITS.BIOGRAPHY_MAX}
        placeholder="Short biography…"
        class="mt-1 w-full rounded-[2px] border border-[var(--dk-border)] bg-[var(--dk-base)] px-3 py-2 text-sm text-[var(--dk-cream)] focus:border-[var(--dk-amber)] focus:outline-none"
      ></textarea>
    </label>

    <div class="flex justify-end gap-2 pt-2">
      <button
        type="button"
        onclick={onClose}
        class="font-mono-dk min-h-[40px] cursor-pointer rounded-[2px] border border-[var(--dk-border)] px-3.5 py-2 text-[11px] tracking-[0.14em] text-[var(--dk-muted)] uppercase hover:text-[var(--dk-cream)]"
      >
        Cancel
      </button>
      <button
        type="submit"
        disabled={saving}
        class="font-mono-dk min-h-[40px] cursor-pointer rounded-[2px] bg-[var(--dk-safelight-btn)] px-4 py-2 text-[11px] tracking-[0.14em] text-[var(--dk-cream)] uppercase hover:bg-[var(--dk-safelight)] disabled:opacity-50"
      >
        {saving ? 'Saving…' : mode === 'create' ? 'Create person' : 'Save profile'}
      </button>
    </div>
  </form>
</Dialog>
