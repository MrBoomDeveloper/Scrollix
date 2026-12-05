package com.mrboomdev.scrollix.data.reddit

import com.mrboomdev.scrollix.data.AppMode
import com.mrboomdev.scrollix.data.provider.ProviderRegistry

/**
 * Registers the Reddit provider with the shared provider registry.
 *
 * Reddit is public-content only and has no test server, so test-server builds
 * never register it: the anonymous session would talk to the production API.
 */
object RedditIntegration {
    fun init() {
        if (!AppMode.isProviderEnabled(RedditProvider.id)) return

        ProviderRegistry.register(RedditProvider)
    }
}
