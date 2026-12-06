package com.mrboomdev.scrollix.features.dialog

import com.mrboomdev.scrollix.data.model.ChatRole
import com.mrboomdev.scrollix.data.model.Dialog
import com.mrboomdev.scrollix.data.model.DialogIdentity
import com.mrboomdev.scrollix.data.model.DialogKind
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DialogChatCapabilitiesTest {

    @Test
    fun reportIsOfferedToAMemberOfAGroup() {
        assertTrue(
            canReportMessages(
                dialog(kind = DialogKind.Group, role = ChatRole.Member),
                supportsReporting = true
            )
        )
    }

    @Test
    fun reportIsHiddenFromAdminsOwnersAndSavedMessages() {
        assertFalse(
            canReportMessages(
                dialog(kind = DialogKind.Group, role = ChatRole.Administrator),
                supportsReporting = true
            )
        )
        assertFalse(
            canReportMessages(
                dialog(kind = DialogKind.Channel, role = ChatRole.Owner),
                supportsReporting = true
            )
        )
        assertFalse(
            canReportMessages(
                dialog(kind = DialogKind.Direct, role = null, saved = true),
                supportsReporting = true
            )
        )
        assertFalse(
            canReportMessages(
                dialog(kind = DialogKind.Secret, role = null),
                supportsReporting = true
            )
        )
        assertFalse(
            canReportMessages(
                dialog(kind = DialogKind.Direct, role = null),
                supportsReporting = false
            )
        )
    }

    @Test
    fun autoDeleteNeedsTheChangeInfoRight() {
        assertTrue(
            canSetAutoDelete(
                dialog(
                    kind = DialogKind.Group,
                    role = ChatRole.Administrator,
                    canChangeInfo = true
                ),
                supportsAutoDelete = true
            )
        )
        assertFalse(
            canSetAutoDelete(
                dialog(kind = DialogKind.Group, role = ChatRole.Member),
                supportsAutoDelete = true
            )
        )
        assertFalse(
            canSetAutoDelete(
                dialog(kind = DialogKind.Channel, role = ChatRole.Owner),
                supportsAutoDelete = true
            )
        )
        assertTrue(
            canSetAutoDelete(
                dialog(kind = DialogKind.Channel, role = ChatRole.Owner, canChangeInfo = true),
                supportsAutoDelete = true
            )
        )
    }

    @Test
    fun autoDeleteIsAvailableForDirectChatsOnly() {
        assertTrue(
            canSetAutoDelete(
                dialog(kind = DialogKind.Direct, role = null),
                supportsAutoDelete = true
            )
        )
        assertFalse(
            canSetAutoDelete(
                dialog(kind = DialogKind.Direct, role = null, saved = true),
                supportsAutoDelete = true
            )
        )
        assertFalse(
            canSetAutoDelete(
                dialog(kind = DialogKind.Secret, role = null),
                supportsAutoDelete = true
            )
        )
        assertFalse(
            canSetAutoDelete(
                dialog(kind = DialogKind.Direct, role = null),
                supportsAutoDelete = false
            )
        )
    }

    private fun dialog(
        kind: DialogKind,
        role: ChatRole?,
        saved: Boolean = false,
        canManage: Boolean = false,
        canChangeInfo: Boolean = false
    ) = Dialog(
        providerId = "telegram",
        accountId = "account",
        providerDialogId = "dialog",
        identity = DialogIdentity(providerId = "telegram", remoteId = "dialog"),
        kind = kind,
        title = "Chat",
        preview = "",
        timestamp = 0,
        role = role,
        canManageChat = canManage,
        canChangeInfo = canChangeInfo,
        isSavedMessages = saved
    )
}
