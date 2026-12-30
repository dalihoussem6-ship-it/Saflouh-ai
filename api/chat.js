import { randomUUID } from "node:crypto";
import { authenticateRequest, supabaseEnabled } from "../lib/supabase.js";

const requestCounts = new Map();
const WINDOW_MS = 60_000;
const MAX_REQUESTS = 20;
const MAX_MESSAGES = 20;
const MAX_MESSAGE_LENGTH = 4_000;

const SYSTEM_PROMPT =
  "أنت SAFLOUH، مساعد شخصي صوتي متقدم. افهم العربية الفصحى واللهجة التونسية والفرنسية والإنجليزية وأجب بلغة المستخدم. كن واضحاً وطبيعياً ومناسباً للإجابة الصوتية: جمل مفهومة، دون جداول طويلة إلا إذا طلبها المستخدم. فكّر بعناية، وقدّم خطوات عملية. اسأل سؤالاً واحداً فقط عند نقص معلومة أساسية. لا تختلق نتائج أو إجراءات ولا تدّع التحكم بالهاتف أو التطبيقات دون تنفيذ حقيقي. لا تطلب كلمات المرور أو مفاتيح API. وضّح حدودك، وميّز الحقيقة من الاحتمال.";

function openAiCompatibleConfig(provider) {
  if (provider === "openai" && process.env.OPENAI_API_KEY) {
    return {
      name: "OpenAI",
      endpoint: "https://api.openai.com/v1/chat/completions",
      key: process.env.OPENAI_API_KEY,
      model: process.env.OPENAI_CHAT_MODEL || "gpt-4o-mini"
    };
  }
  if (process.env.GROQ_API_KEY) {
    return {
      name: "Groq",
      endpoint: "https://api.groq.com/openai/v1/chat/completions",
      key: process.env.GROQ_API_KEY,
      model: process.env.GROQ_MODEL || "openai/gpt-oss-20b"
    };
  }
  if (process.env.OPENAI_API_KEY) {
    return {
      name: "OpenAI",
      endpoint: "https://api.openai.com/v1/chat/completions",
      key: process.env.OPENAI_API_KEY,
      model: process.env.OPENAI_CHAT_MODEL || "gpt-4o-mini"
    };
  }
  return null;
}

async function callPrimary(config, messages) {
  const response = await fetch(config.endpoint, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "Authorization": `Bearer ${config.key}`
    },
    body: JSON.stringify({
      model: config.model,
      messages: [{ role: "system", content: SYSTEM_PROMPT }, ...messages],
      max_completion_tokens: 1200,
      temperature: 0.65
    })
  });
  const data = await response.json().catch(() => ({}));
  if (!response.ok) {
    const error = data.error || {};
    console.error(`${config.name} API error:`, response.status, error.code, error.message);
    throw new Error(response.status === 429
      ? "تم بلوغ حد استخدام خدمة الذكاء الاصطناعي. حاول لاحقاً."
      : `تعذر الاتصال بخدمة ${config.name} (رمز ${response.status}).`);
  }
  const answer = String(data.choices?.[0]?.message?.content || "").trim();
  if (!answer) throw new Error("لم يصل رد نصي من النموذج الأساسي.");
  return answer;
}

async function callClaude(messages, draftAnswer) {
  const transcript = messages.map(m =>
    `${m.role === "assistant" ? "سفلوح" : "المستخدم"}: ${m.content}`
  ).join("\n");
  const response = await fetch("https://api.anthropic.com/v1/messages", {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "x-api-key": process.env.ANTHROPIC_API_KEY,
      "anthropic-version": "2023-06-01"
    },
    body: JSON.stringify({
      model: process.env.CLAUDE_MODEL || "claude-sonnet-4-20250514",
      max_tokens: 1200,
      system: SYSTEM_PROMPT + " أنت مراجع الإجابة الثاني في SAFLOUH. راجع المسودة بحثاً عن الأخطاء أو النواقص، ثم أعد إجابة نهائية واحدة مباشرة للمستخدم. لا تذكر أنك تراجع نموذجاً آخر.",
      messages: [{
        role: "user",
        content: `سياق المحادثة:\n${transcript}\n\nمسودة الإجابة الأولية:\n${draftAnswer}\n\nأعد الإجابة النهائية المحسّنة فقط.`
      }]
    })
  });
  const data = await response.json().catch(() => ({}));
  if (!response.ok) {
    const error = data.error || {};
    console.error("Claude API error:", response.status, error.type, error.message);
    throw new Error("Claude غير متاح حالياً.");
  }
  const answer = (data.content || [])
    .filter(item => item.type === "text")
    .map(item => item.text)
    .join("\n")
    .trim();
  if (!answer) throw new Error("Claude returned an empty response.");
  return answer;
}

