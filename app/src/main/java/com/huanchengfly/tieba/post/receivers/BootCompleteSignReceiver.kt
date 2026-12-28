package com.huanchengfly.tieba.post.receivers

import com.huanchengfly.tieba.post.sign.SignJobs
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.huanchengfly.tieba.post.utils.TiebaUtil
import com.huanchengfly.tieba.post.utils.Util
import com.huanchengfly.tieba.post.utils.appPreferences

class BootCompleteSignReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (Intent.ACTION_BOOT_COMPLETED == intent.action) {
            val settings = context.appPreferences
            if (settings.autoSign) TiebaUtil.initAutoSign(context)
            val due = settings.autoSign && Util.getTimeInMillis(settings.autoSignTime) <= System.currentTimeMillis()
            // Also repair a manual batch interrupted between persisting it and enqueueing the work.
            SignJobs.start(context, resumeOnly = !due)
        }
    }
}
