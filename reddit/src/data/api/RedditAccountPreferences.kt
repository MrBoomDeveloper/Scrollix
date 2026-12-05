package com.mrboomdev.scrollix.data.reddit

import com.mrboomdev.scrollix.data.model.asSessionException
import com.mrboomdev.scrollix.data.provider.AccountChoice
import com.mrboomdev.scrollix.data.provider.AccountChoiceOption
import com.mrboomdev.scrollix.data.provider.AccountToggle
import com.mrboomdev.scrollix.data.reddit.network.bool
import com.mrboomdev.scrollix.data.reddit.network.string
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * Switches Reddit keeps in the account's preferences.
 *
 * The ids are Reddit's own field names: `api/v1/me/prefs` is read and patched
 * with exactly those keys, so adding a switch here needs nothing else.
 */
private val RedditToggles = listOf(
    Triple("over_18", "Show NSFW content", "Adult posts appear in the feed."),
    Triple("video_autoplay", "Autoplay videos", "Start a video as soon as it is opened."),
    Triple("show_presence", "Show when I'm online", "Other readers see the online status."),
    Triple("public_votes", "Make my votes public", "Anyone can see what I upvoted."),
    Triple(
        "profile_opt_out",
        "Hide my profile from search engines",
        "Reddit keeps the profile out of external indexes."
    )
)

/** Reddit's comment sortings, as the preference accepts them. */
private val RedditCommentSorts = listOf(
    "confidence" to "Best",
    "top" to "Top",
    "new" to "New",
    "old" to "Old",
    "controversial" to "Controversial",
    "qa" to "Q&A"
)

/** The switches of this account, read from Reddit's preferences. */
internal suspend fun RedditSession.loadRedditPreferences(): List<AccountToggle> {
    if (!api.hasUserToken) return emptyList()

    val prefs = api.getObject("api/v1/me/prefs")

    return RedditToggles.map { (id, title, description) ->
        AccountToggle(
            id = id,
            title = title,
            description = description,
            value = prefs.bool(id) ?: false
        )
    }
}

/** The single-choice preferences of this account. */
internal suspend fun RedditSession.loadRedditPreferenceChoices(): List<AccountChoice> {
    if (!api.hasUserToken) return emptyList()

    val prefs = api.getObject("api/v1/me/prefs")
    val selected = prefs.string("default_comment_sort") ?: "confidence"

    return listOf(
        AccountChoice(
            id = "default_comment_sort",
            title = "Default comment sort",
            options = RedditCommentSorts.map { (id, label) ->
                AccountChoiceOption(id = id, label = label)
            },
            selected = selected
        )
    )
}

/** Writes one preference. Reddit patches the same keys it reads. */
internal suspend fun RedditSession.saveRedditPreference(
    id: String,
    value: kotlinx.serialization.json.JsonElement
) {
    val body: JsonObject = buildJsonObject { put(id, value) }
    api.patchJson("api/v1/me/prefs", body)
}

internal fun RedditSession.preferenceFailure(cause: Throwable): Throwable =
    if (cause is CancellationException) cause else cause.asSessionException()

/** Helper for the call sites that toggle a switch. */
internal fun booleanPreference(enabled: Boolean) = JsonPrimitive(enabled)

/** Helper for the call sites that pick an option. */
internal fun stringPreference(value: String) = JsonPrimitive(value)
