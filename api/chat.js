const requestCounts = new Map();
const WINDOW_MS = 60_000;
const MAX_REQUESTS = 20;
const MAX_MESSAGES = 20;
const MAX_MESSAGE_LENGTH = 4_000;

function explainOpenAIError(status, error = {}) {
  const code = String(error.code || "");
  const type = String(error.type || "");

  if (status === 401 || code.includes("invalid_api_key")) {
    return "مفتاح OpenAI غير صحيح أو تم إلغاؤه. أنشئ مفتاحاً جديداً وضعه في Render.";
  }
  if (status === 403) {
    return "مفتاح API لا يملك صلاحية الوصول المطلوبة. تحقق من إعدادات مشروع OpenAI.";
  }
  if (status === 429 || code.includes("insufficient_quota")) {
    return "رصيد API غير كافٍ أو تم تجاوز حد الاستخدام. تحقق من الفوترة وحدود الاستخدام في OpenAI.";
  }
  if (status === 400 && (code.includes("model") || type.includes("model"))) {
    return "اسم النموذج غير متاح لهذا المفتاح. تحقق من OPENAI_MODEL في Render أو احذف المتغير لاستخدام النموذج الافتراضي.";
  }
  if (status >= 500) {
    return "خدمة OpenAI تواجه مشكلة مؤقتة. حاول مجدداً بعد قليل.";
  }
  return "رفضت OpenAI الطلب. راجع سجل Logs في Render لمعرفة رمز الخطأ.";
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

  if (!process.env.OPENAI_API_KEY) {
    return res.status(503).json({
      error: "لم يتم إعداد مفتاح الذكاء الاصطناعي على الخادم. تحقق من OPENAI_API_KEY في Render."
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

    const response = await fetch("https://api.openai.com/v1/responses", {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        "Authorization": `Bearer ${process.env.OPENAI_API_KEY}`
      },
      body: JSON.stringify({
        model: process.env.OPENAI_MODEL || "gpt-6.3-astra",
        instructions:
          "أنت SAFLOUH، مساعد شخصي ذكي يتحدث العربية ويفهم اللهجة التونسية. أجب بلغة واضحة وودودة، وكن عملياً ومختصراً عند الحاجة. لا تدّع تنفيذ إجراءات على الهاتف أو الإنترنت ما لم تكن قد نُفذت فعلاً. لا تطلب كلمات المرور أو مفاتيح API. إذا لم تعرف شيئاً فقل ذلك بوضوح.",
        input,
        max_output_tokens: 700
      })
    });

    const data = await response.json().catch(() => ({}));

    if (!response.ok) {
      const apiError = data.error || {};
      console.error("OpenAI API error:", {
        status: response.status,
        type: apiError.type,
        code: apiError.code,
        message: apiError.message
      });
      return res.status(502).json({
        error: explainOpenAIError(response.status, apiError)
      });
    }

    const answer = (data.output || [])
      .filter((item) => item.type === "message")
      .flatMap((item) => item.content || [])
      .filter((item) => item.type === "output_text")
      .map((item) => item.text)
      .join("\n")
      .trim();

    if (!answer) {
      return res.status(502).json({ error: "لم يصل رد نصي من النموذج." });
    }

    return res.status(200).json({ answer });
  } catch (error) {
    console.error("SAFLOUH server error:", error?.message || error);
    return res.status(500).json({
      error: "تعذر الاتصال بخادم OpenAI. تحقق من اتصال Render وحاول مجدداً."
    });
  }
}
