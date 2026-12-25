const requestCounts = new Map();
const WINDOW_MS = 60_000;
const MAX_REQUESTS = 20;
const MAX_MESSAGES = 20;
const MAX_MESSAGE_LENGTH = 4_000;

const SYSTEM_PROMPT =
  "أنت SAFLOUH، مساعد شخصي متقدم. افهم العربية الفصحى واللهجة التونسية والفرنسية والإنجليزية، وأجب بلغة المستخدم. فكّر بعناية قبل الإجابة، حلّل الطلب إلى خطوات عند الحاجة، وقدّم أمثلة عملية قابلة للتنفيذ. اسأل سؤالاً واحداً فقط عندما تنقص معلومة أساسية. في المسائل التقنية اشرح السبب والحل والتحقق. ميّز بوضوح بين الحقائق والاحتمالات، ولا تختلق مصادر أو نتائج أو تنفيذ إجراءات. لا تدّع فتح تطبيق أو إرسال رسالة أو تغيير إعداد ما لم يحدث ذلك فعلاً. لا تطلب كلمات المرور أو مفاتيح API أو البيانات السرية. عند طلب معلومات حديثة، وضّح إن كانت تحتاج إلى تحقق مباشر. كن صريحاً بشأن حدودك، ولا تدّع أنك أفضل من نموذج آخر دون اختبار موضوعي. حافظ على إجابات مفيدة ومنظمة دون إطالة غير لازمة.";

function explainProviderError(provider, status, error = {}) {
  const code = String(error.code || "");
  const message = String(error.message || "").toLowerCase();

  if (status === 401 || code.includes("invalid_api_key")) {
    return `مفتاح ${provider} غير صحيح أو تم إلغاؤه. تحقق من المفتاح في Render.`;
  }
  if (status === 403) {
    return `مفتاح ${provider} لا يملك صلاحية الوصول المطلوبة.`;
  }
  if (status === 429) {
    return "تم بلوغ حد الاستخدام المجاني أو حد الطلبات مؤقتاً. انتظر قليلاً ثم حاول مجدداً.";
  }
  if (status === 400 && (code.includes("model") || message.includes("model"))) {
    return "اسم النموذج غير متاح. تحقق من متغير GROQ_MODEL في Render أو احذفه لاستخدام النموذج الافتراضي.";
  }
  if (status >= 500) {
    return `خدمة ${provider} تواجه مشكلة مؤقتة. حاول مجدداً بعد قليل.`;
  }
  return `رفضت خدمة ${provider} الطلب. راجع Logs في Render لمعرفة رمز الخطأ.`;
}

export default async function handler(req, res) {
  if (req.method !== "POST") {
    res.setHeader("Allow", "POST");
    return res.status(405).json({ error: "الطريقة غير مدعومة." });
  }

  const ip = String(
    req.headers["x-forwarded-for"] ||
    req.socket?.remoteAddress ||
    "unknown"
  ).split(",")[0].trim();

  const now = Date.now();
  const previous = requestCounts.get(ip);

  if (previous && now - previous.startedAt < WINDOW_MS && previous.count >= MAX_REQUESTS) {
    return res.status(429).json({
      error: "طلبات كثيرة خلال وقت قصير. انتظر دقيقة ثم حاول مجدداً."
    });
  }

  if (!previous || now - previous.startedAt >= WINDOW_MS) {
    requestCounts.set(ip, { startedAt: now, count: 1 });
  } else {
    requestCounts.set(ip, { ...previous, count: previous.count + 1 });
  }

  // Prefer Groq when its key is configured; retain OpenAI as a fallback.
  const useGroq = Boolean(process.env.GROQ_API_KEY);
  const apiKey = useGroq ? process.env.GROQ_API_KEY : process.env.OPENAI_API_KEY;
  const provider = useGroq ? "Groq" : "OpenAI";

  if (!apiKey) {
    return res.status(503).json({
      error: "لم يتم إعداد مفتاح الذكاء الاصطناعي. أضف GROQ_API_KEY في Render."
    });
  }

  try {
    const body = req.body || {};
    const messages = Array.isArray(body.messages) ? body.messages : [];

    if (!messages.length || messages.length > MAX_MESSAGES) {
      return res.status(400).json({ error: "أرسل من 1 إلى 20 رسالة." });
    }

    const input = messages
      .map((item) => {
        const role = item?.role === "assistant" ? "assistant" : "user";
        const content = String(item?.content || "").trim().slice(0, MAX_MESSAGE_LENGTH);
        return { role, content };
      })
      .filter((item) => item.content);

    if (!input.length || input[input.length - 1].role !== "user") {
      return res.status(400).json({ error: "الرسالة الأخيرة يجب أن تكون من المستخدم." });
    }

    const endpoint = useGroq
      ? "https://api.groq.com/openai/v1/chat/completions"
      : "https://api.openai.com/v1/chat/completions";

    const model = useGroq
      ? (process.env.GROQ_MODEL || "openai/gpt-oss-20b")
      : (process.env.OPENAI_CHAT_MODEL || "gpt-4o-mini");

    const response = await fetch(endpoint, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        "Authorization": `Bearer ${apiKey}`
      },
      body: JSON.stringify({
        model,
        messages: [
          { role: "system", content: SYSTEM_PROMPT },
          ...input
        ],
        max_completion_tokens: 1200
      })
    });

    const data = await response.json().catch(() => ({}));

    if (!response.ok) {
      const apiError = data.error || {};
      console.error(`${provider} API error:`, {
        status: response.status,
        type: apiError.type,
        code: apiError.code,
        message: apiError.message
      });
      return res.status(502).json({
        error: explainProviderError(provider, response.status, apiError)
      });
    }

    const answer = String(data.choices?.[0]?.message?.content || "").trim();

    if (!answer) {
      return res.status(502).json({ error: "لم يصل رد نصي من النموذج." });
    }

    return res.status(200).json({ answer });
  } catch (error) {
    console.error("SAFLOUH server error:", error?.message || error);
    return res.status(500).json({
      error: "تعذر الاتصال بخدمة الذكاء الاصطناعي. تحقق من اتصال Render وحاول مجدداً."
    });
  }
}
