package com.mrboomdev.scrollix.data.reddit

import com.mrboomdev.scrollix.data.model.Avatar
import com.mrboomdev.scrollix.data.model.DialogKind
import com.mrboomdev.scrollix.data.model.UserProfileDetails
import com.mrboomdev.scrollix.data.reddit.network.bool
import com.mrboomdev.scrollix.data.reddit.network.int
import com.mrboomdev.scrollix.data.reddit.network.obj
import com.mrboomdev.scrollix.data.reddit.network.redditUrlEncode
import com.mrboomdev.scrollix.data.reddit.network.string

internal suspend fun RedditSession.loadRedditProfile(
    providerDialogId: String
): UserProfileDetails {
    if (providerDialogId.isBlank()) {
        return UserProfileDetails(
            displayName = "Reddit",
            username = "anonymous",
            description = "Anonymous Reddit reader",
            kind = DialogKind.Channel,
            canBlock = false
        )
    }

    // A private message thread's profile is the reader it talks to, not a
    // community, so it has no `about` page under `r/`.
    if (isRedditDirectMessage(providerDialogId)) {
        return loadRedditUserProfile(providerDialogId)
    }

    // A Reddit Chat room has no `about` page: its title and avatar come from
    // the Matrix room state already loaded with the dialog.
    if (isRedditMatrixRoom(providerDialogId)) {
        val dialog = dialogs.value.firstOrNull { item ->
            item.providerDialogId == providerDialogId
        }

        return UserProfileDetails(
            displayName = dialog?.title ?: "Reddit chat",
            username = dialog?.title ?: providerDialogId,
            avatar = dialog?.avatar,
            description = "Reddit Chat",
            kind = dialog?.kind ?: DialogKind.Direct,
            canBlock = false
        )
    }

    val root = api.getObject(
        path = "r/${redditUrlEncode(providerDialogId)}/about",
        query = mapOf("raw_json" to "1")
    )

    val data = root.obj("data")
        ?: return UserProfileDetails(
            displayName = "r/$providerDialogId",
            username = providerDialogId,
            kind = DialogKind.Channel,
            canBlock = false
        )

    val title = data.string("display_name_prefixed")
        ?: data.string("display_name")?.let { name -> "r/$name" }
        ?: "r/$providerDialogId"

    return UserProfileDetails(
        displayName = title,
        avatar = Avatar(
            initials = title.removePrefix("r/").take(1).uppercase(),
            colorSeed = providerDialogId.hashCode(),
            url = (data.string("community_icon") ?: data.string("icon_img"))
                ?.takeIf { url -> url.startsWith("http") }
        ),
        username = data.string("display_name") ?: providerDialogId,
        isVerified = data.bool("verified") ?: false,
        kind = DialogKind.Channel,
        memberCount = data.int("subscribers"),
        description = data.string("public_description")
            ?: data.string("description"),
        isSubscribed = data.bool("user_is_subscriber") ?: true,
        canBlock = false
    )
}

/** The other side of a private message thread as a user profile. */
private suspend fun RedditSession.loadRedditUserProfile(
    providerDialogId: String
): UserProfileDetails {
    val peer = redditDirectMessagePeer(providerDialogId)?.takeIf { it.isNotBlank() }
        ?: providerDialogId

    val data = runCatching {
        api.getObject(
            path = "user/${redditUrlEncode(peer)}/about",
            query = mapOf("raw_json" to "1")
        ).obj("data")
    }.getOrNull()

    val name = data?.string("name") ?: peer
    val icon = data?.string("snoovatar_img")
        ?: data?.string("icon_img")
    val subreddit = data?.obj("subreddit")

    return UserProfileDetails(
        displayName = "u/$name",
        avatar = Avatar.fromName(name).copy(
            url = icon?.takeIf { url -> url.startsWith("http") }
        ),
        username = name,
        kind = DialogKind.Direct,
        description = subreddit?.string("public_description")
            ?: subreddit?.string("description"),
        memberCount = subreddit?.int("subscribers"),
        canBlock = false
    )
}
