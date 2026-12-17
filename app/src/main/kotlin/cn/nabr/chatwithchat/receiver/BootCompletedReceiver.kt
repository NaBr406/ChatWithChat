package cn.nabr.chatwithchat.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Compatibility class only. The retired AI memory repair is not registered or enqueued. */
class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Unit
}
