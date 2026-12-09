package com.mrboomdev.scrollix.features.home.workspaces

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mrboomdev.scrollix.ui.AdaptiveLayoutSize
import com.mrboomdev.scrollix.ui.currentAdaptiveLayoutInfo
import com.mrboomdev.scrollix.ui.icons.close_icon
import com.mrboomdev.scrollix.ui.icons.search_icon
import kotlinx.coroutines.launch

/**
 * Draws a workspace icon by its stored Material Symbols name. Nothing is drawn
 * when the name is absent or the catalog no longer contains it, so an app
 * update can never break a workspace row.
 */
@Composable
internal fun WorkspaceIconImage(
    iconName: String?,
    modifier: Modifier = Modifier,
    size: Dp = 22.dp,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    if (iconName.isNullOrBlank()) return

    val scope = rememberCoroutineScope()
    val state by WorkspaceIconCatalog.state.collectAsState()

    LaunchedEffect(iconName) {
        WorkspaceIconCatalog.ensureLoaded(scope)
    }

    val vector = remember(iconName, state) {
        WorkspaceIconCatalog.imageVector(iconName)
    }

    if (vector != null) {
        Icon(
            modifier = modifier.size(size),
            imageVector = vector,
            contentDescription = null,
            tint = tint
        )
    }
}

@Composable
internal fun WorkspaceIconPickerDialog(
    selectedName: String?,
    onSelect: (String?) -> Unit,
    onDismiss: () -> Unit
) {
    val layoutInfo = currentAdaptiveLayoutInfo()
    val isCompact = layoutInfo.size < AdaptiveLayoutSize.EXPANDED
    val scope = rememberCoroutineScope()
    val state by WorkspaceIconCatalog.state.collectAsState()
    var query by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        WorkspaceIconCatalog.ensureLoaded(scope)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = if (isCompact) {
                Modifier.fillMaxSize()
            } else {
                Modifier
                    .fillMaxWidth(0.9f)
                    .fillMaxHeight(0.85f)
            },
            shape = if (isCompact) RoundedCornerShape(0.dp) else MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainer
        ) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 8.dp, end = 8.dp, top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = close_icon,
                            contentDescription = "Close"
                        )
                    }

                    Text(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp),
                        text = "Choose an icon",
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    TextButton(
                        onClick = {
                            onSelect(null)
                            onDismiss()
                        }
                    ) {
                        Text("Clear")
                    }
                }

                OutlinedTextField(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    value = query,
                    onValueChange = { value -> query = value },
                    singleLine = true,
                    placeholder = { Text("Search icons") },
                    leadingIcon = {
                        Icon(
                            imageVector = search_icon,
                            contentDescription = null
                        )
                    }
                )

                when (val current = state) {
                    WorkspaceIconCatalogState.Loading -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator()
                                Text(
                                    text = "Loading icons…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                        }
                    }

                    is WorkspaceIconCatalogState.Error -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    text = current.message,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error
                                )

                                TextButton(
                                    onClick = { WorkspaceIconCatalog.retry(scope) }
                                ) {
                                    Text("Retry")
                                }
                            }
                        }
                    }

                    is WorkspaceIconCatalogState.Ready -> {
                        val matches = remember(current.icons, query) {
                            searchWorkspaceIcons(current.icons, query)
                        }

                        if (matches.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                                    .padding(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "No icons match \"$query\".",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                        } else {
                            LazyVerticalGrid(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                                columns = GridCells.Adaptive(56.dp),
                                contentPadding = PaddingValues(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                items(
                                    items = matches,
                                    key = { icon -> icon.name }
                                ) { icon ->
                                    val selected = icon.name == selectedName
                                    val vector = remember(icon.name, current.icons) {
                                        WorkspaceIconCatalog.imageVector(icon.name)
                                    }

                                    Box(
                                        modifier = Modifier
                                            .size(56.dp)
                                            .background(
                                                color = if (selected) {
                                                    MaterialTheme.colorScheme.primaryContainer
                                                } else {
                                                    Color.Transparent
                                                },
                                                shape = RoundedCornerShape(12.dp)
                                            )
                                            .then(
                                                if (selected) {
                                                    Modifier.border(
                                                        width = 2.dp,
                                                        color = MaterialTheme.colorScheme.primary,
                                                        shape = RoundedCornerShape(12.dp)
                                                    )
                                                } else {
                                                    Modifier
                                                }
                                            )
                                            .clickable {
                                                onSelect(icon.name)
                                                onDismiss()
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (vector != null) {
                                            Icon(
                                                modifier = Modifier.size(26.dp),
                                                imageVector = vector,
                                                contentDescription = icon.name,
                                                tint = if (selected) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
