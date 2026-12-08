package com.mrboomdev.scrollix.features.dialog.message

import com.mrboomdev.scrollix.data.model.ChatMessage
import com.mrboomdev.scrollix.data.model.DialogKind
import com.mrboomdev.scrollix.data.model.MessagePaidMediaInfo
import com.mrboomdev.scrollix.data.provider.AccountSession
import com.mrboomdev.scrollix.data.model.MessageButton
import com.mrboomdev.scrollix.data.model.formatPrice
import com.mrboomdev.scrollix.features.dialog.bots.MessageKeyboardButtons
import com.mrboomdev.scrollix.ui.icons.reply_icon

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mrboomdev.scrollix.ui.components.BytesImage
import kotlinx.coroutines.launch

/**
 * The rows a bubble adds under its content: the auto-delete countdown, the
 * bot's inline keyboard and the channel's comment link. They stay in their own
 * file so the bubble composable itself stays readable.
 */
@Composable
internal fun MessageBubbleExtras(
    message: ChatMessage,
    dialogKind: DialogKind,
    onOpenWebApp: ((MessageButton) -> Unit)?,
    onBotButton: ((MessageButton) -> Unit)?,
    onOpenThread: (() -> Unit)?,
    onOpenInvoice: (() -> Unit)? = null,
    session: AccountSession? = null,
    /** False for media posts, which draw the comment action above their footer. */
    showChannelComments: Boolean = true
) {
    message.paidMedia
        ?.takeIf { paid -> !paid.isPurchased }
        ?.let { paid ->
            PaidMediaCard(
                paid = paid,
                message = message,
                session = session
            )
        }
    // A bot invoice is a product card with its price, not plain text.
    message.invoice?.let { invoice ->
        if (onOpenInvoice != null) {
            InvoiceCard(
                title = invoice.title,
                description = invoice.description,
                price = formatPrice(invoice.totalAmount, invoice.currency),
                onOpen = onOpenInvoice
            )
        }
    }

    if (message.autoDeleteAt > 0) {
        AutoDeleteCountdown(
            modifier = Modifier.padding(top = 4.dp),
            autoDeleteAt = message.autoDeleteAt,
            isOutgoing = message.isOutgoing
        )
    }

    if (message.keyboard.isNotEmpty() && onOpenWebApp != null) {
        MessageKeyboardButtons(
            modifier = Modifier.padding(top = 6.dp),
            keyboard = message.keyboard,
            onOpenWebApp = onOpenWebApp,
            onButton = onBotButton
        )
    }

    if (showChannelComments) {
        ChannelCommentsAction(
            message = message,
            dialogKind = dialogKind,
            onOpenThread = onOpenThread
        )
    }
}

/**
 * Channel posts expose their discussion thread right under the post instead
 * of hiding it in the action menu, where most readers never found it. A
 * thread without a reported counter is still openable, so the row says
 * "Leave a comment" instead of vanishing.
 */
@Composable
internal fun ChannelCommentsAction(
    message: ChatMessage,
    dialogKind: DialogKind,
    onOpenThread: (() -> Unit)?
) {
    val commentsCount = message.commentsCount ?: message.replyCount

    if (
        dialogKind == DialogKind.Channel &&
        (message.canOpenComments || commentsCount > 0) &&
        onOpenThread != null
    ) {
        TextButton(
            modifier = Modifier.padding(top = 2.dp),
            onClick = onOpenThread
        ) {
            Icon(
                modifier = Modifier.size(16.dp),
                imageVector = reply_icon,
                contentDescription = null
            )

            Text(
                modifier = Modifier.padding(start = 6.dp),
                text = when {
                    commentsCount == 1 -> "1 comment"
                    commentsCount > 1 -> "$commentsCount comments"
                    else -> "Leave a comment"
                }
            )
        }
    }
}

/** The invoice a bot attached: product, price and one payment action. */
@Composable
private fun InvoiceCard(
    title: String,
    description: String,
    price: String,
    onOpen: () -> Unit
) {
    Column(
        modifier = Modifier
            .padding(top = 6.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(10.dp),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = title.ifBlank { "Invoice" },
            style = MaterialTheme.typography.titleSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )

        if (description.isNotBlank()) {
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.secondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        Button(
            modifier = Modifier.padding(top = 2.dp),
            onClick = onOpen
        ) {
            Text("Pay $price")
        }
    }
}

/**
 * A channel post whose photos or videos are sold for Stars. Until it is
 * bought, only Telegram's tiny preview is available, so it is blurred and the
 * card offers the purchase; the price is confirmed in a dialog first.
 */
@Composable
private fun PaidMediaCard(
    paid: MessagePaidMediaInfo,
    message: ChatMessage,
    session: AccountSession?
) {
    var confirming by remember(message.messageId) { mutableStateOf(false) }
    var paying by remember(message.messageId) { mutableStateOf(false) }
    var error by remember(message.messageId) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val preview = paid.preview
    val ratio = when {
        preview != null && preview.width > 0 && preview.height > 0 ->
            preview.width.toFloat() / preview.height
        else -> 4f / 3f
    }
    val price = "${paid.starCount} ★"

    Box(
        modifier = Modifier
            .padding(top = 6.dp)
            .fillMaxWidth()
            .aspectRatio(ratio)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center
    ) {
        preview?.minithumbnail?.let { bytes ->
            BytesImage(
                bytes = bytes,
                modifier = Modifier
                    .fillMaxSize()
                    .blur(12.dp),
                contentScale = ContentScale.Crop,
                contentDescription = null
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.42f))
        )

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Paid media",
                style = MaterialTheme.typography.titleSmall,
                color = Color.White
            )

            Button(onClick = { confirming = true }) {
                Text("Unlock for $price")
            }
        }
    }

    if (confirming) {
        val balance = session?.starBalance?.collectAsState()?.value ?: 0L

        AlertDialog(
            onDismissRequest = { if (!paying) confirming = false },
            title = { Text("Unlock paid media") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Donate $price to unlock this post. " +
                            "Your balance: $balance ★."
                    )

                    if (balance in 1 until paid.starCount) {
                        Text(
                            "Not enough Stars. Top up your balance first.",
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    error?.let { failure ->
                        Text(failure, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !paying &&
                        session?.supportsPaidMedia == true &&
                        (balance == 0L || balance >= paid.starCount),
                    onClick = {
                        val activeSession = session ?: return@TextButton
                        paying = true
                        error = null

                        scope.launch {
                            activeSession.purchasePaidMedia(
                                providerDialogId = message.providerDialogId,
                                messageId = message.messageId
                            ).onSuccess {
                                confirming = false
                            }.onFailure { failure ->
                                error = failure.message ?: "Could not unlock the media"
                                paying = false
                            }
                        }
                    }
                ) {
                    Text(if (paying) "Paying…" else "Donate $price")
                }
            },
            dismissButton = {
                TextButton(enabled = !paying, onClick = { confirming = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}
