package com.mrboomdev.scrollix.data.model

/**
 * One entry of an account's block list. The block list lives on the provider,
 * so unblocking here lifts the restriction on every signed-in device.
 */
data class BlockedUser(
    val userId: Long,
    val displayName: String,
    val username: String? = null,
    val avatar: Avatar? = null
)
