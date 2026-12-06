package com.mrboomdev.scrollix.features.explore

import com.mrboomdev.scrollix.data.model.FeedItem
import com.mrboomdev.scrollix.platform.TextShareOutcome
import com.mrboomdev.scrollix.platform.shareText
import com.mrboomdev.scrollix.ui.notice.AppNotice
import com.mrboomdev.scrollix.ui.notice.NoticeCenter

/**
 * Shares one post's link. Desktop has no share sheet, so the platform copies
 * the link instead; the notice says which of the two happened.
 */
internal fun shareFeedPost(item: FeedItem, link: String?) {
    if (link == null) {
        NoticeCenter.error("This post has no link to share")
        return
    }

    when (shareText(link, item.title)) {
        TextShareOutcome.Copied -> NoticeCenter.post(
            AppNotice(message = "Link copied to the clipboard")
        )

        TextShareOutcome.Failed -> NoticeCenter.error("Could not share the link")
        TextShareOutcome.Shared -> Unit
    }
}
