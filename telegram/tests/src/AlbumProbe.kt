package com.mrboomdev.scrollix.testing

import kotlinx.coroutines.delay
import java.io.File
import com.mrboomdev.scrollix.data.api.TelegramSession
import com.mrboomdev.scrollix.data.model.OutgoingAttachment

/**
 * Narrows down the album failure: the same file twice, a photo plus a video,
 * two documents and two photos. Only used when SCROLLIX_ALBUM_PROBE is set.
 */
suspend fun runAlbumProbe(session: TelegramSession, chat: String, media: File) {
    val photo = File(media, "photo.png")
    val photo2 = File(media, "photo2.png")
    val video = File(media, "anim.mp4")
    val file = File(media, "file.txt")

    suspend fun attempt(name: String, attachments: List<OutgoingAttachment>) {
        val result = session.sendFiles(chat, attachments, caption = "scrollix album probe")
        println("PROBE $name -> ${result.exceptionOrNull()?.message ?: "ok"}")
        delay(2_000)
    }

    if (photo.isFile) attempt("same photo twice", List(2) { OutgoingAttachment(photo.absolutePath, true) })
    if (photo.isFile && video.isFile) attempt(
        "photo+video",
        listOf(OutgoingAttachment(photo.absolutePath, true), OutgoingAttachment(video.absolutePath, false))
    )
    if (file.isFile) attempt("same document twice", List(2) { OutgoingAttachment(file.absolutePath, false) })
    if (photo.isFile && photo2.isFile) attempt(
        "two different photos",
        listOf(OutgoingAttachment(photo.absolutePath, true), OutgoingAttachment(photo2.absolutePath, true))
    )
}