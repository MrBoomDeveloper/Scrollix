package com.mrboomdev.scrollix.features.home.workspaces

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class WorkspaceIconCatalogTest {
    @Test
    fun `the bundled catalog loads and resolves a symbol`(): Unit = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default)

        WorkspaceIconCatalog.ensureLoaded(scope)

        val state = withTimeout(30_000) {
            WorkspaceIconCatalog.state.first { current ->
                current is WorkspaceIconCatalogState.Ready ||
                    current is WorkspaceIconCatalogState.Error
            }
        }

        val ready = assertIs<WorkspaceIconCatalogState.Ready>(state)

        assertTrue(ready.icons.size > 3_000)
        assertTrue(ready.icons.any { icon -> icon.name == "home" })
        assertNotNull(WorkspaceIconCatalog.imageVector("home"))
        Unit
    }
}
