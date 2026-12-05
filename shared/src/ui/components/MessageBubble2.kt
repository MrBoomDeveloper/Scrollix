package com.mrboomdev.scrollix.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.datasource.LoremIpsum
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.mrboomdev.scrollix.data.model.Avatar
import com.mrboomdev.scrollix.features.dialog.message.JustifiedMediaGrid
import com.mrboomdev.scrollix.ui.theme.ScrollixPreviewTheme
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

enum class MessageBubbleFrom(val isIncoming: Boolean) {
	INCOMING_PEER(isIncoming = true),
	INCOMING(isIncoming = true),
	OUTCOMING(isIncoming = false)
}

// TODO: Finish this new message bubble
@Composable
fun MessageBubble2(
	authorAvatar: Avatar,
	authorName: String,
	text: String?,
	from: MessageBubbleFrom,
	files: ImmutableList<String>
) {
	Row(
		horizontalArrangement = Arrangement.spacedBy(8.dp),
		verticalAlignment = Alignment.Bottom
	) {
		if(from == MessageBubbleFrom.INCOMING) {
			AvatarImage(
				modifier = Modifier.size(40.dp),
				avatar = authorAvatar
			)
		}

		Column {
			Surface(
				shape = MaterialTheme.shapes.extraLarge,
				color = if(from.isIncoming) {
					MaterialTheme.colorScheme.surfaceContainer
				} else MaterialTheme.colorScheme.primary
			) {
				Box {
					Column {
						if(from == MessageBubbleFrom.INCOMING) {
							Text(
								modifier = Modifier.padding(start = 16.dp, top = 8.dp, end = 16.dp),
								style = MaterialTheme.typography.bodyMedium,
								color = MaterialTheme.colorScheme.primary,
								//							fontWeight = FontWeight.Bold,
								text = authorName
							)
						} else {
							Spacer(Modifier.height(8.dp))
						}

//						JustifiedMediaGrid(
//							items = media,
//						) { attachments ->
//
//						}

						if(text != null) {
							val density = LocalDensity.current
							val timeText = "12:00"

							val timeComposable = @Composable {
								Text(
									modifier = Modifier.padding(start = 16.dp),
									style = MaterialTheme.typography.bodyMedium,
									color = Color.Transparent,
									maxLines = 1,
									text = timeText
								)
							}

							SubcomposeLayout(
								modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
							) { constraints ->
								val timePlaceable = subcompose("measureTime", timeComposable)
									.first()
									.measure(Constraints())

								val placeholderWidth = with(density) { timePlaceable.width.toSp() }
								val placeholderHeight = with(density) { timePlaceable.height.toSp() }

								val inlineContent = mapOf(
									"time" to InlineTextContent(
										Placeholder(
											width = placeholderWidth,
											height = placeholderHeight,
											placeholderVerticalAlign = PlaceholderVerticalAlign.Bottom
										)
									) {
										timeComposable()
									}
								)

								val annotatedText = buildAnnotatedString {
									append(text)
									appendInlineContent("time", alternateText = " $timeText")
								}

								val textPlaceable = subcompose("mainText") {
									Text(
										style = MaterialTheme.typography.bodyMedium,
										inlineContent = inlineContent,
										text = annotatedText
									)
								}.first().measure(constraints)

								layout(textPlaceable.width, textPlaceable.height) {
									textPlaceable.placeRelative(0, 0)
								}
							}
						}

//						Row(
//							modifier = Modifier
//								.padding(horizontal = 16.dp)
//						) {
//							FlexBox(
//								modifier = Modifier.weight(1f),
//							) {
//
//							}
//
//							Text(
//								style = MaterialTheme.typography.bodyMedium,
//								color = if(from.isIncoming) {
//									MaterialTheme.colorScheme.secondary
//								} else MaterialTheme.colorScheme.onPrimary,
//								text = "12:00"
//							)
//						}
					}

					Text(
						modifier = Modifier
							.align(Alignment.BottomEnd)
							.padding(bottom = 5.dp, end = 16.dp),
						style = MaterialTheme.typography.bodyMedium,
						color = if(from.isIncoming) {
							MaterialTheme.colorScheme.secondary
						} else MaterialTheme.colorScheme.onPrimary,
						text = "12:00"
					)
				}
			}
		}
	}
}

@Composable
@Preview
private fun MessageBubbleIncomingPreview() {
	ScrollixPreviewTheme {
		MessageBubble2(
			authorAvatar = remember { Avatar (initials = "MR", colorSeed = 0) },
			authorName = "MrBoomDev",
			text = remember { LoremIpsum(5).values.max() },
			from = MessageBubbleFrom.INCOMING,
			files = persistentListOf()
		)
	}
}

@Composable
@Preview
private fun MessageBubbleIncomingPeerPreview() {
	ScrollixPreviewTheme {
		MessageBubble2(
			authorAvatar = remember { Avatar (initials = "MR", colorSeed = 0) },
			authorName = "MrBoomDev",
			text = remember { LoremIpsum(25).values.max() },
			from = MessageBubbleFrom.INCOMING_PEER,
			files = persistentListOf()
		)
	}
}

@Composable
@Preview
private fun MessageBubbleOutcomingPreview() {
	ScrollixPreviewTheme {
		MessageBubble2(
			authorAvatar = remember { Avatar (initials = "MR", colorSeed = 0) },
			authorName = "MrBoomDev",
			text = remember { LoremIpsum(25).values.max() },
			from = MessageBubbleFrom.OUTCOMING,
			files = persistentListOf()
		)
	}
}

@Composable
@Preview
private fun MessageBubbleOutcomingWithMediaPreview() {
	ScrollixPreviewTheme {
		MessageBubble2(
			authorAvatar = remember { Avatar (initials = "MR", colorSeed = 0) },
			authorName = "MrBoomDev",
			text = remember { LoremIpsum(25).values.max() },
			from = MessageBubbleFrom.OUTCOMING,
			files = persistentListOf("")
		)
	}
}