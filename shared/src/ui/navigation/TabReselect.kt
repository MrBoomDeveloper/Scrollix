package com.mrboomdev.scrollix.ui.navigation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

/**
 * A tap on the already selected bottom tab has no navigation to do, so the
 * screen behind it scrolls to the top instead. The counter is observed by the
 * screen of that tab.
 */
internal object TabReselect {
    var home by mutableIntStateOf(0)
        private set
    var explore by mutableIntStateOf(0)
        private set
    var search by mutableIntStateOf(0)
        private set
    var accounts by mutableIntStateOf(0)
        private set

    fun requestHome() {
        home += 1
    }

    fun requestExplore() {
        explore += 1
    }

    fun requestSearch() {
        search += 1
    }

    fun requestAccounts() {
        accounts += 1
    }
}
