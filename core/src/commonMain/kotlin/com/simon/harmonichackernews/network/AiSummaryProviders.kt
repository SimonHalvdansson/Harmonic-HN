package com.simon.harmonichackernews.network

object AiSummaryProviders {
    const val PROVIDER_OPENAI: String = "openai"
    const val PROVIDER_ANTHROPIC: String = "anthropic"
    const val PROVIDER_OPENROUTER: String = "openrouter"
    const val PROVIDER_GOOGLE: String = "google"
    private val ROUTING_VARIANTS = listOf(
        ":free", ":floor", ":nitro", ":online", ":extended", ":exacto"
    )

    val OPENAI: Provider = Provider(
        PROVIDER_OPENAI,
        "OpenAI",
        "https://api.openai.com/v1",
        "OpenAI",
        "openai"
    )

    val ANTHROPIC: Provider = Provider(
        PROVIDER_ANTHROPIC,
        "Anthropic",
        "https://api.anthropic.com/v1",
        "Anthropic",
        "anthropic"
    )

    val defaultProvider: Provider = Provider(
        PROVIDER_OPENROUTER,
        "OpenRouter",
        "https://openrouter.ai/api/v1",
        null,
        null
    )

    val GOOGLE: Provider = Provider(
        PROVIDER_GOOGLE,
        "Google",
        "https://generativelanguage.googleapis.com/v1beta/openai",
        "Google AI Studio",
        "google"
    )

    val PROVIDERS: List<Provider> = listOf(
        defaultProvider,
        OPENAI,
        ANTHROPIC,
        GOOGLE
    )

    val defaultBaseUrl: String
        get() = defaultProvider.baseUrl

    fun getProviderForBaseUrl(baseUrl: String?): Provider? {
        val normalizedUrl = normalizeUrl(baseUrl)
        if (normalizedUrl.isEmpty()) {
            return defaultProvider
        }

        PROVIDERS.firstOrNull { normalizeUrl(it.baseUrl) == normalizedUrl }?.let { return it }

        val host = normalizedUrl.toNetworkUrlOrNull()?.host?.lowercase() ?: return null
        return when (host) {
            "api.openai.com" -> OPENAI
            "api.anthropic.com" -> ANTHROPIC
            "openrouter.ai" -> defaultProvider
            "generativelanguage.googleapis.com" -> GOOGLE
            else -> if (host.endsWith(".openrouter.ai")) defaultProvider else null
        }
    }

    fun getModelForRequest(baseUrl: String?, model: String?): String =
        toProviderModelId(getProviderForBaseUrl(baseUrl), model)

    fun toProviderModelId(provider: Provider?, openRouterModelId: String?): String {
        if (provider == null) return openRouterModelId.orEmpty()
        var modelId = openRouterModelId.orEmpty().trim { it <= ' ' }
        if (provider == defaultProvider) return modelId

        modelId = modelId.removePrefix("${provider.catalogAuthor}/")

        // OpenRouter routing variants are not part of direct-provider model IDs. Match only
        // known suffixes so direct IDs such as OpenAI fine-tunes beginning with "ft:" survive.
        for (routingVariant in ROUTING_VARIANTS) {
            if (modelId.endsWith(routingVariant)) {
                modelId = modelId.substring(0, modelId.length - routingVariant.length)
                break
            }
        }
        // Anthropic's own IDs are fully dash-delimited ("claude-haiku-5-5"), whereas OpenRouter
        // uses dots in version numbers ("claude-haiku-5.5").
        if (provider == ANTHROPIC) {
            modelId = modelId.replace('.', '-')
        }
        return modelId
    }

    fun usesDeepSeekCatalogIds(baseUrl: String?): Boolean =
        normalizeUrl(baseUrl).toNetworkUrlOrNull()?.host.equals("api.deepseek.com", ignoreCase = true)

    fun deepSeekCatalogSelection(model: AiModel): AiModel {
        if (!model.openRouterId.startsWith("deepseek/")) return model
        val directId = model.openRouterId.removePrefix("deepseek/")
        val suffix = ROUTING_VARIANTS.firstOrNull { directId.endsWith(it) }
        return model.copy(requestId = if (suffix == null) directId else directId.removeSuffix(suffix))
    }

    fun toOpenRouterModelId(provider: Provider?, providerModelId: String?): String {
        val modelId = providerModelId.orEmpty().trim { it <= ' ' }
        if (modelId.isEmpty() || provider?.catalogAuthor == null || modelId.contains("/")) {
            return modelId
        }
        if (PROVIDER_ANTHROPIC == provider.id) {
            return provider.catalogAuthor + "/" + restoreVersionDots(modelId)
        }
        return provider.catalogAuthor + "/" + modelId
    }

    private fun restoreVersionDots(dashedModelId: String): String {
        val segments = dashedModelId.split('-')
        return buildString {
            segments.forEachIndexed { index, segment ->
                if (index > 0) {
                    val joinsVersionDigits = isSingleDigit(segments[index - 1]) && isSingleDigit(segment)
                    append(if (joinsVersionDigits) '.' else '-')
                }
                append(segment)
            }
        }
    }

    private fun isSingleDigit(segment: String): Boolean = segment.length == 1 && segment[0].isDigit()

    fun translateModelId(
        oldProvider: Provider, newProvider: Provider,
        modelId: String?
    ): String {
        val openRouterId = toOpenRouterModelId(oldProvider, modelId)
        if (openRouterId.isEmpty()) {
            return ""
        }
        if (PROVIDER_OPENROUTER == newProvider.id) {
            return openRouterId
        }
        if (newProvider.catalogAuthor != null
            && openRouterId.startsWith(newProvider.catalogAuthor + "/")
        ) {
            return toProviderModelId(newProvider, openRouterId)
        }
        return ""
    }

    fun isAnthropicBaseUrl(baseUrl: String?): Boolean {
        return getProviderForBaseUrl(baseUrl)?.id == PROVIDER_ANTHROPIC
    }

    fun normalizeUrl(url: String?): String {
        var normalized = url.orEmpty().trim { it <= ' ' }
        while (normalized.endsWith("/") && normalized.length > 1) {
            normalized = normalized.substring(0, normalized.length - 1)
        }
        return normalized
    }

    class Provider internal constructor(
        val id: String, val label: String, val baseUrl: String,
        val catalogProvider: String?, val catalogAuthor: String?
    )
}
