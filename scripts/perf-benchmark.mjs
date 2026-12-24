#!/usr/bin/env node
/**
 * Reproducible Edge-to-Core Benchmark Harness (raw node:http wire-byte accurate).
 * Measures real gzipped wire bytes, latency percentiles (p50/p95/p99), throughput (req/s),
 * batched gRPC call counts, and Nginx Edge CDN cache hit rate across 5 scenarios.
 *
 * Usage:
 *   node scripts/perf-benchmark.mjs [--url http://localhost:3000] [--concurrency 12] [--requests 200] [--runs 5]
 */

import http from 'node:http';
import https from 'node:https';
import zlib from 'node:zlib';
import { performance } from 'node:perf_hooks';

const args = process.argv.slice(2);
function getArg(name, fallback) {
  const idx = args.indexOf(name);
  return idx >= 0 && args[idx + 1] ? args[idx + 1] : fallback;
}

const BASE_URL = getArg(
  '--url',
  `http://${process.env.BENCH_HOST ?? '127.0.0.1'}:${process.env.BENCH_PORT ?? '3000'}`,
).replace(/\/$/, '');
const CONCURRENCY = Number(getArg('--concurrency', process.env.BENCH_CONCURRENCY ?? '12'));
const REQUESTS_PER_RUN = Number(getArg('--requests', process.env.BENCH_REQS ?? '200'));
const RUNS = Number(getArg('--runs', process.env.BENCH_TRIALS ?? '5'));

const agent = new http.Agent({ keepAlive: true, maxSockets: Math.max(32, CONCURRENCY * 2) });

const LIST_MOVIES_GQL = `
query PerfListMovies {
  movies(first: 20, sortBy: RELEASE_YEAR, direction: DESC) {
    totalCount
    pageInfo { hasNextPage endCursor }
    edges {
      node {
        id
        title
        releaseYear
        runtimeMinutes
        genres
        rating
        artwork { id originalUrl thumbnailUrl }
        credits {
          id
          role
          characterName
          person { id name }
        }
      }
    }
  }
}`.trim();

const SEARCH_GQL = `
query PerfUnifiedSearch($q: String!) {
  searchCatalog(query: $q, limit: 12) {
    query
    movies { id title releaseYear }
    people { id name disciplines }
  }
}`.trim();

function rawRequest(urlStr, options = {}) {
  return new Promise((resolve, reject) => {
    const u = new URL(urlStr);
    const mod = u.protocol === 'https:' ? https : http;
    const req = mod.request(
      {
        protocol: u.protocol,
        hostname: u.hostname,
        port: u.port || (u.protocol === 'https:' ? 443 : 80),
        path: u.pathname + u.search,
        method: options.method || 'GET',
        headers: options.headers || {},
        agent: u.protocol === 'http:' ? agent : undefined,
      },
      (res) => {
        const chunks = [];
        res.on('data', (c) => chunks.push(c));
        res.on('end', () => {
          const wireBuf = Buffer.concat(chunks);
          const encoding = (res.headers['content-encoding'] || '').toLowerCase();
          let decoded = wireBuf;
          try {
            if (encoding === 'gzip') decoded = zlib.gunzipSync(wireBuf);
            else if (encoding === 'deflate') decoded = zlib.inflateSync(wireBuf);
            else if (encoding === 'br') decoded = zlib.brotliDecompressSync(wireBuf);
          } catch (err) {
            reject(err);
            return;
          }
          resolve({
            status: res.statusCode || 0,
            headers: res.headers,
            wireBytes: wireBuf.length,
            decodedBuf: decoded,
          });
        });
      },
    );
    req.on('error', reject);
    if (options.body) req.write(options.body);
    req.end();
  });
}

function percentile(sorted, p) {
  if (sorted.length === 0) return 0;
  const idx = Math.min(sorted.length - 1, Math.max(0, Math.ceil((p / 100) * sorted.length) - 1));
  return sorted[idx];
}

