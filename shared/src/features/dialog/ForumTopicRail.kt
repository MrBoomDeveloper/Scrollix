package com.mrboomdev.scrollix.features.dialog

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mrboomdev.scrollix.data.model.ChatTopic
import com.mrboomdev.scrollix.data.provider.AccountSession
import com.mrboomdev.scrollix.features.home.EmojiStatusIcon
import com.mrboomdev.scrollix.ui.icons.chat_bubble_icon
import com.mrboomdev.scrollix.ui.icons.settings_icon

/**
 * Always visible list of a forum's topics. On a phone it collapses to a narrow
 * icon rail; on a wide window it also shows the topic title and preview.
 */
@Composable
internal fun ForumTopicRail(
    topics: List<ChatTopic>,
    activeTopicId: Long?,
    compact: Boolean,
    isLoading: Boolean,
    session: AccountSession?,
    onSelect: (ChatTopic) -> Unit,
    onManage: () -> Unit,
    modifier: Modifier = Modifier
) {
    val width = if (compact) 72.dp else 220.dp

    Surface(
        modifier = modifier
            .width(width)
            .fillMaxHeight(),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(Modifier.fillMaxHeight()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (compact) 4.dp else 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (!compact) {
                    Text(
                        modifier = Modifier.weight(1f),
                        text = "Topics",
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1
                    )
                }

                IconButton(
                    modifier = Modifier.size(32.dp),
                    onClick = onManage
                ) {
                    Icon(
                        modifier = Modifier.size(18.dp),
                        imageVector = settings_icon,
                        contentDescription = "Manage topics"
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainer)

            if (isLoading && topics.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp
                    )
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items(topics, key = { topic -> topic.id }) { topic ->
                    val selected = topic.id == activeTopicId

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp)
                            .background(
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerLow
                                },
                                shape = RoundedCornerShape(12.dp)
                            )
                            .clickable { onSelect(topic) }
                            .padding(horizontal = 6.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Box {
                            val iconEmojiId = topic.iconCustomEmojiId

                            if (iconEmojiId != null) {
                                EmojiStatusIcon(
                                    emojiId = iconEmojiId,
                                    session = session,
                                    size = 22.dp
                                )
                            } else {
                                Icon(
                                    modifier = Modifier.size(22.dp),
                                    tint = if (selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.secondary
                                    },
                                    imageVector = chat_bubble_icon,
                                    contentDescription = null
                                )
                            }

                            if (topic.unreadCount > 0) {
                                Surface(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(start = 12.dp),
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.primary
                                ) {
                                    Text(
                                        modifier = Modifier.padding(horizontal = 3.dp),
                                        text = topic.unreadCount.toString(),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontSize = 9.sp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                }
                            }
                        }

                        Text(
                            text = topic.title,
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = if (compact) 9.sp else 11.sp,
                            textAlign = TextAlign.Center,
                            maxLines = if (compact) 2 else 1,
                            overflow = TextOverflow.Ellipsis
                        )

                    }
                }
            }
        }
    }
}
