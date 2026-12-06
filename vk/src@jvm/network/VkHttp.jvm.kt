package com.mrboomdev.scrollix.data.vk.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.util.concurrent.TimeUnit

private val client: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()
}

internal actual suspend fun vkHttpRequest(
    url: String,
    method: String,
    contentType: String?,
    body: ByteArray?,
    timeoutSeconds: Int
): String? = vkHttpResponse(url, method, contentType, body, timeoutSeconds)
    ?.takeIf { response -> response.status in 200..299 }
    ?.body

internal actual suspend fun vkHttpResponse(
    url: String,
    method: String,
    contentType: String?,
    body: ByteArray?,
    timeoutSeconds: Int
): VkHttpResponse? = withContext(Dispatchers.IO) {
    runCatching {
        val mediaType = contentType?.toMediaTypeOrNull()
        val requestBody = when {
            body != null -> body.toRequestBody(mediaType)
            method == "POST" -> ByteArray(0).toRequestBody(mediaType)
            else -> null
        }

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Scrollix/1.0")
            .header("Accept", "application/json")
            .apply { if (requestBody != null) method(method, requestBody) else get() }
            .build()

        client.newBuilder()
            .readTimeout(timeoutSeconds.toLong(), TimeUnit.SECONDS)
            .build()
            .newCall(request)
            .execute()
            .use { response ->
                VkHttpResponse(
                    status = response.code,
                    body = response.body?.string().orEmpty()
                )
            }
    }.getOrNull()
}

internal actual suspend fun vkHttpBytes(
    url: String,
    timeoutSeconds: Int
): ByteArray? = withContext(Dispatchers.IO) {
    runCatching {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36")
            .header("Accept", "image/avif,image/webp,image/png,image/*,*/*;q=0.8")
            .get()
            .build()

        client.newBuilder()
            .readTimeout(timeoutSeconds.toLong(), TimeUnit.SECONDS)
            .build()
            .newCall(request)
            .execute()
            .use { response ->
                if (response.code !in 200..299) return@use null
                response.body?.bytes()
            }
    }.getOrNull()
}

internal actual suspend fun vkReadFileBytes(path: String): ByteArray? =
    withContext(Dispatchers.IO) {
        runCatching { File(path).readBytes() }.getOrNull()
    }
