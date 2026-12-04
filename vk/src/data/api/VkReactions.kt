package com.mrboomdev.scrollix.data.vk

import com.mrboomdev.scrollix.data.model.MessageReactionOption

/**
 * VK's reaction set, keyed by the numeric `reaction_id` that
 * `messages.sendReaction` expects.
 *
 * VK never documents the id-to-emoji correspondence. The list is the one the
 * official client exposes, cross-checked against the ids reported by the
 * vkbottle and tg-vk-bridge experiments. Ids VK adds later are unknown here;
 * `loadAvailableReactions` only offers the ids that map to an emoji, so an
 * unknown reaction from the server can never send a wrong emoji back.
 */
internal val VkReactionEmoji: Map<Int, String> = linkedMapOf(
    1 to "❤️",
    2 to "🔥",
    3 to "😂",
    4 to "👍",
    5 to "💩",
    6 to "❓",
    7 to "😭",
    8 to "😡",
    9 to "👎",
    10 to "👌",
    11 to "😄",
    12 to "🤔",
    13 to "🙏",
    14 to "😘",
    15 to "😍",
    16 to "🎉",
    17 to "🤡",
    18 to "🤝",
    20 to "😐",
    21 to "🗿",
    23 to "💔",
    24 to "😎",
    27 to "😢",
    28 to "✅",
    30 to "😱",
    32 to "👀",
    34 to "🌚",
    35 to "💯",
    36 to "💅",
    38 to "💤",
    39 to "😈",
    64 to "⚡"
)

/**
 * The variation selector (U+FE0F) distinguishes "❤️" typed by the picker from
 * "❤" stored by the model. It never changes which reaction an emoji means.
 */
internal fun normalizeVkReactionEmoji(emoji: String): String =
    emoji.replace("\uFE0F", "")

private val VkEmojiReaction: Map<String, Int> = VkReactionEmoji.entries.associate {
    (id, emoji) -> normalizeVkReactionEmoji(emoji) to id
}

/** The emoji of a VK reaction id, or null when the id is not known yet. */
internal fun vkReactionEmoji(reactionId: Int?): String? =
    reactionId?.let { id -> VkReactionEmoji[id] }

/** The VK reaction id of an emoji, or null when VK has no such reaction. */
internal fun vkReactionId(emoji: String): Int? =
    VkEmojiReaction[normalizeVkReactionEmoji(emoji)]

/**
 * The reactions the picker offers. VK lists them in a fixed order, so the
 * known ids are used in id order; the assets call only changes that order when
 * it answers, and never hides a known reaction by accident.
 */
internal fun vkReactionOptions(
    assetOrder: List<Int> = emptyList()
): List<MessageReactionOption> {
    val known = VkReactionEmoji.keys
    val ordered = assetOrder.filter { id -> id in known }
        .distinct()

    val ids = if (ordered.isEmpty()) known.toList() else ordered
    return ids.mapNotNull { id ->
        vkReactionEmoji(id)?.let { emoji -> MessageReactionOption(emoji = emoji) }
    }
}
