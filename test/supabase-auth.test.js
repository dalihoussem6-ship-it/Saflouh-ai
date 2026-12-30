import test from "node:test";
import assert from "node:assert/strict";
import { authenticateRequest } from "../lib/supabase.js";

test("conversation API auth helper rejects requests without bearer token", async () => {
  const result = await authenticateRequest({ headers: {} });
  assert.equal(result.status, 401);
  assert.equal(result.error, "يجب تسجيل الدخول أولاً.");
});
