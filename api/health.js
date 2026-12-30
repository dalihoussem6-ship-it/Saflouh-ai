import { supabaseEnabled } from "../lib/supabase.js";

const noStore = { "Cache-Control": "no-store" };

/** Public, non-sensitive service diagnostics. Never return secrets. */
export default function healthHandler(req, res) {
  if (req.method !== "GET") {
    res.setHeader("Allow", "GET");
    return res.status(405).json({ ok: false, error: "الطريقة غير مدعومة." });
  }
  res.set(noStore);
  return res.status(200).json({
    ok: true,
    service: "SAFLOUH AI",
    apiVersion: "1",
    capabilities: {
      chat: Boolean(process.env.GROQ_API_KEY || process.env.OPENAI_API_KEY),
      transcription: Boolean(process.env.GROQ_API_KEY),
      claudeReview: Boolean(process.env.ANTHROPIC_API_KEY),
      accountMemory: supabaseEnabled()
    },
    timestamp: new Date().toISOString()
  });
}
