package com.mrboomdev.scrollix.platform

import java.awt.Toolkit
import java.awt.datatransfer.StringSelection

/**
 * Desktop has no share sheet, so a shared link goes to the clipboard. The
 * caller says so with a notice; copying quietly instead would look like the
 * button did nothing.
 */
actual fun shareText(text: String, title: String?): TextShareOutcome = runCatching {
    Toolkit.getDefaultToolkit()
        .systemClipboard
        .setContents(StringSelection(text), null)

    TextShareOutcome.Copied
}.getOrDefault(TextShareOutcome.Failed)
