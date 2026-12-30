import test from "node:test";
import assert from "node:assert/strict";
import chatHandler from "../api/chat.js";

function response() {
  return {
    statusCode: 200, headers: {}, body: undefined,
    setHeader(name, value) { this.headers[name] = value; return this; },
    status(code) { this.statusCode = code; return this; },
    json(value) { this.body = value; return this; }
  };
}

test("chat rejects malformed conversation identifiers before provider calls", async () => {
  const res = response();
  await chatHandler({
    method: "POST",
    headers: {},
    socket: { remoteAddress: "test-conversation-contract" },
    body: {
      conversationId: "bad id with spaces",
      messages: [{ role: "user", content: "مرحبا" }]
    }
  }, res);
  assert.equal(res.statusCode, 400);
  assert.equal(res.body.error, "معرّف المحادثة غير صالح.");
});
