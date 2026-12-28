package com.huanchengfly.tieba.post.receivers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.huanchengfly.tieba.post.sign.SignJobs
import com.huanchengfly.tieba.post.utils.appPreferences

class AutoSignAlarm : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (context.appPreferences.autoSign) SignJobs.start(context)
    }

    companion object {
        val TAG = AutoSignAlarm::class.java.simpleName
    }
}
