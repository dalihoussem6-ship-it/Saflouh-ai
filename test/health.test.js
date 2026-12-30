import test from "node:test";
import assert from "node:assert/strict";
import healthHandler from "../api/health.js";

function response() {
  return {
    statusCode: 200, headers: {}, body: undefined,
    setHeader(name, value) { this.headers[name] = value; return this; },
    set(values) { Object.assign(this.headers, values); return this; },
    status(code) { this.statusCode = code; return this; },
    json(value) { this.body = value; return this; }
  };
}

test("health reports configured capabilities without exposing secrets", () => {
  const original = {
    groq: process.env.GROQ_API_KEY,
    openai: process.env.OPENAI_API_KEY,
    claude: process.env.ANTHROPIC_API_KEY
  };
  process.env.GROQ_API_KEY = "test-groq-secret";
  delete process.env.OPENAI_API_KEY;
  process.env.ANTHROPIC_API_KEY = "test-claude-secret";
  try {
    const res = response();
    healthHandler({ method: "GET" }, res);
    assert.equal(res.statusCode, 200);
    assert.equal(res.body.ok, true);
    assert.equal(res.body.capabilities.chat, true);
    assert.equal(res.body.capabilities.transcription, true);
    assert.equal(res.body.capabilities.claudeReview, true);
    assert.equal(JSON.stringify(res.body).includes("test-groq-secret"), false);
    assert.equal(JSON.stringify(res.body).includes("test-claude-secret"), false);
    assert.equal(res.headers["Cache-Control"], "no-store");
  } finally {
    if (original.groq === undefined) delete process.env.GROQ_API_KEY; else process.env.GROQ_API_KEY = original.groq;
    if (original.openai === undefined) delete process.env.OPENAI_API_KEY; else process.env.OPENAI_API_KEY = original.openai;
    if (original.claude === undefined) delete process.env.ANTHROPIC_API_KEY; else process.env.ANTHROPIC_API_KEY = original.claude;
  }
});

test("health rejects non-GET methods", () => {
  const res = response();
  healthHandler({ method: "POST" }, res);
  assert.equal(res.statusCode, 405);
  assert.equal(res.headers.Allow, "GET");
});
