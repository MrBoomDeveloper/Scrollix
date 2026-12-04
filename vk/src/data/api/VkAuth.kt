package com.mrboomdev.scrollix.data.vk

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import com.mrboomdev.scrollix.data.diagnostics.AppLog
import com.mrboomdev.scrollix.data.vk.network.int
import com.mrboomdev.scrollix.data.vk.network.long
import com.mrboomdev.scrollix.data.vk.network.percentEncode
import com.mrboomdev.scrollix.data.vk.network.string
import com.mrboomdev.scrollix.data.vk.network.vkHttpRequest

/**
 * Client credentials of the official VK for Android application.
 *
 * VK only issues user access tokens to a registered application, and every
 * client that supports phone sign-in has to present its own. These are the
 * public credentials the Android application ships with (the same ones the
 * vk-api and vk_api libraries document), and they are used for the password
 * grant only. A token pasted by the user is used as is.
 */
internal const val VkAndroidClientId = "2274003"
internal const val VkAndroidClientSecret = "hHbZxrka2uZ6jB1inYsH"

private const val VkTokenEndpoint = "https://oauth.vk.com/token"
private const val VkOAuthScope =
    "messages,offline,notify,friends,photos,status,email,groups,wall"
private const val VkOAuthVersion = "5.199"

/**
 * The answer of `oauth.vk.com/token` for `grant_type=password`.
 *
 * VK answers with either `access_token`/`user_id`, or an `error` that names the
 * next step: `need_validation` carries the 2FA `validation_sid` (and where the
 * code went), `need_captcha` carries the captcha id and picture, and
 * `invalid_client` means password sign-in is refused for this account.
 */
internal sealed interface VkSignInOutcome {
    data class SignedIn(
        val token: String,
        val userId: Long
    ) : VkSignInOutcome

    data class CodeRequired(
        val validationSid: String,
        val validationType: String?,
        val phoneMask: String?
    ) : VkSignInOutcome

    data class CaptchaRequired(
        val sid: String,
        val imageUrl: String?
    ) : VkSignInOutcome

    /**
     * @param unsupportedClient true when VK refuses password sign-in for the
     * account, so the user has to paste an access token instead.
     */
    data class Failed(
        val message: String,
        val unsupportedClient: Boolean = false
    ) : VkSignInOutcome
}

/**
 * Signs in through VK's OAuth password grant.
 *
 * The request is a form POST to `oauth.vk.com/token` with `grant_type`,
 * `client_id`, `client_secret`, `username`, `password`, `scope` and
 * `2fa_supported=1`. [code] continues a `need_validation` answer, while
 * [captchaSid] and [captchaKey] continue a `need_captcha` one.
 */
internal suspend fun requestVkToken(
    json: Json,
    login: String,
    password: String,
    code: String? = null,
    captchaSid: String? = null,
    captchaKey: String? = null
): VkSignInOutcome {
    val fields = buildMap {
        put("grant_type", "password")
        put("client_id", VkAndroidClientId)
        put("client_secret", VkAndroidClientSecret)
        put("username", normalizeVkLogin(login))
        put("password", password)
        put("scope", VkOAuthScope)
        put("2fa_supported", "1")
        put("v", VkOAuthVersion)

        code?.takeIf { value -> value.isNotBlank() }?.let { value ->
            put("code", value)
        }
        captchaSid?.let { value -> put("captcha_sid", value) }
        captchaKey?.takeIf { value -> value.isNotBlank() }?.let { value ->
            put("captcha_key", value)
        }
    }

    val body = fields.entries.joinToString("&") { (key, value) ->
        "${percentEncode(key)}=${percentEncode(value)}"
    }.encodeToByteArray()

    AppLog.protocol("vk", "out oauth token", "username=${fields["username"]}")

    val answer = try {
        vkHttpRequest(
            url = VkTokenEndpoint,
            method = "POST",
            contentType = "application/x-www-form-urlencoded",
            body = body
        )
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        AppLog.warning("vk", "The VK sign-in request failed", exception)
        return VkSignInOutcome.Failed(
            exception.message ?: "VK did not answer the sign-in request"
        )
    } ?: return VkSignInOutcome.Failed("VK did not answer the sign-in request")

    val root = runCatching { json.parseToJsonElement(answer).jsonObject }.getOrNull()
        ?: return VkSignInOutcome.Failed("VK returned an unreadable sign-in response")

    root.string("error")?.let { error ->
        return when (error) {
            "need_validation" -> VkSignInOutcome.CodeRequired(
                validationSid = root.string("validation_sid").orEmpty(),
                validationType = root.string("validation_type"),
                phoneMask = root.string("phone_mask")
            )

            "need_captcha" -> VkSignInOutcome.CaptchaRequired(
                sid = root.string("captcha_sid").orEmpty(),
                imageUrl = root.string("captcha_img")?.replace("\\/", "/")
            )

            "invalid_client" -> VkSignInOutcome.Failed(
                message = "VK refuses password sign-in for this application",
                unsupportedClient = true
            )

            else -> VkSignInOutcome.Failed(
                message = root.string("error_description")
                    ?: root.string("error_msg")
                    ?: when (error) {
                        "invalid_grant", "invalid_request" ->
                            "VK rejected the phone number or the password"
                        "too_many_requests", "too_many" ->
                            "VK is limiting sign-in attempts. Wait a minute and try again."
                        "account_blocked" -> "This VK account is blocked"
                        else -> "VK: $error"
                    }
            )
        }
    }

    val token = root.string("access_token")
        ?: return VkSignInOutcome.Failed("VK returned no access token")

    val userId = root.long("user_id")
        ?: root.int("user_id")?.toLong()
        ?: 0L

    return VkSignInOutcome.SignedIn(token = token, userId = userId)
}

/**
 * VK accepts `+79001234567`, `89001234567` and `9001234567`; the password
 * grant expects the international form. An email is kept as typed, and any other
 * value is returned unchanged so an unexpected login is not mangled.
 */
internal fun normalizeVkLogin(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.contains('@')) return trimmed

    val digits = trimmed.filter { char -> char.isDigit() }
    if (digits.isEmpty()) return trimmed

    return when {
        digits.length == 11 && digits.startsWith("8") -> "+7${digits.drop(1)}"
        digits.length == 11 && digits.startsWith("7") -> "+$digits"
        digits.length == 10 -> "+7$digits"
        else -> "+$digits"
    }
}
