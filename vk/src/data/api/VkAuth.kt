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
import com.mrboomdev.scrollix.data.vk.network.vkHttpResponse

/**
 * Public client id of a VK application that still allows the implicit OAuth
 * flow (the Kate Mobile client).
 *
 * VK refuses web authorization for applications configured for direct auth
 * (the official Android app id): the page answers `incorrect app. Unavailable
 * for apps with direct auth.` instead of showing a login form. Scrollix only
 * signs in through VK's own page, so it has to present a client id that page
 * accepts. The client secret below belongs to the abandoned password grant and
 * is kept only so a stored token from an older build still maps to its app.
 */
internal const val VkAndroidClientId = "2685278"
internal const val VkAndroidClientSecret = "lhFh0bFDK8J1Xf0A0H8S"

/** Implicit-flow page used by the embedded browser. */
internal const val VkOAuthRedirectUri = "https://oauth.vk.com/blank.html"

/** VK ID finishes some flows on the country domain instead. */
internal const val VkOAuthRedirectUriRu = "https://oauth.vk.ru/blank.html"

internal const val VkOAuthUrl =
    "https://oauth.vk.com/authorize?client_id=$VkAndroidClientId" +
        "&display=mobile&redirect_uri=https%3A%2F%2Foauth.vk.com%2Fblank.html" +
        "&scope=messages,offline,notify,friends,photos,status,email,groups,wall" +
        "&response_type=token&v=5.199"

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
     * @param floodControlled true when VK blocked the password grant itself
     * after too many attempts, which leaves the token as the way in.
     */
    data class Failed(
        val message: String,
        val unsupportedClient: Boolean = false,
        val floodControlled: Boolean = false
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

    val response = try {
        vkHttpResponse(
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
    } ?: return VkSignInOutcome.Failed(
        "VK did not answer the sign-in request. Check the connection and try again."
    )

    // A refused sign-in comes back as a 4xx with a JSON body, so the status
    // only matters when the body is not JSON at all.
    val root = runCatching { json.parseToJsonElement(response.body).jsonObject }
        .getOrNull()
        ?: return VkSignInOutcome.Failed(
            "VK refused the sign-in (HTTP ${response.status})"
        )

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

            else -> {
                val errorType = root.string("error_type")

                VkSignInOutcome.Failed(
                    message = describeVkSignInError(
                        error = error,
                        description = root.string("error_description")
                            ?: root.string("error_msg"),
                        errorType = errorType
                    ),
                    floodControlled = isVkPasswordFloodControl(error, errorType)
                )
            }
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
 * Explains a refused password grant.
 *
 * VK localizes `error_description` to the region of the server that answered,
 * and it reports too many password attempts as `9;Flood control` with
 * `error_type=password_bruteforce_attempt`, so the known answers get their own
 * text before the server's own description is shown.
 */
/** True when VK stopped accepting passwords for the account, not the password itself. */
internal fun isVkPasswordFloodControl(error: String, errorType: String? = null): Boolean =
    errorType == "password_bruteforce_attempt" ||
        error.contains("Flood control", ignoreCase = true)

internal fun describeVkSignInError(
    error: String,
    description: String?,
    errorType: String? = null
): String = when {
    isVkPasswordFloodControl(error, errorType) ->
        "VK blocked password sign-in after too many attempts. Wait a few hours, " +
            "or sign in with an access token instead."

    error == "invalid_grant" || error == "invalid_request" ->
        "VK rejected the phone number or the password"

    error == "too_many_requests" || error == "too_many" ->
        "VK is limiting sign-in attempts. Wait a minute and try again."

    error == "account_blocked" -> "This VK account is blocked"

    !description.isNullOrBlank() -> description

    else -> "VK: $error"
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
