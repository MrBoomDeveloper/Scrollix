package com.mrboomdev.scrollix.features.dialog

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.mrboomdev.scrollix.data.model.MessagePollInfo
import com.mrboomdev.scrollix.data.model.MessagePollOptionInfo
import com.mrboomdev.scrollix.data.provider.AccountSession
import com.mrboomdev.scrollix.features.dialog.message.CustomEmojiMessageText
import com.mrboomdev.scrollix.features.profile.formatCount
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun MessagePollCard(
    poll: MessagePollInfo,
    isOutgoing: Boolean,
    session: AccountSession?,
    customEmojiData: Map<Long, ByteArray>,
    customEmojiAdaptive: Set<Long> = emptySet(),
    /** True for the author's own open poll when the provider can close it. */
    canClose: Boolean = false,
    onOptionClick: (MessagePollOptionInfo) -> Unit,
    onRetractVote: () -> Unit,
    onClosePoll: (() -> Unit)? = null
) {
    val contentColor = if (isOutgoing) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val secondaryColor = if (isOutgoing) {
        MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.7f)
    } else {
        MaterialTheme.colorScheme.secondary
    }
    val accent = if (isOutgoing) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.primary
    }

    val hasVotes = poll.totalVoterCount > 0 || poll.options.any { option -> option.isChosen }
    val showResults = poll.canSeeResults && (hasVotes || poll.isClosed)
    val canVote = !poll.isClosed && session != null
    val hasChosenOption = poll.options.any { option -> option.isChosen }
    val canRetractVote = canVote && hasChosenOption && !poll.isQuiz && poll.allowsRevoting

    Column(
        // The options carry their own tinted rows; a second full-size panel
        // behind them only widened the bubble without adding structure.
        modifier = Modifier
            // A narrow outgoing bubble sits next to this card, so a fixed
            // 260dp card made the poll the widest thing in the chat. The
            // outgoing card keeps a compact width; an incoming poll keeps
            // the wider reading column it shares with the conversation.
            .width(if (isOutgoing) 220.dp else 260.dp)
            .padding(vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        CompositionLocalProvider(
            LocalTextStyle provides MaterialTheme.typography.bodyMedium.copy(
                fontWeight = FontWeight.SemiBold
            ),
            LocalContentColor provides contentColor
        ) {
            CustomEmojiMessageText(
                text = poll.question.ifBlank { "Poll" },
                emojis = poll.customEmojis,
                data = customEmojiData,
                adaptiveEmojis = customEmojiAdaptive
            )
        }

        Text(
            text = pollTypeLabel(poll),
            style = MaterialTheme.typography.labelSmall,
            color = secondaryColor
        )

        poll.options.forEachIndexed { index, option ->
            PollOptionRow(
                option = option,
                showResults = showResults,
                isCorrect = poll.isQuiz && index in poll.correctOptionIds,
                customEmojiData = customEmojiData,
                customEmojiAdaptive = customEmojiAdaptive,
                session = session,
                accent = accent,
                contentColor = contentColor,
                secondaryColor = secondaryColor,
                onClick = if (canVote && !(poll.isQuiz && hasChosenOption)) {
                    { onOptionClick(option) }
                } else {
                    null
                }
            )
        }

        if (canRetractVote) {
            Text(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onRetractVote)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                text = "Retract vote",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = accent
            )
        }

        if (canClose && !poll.isClosed && onClosePoll != null) {
            Text(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onClosePoll)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                text = "Stop poll",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = accent
            )
        }

        poll.explanation?.takeIf { text -> text.isNotBlank() }?.let { explanation ->
            Text(
                text = explanation,
                style = MaterialTheme.typography.bodySmall,
                color = secondaryColor
            )
        }

        Text(
            text = when {
                poll.totalVoterCount == 1 -> "1 vote"
                poll.totalVoterCount > 1 -> "${formatCount(poll.totalVoterCount)} votes"
                else -> "No votes yet"
            },
            style = MaterialTheme.typography.labelSmall,
            color = secondaryColor
        )
    }
}
