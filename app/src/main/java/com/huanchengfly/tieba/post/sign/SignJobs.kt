package com.huanchengfly.tieba.post.sign

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.annotation.VisibleForTesting
import androidx.core.app.NotificationCompat
import androidx.work.*
import com.google.gson.Gson
import com.huanchengfly.tieba.post.BuildConfig
import com.huanchengfly.tieba.post.R
import com.huanchengfly.tieba.post.activities.OKSignActivity
import com.huanchengfly.tieba.post.models.database.Account
import com.huanchengfly.tieba.post.utils.AccountUtil
import java.util.concurrent.TimeUnit

// Keep the account and its transport together, including in isolated device tests.
internal interface SignSource {
    fun account(context: Context): Account?
    val api: SignApi
}

object SignJobs {
    private val live = object : SignSource {
        override fun account(context: Context) = AccountUtil.getLoginInfo(context)
        override val api get() = SignNetwork.api
    }
    @Volatile
    @VisibleForTesting
    internal var testSource: SignSource? = null
    internal val source: SignSource get() = if (BuildConfig.DEBUG) testSource ?: live else live

    private val gson = Gson()
    private const val NOTICE = 9
    private const val CHANNEL = "1"
    const val VIEW_RESULTS = "view_sign_results"

    fun preferences(context: Context) = context.getSharedPreferences("sign_batches", Context.MODE_PRIVATE)
    private fun name(batch: SignBatch) = "sign-${batch.uid}-${batch.day}"

    fun read(context: Context, uid: String): SignBatch? {
        val json = preferences(context).getString(uid, null) ?: return null
        return gson.fromJson(json, SignBatch::class.java)
    }

    @Synchronized
    fun start(context: Context, retry: Boolean = false, resumeOnly: Boolean = false) {
        val uid = source.account(context)?.uid ?: return
        val today = signDay()
        val old = read(context, uid)?.takeIf { it.day == today }
        if (resumeOnly && old?.active != true) return
        val systemNetwork = SignConnection.useSystemConstraint(Build.VERSION.SDK_INT)
        val batch = when {
            old == null -> SignBatch(uid, today)
            // KEEP would retain the old constraints. Rotate the token once, preserving uncertain writes.
            old.active && !systemNetwork && !old.workerChecksNetwork -> old.restart(retryFailures = false)
            old.active -> old
            retry -> old.restart()
            else -> return // Reopening today's results or a duplicate alarm must not write again.
        }
        val constraints = Constraints.Builder()
        if (systemNetwork) {
            constraints.setRequiredNetworkType(NetworkType.CONNECTED)
        }
        val request = OneTimeWorkRequest.Builder(SignWorker::class.java)
                .setInputData(Data.Builder().putString("uid", uid).putString("token", batch.token).build())
                .setConstraints(constraints.build())
                .setBackoffCriteria(BackoffPolicy.LINEAR, 15, TimeUnit.SECONDS)
                .build()
        if (batch !== old && !persist(context, batch)) return
        val policy = if (batch === old) ExistingWorkPolicy.KEEP else ExistingWorkPolicy.REPLACE
        val operation = WorkManager.getInstance(context).enqueueUniqueWork(name(batch), policy, request)
        operation.result.addListener(Runnable {
            try {
                operation.result.get()
            } catch (_: Exception) {
                failSchedule(context, batch)
            }
        }, androidx.core.content.ContextCompat.getMainExecutor(context))
    }

    @Synchronized
    private fun failSchedule(context: Context, batch: SignBatch) {
        val active = read(context, batch.uid) ?: return
        if (active.token == batch.token && active.phase == Phase.QUEUED) {
            active.phase = Phase.ERROR
            persist(context, active)
        }
    }

    @Synchronized
    fun waiting(context: Context, uid: String, token: String) {
        val batch = read(context, uid) ?: return
        if (batch.token == token && batch.phase == Phase.RUNNING) {
            batch.interrupt(Phase.WAITING)
            persist(context, batch)
        }
    }

    @Synchronized
    fun update(context: Context, batch: SignBatch) {
        val current = read(context, batch.uid)
        if (current?.token != batch.token || !current.active) throw SessionEnded()
        if (!persist(context, batch)) throw SessionEnded()
    }

    // Commit before sending a request. An observer can cancel between any two checkpoints.
    private fun persist(context: Context, batch: SignBatch): Boolean {
        if (!preferences(context).edit().putString(batch.uid, gson.toJson(batch)).commit()) return false
        try {
            notify(context, batch)
        } catch (_: SecurityException) {
            // Notification access is optional. The in-app results remain available.
        }
        return true
    }

    @JvmStatic
    @Synchronized
    fun cancel(context: Context, uid: String?, logout: Boolean) {
        if (uid == null) return
        val batch = read(context, uid) ?: return
        if (batch.active) {
            batch.interrupt(Phase.CANCELLED)
            persist(context, batch)
            WorkManager.getInstance(context).cancelUniqueWork(name(batch))
        }
        if (logout) preferences(context).edit().remove(uid).apply()
        (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(NOTICE)
    }

    private fun notify(context: Context, batch: SignBatch) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            if (!manager.areNotificationsEnabled()) return
            manager.createNotificationChannel(NotificationChannel(CHANNEL,
                    context.getString(R.string.title_oksign), NotificationManager.IMPORTANCE_LOW))
        }
        val intent = Intent(context, OKSignActivity::class.java)
                .setAction(VIEW_RESULTS).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val flags = if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0
        val total = batch.items.size
        val detail = if (total == 0) {
            if (batch.phase == Phase.COMPLETE) "没有可签到的吧" else "点此查看签到详情"
        } else batch.summary()
        val notice = NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_oksign)
                .setContentTitle(context.getString(R.string.title_oksign) + " · " + batch.phase.label)
                .setContentText(detail)
                .setContentIntent(PendingIntent.getActivity(context, NOTICE, intent, flags))
                .setOnlyAlertOnce(true).setAutoCancel(true)
        if (batch.active) notice.setProgress(total, batch.done, total == 0)
        manager.notify(NOTICE, notice.build())
    }
}
