package com.mrboomdev.scrollix.data.provider

/** One switch a provider keeps on its own servers. */
data class AccountToggle(
    val id: String,
    val title: String,
    val description: String? = null,
    val value: Boolean
)

/** One option of a single-choice preference. */
data class AccountChoiceOption(
    val id: String,
    val label: String
)

/** One single-choice preference. */
data class AccountChoice(
    val id: String,
    val title: String,
    val options: List<AccountChoiceOption>,
    val selected: String
)

/**
 * The server-side preferences of an account.
 *
 * They belong to the account, not to this install: a preference changed here
 * applies on every device the reader signed in to, which is why they are edited
 * from the account screen and not from the app settings. A provider that keeps
 * no such preferences reports [supportsAccountPreferences] as false and the
 * section hides itself instead of showing an empty editor.
 */
interface AccountPreferencesSession {
    val supportsAccountPreferences: Boolean
        get() = false

    /** Switches the provider stores for this account, in display order. */
    suspend fun loadAccountPreferences(): Result<List<AccountToggle>> =
        Result.success(emptyList())

    suspend fun setAccountPreference(id: String, enabled: Boolean): Result<Unit> =
        Result.success(Unit)

    /** Single-choice preferences, shown below the switches. */
    suspend fun loadAccountChoices(): Result<List<AccountChoice>> =
        Result.success(emptyList())

    suspend fun setAccountChoice(id: String, optionId: String): Result<Unit> =
        Result.success(Unit)
}
