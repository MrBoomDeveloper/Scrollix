package com.mrboomdev.scrollix.features.dialog.message

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mrboomdev.scrollix.DeepLinkHandler
import com.mrboomdev.scrollix.data.model.*
import com.mrboomdev.scrollix.features.dialog.composer.spanStyle
import com.mrboomdev.scrollix.features.dialog.searchHighlightRanges
import com.mrboomdev.scrollix.features.home.FolderEmojiImage
import com.mrboomdev.scrollix.ui.components.AvatarImage

private val EmojiSize = 20.sp
private val MentionAvatarSize = 18.sp
private val MentionAvatarSizeDp = 18.dp
private const val TrailingContentId = "message_footer"
private const val MentionAvatarIdPrefix = "mention-avatar:"

/** Zero width space, required because [appendInlineContent] rejects empty alternate text. */
private const val TrailingContentAlternateText = "\u200B"

@Composable
internal fun CustomEmojiMessageText(
    modifier: Modifier = Modifier,
    text: String,
    lineHeight: TextUnit = TextUnit.Unspecified,
    emojis: List<CustomEmojiSpan>,
    formatting: List<MessageTextFormat> = emptyList(),
    data: Map<Long, ByteArray>,
    adaptiveEmojis: Set<Long> = emptySet(),
    style: TextStyle = LocalTextStyle.current,
    color: Color = LocalContentColor.current,
    /** Tint of mentions, hashtags, phone numbers and URLs inside [text]. */
    linkColor: Color = MaterialTheme.colorScheme.primary,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    trailingContent: (@Composable () -> Unit)? = null,
    onMentionClick: ((String) -> Unit)? = null,
    onPhoneClick: ((String) -> Unit)? = null,
    onHashtagClick: ((String) -> Unit)? = null,
    mentionAvatars: Map<String, Avatar> = emptyMap(),
    /** Query of the active in-chat search; its matches are marked. */
    highlightQuery: String? = null,
    /** Dialog previews keep spoilers masked and have no tap-to-reveal. */
    spoilersPermanentlyHidden: Boolean = false,
    /** Dialog previews are one row of the chat list: no link may steal the tap. */
    linksClickable: Boolean = true,
    /**
     * Text prepended to [text] in the same flow, e.g. the author of a chat
     * list preview. Kept separate from [text] so formatting offsets stay
     * valid.
     */
    leadingText: String? = null
) {
    val spans = emojis
        .filter { span ->
            span.emojiId in data &&
                span.start >= 0 &&
                span.end <= text.length &&
                span.start < span.end
        }
        .sortedBy { it.start }

    if (
        spans.isEmpty() &&
        formatting.isEmpty() &&
        trailingContent == null &&
        onMentionClick == null &&
        onPhoneClick == null &&
        onHashtagClick == null &&
        mentionAvatars.isEmpty() &&
        highlightQuery.isNullOrBlank() &&
        leadingText.isNullOrEmpty()
    ) {
        Text(
            modifier = modifier,
            style = style,
            color = color,
            lineHeight = lineHeight,
            maxLines = maxLines,
            overflow = overflow,
            text = text
        )

        return
    }

    /** Natural width of [trailingContent], measured during layout. */
    var trailingWidth by remember { mutableStateOf(0) }

    // A spoiler is hidden until the reader taps it; the state is per message
    // and resets when a different text is rendered in this slot.
    var revealedSpoilers by remember(text) { mutableStateOf(false) }

    // Rebuilding the whole annotated string on every recomposition is wasted
    // work: a message recomposes when it is selected, when playback starts or
    // when the trailing width is measured, none of which changes the text.
    val highlightColor = MaterialTheme.colorScheme.tertiaryContainer
    val spoilerBlockColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)

    val (annotated, hiddenSpoilerRanges) = remember(
        text,
        spans,
        formatting,
        trailingContent != null,
        onMentionClick,
        onPhoneClick,
        onHashtagClick,
        mentionAvatars,
        linkColor,
        highlightQuery,
        spoilersPermanentlyHidden,
        linksClickable,
        revealedSpoilers,
        highlightColor,
        spoilerBlockColor
    ) {
    // Background strips the animated particle layer has to cover.
    val hiddenRanges = mutableListOf<IntRange>()

    val built = buildAnnotatedString {
        if (!leadingText.isNullOrEmpty()) {
            withStyle(SpanStyle(color = color.copy(alpha = 0.75f))) {
                append(leadingText)
            }
        }

        if (spans.isEmpty()) {
            // Most messages have no custom emoji, so this is the path that
            // decides whether mentions, links and phone numbers are tappable.
            if (linksClickable) {
                appendTextWithLinks(
                    text,
                    onMentionClick,
                    onPhoneClick,
                    onHashtagClick,
                    mentionAvatars,
                    linkColor
                )
            } else {
                append(text)
            }
        } else {
            var index = 0

            for ((start, end, emojiId) in spans) {
                if (start < index) continue

                appendTextWithLinks(
                    text.substring(index, start),
                    onMentionClick,
                    onPhoneClick,
                    onHashtagClick,
                    mentionAvatars,
                    linkColor
                )
                appendInlineContent(
                    alternateText = text.substring(start, end),
                    id = emojiId.toString()
                )
                index = end
            }

            appendTextWithLinks(
                text.substring(index),
                onMentionClick,
                onPhoneClick,
                onHashtagClick,
                mentionAvatars,
                linkColor
            )
        }

        if (trailingContent != null) {
            appendInlineContent(
                alternateText = TrailingContentAlternateText,
                id = TrailingContentId
            )
        }

        // Marks are added before the formatting spans so a hidden spoiler keeps
        // its own background instead of being revealed by the highlight.
        val highlightRanges = searchHighlightRanges(text, highlightQuery.orEmpty())

        if (highlightRanges.isNotEmpty()) {
            val highlightStyle = SpanStyle(
                background = highlightColor
            )

            highlightRanges.forEach { range ->
                addStyle(highlightStyle, start = range.first, end = range.last + 1)
            }
        }

        formatting.forEach { format ->
            val start = format.start.coerceIn(0, text.length)
            val end = format.end.coerceIn(start, text.length)

            if (start >= end) return@forEach

            val hidden = format.spoiler &&
                (spoilersPermanentlyHidden || !revealedSpoilers)

            addStyle(
                style = format.spanStyle(
                    linkColor = linkColor,
                    // A text spoiler is a speckle over the bubble itself, not
                    // a solid block; the particle layer hides the glyphs.
                    spoilerColor = Color.Transparent,
                    spoilerHidden = hidden,
                    blockColor = spoilerBlockColor
                ),
                start = start,
                end = end
            )

            format.url?.takeIf { url -> url.isNotBlank() && linksClickable }?.let { url ->
                // Telegram links stay inside the app, the same way the
                // auto-detected links of a message do.
                if (DeepLinkHandler.isSupportedLink(url)) {
                    addLink(
                        clickable = LinkAnnotation.Clickable(
                            tag = "deep-link:$url",
                            linkInteractionListener = { DeepLinkHandler.publish(url) }
                        ),
                        start = start,
                        end = end
                    )
                } else {
                    addLink(
                        url = LinkAnnotation.Url(url = url),
                        start = start,
                        end = end
                    )
                }
            }

            if (hidden) {
                hiddenRanges += start until end

                if (!spoilersPermanentlyHidden) {
                    addLink(
                        clickable = LinkAnnotation.Clickable(
                            tag = "spoiler:$start:$end",
                            linkInteractionListener = { revealedSpoilers = true }
                        ),
                        start = start,
                        end = end
                    )
                }
            }
        }
    }

    built to hiddenRanges
    }

    val inlineContent = spans.associate { span ->
        span.emojiId.toString() to inlineEmoji(
            id = span.emojiId,
            bytes = data.getValue(span.emojiId),
            needsRepainting = span.emojiId in adaptiveEmojis
        )
    }.toMutableMap()

    mentionAvatars.forEach { (username, avatar) ->
        inlineContent["$MentionAvatarIdPrefix$username"] = InlineTextContent(
            Placeholder(
                width = MentionAvatarSize,
                height = MentionAvatarSize,
                placeholderVerticalAlign = PlaceholderVerticalAlign.Center
            )
        ) {
            AvatarImage(
				modifier = Modifier.size(MentionAvatarSizeDp),
				avatar = avatar
			)
        }
    }

    if (trailingContent != null) {
        inlineContent[TrailingContentId] = inlineTrailingContent(
            widthPx = trailingWidth,
            height = if (lineHeight != TextUnit.Unspecified) lineHeight else EmojiSize,
            onMeasured = { width -> trailingWidth = width }
        ) {
            trailingContent()
        }
    }

    // A long press on a link asks what to do with it; the same press on the
    // words around it keeps opening the message actions.
    var linkLayout by remember(annotated) { mutableStateOf<TextLayoutResult?>(null) }
    var linkMenu by remember(annotated) { mutableStateOf<String?>(null) }
    val linkModifier = linkPressModifier(
        text = { annotated },
        layout = { linkLayout },
        onLink = { linkMenu = it }
    )

    if (hiddenSpoilerRanges.isEmpty()) {
        Text(
            modifier = modifier.then(linkModifier),
            style = style,
            color = color,
            lineHeight = lineHeight,
            maxLines = maxLines,
            overflow = overflow,
            text = annotated,
            inlineContent = inlineContent,
            onTextLayout = { result -> linkLayout = result }
        )

        LinkActionDialog(url = linkMenu, onDismiss = { linkMenu = null })

        return
    }

    // A hidden spoiler keeps its solid background from the span style; the
    // particle layer above it gives the Telegram look and stays out of the
    // way of taps.
    var spoilerLayout by remember(text) { mutableStateOf<TextLayoutResult?>(null) }

    Box(modifier = modifier) {
        Text(
            modifier = linkModifier,
            style = style,
            color = color,
            lineHeight = lineHeight,
            maxLines = maxLines,
            overflow = overflow,
            text = annotated,
            inlineContent = inlineContent,
            onTextLayout = { result ->
                spoilerLayout = result
                linkLayout = result
            }
        )

        SpoilerNoiseOverText(
            modifier = Modifier.matchParentSize(),
            layout = spoilerLayout,
            ranges = hiddenSpoilerRanges,
            // Follow the message's own content color: dark particles vanish
            // on an outgoing bubble, while white ones vanish on a light one.
            color = color.copy(alpha = 0.92f)
        )
    }

    LinkActionDialog(url = linkMenu, onDismiss = { linkMenu = null })
}

