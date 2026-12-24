const requestCounts = new Map();\nconst WINDOW_MS = 60_000;\nconst MAX_REQUESTS = 20;\n\nexport default async function handler(req, res) {
  if (req.method !== "POST") {
    res.setHeader("Allow", "POST");
    return res.status(405).json({ error: "الطريقة غير مدعومة." });
  }

  const ip = String(req.headers["x-forwarded-for"] || req.socket?.remoteAddress || "unknown").split(",")[0].trim();\n  const now = Date.now();\n  const previous = requestCounts.get(ip);\n  if (previous && now - previous.startedAt < WINDOW_MS && previous.count >= MAX_REQUESTS) {\n    return res.status(429).json({ error: "طلبات كثيرة خلال وقت قصير. انتظر دقيقة ثم حاول مجدداً." });\n  }\n  if (!previous || now - previous.startedAt >= WINDOW_MS) requestCounts.set(ip, { startedAt: now, count: 1 });\n  else requestCounts.set(ip, { ...previous, count: previous.count + 1 });\n\n  if (!process.env.OPENAI_API_KEY) {
    return res.status(503).json({
      error: "لم يتم إعداد مفتاح الذكاء الاصطناعي على الخادم بعد."
    });
  }

  try {
    const body = req.body || {};
    const messages = Array.isArray(body.messages) ? body.messages : [];
    if (!messages.length || messages.length > 20) {
      return res.status(400).json({ error: "أرسل من 1 إلى 20 رسالة." });
    }

    const input = messages.map((item) => {
      const role = item && item.role === "assistant" ? "assistant" : "user";
      const content = String(item && item.content || "").trim().slice(0, 4000);
      return { role, content };
    }).filter((item) => item.content);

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
        instructions: "أنت SAFLOUH، مساعد شخصي ذكي يتحدث العربية. أجب بالعربية الواضحة، وافهم اللهجة التونسية، وكن ودوداً ومفيداً ومختصراً عند الحاجة. لا تدّع تنفيذ إجراءات على الهاتف أو الإنترنت ما لم تكن قد نُفذت فعلاً. إذا لم تعرف شيئاً فقل ذلك بوضوح.",
        input,
        max_output_tokens: 700
      })
    });

    const data = await response.json();
    if (!response.ok) {
      console.error("OpenAI API error:", data);
      return res.status(502).json({
        error: "تعذر الوصول إلى خدمة الذكاء الاصطناعي. تحقق من إعدادات API وحاول مجدداً."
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
    console.error("SAFLOUH server error:", error);
    return res.status(500).json({ error: "حدث خطأ داخلي. حاول مرة أخرى." });
  }
}
