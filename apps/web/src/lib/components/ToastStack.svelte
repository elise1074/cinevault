<script lang="ts">
  import type { CatalogStore } from '$lib/stores/catalog.svelte';
  import Icon from './icons/Icon.svelte';

  let { store }: { store: CatalogStore } = $props();
</script>

<div
  class="pointer-events-none fixed top-5 right-5 z-[70] flex max-w-sm flex-col gap-2"
  aria-live="polite"
  aria-atomic="false"
>
  {#each store.toasts as toast (toast.id)}
    <div
      class={`font-mono-dk pointer-events-auto flex items-center gap-2 rounded-[3px] border px-4 py-2.5 text-xs shadow-xl ${
        toast.tone === 'error'
          ? 'border-[var(--dk-safelight)] bg-[#231411] text-[#f6b199]'
          : 'border-[var(--dk-amber)]/60 bg-[#191714] text-[var(--dk-cream)]'
      }`}
      role={toast.tone === 'error' ? 'alert' : 'status'}
    >
      <Icon
        name={toast.tone === 'error' ? 'alert' : 'check'}
        size={14}
        class={toast.tone === 'error' ? 'text-[var(--dk-safelight)]' : 'text-[var(--dk-amber)]'}
      />
      <span>{toast.message}</span>
    </div>
  {/each}
</div>
