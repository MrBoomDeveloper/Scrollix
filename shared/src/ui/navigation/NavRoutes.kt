package com.mrboomdev.scrollix.ui.navigation

import com.mrboomdev.scrollix.data.model.Dialog

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable
sealed interface Route: NavKey {
    @Serializable
    data object Home : Route

    @Serializable
    data object Explore : Route

    /** Read-only discussion of one feed post. [postId] is [FeedItem.id]. */
    @Serializable
    data class FeedComments(val accountId: String, val postId: String) : Route

    /** The discussion of a channel post, shown like a feed post's comments. */
    data class ChannelComments(
        val accountId: String,
        val providerDialogId: String,
        val messageId: Long
    ) : Route

    /**
     * Posts of one community, with its sort picker. [community] is the name
     * without the `r/` prefix, which is what the provider takes.
     */
    @Serializable
    data class FeedCommunity(
        val accountId: String,
        val community: String,
        val title: String? = null
    ) : Route

    /** Posts of one user. [username] is the handle without the `u/` prefix. */
    @Serializable
    data class FeedUser(
        val accountId: String,
        val username: String,
        val title: String? = null
    ) : Route

    @Serializable
    data object Accounts : Route

    /** Chooses the messenger a new account belongs to. */
    @Serializable
    data object AddAccount : Route

    @Serializable
    data class AccountManage(val accountId: String) : Route

    @Serializable
    data object Settings : Route

    @Serializable
    data object Drafts : Route

    @Serializable
    data object Onboarding : Route

    @Serializable
    data object Notifications : Route

    @Serializable
    data object Diagnostics : Route

    @Serializable
    data class Search(val query: String = "") : Route

    @Serializable
    data class Login(val accountId: String) : Route

    /** The "signed in" card that closes a first-run sign-in. */
    data class Welcome(val accountId: String) : Route

    @Serializable
    data class Dialog(
        val accountId: String,
        val providerDialogId: String,
        val messageId: Long? = null
    ) : Route

    @Serializable
    data class Profile(
        val accountId: String,
        val providerDialogId: String,
        val userId: Long? = null
    ) : Route

    @Serializable
    data class OwnProfile(val accountId: String) : Route

    @Serializable
    data class CreateChat(val accountId: String) : Route

    @Serializable
    data class ChatManage(
        val accountId: String,
        val providerDialogId: String
    ) : Route

    @Serializable
    data class ChatMembers(
        val accountId: String,
        val providerDialogId: String
    ) : Route

    @Serializable
    data class ChatRecentActions(
        val accountId: String,
        val providerDialogId: String
    ) : Route
}
