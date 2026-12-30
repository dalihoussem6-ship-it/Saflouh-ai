/**
 * Small in-process sliding-window counter for public API endpoints.
 * For multi-instance deployments, replace with a shared store (for example Redis).
 */
export function createRateLimiter({ windowMs = 60_000, maxRequests = 20, maxKeys = 5_000, now = Date.now } = {}) {
  if (!Number.isFinite(windowMs) || windowMs <= 0) throw new TypeError("windowMs must be positive");
  if (!Number.isInteger(maxRequests) || maxRequests < 1) throw new TypeError("maxRequests must be a positive integer");
  if (!Number.isInteger(maxKeys) || maxKeys < 1) throw new TypeError("maxKeys must be a positive integer");
  const buckets = new Map();

  return {
    consume(rawKey) {
      const key = String(rawKey || "unknown").slice(0, 200);
      const time = now();

      // Opportunistically prune expired entries; no background timer keeps the process alive.
      for (const [candidate, bucket] of buckets) {
        if (time - bucket.startedAt >= windowMs) buckets.delete(candidate);
      }

      let bucket = buckets.get(key);
      if (!bucket) {
        // Bound memory under high-cardinality traffic.
        if (buckets.size >= maxKeys) buckets.delete(buckets.keys().next().value);
        bucket = { startedAt: time, count: 0 };
        buckets.set(key, bucket);
      }

      if (bucket.count >= maxRequests) {
        return {
          allowed: false,
          remaining: 0,
          retryAfterSeconds: Math.max(1, Math.ceil((windowMs - (time - bucket.startedAt)) / 1000))
        };
      }

      bucket.count += 1;
      return { allowed: true, remaining: maxRequests - bucket.count, retryAfterSeconds: 0 };
    }
  };
}
