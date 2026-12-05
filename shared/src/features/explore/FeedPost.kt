package com.mrboomdev.scrollix.features.explore

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.datasource.LoremIpsum
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.mrboomdev.scrollix.data.model.Avatar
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
	text: String?,
	imageUrl: String? = null,
	likesCount: Int?,
	dislikesCount: Int?,
	votesCount: Int?,
	commentsCount: Int?,
	/** The reader already upvoted, downvoted or saved this post. */
	isUpvoted: Boolean = false,
	isDownvoted: Boolean = false,
	isSaved: Boolean = false,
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
				modifier = Modifier.size(40.dp),
				avatar = authorAvatar
			)

			Column {
				Row(verticalAlignment = Alignment.CenterVertically) {
					Text(
						fontWeight = FontWeight.Bold,
						text = authorName
					)

					subtitle?.let { line ->
						Text(
							modifier = Modifier.width(0.dp).weight(1f),
							color = MaterialTheme.colorScheme.secondary,
							maxLines = 1,
							overflow = TextOverflow.Ellipsis,
							text = " • $line"
						)
					} ?: Spacer(Modifier.weight(1f))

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
						maxLines = 8,
						overflow = TextOverflow.Ellipsis,
						text = text
					)
				}
			}
		}

		imageUrl?.also { imageUrl ->
			AsyncImage(
				modifier = Modifier
					.padding(start = 48.dp)
					.fillMaxWidth()
					.heightIn(max = 420.dp)
					.clip(MaterialTheme.shapes.large),
				model = imageUrl,
				contentDescription = null,
				contentScale = ContentScale.Crop
			)
		}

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
						imageVector = like_icon,
						contentDescription = null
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
						imageVector = dislike_icon,
						contentDescription = null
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
						imageVector = bookmark_icon,
						contentDescription = null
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
			initials = "BO",
			colorSeed = 0
		)
	}

	ScrollixPreviewTheme {
		FeedPost(
			authorAvatar = avatar,
			authorName = "MrBoomDev",
			subtitle = "r/Android · 10h",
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
