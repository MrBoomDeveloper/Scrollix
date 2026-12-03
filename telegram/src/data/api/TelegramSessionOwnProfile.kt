package com.mrboomdev.scrollix.data.api

import dev.g000sha256.tdl.TdlResult
import dev.g000sha256.tdl.dto.InputChatPhotoStatic
import dev.g000sha256.tdl.dto.InputFileLocal
import kotlinx.coroutines.CancellationException

/**
 * Telegram usernames are 5-32 Latin letters, digits or underscores and start
 * with a letter; an empty name releases the current one.
 */
private val UsernamePattern = Regex("[A-Za-z][A-Za-z0-9_]{4,31}")

/**
 * Saves the name first and the bio second: TDLib applies them as separate
 * calls, so a bio the server refuses cannot lose a name that was saved.
 */
internal suspend fun TelegramSession.saveOwnProfileImpl(
    firstName: String,
    lastName: String,
    bio: String
): Result<Unit> {
    val first = firstName.trim()
    val last = lastName.trim()

    if (first.isEmpty()) {
        return Result.failure(IllegalArgumentException("A first name is required"))
    }

    return try {
        when (val name = client.setName(first, last)) {
            is TdlResult.Success -> Unit
            is TdlResult.Failure -> return Result.failure(name.toSessionException())
        }

        when (val about = client.setBio(bio.trim())) {
            is TdlResult.Success -> Result.success(Unit)
            is TdlResult.Failure -> Result.failure(about.toSessionException())
        }
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception)
    }
}

internal suspend fun TelegramSession.setOwnUsernameImpl(username: String): Result<Unit> {
    val name = username.trim().removePrefix("@")

    if (name.isNotEmpty() && !name.matches(UsernamePattern)) {
        return Result.failure(
            IllegalArgumentException(
                "A username is 5-32 letters, digits or underscores and starts with a letter"
            )
        )
    }

    return try {
        when (val result = client.setUsername(name)) {
            is TdlResult.Success -> Result.success(Unit)
            is TdlResult.Failure -> Result.failure(result.toSessionException())
        }
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception)
    }
}

/** Uploads a square photo; TDLib derives the smaller profile sizes itself. */
internal suspend fun TelegramSession.setOwnProfilePhotoImpl(path: String): Result<Unit> {
    return try {
        val photo = InputChatPhotoStatic(InputFileLocal(path))

        when (val result = client.setProfilePhoto(photo, false)) {
            is TdlResult.Success -> Result.success(Unit)
            is TdlResult.Failure -> Result.failure(result.toSessionException())
        }
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception)
    }
}