/**
 * Wraps [content] into an inline placeholder which takes exactly as much space as
 * the content needs and lets every gesture through to the bubble this text belongs to.
 *
 * The placeholder width must be known up front, while the content is measured by
 * the text layout, so the width is measured once and fed back into the placeholder.
 */
@Composable
private fun inlineTrailingContent(
    widthPx: Int,
    height: TextUnit,
    onMeasured: (Int) -> Unit,
    content: @Composable () -> Unit
): InlineTextContent {
    val density = LocalDensity.current

    return InlineTextContent(
        Placeholder(
            width = with(density) { widthPx.toSp() },
            height = height,
            placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter
        )
    ) {
        // Deliberately no clickable/pointerInput here, otherwise the footer would
        // swallow taps and long presses instead of letting them reach the bubble.
        Box(
            modifier = Modifier
                .layout { measurable, _ ->
                    val placeable = measurable.measure(Constraints())
                    layout(placeable.width, placeable.height) {
                        placeable.place(0, 0)
                    }
                }
                .onSizeChanged { onMeasured(it.width) }
        ) {
            content()
        }
    }
}

/** Builds a renderable custom emoji out of the raw sticker bytes. */
internal fun customEmojiModel(
    id: Long,
    bytes: ByteArray,
    needsRepainting: Boolean = false
): DialogFolderEmoji {
    return DialogFolderEmoji(
        customEmojiId = id,
        offset = 0,
        length = 0,
        fallback = "",
        needsRepainting = needsRepainting,
        format = detectEmojiFormat(bytes),
        data = bytes
    )
}

