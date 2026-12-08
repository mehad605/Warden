package com.warden.app.feature.blocker.service

import android.content.Context
import com.warden.app.R

/**
 * Formats raw blocker alert strings into structured [BlockAlertPresenter.AlertCopy] headlines
 * and detail snippets for the bottom alert pill.
 */
internal object BlockAlertMessageParser {
    private val BLOCKED_MESSAGE_REGEX = Regex("""^Blocked word (.+?) was found\s*:\s*"\s*(.*?)\s*"$""")

    /** Parses [message] into a concise banner title and detail line using [context] strings. */
    fun parse(
        context: Context,
        message: String,
    ): BlockAlertPresenter.AlertCopy {
        val match = BLOCKED_MESSAGE_REGEX.matchEntire(message.trim())
        if (match != null) {
            return BlockAlertPresenter.AlertCopy(
                title = context.getString(R.string.alert_banner_blocked_title_fmt, match.groupValues[1].trim()),
                detail = context.getString(R.string.alert_banner_snippet_fmt, match.groupValues[2].trim()),
            )
        }
        return BlockAlertPresenter.AlertCopy(
            title = context.getString(R.string.alert_banner_default_title),
            detail = message.trim(),
        )
    }
}
