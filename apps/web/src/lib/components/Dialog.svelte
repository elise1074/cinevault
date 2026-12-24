<script module lang="ts">
  const dialogStack: symbol[] = [];
  let savedBodyOverflow: string | null = null;
</script>

<script lang="ts">
  import type { Snippet } from 'svelte';

  const FOCUSABLE_SELECTOR =
    'a[href], button:not([disabled]), textarea:not([disabled]), input:not([disabled]):not([type="hidden"]), select:not([disabled]), [tabindex]:not([tabindex="-1"])';

  let {
    variant = 'modal',
    label,
    onClose,
    children,
  }: {
    variant?: 'modal' | 'drawer';
    label: string;
    onClose: () => void;
    children: Snippet;
  } = $props();

  const dialogId = Symbol('dialog');
  let panelEl = $state<HTMLDivElement | null>(null);

  function isTopmost(): boolean {
    return dialogStack[dialogStack.length - 1] === dialogId;
  }

  function getFocusable(): HTMLElement[] {
    if (!panelEl) return [];
    return Array.from(panelEl.querySelectorAll<HTMLElement>(FOCUSABLE_SELECTOR)).filter(
      (el) => !el.hasAttribute('disabled') && el.offsetParent !== null,
    );
  }

  $effect(() => {
    if (typeof document === 'undefined') return;
    const previouslyFocused = document.activeElement as HTMLElement | null;
    if (dialogStack.length === 0) {
      savedBodyOverflow = document.body.style.overflow;
      document.body.style.overflow = 'hidden';
    }
    dialogStack.push(dialogId);

    queueMicrotask(() => {
      if (!isTopmost()) return;
      const focusables = getFocusable();
      if (focusables.length > 0) {
        focusables[0].focus();
      } else {
        panelEl?.focus();
      }
    });

    return () => {
      const idx = dialogStack.lastIndexOf(dialogId);
      if (idx !== -1) dialogStack.splice(idx, 1);
      if (dialogStack.length === 0 && savedBodyOverflow !== null) {
        document.body.style.overflow = savedBodyOverflow;
        savedBodyOverflow = null;
      }
      if (previouslyFocused && typeof previouslyFocused.focus === 'function') {
        previouslyFocused.focus();
      }
    };
  });

  function handleWindowKeydown(event: KeyboardEvent) {
    if (!isTopmost()) return;
    if (event.key === 'Escape') {
      event.preventDefault();
      onClose();
      return;
    }
    if (event.key === 'Tab' && panelEl) {
      const focusables = getFocusable();
      if (focusables.length === 0) {
        event.preventDefault();
        panelEl.focus();
        return;
      }
      const first = focusables[0];
      const last = focusables[focusables.length - 1];
      const active = document.activeElement as HTMLElement | null;
      if (event.shiftKey) {
        if (!active || active === first || !panelEl.contains(active)) {
          event.preventDefault();
          last.focus();
        }
      } else if (!active || active === last || !panelEl.contains(active)) {
        event.preventDefault();
        first.focus();
      }
    }
  }
</script>

<svelte:window onkeydown={handleWindowKeydown} />

<div
  class={variant === 'drawer'
    ? 'fixed inset-0 z-40 flex justify-end bg-black/70 backdrop-blur-[2px]'
    : 'fixed inset-0 z-50 flex items-center justify-center bg-black/75 p-4 backdrop-blur-[2px]'}
  role="presentation"
  onmousedown={(e) => {
    if (e.target === e.currentTarget) onClose();
  }}
>
  <div
    bind:this={panelEl}
    role="dialog"
    aria-modal="true"
    aria-label={label}
    tabindex="-1"
    class={variant === 'drawer'
      ? 'flex h-full w-full max-w-lg flex-col overflow-y-auto border-l border-[var(--dk-border)] bg-[var(--dk-surface)] p-5 shadow-2xl focus:outline-none sm:p-6'
      : 'max-h-[90vh] w-full max-w-md overflow-y-auto rounded-[4px] border border-[var(--dk-border-strong)] bg-[var(--dk-surface)] p-5 shadow-2xl focus:outline-none'}
  >
    {@render children()}
  </div>
</div>
