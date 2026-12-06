package com.mrboomdev.scrollix.platform

/** What a platform did with a link the reader asked to share. */
enum class TextShareOutcome {
    /** The system share sheet opened. */
    Shared,

    /** The platform has no share sheet, so the link was copied instead. */
    Copied,

    Failed
}

/**
 * Hands [text] to the platform's sharing surface: the system share sheet on
 * Android, and the clipboard on desktop, which has nothing to share into.
 */
expect fun shareText(text: String, title: String? = null): TextShareOutcome
