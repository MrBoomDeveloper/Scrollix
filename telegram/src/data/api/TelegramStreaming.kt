package com.mrboomdev.scrollix.data.api

import dev.g000sha256.tdl.TdlResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.RandomAccessFile

/**
 * TDLib serves files in pieces: `downloadFile` takes a window and requires
 * both the offset and the length to be multiples of this block size, so a
 * caller that wants an arbitrary range is answered with the block around it.
 */
private const val RangeBlock = 4096L

/** Priority a streaming read runs at, above background prefetches. */
private const val StreamPriority = 32

/**
 * One window of a Telegram file, read without waiting for the whole download.
 *
 * The piece lands in the same partial file TDLib keeps for the file, which is
 * why the bytes are taken from that file at the exact offset afterwards
 * instead of being returned by the call.
 */
internal suspend fun TelegramSession.loadMediaRangeImpl(
    fileId: Int,
    offset: Long,
    length: Long
): ByteArray? {
    if (fileId == 0 || length <= 0L || offset < 0L) return null

    val start = (offset / RangeBlock) * RangeBlock
    val skip = (offset - start).toInt()
    val wanted = skip + length
    val limit = ((wanted + RangeBlock - 1) / RangeBlock) * RangeBlock

    return try {
        when (val result = client.downloadFile(
            fileId = fileId,
            priority = StreamPriority,
            offset = start,
            limit = limit,
            synchronous = true
        )) {
            is TdlResult.Success -> withContext(Dispatchers.IO) {
                val path = result.result.local.path
                if (path.isBlank()) return@withContext null

                readFileRange(path, start, limit)?.let { chunk ->
                    if (skip >= chunk.size) {
                        null
                    } else {
                        chunk.copyOfRange(skip, chunk.size)
                    }
                }
            }

            is TdlResult.Failure -> null
        }
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        null
    }
}

/** Reads at most [length] bytes of [path] from [offset]. */
private fun readFileRange(path: String, offset: Long, length: Long): ByteArray? {
    return runCatching {
        RandomAccessFile(path, "r").use { file ->
            if (file.length() <= offset) return@use null

            val available = (file.length() - offset).coerceAtMost(length).toInt()
            if (available <= 0) return@use null

            val bytes = ByteArray(available)
            file.seek(offset)
            file.readFully(bytes)

            bytes
        }
    }.getOrNull()
}
