package com.mrboomdev.scrollix.data.reddit

import kotlinx.coroutines.CoroutineScope
import com.mrboomdev.scrollix.data.model.AccountRecord
import com.mrboomdev.scrollix.data.provider.AccountSession
import com.mrboomdev.scrollix.data.provider.MessengerProvider
import com.mrboomdev.scrollix.data.provider.ProviderCapabilities
import com.mrboomdev.scrollix.data.storage.PlatformStorage

/** Provider id used by dialog records and the account store. */
const val RedditProviderId: String = "reddit"

data object RedditProvider : MessengerProvider {
    override val id: String = RedditProviderId
    override val displayName: String = "Reddit"

    // One Reddit reader per install: accounts share the same token and feeds,
    // so adding it twice would only duplicate them.
    override val capabilities: ProviderCapabilities = ProviderCapabilities(
        multipleAccounts = false,
        dialogs = true,
        oauth = true
    )

    override fun createSession(
        account: AccountRecord,
        storage: PlatformStorage,
        scope: CoroutineScope
    ): AccountSession = RedditSession(
        account = account,
        storage = storage,
        parentScope = scope
    )
}
