package com.mrboomdev.scrollix.data.model

/**
 * Who may see a privacy-gated piece of an account. Providers keep this on
 * their servers, so it applies to every device signed in to the account.
 */
enum class PrivacyValue(val title: String) {
    Everybody("Everybody"),
    Contacts("My contacts"),
    Nobody("Nobody")
}

/**
 * Kept for the last-seen call sites: the value type is shared by every
 * privacy rule, only the setting it is written to differs.
 */
typealias LastSeenVisibility = PrivacyValue

/**
 * A server-side privacy rule the settings screen can edit. [title] doubles as
 * the search anchor of its row, so a search for "Profile photo" scrolls to the
 * setting instead of the whole section.
 */
enum class ChatPrivacyKey(
    val title: String,
    val description: String
) {
    LastSeen(
        "Last seen and online",
        "Who can see when you were last online."
    ),

    ProfilePhoto(
        "Profile photo",
        "Who can see your profile picture."
    ),

    PhoneNumber(
        "Phone number",
        "Who can see your phone number and find you by it."
    ),

    ForwardedMessages(
        "Forwarded messages",
        "Who can add a link to your account when they forward your messages."
    ),

    GroupsAndChannels(
        "Groups and channels",
        "Who can add you to groups and channels."
    )
}
