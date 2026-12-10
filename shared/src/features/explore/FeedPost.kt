package com.mrboomdev.scrollix.features.explore

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.datasource.LoremIpsum
import androidx.compose.ui.unit.dp
import com.mrboomdev.scrollix.data.model.Avatar
import com.mrboomdev.scrollix.data.model.FeedMedia
import com.mrboomdev.scrollix.ui.components.AvatarImage
import com.mrboomdev.scrollix.ui.icons.*
import com.mrboomdev.scrollix.ui.theme.ScrollixPreviewTheme

@Composable
fun FeedPost(
	modifier: Modifier = Modifier,
	authorAvatar: Avatar,
	authorName: String,
	/** Community and time line shown after the author, without the dot. */
	subtitle: String? = null,
	/** Author handle shown before [subtitle], e.g. `u/bob`. */
	authorLine: String? = null,
	text: String?,
	/**
	 * Line limit of [text]. The feed card keeps it short; a screen that shows
	 * the post on its own passes a larger value so nothing is cut off.
	 */
	maxTextLines: Int = 8,
	/** Attachments, in the provider's order. */
	media: List<FeedMedia> = emptyList(),
	/** Adult post: its media stays blurred until the reader taps it. */
	isNsfw: Boolean = false,
	/** Opens attachment [index] in the fullscreen viewer. */
	onOpenMedia: ((index: Int) -> Unit)? = null,
	likesCount: Int?,
	dislikesCount: Int?,
	votesCount: Int?,
	commentsCount: Int?,
	/** The reader already upvoted, downvoted or saved this post. */
	isUpvoted: Boolean = false,
	isDownvoted: Boolean = false,
	isSaved: Boolean = false,
	/** Opens the community the post was published in. */
	onOpenCommunity: (() -> Unit)? = null,
	/** Opens the profile of the post's author. */
	onOpenAuthor: (() -> Unit)? = null,
	onLike: (() -> Unit)?,
	onDislike: (() -> Unit)?,
	onComments: (() -> Unit)? = null,
	onBookmark: (() -> Unit)?,
	onShare: (() -> Unit)? = null,
	onMore: (() -> Unit)? = null
) {
	Column(
		modifier = modifier,
		verticalArrangement = Arrangement.spacedBy(4.dp)
	) {
		Row(
			horizontalArrangement = Arrangement.spacedBy(8.dp)
		) {
			AvatarImage(
				modifier = Modifier
					.size(40.dp)
					.then(
						if (onOpenCommunity != null) {
							Modifier.clickable(
								onClickLabel = "Open community",
								onClick = onOpenCommunity
							)
						} else {
							Modifier
						}
					),
				avatar = authorAvatar
			)

			Column {
				Row(verticalAlignment = Alignment.CenterVertically) {
					// The name leads the card, and the community it names opens
					// on a tap exactly like its avatar does.
					val nameModifier = onOpenCommunity?.let { open ->
						Modifier.clickable(
							onClickLabel = "Open community",
							onClick = open
						)
					} ?: Modifier

					// The name yields room to the handle and the time instead of
					// pushing them out of the card.
					Text(
						modifier = Modifier
							.weight(1f, fill = false)
							.then(nameModifier),
						fontWeight = FontWeight.Bold,
						maxLines = 1,
						overflow = TextOverflow.Ellipsis,
						text = authorName
					)

					Row(modifier = Modifier.weight(1f)) {
						authorLine?.let { line ->
							Text(
								modifier = Modifier
									.padding(start = 6.dp)
									.then(
										if (onOpenAuthor != null) {
											Modifier.clickable(
												onClickLabel = "Open profile",
												onClick = onOpenAuthor
											)
										} else {
											Modifier
										}
									),
								color = MaterialTheme.colorScheme.secondary,
								maxLines = 1,
								overflow = TextOverflow.Ellipsis,
								text = line
							)
						}

						subtitle?.let { line ->
							Text(
								modifier = Modifier.weight(1f),
								color = MaterialTheme.colorScheme.secondary,
								maxLines = 1,
								overflow = TextOverflow.Ellipsis,
								text = if (authorLine == null) " • $line" else " · $line"
							)
						}
					}

					onMore?.also { onMore ->
						Icon(
							modifier = Modifier.clickable(onClick = onMore),
							tint = MaterialTheme.colorScheme.primary,
							imageVector = more_vertical_icon,
							contentDescription = null
						)
					}
				}

				text?.also { text ->
					Text(
						maxLines = maxTextLines,
						overflow = TextOverflow.Ellipsis,
						text = text
					)
				}
			}
		}

		FeedPostMedia(
			modifier = Modifier
				.padding(start = 48.dp)
				.fillMaxWidth(),
			media = media,
			isNsfw = isNsfw,
			onOpenMedia = onOpenMedia
		)

		Row(
			modifier = Modifier.padding(start = 40.dp),
			verticalAlignment = Alignment.CenterVertically
		) {
			val voteButtonModifier = if(votesCount != null) {
				Modifier.width(ButtonDefaults.MinHeight)
			} else Modifier

			val voteButtonPadding = if(votesCount != null) {
				PaddingValues()
			} else ButtonDefaults.TextButtonContentPadding

			onLike?.also { onLike ->
				TextButton(
					modifier = voteButtonModifier,
					contentPadding = voteButtonPadding,
					onClick = onLike
				) {
					Icon(
						modifier = Modifier.size(ButtonDefaults.IconSize),
						tint = if (isUpvoted) {
							MaterialTheme.colorScheme.primary
						} else {
							LocalContentColor.current
						},
						imageVector = if (isUpvoted) like_icon_filled else like_icon,
						contentDescription = if (isUpvoted) "Remove upvote" else "Upvote"
					)

					likesCount?.also { likesCount ->
						Spacer(Modifier.width(ButtonDefaults.IconSpacing))

						Text(
							fontWeight = FontWeight.Normal,
							text = likesCount.toString()
						)
					}
				}
			}

			votesCount?.also { votesCount ->
				Text(
					color = MaterialTheme.colorScheme.primary,
					fontWeight = FontWeight.Normal,
					text = votesCount.toString()
				)
			}

			onDislike?.also { onDislike ->
				TextButton(
					modifier = voteButtonModifier,
					contentPadding = voteButtonPadding,
					onClick = onDislike
				) {
					Icon(
						modifier = Modifier.size(ButtonDefaults.IconSize),
						tint = if (isDownvoted) {
							MaterialTheme.colorScheme.primary
						} else {
							LocalContentColor.current
						},
						imageVector = if (isDownvoted) dislike_icon_filled else dislike_icon,
						contentDescription = if (isDownvoted) "Remove downvote" else "Downvote"
					)

					dislikesCount?.also { dislikesCount ->
						Spacer(Modifier.width(ButtonDefaults.IconSpacing))

						Text(
							fontWeight = FontWeight.Normal,
							text = dislikesCount.toString()
						)
					}
				}
			}

			onComments?.also { onComments ->
				TextButton(
					onClick = onComments
				) {
					Icon(
						modifier = Modifier.size(ButtonDefaults.IconSize),
						imageVector = chat_bubble_icon,
						contentDescription = null
					)

					commentsCount?.also { commentsCount ->
						Spacer(Modifier.width(ButtonDefaults.IconSpacing))

						Text(
							fontWeight = FontWeight.Normal,
							text = commentsCount.toString()
						)
					}
				}
			}

			Spacer(Modifier.weight(1f))

			onBookmark?.also { onBookmark ->
				TextButton(
					modifier = Modifier
						.width(ButtonDefaults.MinHeight)
						.offset(x = 8.dp),
					contentPadding = PaddingValues(),
					onClick = onBookmark
				) {
					Icon(
						modifier = Modifier.size(ButtonDefaults.IconSize),
						tint = if (isSaved) {
							MaterialTheme.colorScheme.primary
						} else {
							LocalContentColor.current
						},
						imageVector = if (isSaved) bookmark_icon_filled else bookmark_icon,
						contentDescription = if (isSaved) "Remove from saved" else "Save post"
					)
				}
			}

			onShare?.also { onShare ->
				TextButton(
					modifier = Modifier
						.width(ButtonDefaults.MinHeight)
						.offset(x = 8.dp),
					contentPadding = PaddingValues(),
					onClick = onShare
				) {
					Icon(
						modifier = Modifier.size(ButtonDefaults.IconSize),
						imageVector = share_icon,
						contentDescription = null
					)
				}
			}
		}
	}
}

