package com.mrboomdev.scrollix.features.dialog.message

import com.mrboomdev.scrollix.data.model.Avatar

import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink

internal val LinkRegex = Regex(
    """(https?://[^\s]+|www\.[^\s]+)""" +
        // A domain without a scheme, such as `youtube.com/watch?v=1`.
        """|(?<![\w@:/.~-])((?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+([a-z]{2,24}))(:\d{2,5})?(/[^\s]*)?""" +
        """|(?<![\w@])@[A-Za-z][A-Za-z0-9_]{2,31}""" +
        """|(?<![\w#])#[\p{L}\p{N}_]{1,64}""" +
        """|(?<![\w+])\+?\d[\d\s().-]{7,}\d(?!\w)""",
    RegexOption.IGNORE_CASE
)

/**
 * Endings a writer puts after a link and does not mean as part of it.
 * Trailing punctuation is dropped so `https://example.com.` opens the site.
 */
private val UrlTrailingPunctuation = charArrayOf(
    '.', ',', ';', ':', '!', '?', ')', ']', '}', '"', '\'', '»', '…'
)

/**
 * Endings that belong to a website rather than to a file name or a code
 * identifier. A bare `MessageTextLinks.kt` has a dotted shape too, so a domain
 * only becomes a link when it ends the way sites actually do.
 */
private val WebsiteTlds = setOf(
    "com", "org", "net", "edu", "gov", "mil", "int", "info", "biz", "name",
    "pro", "mobi", "xyz", "online", "site", "shop", "store", "app", "dev",
    "io", "ai", "co", "me", "tv", "cc", "ws", "ly", "to", "gl", "gg", "sh",
    "fm", "eu", "ru", "ua", "by", "kz", "uz", "kg", "ge", "az", "md", "su",
    "pl", "cz", "sk", "hu", "ro", "bg", "gr", "tr", "de", "at", "ch", "nl",
    "fr", "it", "es", "pt", "se", "no", "dk", "fi", "is", "ie", "uk", "us",
    "ca", "mx", "br", "ar", "cl", "pe", "ve", "jp", "cn", "kr", "tw", "hk",
    "sg", "my", "id", "ph", "vn", "in", "pk", "bd", "lk", "np", "au", "nz",
    "za", "ng", "ke", "eg", "ma", "tn", "il", "ir", "sa", "ae", "qa", "kw",
    "bh", "om", "jo", "lb", "cy", "mt", "lu", "li", "ba", "hr", "mk", "rs",
    "si", "ee", "lv", "lt", "blog", "news", "media", "video", "music", "tech",
    "cloud", "space", "live", "world", "today", "page", "link", "chat", "social",
    "group", "network", "software", "codes", "design", "studio", "art", "wiki",
    "download", "stream", "zone", "city", "travel", "games", "fun"
)

/** Whether a bare domain is worth linking, given the path behind it. */
private fun isWebsiteDomain(host: String, hasPath: Boolean): Boolean {
    val tld = host.substringAfterLast('.', "").lowercase()
    if (tld.length < 2) return false

    // An unknown ending is still a site when a path follows it; without one it
    // is more likely a file name.
    return tld in WebsiteTlds || (hasPath && tld.length <= 24)
}

internal fun AnnotatedString.Builder.appendTextWithLinks(
    text: String,
    onMentionClick: ((String) -> Unit)? = null,
    onPhoneClick: ((String) -> Unit)? = null,
    onHashtagClick: ((String) -> Unit)? = null,
    mentionAvatars: Map<String, Avatar> = emptyMap(),
    /** Tint of every link span; [Color.Unspecified] keeps the text color. */
    linkColor: Color = Color.Unspecified
) {
    var index = 0

    LinkRegex.findAll(text).forEach { match ->
        val explicitUrl = match.groups[1] != null
        val bareHost = match.groups[2]?.value

        if (bareHost != null && !isWebsiteDomain(bareHost, hasPath = match.groups[5] != null)) {
            return@forEach
        }

        val raw = match.value
        val linkText = if (explicitUrl || bareHost != null) {
            raw.trimEnd { character -> character in UrlTrailingPunctuation }
        } else {
            raw
        }

        if (linkText.isEmpty()) return@forEach

        val isUrl = explicitUrl || bareHost != null
        val isMention = !isUrl && linkText.startsWith("@")
        val isHashtag = !isUrl && linkText.startsWith("#")
        val isPhone = !isUrl && !isMention && !isHashtag

        // Mentions and phone numbers are only rendered as links when someone
        // can react to them.
        if (isMention && onMentionClick == null) return@forEach
        if (isHashtag && onHashtagClick == null) return@forEach
        if (isPhone && onPhoneClick == null) return@forEach

        if (match.range.first > index) {
            append(text.substring(index, match.range.first))
        }

        val styles = TextLinkStyles(
            style = SpanStyle(
                color = linkColor,
                textDecoration = TextDecoration.Underline
            )
        )

        when {
            isMention -> {
                val username = linkText.removePrefix("@")

                if (mentionAvatars.containsKey(username)) {
                    // The avatar is inline content, so the mention itself stays
                    // the only tap target. The alternate text is invisible and
                    // kept zero-width to avoid duplicating the handle on copy.
                    appendInlineContent(
                        alternateText = "\u200B",
                        id = "mention-avatar:$username"
                    )
                }

                withLink(
                    LinkAnnotation.Clickable(
                        tag = "mention:$username",
                        styles = styles,
                        linkInteractionListener = { onMentionClick?.invoke(username) }
                    )
                ) {
                    append(linkText)
                }
            }

            isHashtag -> {
                withLink(
                    LinkAnnotation.Clickable(
                        tag = "hashtag:${linkText.removePrefix("#")}",
                        styles = styles,
                        linkInteractionListener = { onHashtagClick?.invoke(linkText) }
                    )
                ) {
                    append(linkText)
                }
            }

            isUrl -> {
                val url = if (linkText.startsWith("http", ignoreCase = true)) {
                    linkText
                } else {
                    "https://$linkText"
                }

                if (com.mrboomdev.scrollix.DeepLinkHandler.isSupportedLink(url)) {
                    withLink(
                        LinkAnnotation.Clickable(
                            tag = "deep-link:$url",
                            styles = styles,
                            linkInteractionListener = {
                                com.mrboomdev.scrollix.DeepLinkHandler.publish(url)
                            }
                        )
                    ) {
                        append(linkText)
                    }
                } else {
                    withLink(
                        LinkAnnotation.Url(
                            url = url,
                            styles = styles
                        )
                    ) {
                        append(linkText)
                    }
                }
            }

            else -> {
                val phone = linkText.filter { character ->
                    character.isDigit() || character == '+'
                }

                withLink(
                    LinkAnnotation.Clickable(
                        tag = "phone:$phone",
                        styles = styles,
                        linkInteractionListener = { onPhoneClick?.invoke(linkText) }
                    )
                ) {
                    append(linkText)
                }
            }
        }

        // Trailing punctuation trimmed off a link is ordinary text that the
        // next append, or the tail below, still has to write.
        index = match.range.first + linkText.length
    }

    if (index < text.length) {
        append(text.substring(index))
    }
}

internal fun formatCount(count: Int): String {
    return count.toString()
        .reversed()
        .chunked(3)
        .joinToString(" ")
        .reversed()
}
