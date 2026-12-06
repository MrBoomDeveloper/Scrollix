package com.mrboomdev.scrollix.platform

import com.mrboomdev.scrollix.data.storage.AndroidAppContext

import android.content.Intent

actual fun shareText(text: String, title: String?): TextShareOutcome {
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_TEXT, text)

    if (!title.isNullOrBlank()) {
        send.putExtra(Intent.EXTRA_SUBJECT, title)
    }

    // The context is the application, not an activity, so the chooser has to
    // open in its own task.
    val chooser = Intent.createChooser(send, title)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    return runCatching {
        AndroidAppContext.context.startActivity(chooser)
        TextShareOutcome.Shared
    }.getOrDefault(TextShareOutcome.Failed)
}
