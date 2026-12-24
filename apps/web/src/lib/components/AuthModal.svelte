<script lang="ts">
  import type { CatalogStore } from '$lib/stores/catalog.svelte';
  import { AUTH_LIMITS } from '$lib/validation';
  import Dialog from './Dialog.svelte';
  import Icon from './icons/Icon.svelte';

  let {
    store,
    onClose,
  }: {
    store: CatalogStore;
    onClose: () => void;
  } = $props();

  let mode = $state<'login' | 'register'>('login');
  let email = $state('curator@cinevault.club');
  let displayName = $state('');
  let password = $state('cinevault123');
  let submitting = $state(false);
  let error = $state<string | null>(null);

  const DEMO_ACCOUNTS = [
    { role: 'VIEWER', email: 'viewer@cinevault.club', note: 'Browse & Watchlist' },
    { role: 'CURATOR', email: 'curator@cinevault.club', note: 'Create, Edit & Upload' },
    { role: 'ADMIN', email: 'admin@cinevault.club', note: 'Full CRUD & Delete' },
  ];

  async function submitForm(e: SubmitEvent) {
    e.preventDefault();
    error = null;
    submitting = true;
    try {
      if (mode === 'login') {
        await store.login(email.trim(), password);
      } else {
        const pwBytes = new TextEncoder().encode(password).length;
        if (pwBytes > AUTH_LIMITS.PASSWORD_MAX_BYTES) {
          error = 'Password must be 72 bytes or fewer.';
          return;
        }
        await store.register(email.trim(), displayName.trim(), password);
      }
      onClose();
    } catch (err) {
      error = err instanceof Error ? err.message : 'Authentication failed.';
    } finally {
      submitting = false;
    }
  }

  async function quickLogin(demoEmail: string) {
    email = demoEmail;
    password = 'cinevault123';
    mode = 'login';
    error = null;
    submitting = true;
    try {
      await store.login(demoEmail, 'cinevault123');
      onClose();
    } catch (err) {
      error = err instanceof Error ? err.message : 'Sign-in failed.';
    } finally {
      submitting = false;
    }
  }
</script>

<Dialog variant="modal" label="Sign in to CineVault" {onClose}>
  <div class="flex items-start justify-between border-b border-[var(--dk-border)] pb-3">
    <div>
      <div class="font-mono-dk text-[11px] tracking-[0.18em] text-[var(--dk-safelight)] uppercase">
        Account Access &middot; RBAC
      </div>
      <h2 class="font-display-dk mt-1 text-2xl italic text-[var(--dk-cream)]">
        {mode === 'login' ? 'Sign In' : 'Create Account'}
      </h2>
    </div>
    <button
      type="button"
      onclick={onClose}
      aria-label="Close sign-in dialog"
      class="flex h-10 w-10 cursor-pointer items-center justify-center rounded-[2px] border border-[var(--dk-border)] text-[var(--dk-muted)] hover:text-[var(--dk-cream)] sm:h-8 sm:w-8"
    >
      <Icon name="x" size={16} />
    </button>
  </div>

  <!-- 1-click Demo Accounts -->
  <div class="mt-4">
    <div class="font-mono-dk text-[11px] tracking-[0.12em] text-[var(--dk-muted)] uppercase">
      Quick demo login (password: cinevault123)
    </div>
    <div class="mt-2 grid grid-cols-3 gap-2">
      {#each DEMO_ACCOUNTS as acct (acct.role)}
        <button
          type="button"
          disabled={submitting}
          onclick={() => void quickLogin(acct.email)}
          data-testid={`demo-login-${acct.role.toLowerCase()}`}
          class="font-mono-dk cursor-pointer rounded-[2px] border border-[var(--dk-border-strong)] bg-[var(--dk-base)] px-2 py-2 text-left transition-colors hover:border-[var(--dk-amber)] disabled:opacity-50"
        >
          <div class="text-[11px] font-semibold tracking-[0.08em] text-[var(--dk-amber)]">
            {acct.role}
          </div>
          <div class="mt-0.5 text-[10px] text-[var(--dk-muted)]">{acct.note}</div>
        </button>
      {/each}
    </div>
  </div>

  {#if error}
    <div
      class="font-mono-dk mt-4 rounded-[2px] border border-[var(--dk-safelight)]/60 bg-[var(--dk-safelight)]/10 px-3 py-2 text-xs text-[#f6b199]"
      role="alert"
    >
      {error}
    </div>
  {/if}

  <form onsubmit={submitForm} class="mt-4 space-y-3 border-t border-[var(--dk-border)] pt-4">
    {#if mode === 'register'}
      <label class="block">
        <span class="font-mono-dk text-[11px] tracking-[0.12em] text-[var(--dk-muted)] uppercase">
          Display Name
        </span>
        <input
          type="text"
          bind:value={displayName}
          required
          minlength={AUTH_LIMITS.DISPLAY_NAME_MIN}
          maxlength={AUTH_LIMITS.DISPLAY_NAME_MAX}
          placeholder="Your name"
          class="mt-1 w-full rounded-[2px] border border-[var(--dk-border)] bg-[var(--dk-base)] px-3 py-2 text-sm text-[var(--dk-cream)] focus:border-[var(--dk-amber)] focus:outline-none"
        />
      </label>
    {/if}

    <label class="block">
      <span class="font-mono-dk text-[11px] tracking-[0.12em] text-[var(--dk-muted)] uppercase">
        Email
      </span>
      <input
        type="email"
        bind:value={email}
        required
        class="mt-1 w-full rounded-[2px] border border-[var(--dk-border)] bg-[var(--dk-base)] px-3 py-2 text-sm text-[var(--dk-cream)] focus:border-[var(--dk-amber)] focus:outline-none"
      />
    </label>

    <label class="block">
      <span class="font-mono-dk text-[11px] tracking-[0.12em] text-[var(--dk-muted)] uppercase">
        Password
      </span>
      <input
        type="password"
        bind:value={password}
        required
        minlength={AUTH_LIMITS.PASSWORD_MIN}
        maxlength={AUTH_LIMITS.PASSWORD_MAX_BYTES}
        class="mt-1 w-full rounded-[2px] border border-[var(--dk-border)] bg-[var(--dk-base)] px-3 py-2 text-sm text-[var(--dk-cream)] focus:border-[var(--dk-amber)] focus:outline-none"
      />
    </label>

    <div class="flex items-center justify-between pt-2">
      <button
        type="button"
        onclick={() => {
          mode = mode === 'login' ? 'register' : 'login';
          error = null;
        }}
        class="font-mono-dk cursor-pointer text-[11px] text-[var(--dk-muted)] underline hover:text-[var(--dk-cream)]"
      >
        {mode === 'login' ? 'Need an account? Register' : 'Have an account? Sign in'}
      </button>

      <button
        type="submit"
        disabled={submitting}
        class="font-mono-dk min-h-[40px] cursor-pointer rounded-[2px] bg-[var(--dk-safelight-btn)] px-4 py-2 text-[11px] tracking-[0.14em] text-[var(--dk-cream)] uppercase hover:bg-[var(--dk-safelight)] disabled:opacity-50"
      >
        {submitting ? 'Authenticating…' : mode === 'login' ? 'Sign In' : 'Create Account'}
      </button>
    </div>
  </form>
</Dialog>
