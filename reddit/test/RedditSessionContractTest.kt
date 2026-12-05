package com.mrboomdev.scrollix.data.reddit

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import com.mrboomdev.scrollix.data.contract.AccountSessionContract
import com.mrboomdev.scrollix.data.provider.AccountSession
import com.mrboomdev.scrollix.data.storage.PlatformStorage

class RedditSessionContractTest : AccountSessionContract() {
    override val provider = RedditProvider

    override fun createSession(
        storage: PlatformStorage,
        scope: CoroutineScope
    ): AccountSession = RedditSession(
        account = account,
        storage = storage,
        parentScope = scope
    )

    @Test
    fun providerMetadataFollowsTheContract() {
        verifyProvider()
    }

    @Test
    fun sessionFollowsTheContract() = runBlocking {
        verifySession()
    }
}