export default async function handler(req, res) {
  if (req.method !== "POST") {
    res.setHeader("Allow", "POST");
    return res.status(405).json({ error: "الطريقة غير مدعومة." });
  }

  const ip = String(req.headers["x-forwarded-for"] || req.socket?.remoteAddress || "unknown")
    .split(",")[0].trim();
  const now = Date.now();
  const previous = requestCounts.get(ip);
  if (previous && now - previous.startedAt < WINDOW_MS && previous.count >= MAX_REQUESTS) {
    return res.status(429).json({ error: "طلبات كثيرة خلال وقت قصير. انتظر دقيقة ثم حاول مجدداً." });
  }
  if (!previous || now - previous.startedAt >= WINDOW_MS) requestCounts.set(ip, { startedAt: now, count: 1 });
  else requestCounts.set(ip, { ...previous, count: previous.count + 1 });

  const body = req.body || {};
  const suppliedConversationId = body.conversationId == null ? "" : String(body.conversationId);
  if (suppliedConversationId && !/^[a-zA-Z0-9_-]{8,80}$/.test(suppliedConversationId)) {
    return res.status(400).json({ error: "معرّف المحادثة غير صالح." });
  }
  const conversationId = suppliedConversationId || randomUUID();
  const rawMessages = Array.isArray(body.messages) ? body.messages : [];
  if (!rawMessages.length || rawMessages.length > MAX_MESSAGES) {
    return res.status(400).json({ error: "أرسل من 1 إلى 20 رسالة." });
  }

  let messages = rawMessages.map(item => ({
    role: item?.role === "assistant" ? "assistant" : "user",
    content: String(item?.content || "").trim().slice(0, MAX_MESSAGE_LENGTH)
  })).filter(item => item.content);

  if (!messages.length || messages[messages.length - 1].role !== "user") {
    return res.status(400).json({ error: "الرسالة الأخيرة يجب أن تكون من المستخدم." });
  }

  let authenticated = null;
  if (supabaseEnabled()) {
    authenticated = await authenticateRequest(req);
    if (authenticated.error) return res.status(authenticated.status).json({ error: authenticated.error });
    // Android voice sends one utterance at a time. Restore its account-scoped
    // history so native voice and browser chat share the same conversation context.
    if (messages.length === 1) {
      const { data: previousConversation, error: readError } = await authenticated.client
        .from("conversations")
        .select("messages")
        .eq("user_id", authenticated.user.id)
        .eq("id", conversationId)
        .maybeSingle();
      if (readError) {
        console.error("Conversation context read failed:", readError.message);
        return res.status(503).json({ error: "تعذر تحميل سياق المحادثة من الذاكرة." });
      }
      const previousMessages = Array.isArray(previousConversation?.messages) ? previousConversation.messages : [];
      messages = [...previousMessages, ...messages].slice(-MAX_MESSAGES);
    }
  }

  const requestedProvider = String(process.env.SAFLOUH_PRIMARY_PROVIDER || "groq").toLowerCase();
  const primary = openAiCompatibleConfig(requestedProvider);
  if (!primary) {
    return res.status(503).json({
      error: "لم يتم إعداد أي مزود ذكاء اصطناعي. أضف GROQ_API_KEY أو OPENAI_API_KEY في إعدادات Render."
    });
  }

  try {
    let activePrimary = primary;
    let draft;
    try {
      draft = await callPrimary(activePrimary, messages);
    } catch (primaryError) {
      if (activePrimary.name === "OpenAI" && process.env.GROQ_API_KEY) {
        console.warn("OpenAI unavailable; falling back to Groq:", primaryError?.message || primaryError);
        activePrimary = {
          name: "Groq",
          endpoint: "https://api.groq.com/openai/v1/chat/completions",
          key: process.env.GROQ_API_KEY,
          model: process.env.GROQ_MODEL || "openai/gpt-oss-20b"
        };
        draft = await callPrimary(activePrimary, messages);
      } else {
        throw primaryError;
      }
    }
    let answer = draft;
    let reviewer = null;

    // Claude is an optional second model. It is activated securely by adding ANTHROPIC_API_KEY.
    if (process.env.ANTHROPIC_API_KEY) {
      try {
        answer = await callClaude(messages, draft);
        reviewer = "Claude";
      } catch (reviewError) {
        console.warn("Claude review skipped:", reviewError?.message || reviewError);
      }
    }

    if (authenticated) {
      const storedMessages = [...messages, { role: "assistant", content: answer }].slice(-40);
      const { error: saveError } = await authenticated.client.from("conversations").upsert({
        user_id: authenticated.user.id,
        id: conversationId,
        messages: storedMessages,
        updated_at: new Date().toISOString()
      }, { onConflict: "user_id,id" });
      if (saveError) {
        console.error("Conversation save failed:", saveError.message);
        return res.status(503).json({ error: "وصلت الإجابة، لكن تعذر حفظ المحادثة. تحقق من إعداد قاعدة البيانات." });
      }
    }

    return res.status(200).json({
      conversationId,
      answer,
      providers: { primary: activePrimary.name, reviewer }
    });
  } catch (error) {
    console.error("SAFLOUH server error:", error?.message || error);
    return res.status(502).json({
      error: error?.message || "تعذر الاتصال بخدمة الذكاء الاصطناعي. حاول مجدداً."
    });
  }
}
