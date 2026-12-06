package com.mrboomdev.scrollix.features.home

import kotlin.test.Test
import kotlin.test.assertEquals

class HomeFolderPageTest {

    @Test
    fun `all is a page only while the chip is shown`() {
        assertEquals(0, folderPageFor(TAB_ALL, isAllShown = true))
        assertEquals(0, folderPageFor(TAB_ALL, isAllShown = false))
    }

    @Test
    fun `every tab shifts by the all page`() {
        assertEquals(1, folderPageFor(TAB_DIRECT, isAllShown = true))
        assertEquals(2, folderPageFor(TAB_GROUPS, isAllShown = true))
        assertEquals(3, folderPageFor(TAB_CHANNELS, isAllShown = true))
        assertEquals(4, folderPageFor(TAB_BOTS, isAllShown = true))

        assertEquals(0, folderPageFor(TAB_DIRECT, isAllShown = false))
        assertEquals(1, folderPageFor(TAB_GROUPS, isAllShown = false))
        assertEquals(2, folderPageFor(TAB_CHANNELS, isAllShown = false))
        assertEquals(3, folderPageFor(TAB_BOTS, isAllShown = false))
    }

    @Test
    fun `the pages keep the chip order`() {
        assertEquals(
            listOf(
                HomePage.All,
                HomePage.Tab(TAB_DIRECT),
                HomePage.Tab(TAB_GROUPS),
                HomePage.Tab(TAB_CHANNELS),
                HomePage.Tab(TAB_BOTS)
            ),
            homePages(isAllShown = true)
        )

        assertEquals(4, homePages(isAllShown = false).size)
    }
}
