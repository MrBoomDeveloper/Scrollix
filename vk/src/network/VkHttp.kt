package com.mrboomdev.scrollix.data.vk.network

/**
 * Executes one HTTP request and returns the response body of a 2xx answer.
 *
 * VK's API, the upload servers and the Long Poll endpoint all speak plain
 * HTTP, so the provider keeps a single platform hook instead of one per
 * endpoint. [body] is already encoded by the caller (form or multipart), which
 * keeps the encoding logic testable in common code.
 *
 * Returns null for any transport failure or non-2xx status.
 */
internal expect suspend fun vkHttpRequest(
    url: String,
    method: String = "GET",
    contentType: String? = null,
    body: ByteArray? = null,
    timeoutSeconds: Int = 30
): String?

/** Status and body of one answer, including non-2xx ones. */
internal data class VkHttpResponse(
    val status: Int,
    val body: String
)

/**
 * Executes one request and keeps the body even when the status is an error.
 *
 * `oauth.vk.com/token` reports a refused sign-in with a 4xx status and a JSON
 * body (`need_captcha`, `need_validation`, flood control), so the sign-in path
 * cannot use [vkHttpRequest], which drops everything but a 2xx body.
 */
internal expect suspend fun vkHttpResponse(
    url: String,
    method: String = "GET",
    contentType: String? = null,
    body: ByteArray? = null,
    timeoutSeconds: Int = 30
): VkHttpResponse?

/**
 * Downloads a binary resource, such as a captcha picture.
 *
 * The image endpoints look at the user agent and the accepted types, and hand
 * a browser-like request the picture while refusing anything else, so this is
 * separate from the JSON calls above.
 */
internal expect suspend fun vkHttpBytes(
    url: String,
    timeoutSeconds: Int = 30
): ByteArray?

/** Reads a local attachment into memory for upload. Null when unreadable. */
internal expect suspend fun vkReadFileBytes(path: String): ByteArray?
