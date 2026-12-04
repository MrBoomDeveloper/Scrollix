package com.mrboomdev.scrollix.data.model

import androidx.compose.runtime.Stable
import kotlinx.serialization.Serializable

@Stable
@Serializable
data class Avatar(
    val initials: String,
    val colorSeed: Int,
    val image: ByteArray? = null,
    val url: String? = null
) {
    companion object {
        fun fromName(name: String): Avatar {
            val normalized = name.trim()
            val initials = normalized
                .split(Regex("\\s+"))
                .filter { it.isNotBlank() }
                .take(2)
                .mapNotNull { part -> part.firstGlyph() }
                .joinToString("")
                .ifEmpty { "?" }

            return Avatar(
                initials = initials,
                colorSeed = normalized.hashCode()
            )
        }

        /**
         * First code point of the word as a string. Taking a single [Char]
         * would split emoji into a lone surrogate, which is not valid text and
         * corrupts anything that later serializes the initials (the cache).
         */
        private fun String.firstGlyph(): String? {
            if (isEmpty()) return null

            val first = this[0]

            return if (first.isHighSurrogate() && length > 1 && this[1].isLowSurrogate()) {
                substring(0, 2)
            } else {
                first.uppercaseChar().toString()
            }
        }
    }

	override fun equals(other: Any?): Boolean {
		if(this === other) return true
		if(javaClass != other?.javaClass) return false

		other as Avatar

		if(colorSeed != other.colorSeed) return false
		if(initials != other.initials) return false
		if(!image.contentEquals(other.image)) return false
		if(url != other.url) return false

		return true
	}

	override fun hashCode(): Int {
		var result = colorSeed
		result = 31 * result + initials.hashCode()
		result = 31 * result + (image?.contentHashCode() ?: 0)
		result = 31 * result + url.hashCode()
		return result
	}
}