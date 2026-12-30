import test from "node:test";
import assert from "node:assert/strict";
import { createRateLimiter } from "../lib/rate-limit.js";

test("allows the configured number of requests then blocks", () => {
  let time = 1_000;
  const limiter = createRateLimiter({ windowMs: 60_000, maxRequests: 2, now: () => time });
  assert.equal(limiter.consume("client-a").allowed, true);
  assert.equal(limiter.consume("client-a").remaining, 0);
  const blocked = limiter.consume("client-a");
  assert.equal(blocked.allowed, false);
  assert.equal(blocked.retryAfterSeconds, 60);
  time += 60_000;
  assert.equal(limiter.consume("client-a").allowed, true);
});

test("keeps independent clients separate", () => {
  const limiter = createRateLimiter({ maxRequests: 1 });
  assert.equal(limiter.consume("a").allowed, true);
  assert.equal(limiter.consume("b").allowed, true);
  assert.equal(limiter.consume("a").allowed, false);
});

test("bounds stored client keys", () => {
  const limiter = createRateLimiter({ maxKeys: 2, maxRequests: 1 });
  limiter.consume("a");
  limiter.consume("b");
  assert.equal(limiter.consume("c").allowed, true);
  // Oldest key was evicted to keep memory bounded.
  assert.equal(limiter.consume("a").allowed, true);
});

test("validates configuration", () => {
  assert.throws(() => createRateLimiter({ windowMs: 0 }), TypeError);
  assert.throws(() => createRateLimiter({ maxRequests: 0 }), TypeError);
});
