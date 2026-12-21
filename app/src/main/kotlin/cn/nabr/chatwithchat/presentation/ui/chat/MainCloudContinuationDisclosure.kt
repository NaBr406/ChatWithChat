package cn.nabr.chatwithchat.presentation.ui.chat

import androidx.annotation.StringRes
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.cloud.CloudChatSourceRef

@StringRes
internal fun cloudContinuationCitationNotice(source: CloudChatSourceRef?): Int =
    if (source == null) R.string.cloud_no_citation else R.string.cloud_citation
