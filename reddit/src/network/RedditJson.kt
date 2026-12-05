package com.mrboomdev.scrollix.data.reddit.network

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Reddit returns ids as strings and numbers depending on the endpoint, and
 * timestamps as floating point seconds. These accessors keep the mapping from
 * throwing on either form.
 */
internal fun JsonElement?.asStringOrNull(): String? {
    val primitive = this as? JsonPrimitive ?: return null
    if (primitive is JsonNull) return null

    return primitive.content.ifBlank { null }
}

internal fun JsonElement?.asLongOrNull(): Long? {
    val primitive = this as? JsonPrimitive ?: return null
    if (primitive is JsonNull) return null

    return primitive.content.toLongOrNull()
        ?: primitive.content.toDoubleOrNull()?.toLong()
}

internal fun JsonElement?.long(key: String): Long? =
    (this as? JsonObject)?.get(key).asLongOrNull()

internal fun JsonElement?.int(key: String): Int? = long(key)?.toInt()

internal fun JsonElement?.string(key: String): String? {
    val primitive = (this as? JsonObject)?.get(key) as? JsonPrimitive ?: return null
    if (primitive is JsonNull) return null

    return primitive.content.ifBlank { null }
}

internal fun JsonElement?.bool(key: String): Boolean? {
    val primitive = (this as? JsonObject)?.get(key) as? JsonPrimitive ?: return null
    if (primitive is JsonNull) return null

    return when (primitive.content) {
        "true", "1" -> true
        "false", "0" -> false
        else -> null
    }
}

internal fun JsonElement?.obj(key: String): JsonObject? =
    (this as? JsonObject)?.get(key) as? JsonObject

internal fun JsonElement?.array(key: String): JsonArray? =
    (this as? JsonObject)?.get(key) as? JsonArray

internal fun JsonArray?.objects(): List<JsonObject> =
    this?.mapNotNull { element -> element as? JsonObject } ?: emptyList()

/**
 * Percent-encodes one URL component. Unlike `URLEncoder` this never turns a
 * space into `+`: Reddit's multi-community path uses `+` as the separator, so
 * it must be sent as `%2B`.
 */
internal fun redditUrlEncode(value: String): String = buildString {
    for (byte in value.encodeToByteArray()) {
        val code = byte.toInt() and 0xFF
        val char = code.toChar()
        val isAscii = char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9'

        if (isAscii || char in "-_.~") {
            append(char)
        } else {
            append('%')
            append(HexDigits[code shr 4])
            append(HexDigits[code and 0x0F])
        }
    }
}

/** Stable synthetic media id for a URL, so cached messages can address it. */
internal fun redditMediaId(url: String): Int {
    val hash = url.hashCode()
    return if (hash == Int.MIN_VALUE) Int.MAX_VALUE else kotlin.math.abs(hash)
}

private const val HexDigits = "0123456789ABCDEF"