private fun inlineEmoji(
    id: Long,
    bytes: ByteArray,
    needsRepainting: Boolean
): InlineTextContent {
    return InlineTextContent(
        Placeholder(
            width = EmojiSize,
            height = EmojiSize,
            placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter
        )
    ) {
        val emoji = remember(id, bytes, needsRepainting) {
            customEmojiModel(id, bytes, needsRepainting)
        }

        FolderEmojiImage(
            emoji = emoji,
            animate = true,
            size = 20.dp,
            color = Color.Unspecified,
            contentModifier = Modifier.size(20.dp)
        )
    }
}

private fun detectEmojiFormat(bytes: ByteArray): DialogFolderEmojiFormat {
    return when {
        bytes.size > 2 &&
            bytes[0] == 0x1F.toByte() &&
            bytes[1] == 0x8B.toByte() -> DialogFolderEmojiFormat.Tgs

        bytes.size > 11 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() &&
            bytes[11] == 'P'.code.toByte() -> DialogFolderEmojiFormat.Webp

        bytes.size > 3 &&
            bytes[0] == 0x1A.toByte() &&
            bytes[1] == 0x45.toByte() &&
            bytes[2] == 0xDF.toByte() &&
            bytes[3] == 0xA3.toByte() -> DialogFolderEmojiFormat.Webm

        else -> DialogFolderEmojiFormat.Webp
    }
}