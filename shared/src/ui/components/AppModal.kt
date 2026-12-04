package com.mrboomdev.scrollix.ui.components

import com.mrboomdev.scrollix.ui.AdaptiveLayoutSize
import com.mrboomdev.scrollix.ui.currentAdaptiveLayoutInfo

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * The one modal every screen opens or sheet-shaped surface goes through: a
 * dialog on regular windows and a bottom sheet on a narrow one. The switch is
 * made by the window's width class, never by the platform, so a phone in
 * landscape and a small desktop window behave the same way.
 *
 * Confirmations that ask about a destructive action do not use this: they are
 * always [com.mrboomdev.scrollix.ui.components.dialog.ConfirmDeleteDialog], which stays a dialog everywhere.
 *
 * The sheet opens fully expanded and its content decides the height, so a
 * sheet with enough content covers the whole screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppModal(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    confirmLabel: String? = "Close",
    content: @Composable ColumnScope.() -> Unit
) {
    val layout = currentAdaptiveLayoutInfo()
    val isNarrow = layout.size == AdaptiveLayoutSize.SMALL

    if (isNarrow) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

        ModalBottomSheet(
            modifier = modifier,
            onDismissRequest = onDismissRequest,
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 16.dp)
            ) {
                if (title != null) {
                    Text(
                        modifier = Modifier.padding(bottom = 8.dp),
                        text = title,
                        style = MaterialTheme.typography.titleMedium
                    )
                }

                content()
            }
        }
    } else {
        AlertDialog(
            modifier = modifier,
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            onDismissRequest = onDismissRequest,
            title = if (title != null) {
                { Text(title) }
            } else {
                null
            },
            text = {
                Column {
                    content()
                }
            },
            confirmButton = {
                if (confirmLabel != null) {
                    TextButton(onClick = onDismissRequest) {
                        Text(confirmLabel)
                    }
                }
            }
        )
    }
}
