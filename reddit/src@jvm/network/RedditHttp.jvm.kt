package com.mrboomdev.scrollix.data.reddit.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

private val client: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()
}

internal actual suspend fun redditHttpRequest(
    url: String,
    method: String,
    headers: Map<String, String>,
    body: ByteArray?,
    contentType: String?,
    timeoutSeconds: Int
): RedditHttpResponse? = withContext(Dispatchers.IO) {
    runCatching {
        val mediaType = contentType?.toMediaTypeOrNull()
        val requestBody = when {
            body != null -> body.toRequestBody(mediaType)
            method == "POST" -> ByteArray(0).toRequestBody(mediaType)
            else -> null
        }

        val request = Request.Builder()
            .url(url)
            .apply { headers.forEach { (name, value) -> header(name, value) } }
            .apply { if (requestBody != null) method(method, requestBody) else get() }
            .build()

        client.newBuilder()
            .readTimeout(timeoutSeconds.toLong(), TimeUnit.SECONDS)
            .build()
            .newCall(request)
            .execute()
            .use { response ->
                RedditHttpResponse(
                    status = response.code,
                    body = response.body?.string().orEmpty(),
                    headers = response.headers.toMultimap()
                )
            }
    }.getOrNull()
}

internal actual suspend fun redditHttpBytes(
    url: String,
    headers: Map<String, String>,
    timeoutSeconds: Int
): ByteArray? = withContext(Dispatchers.IO) {
    runCatching {
        val request = Request.Builder()
            .url(url)
            .apply { headers.forEach { (name, value) -> header(name, value) } }
            .get()
            .build()

        client.newBuilder()
            .readTimeout(timeoutSeconds.toLong(), TimeUnit.SECONDS)
            .build()
            .newCall(request)
            .execute()
            .use { response ->
                if (!response.isSuccessful) return@withContext null
                response.body?.bytes()
            }
    }.getOrNull()
}

internal actual fun redditBasicAuth(username: String, password: String): String =
    Credentials.basic(username, password)
