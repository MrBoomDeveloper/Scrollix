package com.mrboomdev.scrollix.data.model

/**
 * A transient hint about what this client is doing in a chat, shown to the
 * other side until the session's provider times it out.
 */
enum class ChatActivity {
    Typing,
    ChoosingSticker
}