function median(values) {
  const s = [...values].sort((a, b) => a - b);
  return percentile(s, 50);
}

function mean(values) {
  return values.length > 0 ? values.reduce((a, b) => a + b, 0) / values.length : 0;
}

async function runScenario(name, taskFn, totalRequests, concurrency) {
  await Promise.all(Array.from({ length: Math.min(12, concurrency) }, () => taskFn(0)));

  const runSummaries = [];
  for (let run = 1; run <= RUNS; run++) {
    const latencies = [];
    let errors = 0;
    let wireBytesSum = 0;
    const grpcValues = [];
    let cdnHits = 0;
    let cdnSeen = 0;
    let nextIndex = 0;

    const started = performance.now();
    async function worker() {
      while (true) {
        const idx = nextIndex++;
        if (idx >= totalRequests) return;
        const t0 = performance.now();
        try {
          const meta = await taskFn(idx);
          latencies.push(performance.now() - t0);
          wireBytesSum += meta.wireBytes;
          if (meta.grpcCalls !== null) grpcValues.push(meta.grpcCalls);
          if (meta.cdnCache !== null) {
            cdnSeen++;
            if (meta.cdnCache === 'HIT') cdnHits++;
          }
        } catch {
          errors++;
        }
      }
    }

    await Promise.all(Array.from({ length: concurrency }, () => worker()));
    const wallMs = performance.now() - started;
    latencies.sort((a, b) => a - b);
    runSummaries.push({
      p50: percentile(latencies, 50),
      p95: percentile(latencies, 95),
      p99: percentile(latencies, 99),
      rps: (latencies.length / wallMs) * 1000,
      errors,
      avgWireBytes: latencies.length > 0 ? Math.round(wireBytesSum / latencies.length) : 0,
      avgGrpc: grpcValues.length > 0 ? +mean(grpcValues).toFixed(2) : null,
      cdnHitPct: cdnSeen > 0 ? +((cdnHits / cdnSeen) * 100).toFixed(1) : null,
    });
  }

  const grpcNums = runSummaries.map((r) => r.avgGrpc).filter((v) => v !== null);
  const cdnNums = runSummaries.map((r) => r.cdnHitPct).filter((v) => v !== null);
  const p95s = runSummaries.map((r) => r.p95);

  return {
    name,
    runs: RUNS,
    requestsPerRun: totalRequests,
    concurrency,
    medianP50Ms: +median(runSummaries.map((r) => r.p50)).toFixed(2),
    medianP95Ms: +median(p95s).toFixed(2),
    medianP99Ms: +median(runSummaries.map((r) => r.p99)).toFixed(2),
    spreadP95Ms: `${Math.min(...p95s).toFixed(2)}–${Math.max(...p95s).toFixed(2)}`,
    medianRps: +median(runSummaries.map((r) => r.rps)).toFixed(1),
    errors: runSummaries.reduce((acc, r) => acc + r.errors, 0),
    avgWireBytes: Math.round(mean(runSummaries.map((r) => r.avgWireBytes))),
    avgGrpc: grpcNums.length > 0 ? +mean(grpcNums).toFixed(2) : null,
    cdnHitPct: cdnNums.length > 0 ? +mean(cdnNums).toFixed(1) : null,
  };
}

async function postGraphQl(query, variables = {}) {
  const body = JSON.stringify({ query, variables });
  const res = await rawRequest(`${BASE_URL}/graphql`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      'Accept-Encoding': 'gzip',
      'Content-Length': Buffer.byteLength(body),
    },
    body,
  });
  if (res.status < 200 || res.status >= 300) throw new Error(`HTTP ${res.status}`);
  const parsed = JSON.parse(res.decodedBuf.toString('utf8'));
  if (parsed.errors && parsed.errors.length > 0) throw new Error(parsed.errors[0].message);
  const grpcHeader = res.headers['x-grpc-calls'];
  return {
    data: parsed.data,
    wireBytes: res.wireBytes,
    grpcCalls: grpcHeader !== undefined ? Number(grpcHeader) : null,
    cdnCache: null,
  };
}

