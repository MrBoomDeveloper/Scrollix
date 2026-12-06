package com.mrboomdev.scrollix.features.explore

import androidx.compose.foundation.clickable
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.mrboomdev.scrollix.data.model.Avatar
import com.mrboomdev.scrollix.data.model.FeedItem
import com.mrboomdev.scrollix.data.model.FeedMedia
import com.mrboomdev.scrollix.data.storage.formatTime

/**
 * One post of any feed surface.
 *
 * The Explore tabs and the community/user profiles render the same card, so
 * the mapping from a provider post to the card lives here instead of being
 * repeated per screen: a card leads with its community, the author's handle
 * follows and opens that profile, and the avatar opens the community.
 */
@Composable
internal fun FeedCard(
    item: FeedItem,
    loadVideo: suspend (FeedMedia) -> ByteArray?,
    onOpen: () -> Unit,
    onOpenCommunity: (String) -> Unit,
    onOpenUser: (String) -> Unit,
    onVote: (Int) -> Unit,
    onBookmark: () -> Unit,
    onShare: () -> Unit,
    modifier: Modifier = Modifier
) {
    FeedPost(
        modifier = Modifier.clickable(onClick = onOpen).then(modifier),
        authorAvatar = item.communityAvatar
            ?: item.communityName?.let { name -> Avatar.fromName(name) }
            ?: item.authorAvatar
            ?: Avatar.fromName(item.authorName),
        authorName = item.communityName ?: item.authorName,
        authorLine = item.authorName.takeIf { item.communityName != null },
        subtitle = formatTime(item.createdAt).takeIf { item.createdAt > 0 },
        text = buildString {
            append(item.title)

            if (item.body.isNotBlank()) {
                append("\n\n")
                append(item.body)
            }
        },
        media = item.media,
        isNsfw = item.isNsfw,
        onOpenMedia = { index ->
            FeedMediaViewer.show(
                media = item.media,
                index = index,
                loadVideo = loadVideo,
                caption = item.title
            )
        },
        onOpenCommunity = item.communityId?.let { community ->
            { onOpenCommunity(community) }
        },
        onOpenAuthor = item.authorHandle?.let { handle ->
            { onOpenUser(handle) }
        },
        likesCount = null,
        dislikesCount = null,
        votesCount = item.likesCount,
        commentsCount = item.commentsCount,
        isUpvoted = item.userVote > 0,
        isDownvoted = item.userVote < 0,
        isSaved = item.isSaved,
        onLike = { onVote(1) },
        onDislike = { onVote(-1) },
        onComments = onOpen,
        onBookmark = onBookmark,
        onShare = onShare
    )
}