package com.mrboomdev.scrollix

/**
 * What a validated link is: one this client opens itself, or one that belongs
 * to the system browser.
 */
enum class DeepLinkKind {
    /** A Telegram link: a provider resolves it into a chat, profile or app. */
    Telegram,

    /** A VK link: opened by a VK session when one can resolve the profile. */
    Vk,

    /** A MAX link: opened by a MAX session when one can resolve the profile. */
    Max,

    /** A plain http(s) link, handed to the browser. */
    Web
}

/** A link that passed validation, with the scheme already decided. */
data class ValidatedDeepLink(
    val url: String,
    val kind: DeepLinkKind
)

/**
 * Validates a link before anything acts on it.
 *
 * An app that opens links from the outside is an entry point: a launcher, a
 * browser, another app's intent. Accepting anything that merely *contains*
 * `t.me/` let `https://example.com/?next=t.me/x` and `javascript:` URLs through,
 * and a scheme like `file:` or `intent:` could reach a component this client
 * never meant to expose. So the host is parsed and compared exactly, only
 * `http`, `https` and `tg` schemes are accepted, and control characters or
 * whitespace inside a URL are refused.
 */
internal fun validateDeepLink(raw: String): ValidatedDeepLink? {
    val link = raw.trim()

    if (link.isEmpty() || link.length > MaxDeepLinkLength) return null

    // A URL never contains whitespace or control characters; their presence is
    // a sign of a hand-crafted intent, so the link is dropped instead of fixed.
    if (link.any { character -> character.isWhitespace() || character.isISOControl() }) {
        return null
    }

    val schemeSeparator = link.indexOf("://")
    if (schemeSeparator <= 0) return null

    val scheme = link.substring(0, schemeSeparator).lowercase()

    when (scheme) {
        "tg" -> {
            val target = link.substring(schemeSeparator + 3)
            return if (target.isBlank() || target.startsWith("/")) null else {
                ValidatedDeepLink(link, DeepLinkKind.Telegram)
            }
        }

        "http", "https" -> {
            val authority = link
                .substring(schemeSeparator + 3)
                // The authority ends at the first path, query or fragment.
                .substringBefore('/')
                .substringBefore('?')
                .substringBefore('#')
                // Userinfo is stripped: `t.me@evil.example` must not pass.
                .substringAfterLast('@')
                .lowercase()

            if (authority.isEmpty()) return null

            val host = authority
                .substringBefore(':')
                .removeSuffix(".")

            return when (host) {
                in TelegramHosts -> ValidatedDeepLink(link, DeepLinkKind.Telegram)
                in VkHosts -> ValidatedDeepLink(link, DeepLinkKind.Vk)
                in MaxHosts -> ValidatedDeepLink(link, DeepLinkKind.Max)
                else -> ValidatedDeepLink(link, DeepLinkKind.Web)
            }
        }

        else -> return null
    }
}

/** Hosts whose links the provider resolves inside the app. Matched exactly. */
private val TelegramHosts = setOf(
    "t.me",
    "www.t.me",
    "telegram.me",
    "www.telegram.me",
    "telegram.dog"
)

/** VK hosts whose profile links a VK session resolves itself. */
private val VkHosts = setOf(
    "vk.com",
    "www.vk.com",
    "m.vk.com",
    "vk.ru",
    "www.vk.ru",
    "vk.me",
    "www.vk.me"
)

/** MAX hosts whose profile links a MAX session resolves itself. */
private val MaxHosts = setOf(
    "max.ru",
    "www.max.ru"
)

/** Telegram links are short; anything longer is not one this client produced. */
private const val MaxDeepLinkLength = 2048
