package com.mrboomdev.scrollix.features.explore

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.datasource.LoremIpsum
import androidx.compose.ui.unit.dp
import com.mrboomdev.scrollix.data.model.Avatar
import com.mrboomdev.scrollix.resources.Res
import com.mrboomdev.scrollix.resources.wallpaper
import com.mrboomdev.scrollix.ui.components.AvatarImage
import com.mrboomdev.scrollix.ui.icons.*
import com.mrboomdev.scrollix.ui.theme.ScrollixPreviewTheme
import org.jetbrains.compose.resources.painterResource

@Composable
fun FeedPost(
	modifier: Modifier = Modifier,
	authorAvatar: Avatar,
	authorName: String,
	text: String?,
	likesCount: Int?,
	dislikesCount: Int?,
	votesCount: Int?,
	commentsCount: Int?,
	onLike: (() -> Unit)?,
	onDislike: (() -> Unit)?,
	onBookmark: (() -> Unit)?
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
				Row {
					Text(
						fontWeight = FontWeight.Bold,
						text = authorName
					)

					Text(
						modifier = Modifier.width(0.dp).weight(1f),
						color = MaterialTheme.colorScheme.secondary,
						text = " • " + "10h"
					)

					Icon(
						modifier = Modifier.clickable {

						},
						tint = MaterialTheme.colorScheme.primary,
						imageVector = more_vertical_icon,
						contentDescription = null
					)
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

		Image(
			modifier = Modifier
				.padding(start = 48.dp)
				.clip(MaterialTheme.shapes.large),
			painter = painterResource(Res.drawable.wallpaper),
			contentDescription = null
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

			TextButton(
				onClick = {}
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
						imageVector = bookmark_icon,
						contentDescription = null
					)
				}
			}

			TextButton(
				modifier = Modifier
					.width(ButtonDefaults.MinHeight)
					.offset(x = 8.dp),
				contentPadding = PaddingValues(),
				onClick = {}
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
			text = remember { LoremIpsum().values.max() },
			likesCount = 6767,
			dislikesCount = 42,
			commentsCount = 1984,
			votesCount = null,
			onLike = {},
			onDislike = {},
			onBookmark = {}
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