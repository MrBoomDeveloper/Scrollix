package com.mrboomdev.scrollix.data.provider
import com.mrboomdev.scrollix.data.model.AccountRecord
import com.mrboomdev.scrollix.data.model.Dialog
import com.mrboomdev.scrollix.data.model.AccountDialogEntry
import com.mrboomdev.scrollix.data.model.DialogIdentity


object DialogAggregator {
    fun aggregate(
        accounts: List<AccountRecord>,
        dialogsByAccount: Map<String, List<Dialog>>
    ): List<AccountDialogEntry> {
        val entries = accounts.flatMap { account ->
            dialogsByAccount[account.id].orEmpty().map { dialog ->
                AccountDialogEntry(
                    account = account,
                    dialog = dialog
                )
            }
        }

        val accountsByIdentity = mutableMapOf<DialogIdentity, MutableSet<String>>()
        for (entry in entries) {
            accountsByIdentity
                .getOrPut(entry.dialog.identity) { mutableSetOf() }
                .add(entry.account.id)
        }

        return entries
            .map { entry ->
                entry.copy(
                    showAccountBadge = accountsByIdentity[entry.dialog.identity]
                        .orEmpty()
                        .size > 1
                )
            }
            .sortedWith(
                // `order` is provider-specific (TDLib uses a huge sort key,
                // MAX stores the last event time), so mixed account lists have
                // to compare the shared last message timestamp. Pins are a
                // local preference and are applied by the chat list itself;
                // a provider-side pin does not move a row here.
                compareByDescending<AccountDialogEntry> { it.dialog.timestamp }
                    .thenBy { it.dialog.title.lowercase() }
            )
    }
}
