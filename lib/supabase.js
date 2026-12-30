import { createClient } from "@supabase/supabase-js";

function getConfig() {
  const url = process.env.SUPABASE_URL;
  const key = process.env.SUPABASE_ANON_KEY;
  return url && key ? { url, key } : null;
}

export function createUserClient(accessToken) {
  const config = getConfig();
  if (!config) return null;
  return createClient(config.url, config.key, {
    auth: { autoRefreshToken: false, persistSession: false, detectSessionInUrl: false },
    global: { headers: accessToken ? { Authorization: `Bearer ${accessToken}` } : {} }
  });
}

export function supabaseEnabled() {
  return Boolean(getConfig());
}

export async function authenticateRequest(req) {
  const authorization = String(req.headers?.authorization || "");
  const match = authorization.match(/^Bearer\s+(.+)$/i);
  if (!match) return { error: "يجب تسجيل الدخول أولاً.", status: 401 };
  const client = createUserClient(match[1]);
  if (!client) return { error: "تسجيل الدخول غير مفعّل على الخادم بعد.", status: 503 };
  const { data, error } = await client.auth.getUser(match[1]);
  if (error || !data?.user?.id) return { error: "انتهت جلسة الدخول أو أنها غير صالحة. سجّل الدخول مجدداً.", status: 401 };
  return { client, user: data.user, accessToken: match[1] };
}
