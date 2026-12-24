import type {
  Artwork,
  ArtworkUploadJob,
  ArtworkUploadUrlPayload,
  AuthPayload,
  GraphQLErrorItem,
  Movie,
} from '$lib/types';
import {
  CONFIRM_ARTWORK_UPLOAD_MUTATION,
  CREATE_ARTWORK_UPLOAD_URL_MUTATION,
  GET_ARTWORK_UPLOAD_JOB_QUERY,
  GET_MOVIE_QUERY,
  LOGOUT_MUTATION,
  REFRESH_SESSION_MUTATION,
} from './documents';

export class GraphQLRequestError extends Error {
  readonly code: string;
  readonly errors: GraphQLErrorItem[];

  constructor(message: string, code: string, errors: GraphQLErrorItem[] = []) {
    super(message);
    this.name = 'GraphQLRequestError';
    this.code = code;
    this.errors = errors;
  }
}

export interface GraphQLClientOptions {
  endpoint?: string;
  fetchImpl?: typeof globalThis.fetch;
  getToken?: () => string | null;
  onRefreshToken?: (payload: AuthPayload | null) => void;
}

export interface UploadProgressInfo {
  loadedBytes: number;
  totalBytes: number;
  bytesPerSecond: number;
}

const POLL_BACKOFF_MS = [150, 250, 400, 650, 1000, 1500, 2000];
const MAX_POLL_BUDGET_MS = 60_000;

export class CineVaultClient {
  private readonly endpoint: string;
  private readonly fetchImpl: typeof globalThis.fetch;
  private readonly getToken: () => string | null;
  private readonly onRefreshToken?: (payload: AuthPayload | null) => void;
  private refreshInFlight: Promise<string | null> | null = null;
  private sessionGeneration = 0;

  constructor(options: GraphQLClientOptions = {}) {
    this.endpoint = options.endpoint ?? '/graphql';
    this.fetchImpl = options.fetchImpl ?? globalThis.fetch.bind(globalThis);
    this.getToken = options.getToken ?? (() => null);
    this.onRefreshToken = options.onRefreshToken;
  }

  invalidateSession(): void {
    this.sessionGeneration += 1;
    this.refreshInFlight = null;
  }

  async request<T>(
    query: string,
    variables: Record<string, unknown> = {},
    signal?: AbortSignal,
    retried = false,
    skipAuthRefresh = false,
  ): Promise<T> {
    const headers: Record<string, string> = {
      'Content-Type': 'application/json',
    };
    const token = this.getToken();
    if (token) {
      headers.Authorization = `Bearer ${token}`;
    }

    const res = await this.fetchImpl(this.endpoint, {
      method: 'POST',
      headers,
      credentials: 'same-origin',
      body: JSON.stringify({ query, variables }),
      signal,
    });

    if (!res.ok) {
      throw new GraphQLRequestError(`HTTP ${res.status} from GraphQL gateway`, 'HTTP_ERROR');
    }

    const body = (await res.json()) as { data?: T; errors?: GraphQLErrorItem[] };
    const firstError = body.errors?.[0];

    if (
      firstError?.extensions?.code === 'UNAUTHENTICATED' &&
      !retried &&
      !skipAuthRefresh &&
      this.onRefreshToken
    ) {
      const nextToken = await this.refreshAccessToken();
      if (nextToken) {
        return this.request<T>(query, variables, signal, true, skipAuthRefresh);
      }
    }

    if (body.errors && body.errors.length > 0) {
      throw new GraphQLRequestError(
        firstError?.message ?? 'GraphQL request failed',
        firstError?.extensions?.code ?? 'GRAPHQL_ERROR',
        body.errors,
      );
    }

    if (body.data == null) {
      throw new GraphQLRequestError('Empty response from GraphQL gateway', 'EMPTY_RESPONSE');
    }

    return body.data;
  }

