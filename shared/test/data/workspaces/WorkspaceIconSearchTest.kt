package com.mrboomdev.scrollix.features.home.workspaces

import kotlin.test.Test
import kotlin.test.assertEquals

class WorkspaceIconSearchTest {
    private val icons = listOf(
        WorkspaceIcon(
            name = "work",
            path = "M0 0",
            tags = listOf("briefcase", "job", "office"),
            categories = listOf("action"),
            popularity = 90
        ),
        WorkspaceIcon(
            name = "home",
            path = "M0 0",
            tags = listOf("house", "building"),
            categories = listOf("action"),
            popularity = 100
        ),
        WorkspaceIcon(
            name = "chat_bubble",
            path = "M0 0",
            tags = listOf("message", "speech"),
            categories = listOf("communication"),
            popularity = 80
        )
    )

    @Test
    fun `an empty query keeps the catalog order`() {
        assertEquals(icons, searchWorkspaceIcons(icons, "  "))
    }

    @Test
    fun `a name searches with and without underscores`() {
        assertEquals(
            listOf("chat_bubble"),
            searchWorkspaceIcons(icons, "bubble").map { icon -> icon.name }
        )
        assertEquals(
            listOf("chat_bubble"),
            searchWorkspaceIcons(icons, "chat_bubble").map { icon -> icon.name }
        )
    }

    @Test
    fun `tags and categories are searchable`() {
        assertEquals(
            listOf("home"),
            searchWorkspaceIcons(icons, "house").map { icon -> icon.name }
        )
        assertEquals(
            listOf("chat_bubble"),
            searchWorkspaceIcons(icons, "communication").map { icon -> icon.name }
        )
    }

    @Test
    fun `every token must match`() {
        assertEquals(
            listOf("work"),
            searchWorkspaceIcons(icons, "action office").map { icon -> icon.name }
        )
        assertEquals(emptyList(), searchWorkspaceIcons(icons, "action office house"))
    }

    @Test
    fun `an unknown query returns nothing`() {
        assertEquals(emptyList(), searchWorkspaceIcons(icons, "spaceship"))
    }
}
