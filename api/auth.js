import { createClient } from "@supabase/supabase-js";

function client() {
  const url = process.env.SUPABASE_URL;
  const key = process.env.SUPABASE_ANON_KEY;
  if (!url || !key) return null;
  return createClient(url, key, {
    auth: { autoRefreshToken: false, persistSession: false, detectSessionInUrl: false }
  });
}

export default async function authHandler(req, res) {
  if (req.method !== "POST") {
    res.setHeader("Allow", "POST");
    return res.status(405).json({ error: "الطريقة غير مدعومة." });
  }
  const supabase = client();
  if (!supabase) return res.status(503).json({ error: "لم يتم إعداد Supabase على الخادم بعد." });
  const body = req.body || {};
  const action = String(body.action || "");
  const email = String(body.email || "").trim().toLowerCase();
  const password = String(body.password || "");
  try {
    let result;
    if (action === "google-url") {
      const redirectTo = process.env.APP_URL || "https://saflouh-ai.onrender.com";
      const { data, error } = await supabase.auth.signInWithOAuth({
        provider: "google",
        options: { redirectTo, skipBrowserRedirect: true }
      });
      if (error || !data?.url) return res.status(400).json({ error: "تعذر بدء Google. تأكد من تفعيل مزوّد Google في Supabase." });
      return res.status(200).json({ url: data.url });
    } else if (action === "google-session") {
      const accessToken = String(body.accessToken || "");
      const refreshToken = String(body.refreshToken || "");
      if (!accessToken || !refreshToken) return res.status(400).json({ error: "لم تصل بيانات جلسة Google كاملة." });
      const { data, error } = await supabase.auth.getUser(accessToken);
      if (error || !data?.user?.id) return res.status(401).json({ error: "تعذر التحقق من جلسة Google. حاول مجدداً." });
      return res.status(200).json({
        user: { id: data.user.id, email: data.user.email },
        session: { accessToken, refreshToken, expiresAt: Number(body.expiresAt) || Math.floor(Date.now() / 1000) + 3600 }
      });
    } else if (action === "signup") {
      if (!email || password.length < 10) return res.status(400).json({ error: "أدخل بريداً إلكترونياً صحيحاً وكلمة مرور من 10 أحرف على الأقل." });
      result = await supabase.auth.signUp({ email, password });
    } else if (action === "login") {
      if (!email || !password) return res.status(400).json({ error: "أدخل البريد الإلكتروني وكلمة المرور." });
      result = await supabase.auth.signInWithPassword({ email, password });
    } else if (action === "refresh") {
      const refreshToken = String(body.refreshToken || "");
      if (!refreshToken) return res.status(400).json({ error: "رمز تجديد الجلسة مفقود." });
      result = await supabase.auth.refreshSession({ refresh_token: refreshToken });
    } else {
      return res.status(400).json({ error: "عملية تسجيل الدخول غير معروفة." });
    }
    if (result.error) {
      const message = result.error.message || "";
      const safe = /already registered/i.test(message) ? "هذا البريد مسجل بالفعل. جرّب تسجيل الدخول." :
        /invalid login credentials/i.test(message) ? "البريد الإلكتروني أو كلمة المرور غير صحيحة." :
        /email not confirmed/i.test(message) ? "أكد بريدك الإلكتروني أولاً ثم سجّل الدخول." :
        "تعذر إتمام العملية. تحقق من البيانات وحاول مجدداً.";
      return res.status(400).json({ error: safe });
    }
    const session = result.data?.session;
    return res.status(200).json({
      user: result.data?.user ? { id: result.data.user.id, email: result.data.user.email } : null,
      session: session ? {
        accessToken: session.access_token,
        refreshToken: session.refresh_token,
        expiresAt: session.expires_at
      } : null,
      needsEmailConfirmation: action === "signup" && !session
    });
  } catch (error) {
    console.error("SAFLOUH auth error:", error?.message || error);
    return res.status(502).json({ error: "تعذر الاتصال بخدمة الحسابات. حاول لاحقاً." });
  }
}
