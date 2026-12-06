package com.mrboomdev.scrollix.features.dialog.search

import com.mrboomdev.scrollix.features.dialog.viewmodel.DialogScreenViewModel
import com.mrboomdev.scrollix.ui.icons.close_icon
import com.mrboomdev.scrollix.ui.icons.filter_list_icon

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.Icon
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSearchBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.withFrameNanos

/**
 * The in-chat search field and its filter button. The state lives in
 * [DialogScreenViewModel], so the query, the selected person and the results
 * survive a recomposition and a jump.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DialogSearchBar(
    ui: DialogScreenViewModel,
    onOpenFilters: () -> Unit
) = with(ui) {
    AnimatedVisibility(visible = searchOpen) {
        Column {
            val searchBarState = rememberSearchBarState()
            val focusRequester = remember { FocusRequester() }
            val keyboard = LocalSoftwareKeyboardController.current

            // Opening search from the header means the user wants to type;
            // asking for focus here saves the extra tap.
            LaunchedEffect(Unit) {
                withFrameNanos { }
                runCatching { focusRequester.requestFocus() }
                keyboard?.show()
            }

            // The bare input field, not the expanding SearchBar wrapper:
            // the expanded bar covers the results the user is searching in.
            SearchBarDefaults.InputField(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .focusRequester(focusRequester),
                textFieldState = searchQuery,
                searchBarState = searchBarState,
                onSearch = {},
                placeholder = { Text("Search in chat") },
                trailingIcon = {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        IconButton(onClick = onOpenFilters) {
                            Icon(
                                tint = if (
                                    searchSenderId != null ||
                                    searchFromMe ||
                                    searchMediaFilter != DialogSearchFilter.All ||
                                    searchDateFilter != SearchDateFilter.AnyTime
                                ) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.secondary
                                },
                                imageVector = filter_list_icon,
                                contentDescription = "Search filters"
                            )
                        }

                        IconButton(
                            onClick = {
                                searchOpen = false
                                searchQuery.clearText()
                            }
                        ) {
                            Icon(
                                imageVector = close_icon,
                                contentDescription = "Close search"
                            )
                        }
                    }
                }
            )

            if (searchQuery.text.isNotBlank()) {
                Text(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    text = buildString {
                        append(
                            if (isSearchPending) {
                                "Searching..."
                            } else {
                                "${visibleMessages.size} results"
                            }
                        )

                        if (searchFromMe) {
                            append(" · From me")
                        } else {
                            searchSenderName?.let { name -> append(" · $name") }
                        }

                        if (searchMediaFilter != DialogSearchFilter.All) {
                            append(" · ${searchMediaFilter.label}")
                        }

                        if (searchDateFilter != SearchDateFilter.AnyTime) {
                            append(" · ${searchDateFilter.label}")
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }

            // Only providers that can page past the first page offer the
            // action; the others keep returning the same page.
            if (
                searchQuery.text.isNotBlank() &&
                session?.supportsMessageSearchPaging == true &&
                rawSearchResults.isNotEmpty()
            ) {
                TextButton(
                    modifier = Modifier.padding(horizontal = 8.dp),
                    enabled = !isSearchPending && !isLoadingMoreSearch && !searchReachedEnd,
                    onClick = { loadMoreSearchResults() }
                ) {
                    Text(
                        text = when {
                            searchReachedEnd -> "End of results"
                            isLoadingMoreSearch -> "Loading more…"
                            else -> "Load more results"
                        },
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }
    }
}