@Composable
@Preview(showBackground = true)
private fun FeedPostPreview() {
	val avatar = remember {
		Avatar(
			initials = "BO",
			colorSeed = 0
		)
	}

	ScrollixPreviewTheme {
		FeedPost(
			authorAvatar = avatar,
			authorName = "MrBoomDev",
			authorLine = "u/boomdev",
			subtitle = "r/Android · 10h",
			text = remember { LoremIpsum().values.max() },
			likesCount = 6767,
			dislikesCount = 42,
			commentsCount = 1984,
			votesCount = null,
			onLike = {},
			onDislike = {},
			onComments = {},
			onBookmark = {},
			onShare = {}
		)
	}
}

@Composable
@Preview(showBackground = true)
private fun FeedPostWithVotesPreview() {
	val avatar = remember {
		Avatar(
			initials = "Mr",
			colorSeed = 0
		)
	}

	ScrollixPreviewTheme {
		FeedPost(
			authorAvatar = avatar,
			authorName = "r/Android",
			authorLine = "u/boomdev",
			subtitle = "10h",
			text = remember { LoremIpsum().values.max() },
			likesCount = null,
			dislikesCount = null,
			commentsCount = 1984,
			votesCount = 6767,
			onLike = {},
			onDislike = {},
			onBookmark = {}
		)
	}
}