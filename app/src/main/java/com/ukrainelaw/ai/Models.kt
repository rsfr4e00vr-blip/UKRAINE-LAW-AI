package com.ukrainelaw.ai

data class Source(val title: String, val url: String)
data class ChatMessage(val role: String, val text: String, val sources: List<Source> = emptyList())
data class LawInfo(val key: String, val title: String, val path: String, val hints: List<String>, val sourceUrl: String? = null) {
    val url: String get() = sourceUrl?.takeIf { it.startsWith("https://zakon.rada.gov.ua/") || it.startsWith("https://data.rada.gov.ua/ogd/zak/perv/text/") }
        ?: if (path.isNotBlank()) "https://zakon.rada.gov.ua/laws/show/$path" else "https://zakon.rada.gov.ua/laws"
}
data class Article(val number: String, val body: String)
data class Hit(val law: LawInfo, val number: String, val text: String)

object LawCatalog {
    val all = listOf(
        LawInfo("constitution", "Конституція України", "254к/96-вр", listOf("конституц")),
        LawInfo("police", "Закон України «Про Національну поліцію»", "580-19",
            listOf("поліці", "полиц", "тцк", "дорог", "авто", "машин", "зупин", "блокпост", "перевірк")),
        LawInfo("mobilization", "Закон України «Про мобілізаційну підготовку та мобілізацію»", "3543-12",
            listOf("мобілізац", "тцк", "військов", "військово-обліков", "повістк")),
        LawInfo("draft_procedure", "Постанова КМУ № 560 — порядок призову під час мобілізації", "560-2024-п",
            listOf("тцк", "повістк", "військово-обліков", "перевірк документів", "мобілізац")),
        LawInfo("military", "Закон України «Про військовий обов’язок і військову службу»", "2232-12",
            listOf("військовий обов", "військову службу", "військовозобов")),
        LawInfo("civil", "Цивільний кодекс України", "435-15", listOf("цивільного кодексу", "цивільний кодекс", "цк ")),
        LawInfo("criminal", "Кримінальний кодекс України", "2341-14", listOf("кримінального кодексу", "кримінальний кодекс", "кк ")),
        LawInfo("kpk", "Кримінальний процесуальний кодекс України", "4651-17", listOf("кримінального процесуального", "кпк")),
        LawInfo("koap", "Кодекс України про адміністративні правопорушення", "80731-10", listOf("купап", "адміністративних правопорушень", "адміністративні правопорушення")),
        LawInfo("labor", "Кодекс законів про працю України", "322-08", listOf("кзпп", "про працю", "трудового кодексу")),
        LawInfo("family", "Сімейний кодекс України", "2947-14", listOf("сімейного кодексу", "сімейний кодекс")),
        LawInfo("cpk", "Цивільний процесуальний кодекс України", "1618-15", listOf("цивільного процесуального", "цпк")),
        LawInfo("economic", "Господарський кодекс України", "436-15", listOf("господарського кодексу", "господарський кодекс")),
        LawInfo("tax", "Податковий кодекс України", "2755-17", listOf("податков")),
        LawInfo("housing", "Житловий кодекс Української РСР", "5464-10", listOf("житлового кодексу", "житловий кодекс")),
        LawInfo("kas", "Кодекс адміністративного судочинства України", "2747-15", listOf("кас ", "адміністративного судочинства")),
        LawInfo("land", "Земельний кодекс України", "2768-14", listOf("земельного кодексу", "земельний кодекс")),
        LawInfo("consumer", "Закон України «Про захист прав споживачів»", "1023-12", listOf("споживач")),
    )
}
enum class ApiKind { ANTHROPIC, OPENAI, GEMINI }
data class Provider(val id: String, val name: String, val kind: ApiKind, val url: String, val defaultModel: String)
object Providers {
    val all = listOf(
        Provider("anthropic", "Claude (Anthropic)", ApiKind.ANTHROPIC, "https://api.anthropic.com/v1/messages", "claude-sonnet-5-5"),
        Provider("openai", "OpenAI", ApiKind.OPENAI, "https://api.openai.com/v1/chat/completions", "gpt-4o-mini"),
        Provider("gemini", "Google Gemini", ApiKind.GEMINI, "https://generativelanguage.googleapis.com/v1beta/models", "gemini-3.8-flash"),
        Provider("openrouter", "OpenRouter", ApiKind.OPENAI, "https://openrouter.ai/api/v1/chat/completions", "openai/gpt-4o-mini"),
        Provider("groq", "Groq", ApiKind.OPENAI, "https://api.groq.com/openai/v1/chat/completions", "llama-3.3-70b-versatile"),
        Provider("deepseek", "DeepSeek", ApiKind.OPENAI, "https://api.deepseek.com/chat/completions", "deepseek-chat"),
        Provider("mistral", "Mistral", ApiKind.OPENAI, "https://api.mistral.ai/v1/chat/completions", "mistral-large-latest"),
        Provider("custom", "Свій (OpenAI-сумісний)", ApiKind.OPENAI, "", ""),
    )
    fun byId(id: String): Provider = all.firstOrNull { it.id == id } ?: all.first()
}