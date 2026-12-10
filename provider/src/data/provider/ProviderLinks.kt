package com.mrboomdev.scrollix.data.provider

/**
 * Extracts the profile handle from a provider web link such as
 * `https://vk.com/durov` or `https://max.ru/u/durov`.
 *
 * Returns null when the link is not an http(s) link on one of [hosts] or has
 * no path segment to read a handle from. Query and fragment are ignored;
 * MAX profile links put the handle after a `u/` segment, VK at the root, and
 * the last segment is the handle in both cases.
 */
fun providerLinkHandle(url: String, hosts: Set<String>): String? {
    val schemeEnd = url.indexOf("://")
    if (schemeEnd <= 0) return null

    val scheme = url.substring(0, schemeEnd).lowercase()
    if (scheme != "http" && scheme != "https") return null

    val rest = url.substring(schemeEnd + 3)
    val authority = rest
        .substringBefore('/')
        .substringBefore('?')
        .substringBefore('#')
        .substringAfterLast('@')
        .lowercase()

    val host = authority.substringBefore(':').removeSuffix(".")
    if (host !in hosts) return null

    val path = rest
        .substringAfter('/', "")
        .substringBefore('?')
        .substringBefore('#')

    return path
        .split('/')
        .lastOrNull { segment -> segment.isNotBlank() }
        ?.removePrefix("@")
        ?.takeIf { handle -> handle.isNotEmpty() && handle.all(::isHandleCharacter) }
}

/** Handles are letters, digits, dots and underscores on both providers. */
private fun isHandleCharacter(character: Char): Boolean {
    return character.isLetterOrDigit() || character == '_' || character == '.'
}
