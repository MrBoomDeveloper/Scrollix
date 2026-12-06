package com.mrboomdev.scrollix.features.dialog

import com.mrboomdev.scrollix.data.model.ChatRole
import com.mrboomdev.scrollix.data.model.Dialog
import com.mrboomdev.scrollix.data.model.DialogKind

/**
 * Whether the message menu may offer "Report". Telegram refuses reports for
 * saved messages and for groups or channels this account owns or administers,
 * and secret chats have no report at all; offering the row there only led to a
 * failing request.
 */
internal fun canReportMessages(
    dialog: Dialog?,
    supportsReporting: Boolean
): Boolean {
    if (!supportsReporting || dialog == null) return false
    if (dialog.isSavedMessages) return false

    return when (dialog.kind) {
        DialogKind.Direct, DialogKind.Bot -> true
        DialogKind.Group, DialogKind.Channel ->
            !dialog.canManageChat &&
                dialog.role != ChatRole.Owner &&
                dialog.role != ChatRole.Administrator
        DialogKind.Secret -> false
    }
}

/**
 * Whether "Auto-delete messages" can actually be changed here. Telegram
 * requires the `canChangeInfo` administrator right in groups and channels
 * (TDLib's `setChatMessageAutoDeleteTime`), not a general management flag;
 * direct chats have their own timer.
 */
internal fun canSetAutoDelete(
    dialog: Dialog?,
    supportsAutoDelete: Boolean
): Boolean {
    if (!supportsAutoDelete || dialog == null) return false
    if (dialog.isSavedMessages) return false

    return when (dialog.kind) {
        DialogKind.Direct, DialogKind.Bot -> true
        DialogKind.Group, DialogKind.Channel -> dialog.canChangeInfo
        DialogKind.Secret -> false
    }
}