  async logout(): Promise<void> {
    await this.fetchImpl(this.endpoint, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      credentials: 'same-origin',
      body: JSON.stringify({ query: LOGOUT_MUTATION }),
    });
  }

  async refreshAccessToken(): Promise<string | null> {
    if (this.refreshInFlight) return this.refreshInFlight;
    const gen = this.sessionGeneration;
    this.refreshInFlight = (async () => {
      try {
        // Call /graphql directly (bypassing request() auto-retry) to prevent single-flight deadlock
        const res = await this.fetchImpl(this.endpoint, {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          credentials: 'same-origin',
          body: JSON.stringify({ query: REFRESH_SESSION_MUTATION }),
        });
        if (gen !== this.sessionGeneration) return null;
        if (!res.ok) {
          this.onRefreshToken?.(null);
          return null;
        }
        const body = (await res.json()) as {
          data?: { refreshSession?: AuthPayload | null };
          errors?: GraphQLErrorItem[];
        };
        if (gen !== this.sessionGeneration) return null;
        const payload = body.data?.refreshSession ?? null;
        if (!payload || (body.errors && body.errors.length > 0)) {
          this.onRefreshToken?.(null);
          return null;
        }
        this.onRefreshToken?.(payload);
        return payload.accessToken;
      } catch {
        return null;
      } finally {
        if (gen === this.sessionGeneration) {
          this.refreshInFlight = null;
        }
      }
    })();
    return this.refreshInFlight;
  }

  uploadMovieArtworkPresigned(
    movieId: string,
    file: File,
    callbacks: {
      onProgress: (pct: number, info?: UploadProgressInfo) => void;
      onStage: (stage: 'UPLOADING' | 'PROCESSING') => void;
    },
  ): {
    promise: Promise<{ movie: Movie | null; artwork: Artwork; durationMs: number }>;
    abort: () => void;
  } {
    const startedAt = Date.now();
    const controller = new AbortController();
    let aborted = false;
    let activeXhr: XMLHttpRequest | null = null;
    let pollTimer: ReturnType<typeof setTimeout> | null = null;
    let cancelSleep: (() => void) | null = null;

    const abort = () => {
      aborted = true;
      controller.abort();
      activeXhr?.abort();
      if (pollTimer) {
        clearTimeout(pollTimer);
        pollTimer = null;
      }
      cancelSleep?.();
    };

    const sleepAbortable = (ms: number) =>
      new Promise<void>((resolve, reject) => {
        if (aborted) {
          reject(new GraphQLRequestError('Upload cancelled', 'CANCELLED'));
          return;
        }
        cancelSleep = () => {
          cancelSleep = null;
          reject(new GraphQLRequestError('Upload cancelled', 'CANCELLED'));
        };
        pollTimer = setTimeout(() => {
          pollTimer = null;
          cancelSleep = null;
          resolve();
        }, ms);
      });

    const promise = (async () => {
      callbacks.onStage('UPLOADING');
      const { createArtworkUploadUrl: presign } = await this.request<{
        createArtworkUploadUrl: ArtworkUploadUrlPayload;
      }>(
        CREATE_ARTWORK_UPLOAD_URL_MUTATION,
        {
          input: {
            movieId,
            fileName: file.name,
            contentType: file.type || 'image/png',
            sizeBytes: file.size,
          },
        },
        controller.signal,
      );

      if (aborted) throw new GraphQLRequestError('Upload cancelled', 'CANCELLED');

      await new Promise<void>((resolve, reject) => {
        const xhr = new XMLHttpRequest();
        const putStartedAt = Date.now();
        activeXhr = xhr;
        xhr.open('PUT', presign.uploadUrl, true);
        xhr.setRequestHeader('Content-Type', presign.contentType);
        xhr.upload.onprogress = (evt) => {
          if (evt.lengthComputable && evt.total > 0) {
            const pct = Math.min(96, Math.round((evt.loaded / evt.total) * 96));
            const elapsedSec = Math.max(0.05, (Date.now() - putStartedAt) / 1000);
            callbacks.onProgress(pct, {
              loadedBytes: evt.loaded,
              totalBytes: evt.total,
              bytesPerSecond: Math.round(evt.loaded / elapsedSec),
            });
          }
        };
        xhr.onload = () => {
          activeXhr = null;
          if (xhr.status >= 200 && xhr.status < 300) {
            callbacks.onProgress(96, {
              loadedBytes: file.size,
              totalBytes: file.size,
              bytesPerSecond: 0,
            });
            resolve();
          } else {
            reject(
              new GraphQLRequestError(
                `Direct storage upload failed (HTTP ${xhr.status})`,
                'S3_UPLOAD_FAILED',
              ),
            );
          }
        };
        xhr.onerror = () => {
          activeXhr = null;
          reject(
            new GraphQLRequestError('Network error uploading directly to storage', 'NETWORK_ERROR'),
          );
        };
        xhr.onabort = () => {
          activeXhr = null;
          reject(new GraphQLRequestError('Upload cancelled', 'CANCELLED'));
        };
        xhr.send(file);
      });

      if (aborted) throw new GraphQLRequestError('Upload cancelled', 'CANCELLED');

      callbacks.onStage('PROCESSING');
      await this.request<{ confirmArtworkUpload: ArtworkUploadJob }>(
        CONFIRM_ARTWORK_UPLOAD_MUTATION,
        {
          jobId: presign.jobId,
        },
        controller.signal,
      );

      // Exponential backoff polling (150ms -> 250ms -> ... -> 2000ms cap, 60s budget)
      let attempt = 0;
      while (Date.now() - startedAt < MAX_POLL_BUDGET_MS) {
        if (aborted) throw new GraphQLRequestError('Upload cancelled', 'CANCELLED');
        const delay = POLL_BACKOFF_MS[Math.min(attempt, POLL_BACKOFF_MS.length - 1)];
        await sleepAbortable(delay);
        attempt += 1;

        const { artworkUploadJob: job } = await this.request<{
          artworkUploadJob: ArtworkUploadJob | null;
        }>(GET_ARTWORK_UPLOAD_JOB_QUERY, { jobId: presign.jobId }, controller.signal);

        if (!job) {
          throw new GraphQLRequestError('Upload job disappeared', 'NOT_FOUND');
        }
        if (job.status === 'FAILED') {
          throw new GraphQLRequestError(
            job.errorMessage ?? 'Artwork processing failed',
            'ARTWORK_FAILED',
          );
        }
        if (job.status === 'COMPLETED' && job.artwork) {
          const { movie } = await this.request<{ movie: Movie | null }>(
            GET_MOVIE_QUERY,
            {
              id: movieId,
            },
            controller.signal,
          );
          return {
            movie,
            artwork: job.artwork,
            durationMs: Date.now() - startedAt,
          };
        }
      }

      throw new GraphQLRequestError('Timed out waiting for artwork worker to finish', 'TIMEOUT');
    })().catch((err) => {
      if (aborted || (err instanceof DOMException && err.name === 'AbortError')) {
        throw new GraphQLRequestError('Upload cancelled', 'CANCELLED');
      }
      throw err;
    });

    return { promise, abort };
  }
}
