package com.mrboomdev.scrollix.data.api

import com.mrboomdev.scrollix.data.max.network.maxFailure
import com.mrboomdev.scrollix.data.model.asSessionException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * CONTACT_UPDATE (34) is the address-book mutation of MAX. One opcode carries
 * every action as an `action` string, so adding, renaming, removing and
 * blocking a user share the same request and the same error handling.
 *
 * The server answers `{contact}` for `ADD`/`UPDATE` and an empty object for
 * `REMOVE`, `BLOCK` and `UNBLOCK`; the local sets keep the profile in step
 * until the next SYNC refreshes the user snapshot.
 */
private const val ContactUpdateOpcode = 34

private suspend fun MaxSession.updateContact(
    userId: Long,
    action: String,
    firstName: String? = null,
    lastName: String? = null
): Result<Unit> {
    val active = rpc ?: return Result.failure(
        com.mrboomdev.scrollix.data.model.SessionException(
            com.mrboomdev.scrollix.data.model.SessionErrorCode.Network,
            "Not connected to MAX"
        )
    )

    return try {
        active.request(
            opcode = ContactUpdateOpcode,
            payload = buildJsonObject {
                put("contactId", JsonPrimitive(userId))
                put("action", action)
                firstName?.let { put("firstName", it) }
                lastName?.let { put("lastName", it) }
            }
        )

        Result.success(Unit)
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception.asSessionException())
    }
}

/**
 * Adds a user known by id to the address book. MAX keeps the person's own
 * name unless a different one is given, so a rename is the same call with the
 * new names attached.
 */
internal suspend fun MaxSession.addContactImpl(
    userId: Long,
    firstName: String,
    lastName: String
): Result<Unit> {
    if (firstName.isBlank()) {
        return Result.failure(maxFailure("Enter a contact name"))
    }

    // ADD takes the person by id and keeps their own name; a name typed by the
    // user is a separate UPDATE on the entry that ADD just created.
    val added = updateContact(userId = userId, action = "ADD")
    if (added.isFailure) return added

    contactIds += userId

    return updateContact(
        userId = userId,
        action = "UPDATE",
        firstName = firstName.trim(),
        lastName = lastName.trim()
    )
}

internal suspend fun MaxSession.removeContactImpl(userId: Long): Result<Unit> {
    return updateContact(userId = userId, action = "REMOVE")
        .onSuccess { contactIds -= userId }
}

/**
 * Blocking is an address-book action in MAX; the chat itself stays in the
 * list, the way the official client leaves it there.
 */
internal suspend fun MaxSession.setUserBlockedImpl(
    userId: Long,
    blocked: Boolean
): Result<Unit> {
    if (userId == meId) {
        return Result.failure(maxFailure("You cannot block yourself"))
    }

    return updateContact(
        userId = userId,
        action = if (blocked) "BLOCK" else "UNBLOCK"
    ).onSuccess {
        if (blocked) {
            blockedUserIds += userId
        } else {
            blockedUserIds -= userId
        }
    }
}
