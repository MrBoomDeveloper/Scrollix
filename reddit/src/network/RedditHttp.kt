package com.mrboomdev.scrollix.data.reddit.network

/** Status, body and headers of one HTTP answer, including non-2xx ones. */
internal data class RedditHttpResponse(
    val status: Int,
    val body: String,
    val headers: Map<String, List<String>> = emptyMap()
) {
    /** First value of [name], matched without regard to case. */
    fun header(name: String): String? = headerValues(name).firstOrNull()

    /** Every value of [name], including repeated `set-cookie` headers. */
    fun headerValues(name: String): List<String> =
        headers.entries.firstOrNull { (key, _) -> key.equals(name, ignoreCase = true) }
            ?.value.orEmpty()
}

/**
 * Executes one HTTP request for the Reddit provider.
 *
 * Reddit rejects unknown user agents and answers 401/403 for an expired or
 * blocked token, so the caller needs the status and body of every answer
 * instead of a plain body-or-null. Returns null only for transport failures.
 */
internal expect suspend fun redditHttpRequest(
    url: String,
    method: String = "GET",
    headers: Map<String, String> = emptyMap(),
    body: ByteArray? = null,
    contentType: String? = null,
    timeoutSeconds: Int = 30
): RedditHttpResponse?

/** Reads binary media (post images) without decoding it as text. */
internal expect suspend fun redditHttpBytes(
    url: String,
    headers: Map<String, String> = emptyMap(),
    timeoutSeconds: Int = 60
): ByteArray?

/** Builds the `Basic` header the token endpoint expects for a public client. */
internal expect fun redditBasicAuth(username: String, password: String): String
