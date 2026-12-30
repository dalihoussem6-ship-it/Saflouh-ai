import { authenticateRequest } from "../lib/supabase.js";

export default async function conversationsHandler(req, res) {
  if (req.method !== "GET") {
    res.setHeader("Allow", "GET");
    return res.status(405).json({ error: "الطريقة غير مدعومة." });
  }
  const auth = await authenticateRequest(req);
  if (auth.error) return res.status(auth.status).json({ error: auth.error });
  const requestedId = String(req.query?.id || "");
  let query = auth.client.from("conversations")
    .select("id,messages,updated_at")
    .eq("user_id", auth.user.id);
  if (requestedId) query = query.eq("id", requestedId);
  else query = query.order("updated_at", { ascending: false }).limit(1);
  const { data, error } = await query.maybeSingle();
  if (error) {
    console.error("Conversation read failed:", error.message);
    return res.status(502).json({ error: "تعذر تحميل سجل المحادثة." });
  }
  return res.status(200).json({ conversation: data || null });
}
