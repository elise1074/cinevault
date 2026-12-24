<script lang="ts">
  import { formatBytes, formatEta, formatSpeed } from '$lib/formatters';
  import type { CatalogStore } from '$lib/stores/catalog.svelte';
  import type { UploadTask } from '$lib/types';

  let { store }: { store: CatalogStore } = $props();

  let latestUpload = $derived<UploadTask | null>(
    store.uploads.find((u) => u.stage === 'UPLOADING' || u.stage === 'PROCESSING') ??
      store.uploads[0] ??
      null,
  );

  function statusLabel(task: UploadTask): string {
    switch (task.stage) {
      case 'UPLOADING':
        return 'Uploading directly to S3 object storage';
      case 'PROCESSING':
        return 'Processing · validating & generating thumbnail';
      case 'COMPLETED':
        return 'Uploaded · artwork verified & cached';
      case 'CANCELLED':
        return 'Upload cancelled';
      case 'FAILED':
        return 'Upload failed';
    }
  }

  function handleRetry(task: UploadTask) {
    const target = store.findMovie(task.movieId);
    if (!target) return;
    store.dismissUpload(task.id);
    store.startArtworkUpload(target, task.file);
  }
</script>

{#if latestUpload}
  <div
    class="fixed bottom-4 left-4 z-[60] w-[min(calc(100vw-2rem),460px)] rounded-[4px] bg-[var(--dk-base)]/95 shadow-2xl backdrop-blur-sm"
  >
    <aside
      class="grid grid-cols-[minmax(0,1fr)_auto] items-center gap-x-4 gap-y-2.5 rounded-[4px] border border-[var(--dk-border)] bg-gradient-to-b from-[rgba(217,93,57,0.12)] to-[rgba(217,93,57,0.02)] px-4 py-3.5"
      aria-label="Artwork upload progress"
      data-testid="upload-dock"
    >
      <div>
        <div
          class="font-mono-dk flex items-center gap-2 text-[10px] tracking-[0.18em] text-[var(--dk-safelight)] uppercase"
          aria-live="polite"
        >
          {#if latestUpload.stage === 'UPLOADING' || latestUpload.stage === 'PROCESSING'}
            <span class="dk-safelight-dot"></span>
          {/if}
          <span>{statusLabel(latestUpload)}</span>
        </div>
        <div class="mt-1 break-words text-sm text-[var(--dk-cream)]">
          {latestUpload.fileName} &rarr;
          <em class="text-[var(--dk-amber)]">{latestUpload.movieTitle}</em>
        </div>
        {#if latestUpload.error}
          <p class="font-mono-dk mt-1 text-xs text-[#f2a487]">{latestUpload.error}</p>
        {/if}
      </div>

      <div class="font-display-dk tabular-nums-dk text-4xl leading-none text-[var(--dk-cream)]">
        {latestUpload.progress}<span class="text-lg text-[var(--dk-muted)]">%</span>
      </div>

      <div
        class="dk-sprocket-bar col-span-2"
        role="progressbar"
        aria-valuemin={0}
        aria-valuemax={100}
        aria-valuenow={latestUpload.progress}
        aria-label="Artwork upload progress"
      >
        <div class="dk-sprocket-bar-fill" style:width={`${latestUpload.progress}%`}></div>
      </div>

      <div class="font-mono-dk tabular-nums-dk text-[11px] text-[var(--dk-cream-soft)]">
        {formatBytes(latestUpload.loadedBytes)} / {formatBytes(latestUpload.totalBytes)}
        {#if latestUpload.stage === 'UPLOADING' && latestUpload.bytesPerSecond > 0}
          <span class="text-[var(--dk-muted)]">
            &middot; {formatSpeed(latestUpload.bytesPerSecond)} &middot; {formatEta(
              latestUpload.totalBytes - latestUpload.loadedBytes,
              latestUpload.bytesPerSecond,
            )}
          </span>
        {:else if latestUpload.durationMs}
          <span class="text-[var(--dk-muted)]">&middot; {latestUpload.durationMs} ms</span>
        {/if}
      </div>

      <div class="flex items-center gap-2">
        {#if (latestUpload.stage === 'UPLOADING' || latestUpload.stage === 'PROCESSING') && latestUpload.abort}
          <button
            type="button"
            onclick={() => latestUpload.abort?.()}
            class="font-mono-dk cursor-pointer rounded-[2px] border border-[var(--dk-border-strong)] px-3 py-1.5 text-[10.5px] tracking-[0.16em] text-[var(--dk-cream)] uppercase transition-colors hover:border-[var(--dk-safelight)] hover:text-[var(--dk-safelight)]"
          >
            Cancel
          </button>
        {:else if latestUpload.stage === 'FAILED' || latestUpload.stage === 'CANCELLED'}
          <button
            type="button"
            onclick={() => handleRetry(latestUpload)}
            class="font-mono-dk cursor-pointer rounded-[2px] border border-[var(--dk-amber)]/60 px-3 py-1.5 text-[10.5px] tracking-[0.16em] text-[var(--dk-amber)] uppercase transition-colors hover:bg-[var(--dk-amber)]/10"
          >
            Retry
          </button>
          <button
            type="button"
            onclick={() => store.dismissUpload(latestUpload.id)}
            class="font-mono-dk cursor-pointer rounded-[2px] border border-[var(--dk-border)] px-2.5 py-1.5 text-[10.5px] tracking-[0.14em] text-[var(--dk-muted)] uppercase hover:text-[var(--dk-cream)]"
          >
            Dismiss
          </button>
        {:else}
          <button
            type="button"
            onclick={() => store.dismissUpload(latestUpload.id)}
            class="font-mono-dk cursor-pointer rounded-[2px] border border-[var(--dk-border)] px-3 py-1.5 text-[10.5px] tracking-[0.14em] text-[var(--dk-cream-soft)] uppercase hover:border-[var(--dk-cream)]"
          >
            Done
          </button>
        {/if}
      </div>
    </aside>
  </div>
{/if}
