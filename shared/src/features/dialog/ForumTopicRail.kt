package com.mrboomdev.scrollix.features.dialog

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
    isLoading: Boolean,
    session: AccountSession?,
    onSelect: (ChatTopic) -> Unit,
    onManage: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .width(80.dp)
            .fillMaxHeight(),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(
			modifier = Modifier.fillMaxHeight(),
			horizontalAlignment = Alignment.CenterHorizontally
		) {
			Spacer(modifier = Modifier.height(8.dp))

			IconButton(
				onClick = onManage
			) {
				Icon(
					modifier = Modifier.size(20.dp),
					tint = MaterialTheme.colorScheme.secondary,
					imageVector = settings_icon,
					contentDescription = "Manage topics"
				)
			}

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
							.clip(MaterialTheme.shapes.small)
                            .padding(horizontal = 4.dp)
                            .background(
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                } else Color.Transparent,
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
                            fontSize = 9.sp,
							lineHeight = 11.sp,
                            textAlign = TextAlign.Center,
                            overflow = TextOverflow.Ellipsis
                        )

                    }
                }
            }
        }
    }
}