async function main() {
  console.log(
    `CineVault Target: ${BASE_URL} | runs=${RUNS} | req/run=${REQUESTS_PER_RUN} | concurrency=${CONCURRENCY}`,
  );
  const probe = await postGraphQl(LIST_MOVIES_GQL);
  const firstWithArt = probe.data.movies.edges.find((e) => e.node.artwork)?.node;
  const thumbUrl = firstWithArt ? `${BASE_URL}${firstWithArt.artwork.thumbnailUrl}` : null;

  const results = [];

  results.push(
    await runScenario(
      'SSR HTML GET / (Edge -> SvelteKit -> Gateway)',
      async () => {
        const res = await rawRequest(`${BASE_URL}/`, {
          headers: { 'Accept-Encoding': 'gzip' },
        });
        if (res.status !== 200) throw new Error(`HTTP ${res.status}`);
        return { wireBytes: res.wireBytes, grpcCalls: null, cdnCache: null };
      },
      REQUESTS_PER_RUN,
      CONCURRENCY,
    ),
  );

  results.push(
    await runScenario(
      'GraphQL ListMovies(20) (Batched gRPC)',
      () => postGraphQl(LIST_MOVIES_GQL),
      REQUESTS_PER_RUN,
      CONCURRENCY,
    ),
  );

  const terms = ['Stillwater', 'Clara', 'Drama', 'Citrus', 'Theo', 'Night'];
  results.push(
    await runScenario(
      'GraphQL UnifiedSearch (Single gRPC)',
      (idx) => postGraphQl(SEARCH_GQL, { q: terms[idx % terms.length] }),
      REQUESTS_PER_RUN,
      CONCURRENCY,
    ),
  );

  if (thumbUrl) {
    const firstThumb = await rawRequest(thumbUrl);
    const etag = firstThumb.headers['etag'];

    results.push(
      await runScenario(
        'Edge CDN Artwork Thumbnail (200 HIT)',
        async () => {
          const res = await rawRequest(thumbUrl);
          if (res.status !== 200) throw new Error(`HTTP ${res.status}`);
          return {
            wireBytes: res.wireBytes,
            grpcCalls: null,
            cdnCache: res.headers['x-cache-status'] ? String(res.headers['x-cache-status']) : null,
          };
        },
        REQUESTS_PER_RUN,
        CONCURRENCY,
      ),
    );

    if (etag) {
      results.push(
        await runScenario(
          'Edge CDN Artwork Thumbnail (304 ETag)',
          async () => {
            const res = await rawRequest(thumbUrl, { headers: { 'If-None-Match': etag } });
            if (res.status !== 304) throw new Error(`Expected 304, got ${res.status}`);
            return {
              wireBytes: res.wireBytes,
              grpcCalls: null,
              cdnCache: res.headers['x-cache-status'] ? String(res.headers['x-cache-status']) : null,
            };
          },
          REQUESTS_PER_RUN,
          CONCURRENCY,
        ),
      );
    }
  }

  console.log('\n=== CineVault 5-Scenario Benchmark Summary ===');
  console.table(
    results.map((r) => ({
      Scenario: r.name,
      'p50 (ms)': r.medianP50Ms,
      'p95 (ms)': r.medianP95Ms,
      'p99 (ms)': r.medianP99Ms,
      'req/s': r.medianRps,
      Errors: r.errors,
      'Wire B': r.avgWireBytes,
      'gRPC/req': r.avgGrpc ?? 'n/a',
      'CDN HIT %': r.cdnHitPct ?? 'n/a',
    })),
  );
  console.log('\nJSON_REPORT=' + JSON.stringify(results));
  agent.destroy();

  if (results.some((r) => r.errors > 0)) {
    process.exit(1);
  }
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
