package com.mrboomdev.scrollix.data.api

import com.mrboomdev.scrollix.data.model.ChatPrivacyKey
import com.mrboomdev.scrollix.data.model.PrivacyValue
import dev.g000sha256.tdl.TdlResult
import dev.g000sha256.tdl.dto.UserPrivacySetting
import dev.g000sha256.tdl.dto.UserPrivacySettingAllowChatInvites
import dev.g000sha256.tdl.dto.UserPrivacySettingRule
import dev.g000sha256.tdl.dto.UserPrivacySettingRuleAllowAll
import dev.g000sha256.tdl.dto.UserPrivacySettingRuleAllowContacts
import dev.g000sha256.tdl.dto.UserPrivacySettingRuleRestrictAll
import dev.g000sha256.tdl.dto.UserPrivacySettingRules
import dev.g000sha256.tdl.dto.UserPrivacySettingShowLinkInForwardedMessages
import dev.g000sha256.tdl.dto.UserPrivacySettingShowPhoneNumber
import dev.g000sha256.tdl.dto.UserPrivacySettingShowProfilePhoto
import dev.g000sha256.tdl.dto.UserPrivacySettingShowStatus
import kotlinx.coroutines.CancellationException

/**
 * Reduces a Telegram rule list to the base level the app offers. Rules are
 * matched in order and deny when nothing matches, so the widest allow rule
 * decides what most people see; narrower user or chat exceptions in the same
 * list do not widen that answer.
 */
internal fun privacyValueOf(rules: List<UserPrivacySettingRule>): PrivacyValue {
    return when {
        rules.any { rule -> rule is UserPrivacySettingRuleAllowAll } ->
            PrivacyValue.Everybody

        rules.any { rule -> rule is UserPrivacySettingRuleAllowContacts } ->
            PrivacyValue.Contacts

        else -> PrivacyValue.Nobody
    }
}

/**
 * The rule list for one level, keeping the per-user and per-group exceptions
 * another client added. Only the base rule is replaced; exceptions stay in
 * front of it, where Telegram evaluates rules in order, so the chosen level
 * applies to everyone except the people the user listed.
 */
internal fun privacyRulesFor(
    value: PrivacyValue,
    existing: List<UserPrivacySettingRule> = emptyList()
): UserPrivacySettingRules {
    val base: UserPrivacySettingRule = when (value) {
        PrivacyValue.Everybody -> UserPrivacySettingRuleAllowAll()
        PrivacyValue.Contacts -> UserPrivacySettingRuleAllowContacts()
        PrivacyValue.Nobody -> UserPrivacySettingRuleRestrictAll()
    }

    val exceptions = existing.filterNot { rule ->
        rule is UserPrivacySettingRuleAllowAll ||
            rule is UserPrivacySettingRuleAllowContacts ||
            rule is UserPrivacySettingRuleRestrictAll
    }

    return UserPrivacySettingRules(rules = (exceptions + base).toTypedArray())
}

/** The Telegram setting behind each rule the settings screen offers. */
internal fun privacySettingFor(key: ChatPrivacyKey): UserPrivacySetting {
    return when (key) {
        ChatPrivacyKey.LastSeen -> UserPrivacySettingShowStatus()
        ChatPrivacyKey.ProfilePhoto -> UserPrivacySettingShowProfilePhoto()
        ChatPrivacyKey.PhoneNumber -> UserPrivacySettingShowPhoneNumber()
        ChatPrivacyKey.ForwardedMessages -> UserPrivacySettingShowLinkInForwardedMessages()
        ChatPrivacyKey.GroupsAndChannels -> UserPrivacySettingAllowChatInvites()
    }
}

internal fun lastSeenVisibilityOf(rules: List<UserPrivacySettingRule>): PrivacyValue =
    privacyValueOf(rules)

internal fun lastSeenRulesFor(
    visibility: PrivacyValue,
    existing: List<UserPrivacySettingRule> = emptyList()
): UserPrivacySettingRules = privacyRulesFor(visibility, existing)

internal suspend fun TelegramSession.loadLastSeenVisibilityImpl(): Result<PrivacyValue> {
    return loadChatPrivacyImpl(ChatPrivacyKey.LastSeen)
}

internal suspend fun TelegramSession.setLastSeenVisibilityImpl(
    visibility: PrivacyValue
): Result<Unit> {
    return setChatPrivacyImpl(ChatPrivacyKey.LastSeen, visibility)
}

internal suspend fun TelegramSession.loadChatPrivacyImpl(
    key: ChatPrivacyKey
): Result<PrivacyValue> {
    return try {
        when (val result = client.getUserPrivacySettingRules(privacySettingFor(key))) {
            is TdlResult.Success -> Result.success(
                privacyValueOf(result.result.rules.toList())
            )

            is TdlResult.Failure -> Result.failure(result.toSessionException())
        }
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception)
    }
}

internal suspend fun TelegramSession.setChatPrivacyImpl(
    key: ChatPrivacyKey,
    value: PrivacyValue
): Result<Unit> {
    return try {
        val setting = privacySettingFor(key)

        // The current rules have to be read first: a blind write would drop
        // per-user and per-chat exceptions the user added elsewhere.
        val existingRules = when (val current = client.getUserPrivacySettingRules(setting)) {
            is TdlResult.Success -> current.result.rules.toList()
            is TdlResult.Failure -> return Result.failure(current.toSessionException())
        }

        when (
            val result = client.setUserPrivacySettingRules(
                setting = setting,
                rules = privacyRulesFor(value, existingRules)
            )
        ) {
            is TdlResult.Success -> Result.success(Unit)
            is TdlResult.Failure -> Result.failure(result.toSessionException())
        }
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception)
    }
}
