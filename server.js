import express from "express";
import path from "node:path";
import { fileURLToPath } from "node:url";
import chatHandler from "./api/chat.js";
import healthHandler from "./api/health.js";
import authHandler from "./api/auth.js";
import conversationsHandler from "./api/conversations.js";

const transcriptionRequests = new Map();

const app = express();
const port = Number(process.env.PORT) || 3000;
const here = path.dirname(fileURLToPath(import.meta.url));

app.set("trust proxy", 1);
app.use(express.json({ limit: "100kb" }));
app.use(express.static(here));

app.get("/api/health", (req, res) => healthHandler(req, res));
app.post("/api/auth", (req, res) => authHandler(req, res));
app.get("/api/conversations", (req, res) => conversationsHandler(req, res));
app.post("/api/chat", (req, res) => chatHandler(req, res));

app.post("/api/transcribe", express.raw({ type: "*/*", limit: "25mb" }), async (req, res) => {
  const ip = String(req.headers["x-forwarded-for"] || req.socket?.remoteAddress || "unknown").split(",")[0].trim();
  const now = Date.now();
  const old = transcriptionRequests.get(ip);
  if (old && now - old.at < 60000 && old.count >= 12) return res.status(429).json({ error: "طلبات صوتية كثيرة. انتظر دقيقة ثم حاول مجدداً." });
  if (!old || now - old.at >= 60000) transcriptionRequests.set(ip, { at: now, count: 1 });
  else transcriptionRequests.set(ip, { at: old.at, count: old.count + 1 });
  if (!Buffer.isBuffer(req.body) || req.body.length < 100) return res.status(400).json({ error: "التسجيل فارغ أو قصير جداً." });
  if (!process.env.GROQ_API_KEY) return res.status(503).json({ error: "أضف GROQ_API_KEY في إعدادات Render لتفعيل تحويل الصوت." });
  const mime = String(req.headers["content-type"] || "audio/webm").split(";")[0].toLowerCase();
  const types = { "audio/webm": "webm", "audio/ogg": "ogg", "audio/mp4": "m4a", "audio/m4a": "m4a", "audio/mpeg": "mp3", "audio/wav": "wav", "audio/x-wav": "wav" };
  if (!types[mime]) return res.status(415).json({ error: "صيغة التسجيل غير مدعومة." });
  const form = new FormData();
  form.append("file", new Blob([req.body], { type: mime }), "saflouh-voice." + types[mime]);
  form.append("model", process.env.GROQ_TRANSCRIPTION_MODEL || "whisper-large-v3-turbo");
  form.append("language", "ar");
  form.append("response_format", "json");
  form.append("prompt", "فرّغ الكلام بدقة باللهجة التونسية والعربية الفصحى. احتفظ بالكلمات الفرنسية والإنجليزية وأسماء الأشخاص كما نُطقت. لا تلخص.");
  try {
    const upstream = await fetch("https://api.groq.com/openai/v1/audio/transcriptions", {
      method: "POST", headers: { Authorization: "Bearer " + process.env.GROQ_API_KEY }, body: form
    });
    const data = await upstream.json().catch(() => ({}));
    if (!upstream.ok) {
      console.error("Groq transcription error:", upstream.status, data.error?.message || data);
      return res.status(upstream.status === 429 ? 429 : 502).json({ error: upstream.status === 429 ? "حد تحويل الصوت بلغ مؤقتاً. حاول بعد قليل." : "تعذر تحويل الصوت إلى نص. تحقق من إعدادات خدمة الصوت." });
    }
    const text = String(data.text || "").trim();
    if (!text) return res.status(422).json({ error: "لم أتعرف على كلام واضح. تحدث قريباً من الهاتف." });
    return res.json({ text, engine: "Groq Whisper" });
  } catch (error) {
    console.error("Transcription failed:", error?.message || error);
    return res.status(502).json({ error: "تعذر الاتصال بخدمة تحويل الصوت. تحقق من الإنترنت." });
  }
});


app.use((req, res, next) => {
  if (req.method !== "GET" || req.path.startsWith("/api/")) return next();
  return res.sendFile(path.join(here, "index.html"));
});

app.listen(port, "0.0.0.0", () => {
  console.log(`SAFLOUH is listening on port ${port}`);
});
