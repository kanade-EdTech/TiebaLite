package com.huanchengfly.tieba.post.sign

import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.SystemClock
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.google.gson.Gson
import com.huanchengfly.tieba.post.R
import com.huanchengfly.tieba.post.activities.ForumActivity
import com.huanchengfly.tieba.post.activities.OKSignActivity
import com.huanchengfly.tieba.post.activities.ThreadActivity
import com.huanchengfly.tieba.post.api.TiebaApi
import com.huanchengfly.tieba.post.reading.ReadingFixtures
import com.huanchengfly.tieba.post.reading.top
import com.huanchengfly.tieba.post.reading.ui
import com.huanchengfly.tieba.post.receivers.AutoSignAlarm
import com.huanchengfly.tieba.post.receivers.BootCompleteSignReceiver
import com.huanchengfly.tieba.post.utils.AccountUtil
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

/** Opt in with -e signFixtures true on an unlocked, disposable emulator with no accounts. */
@RunWith(AndroidJUnit4::class)
class SignFlowTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val power by lazy { context.getSystemService(Context.POWER_SERVICE) as PowerManager }
    private val keyguard by lazy { context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager }
    private lateinit var server: SignFixtures
    private lateinit var workName: String

    @Before fun prepare() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("signFixtures") == "true")
        assumeTrue(Build.VERSION.SDK_INT >= 26 && Build.HARDWARE in listOf("ranchu", "goldfish"))
        assumeTrue(!keyguard.isDeviceSecure && AccountUtil.getLoginInfo(context) == null)
        server = SignFixtures()
        workName = "sign-${server.uid}-${signDay()}"
        wakeScreen()
        SignJobs.testSource = server
    }

    @After fun restore() {
        if (!::server.isInitialized) return
        try {
            SignJobs.cancel(context, server.uid, true)
            server.respond.countDown()
            WorkManager.getInstance(context).cancelUniqueWork(workName).result.get(5, TimeUnit.SECONDS)
        } finally {
            SignJobs.testSource = null
        }
    }

    private fun snapshot() = SignJobs.read(context, server.uid)

    private fun jobs() = WorkManager.getInstance(context)
            .getWorkInfosForUniqueWork(workName).get(5, TimeUnit.SECONDS)

    private fun await(label: String, seconds: Int = 20, ready: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + seconds * 1000
        do {
            if (ready()) return
            SystemClock.sleep(100)
        } while (SystemClock.elapsedRealtime() < end)
        fail("Timeout waiting for $label, phase=${snapshot()?.phase}, jobs=${jobs().map { it.state }}")
    }

    private fun shell(command: String) {
        val descriptor = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { it.readBytes() }
    }

    // On API 36 the display can become interactive before the swipe screen is ready.
    private fun wakeScreen() {
        if (!power.isInteractive) shell("input keyevent KEYCODE_WAKEUP")
        await("interactive display") { power.isInteractive }
        await("dismissed swipe screen") {
            if (keyguard.isKeyguardLocked) {
                shell("wm dismiss-keyguard")
                SystemClock.sleep(350)
            }
            !keyguard.isKeyguardLocked
        }
    }

    private fun open(): ActivityScenario<OKSignActivity> {
        val screen = ActivityScenario.launch<OKSignActivity>(Intent(context, OKSignActivity::class.java))
        try {
            await("first simulated submission") { server.firstWrite.count == 0L }
            assertEquals(State.SENDING, snapshot()!!.items.first().state)
            return screen
        } catch (failure: Throwable) {
            server.respond.countDown()
            screen.close()
            throw failure
        }
    }

    private fun checkCompleted() {
        await("completed work") { snapshot()?.phase == Phase.COMPLETE && jobs().singleOrNull()?.state == WorkInfo.State.SUCCEEDED }
        assertEquals(listOf("甲", "乙", "丙"), server.writes.toList())
        val result = snapshot()!!
        assertEquals(4, result.done)
        assertEquals(State.ALREADY, result.items.last().state)
        assertEquals(State.SIGNED, result.items[1].state)
        assertEquals(State.SIGNED, result.items[2].state)
    }

    private fun checkResults() {
        val intent = Intent(context, OKSignActivity::class.java).setAction(SignJobs.VIEW_RESULTS)
        val results = ActivityScenario.launch<OKSignActivity>(intent)
        try {
            results.onActivity {
                assertEquals(4, (it.findViewById(R.id.sign_progress) as ProgressBar).progress)
                val summary = (it.findViewById(R.id.sign_summary) as TextView).text.toString()
                assertTrue(summary, summary.contains("成功 3") && summary.contains("已签 1"))
            }
            assertEquals(1, server.reads.get())
        } finally {
            results.close()
        }
    }

    @Test fun homeAndDuplicateAlarmKeepOneBatch() {
        val screen = open()
        try {
            val settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
            val previous = settings.all["auto_sign"] as? Boolean
            try {
                SignJobs.start(context)
                settings.edit().putBoolean("auto_sign", true).commit()
                AutoSignAlarm().onReceive(context, Intent())
            } finally {
                if (previous == null) settings.edit().remove("auto_sign").commit()
                else settings.edit().putBoolean("auto_sign", previous).commit()
            }
            shell("input keyevent KEYCODE_HOME")
            await("sign screen stopped") { screen.state == Lifecycle.State.CREATED }
            server.respond.countDown()
            checkCompleted()
            assertEquals(Lifecycle.State.CREATED, screen.state)
            assertEquals(1, jobs().size)
        } finally {
            screen.close()
        }
        checkResults()
    }

    @Test fun screenLockedWhileLaterItemsComplete() {
        val screen = open()
        try {
            shell("input keyevent KEYCODE_SLEEP")
            await("screen off with keyguard") { !power.isInteractive && keyguard.isKeyguardLocked }
            server.respond.countDown()
            checkCompleted()
            assertFalse(power.isInteractive)
            assertTrue(keyguard.isKeyguardLocked)
        } finally {
            try {
                wakeScreen()
            } finally {
                screen.close()
            }
        }
        checkResults()
    }

    @Test fun missingResponseRecoversFromSavedStateWithoutResending() {
        server.loseFirstResponse = true
        val screen = open()
        try {
            server.respond.countDown()
            await("retry checkpoint") { snapshot()?.phase == Phase.WAITING }
            val checkpoint = snapshot()!!
            assertEquals(State.UNKNOWN, checkpoint.items.first().state)
            assertEquals(State.PENDING, checkpoint.items[1].state)
            await("scheduled retry", 60) { server.reads.get() == 2 }
            checkCompleted()
            assertEquals(checkpoint.token, snapshot()!!.token)
            assertEquals(State.ALREADY, snapshot()!!.items.first().state)
        } finally {
            screen.close()
        }
    }

    @Test fun bootWithAutoSignDisabledOnlyRepairsAnActiveBatchFromToday() {
        val settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val previous = settings.all["auto_sign"] as? Boolean
        fun boot() = BootCompleteSignReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        fun store(batch: SignBatch) {
            assertTrue(SignJobs.preferences(context).edit().putString(server.uid, Gson().toJson(batch)).commit())
        }
        try {
            settings.edit().putBoolean("auto_sign", false).commit()
            boot()
            assertNull(snapshot())
            val yesterday = SignBatch(server.uid, "2020-01-01")
            store(yesterday)
            boot()
            assertEquals(yesterday.token, snapshot()!!.token)
            for (phase in Phase.values().filterNot { it in listOf(Phase.RUNNING, Phase.QUEUED, Phase.WAITING) }) {
                val stopped = SignBatch(server.uid, signDay()).apply { this.phase = phase }
                store(stopped)
                boot()
                assertEquals(phase, snapshot()!!.phase)
                assertEquals(stopped.token, snapshot()!!.token)
            }
            assertTrue(jobs().isEmpty())
            assertEquals(0, server.reads.get())

            // The process stopped after saving a checkpoint but no WorkRequest survived.
            val pending = SignBatch(server.uid, signDay()).apply {
                phase = Phase.RUNNING
                items.add(SignItem("1", "甲", State.SENDING))
            }
            store(pending)
            server.writes.add("甲")
            server.respond.countDown()
            boot()
            boot()
            checkCompleted()
            assertEquals(pending.token, snapshot()!!.token)
            assertEquals(State.ALREADY, snapshot()!!.items.first().state)
            assertEquals(1, server.reads.get())
            assertEquals(1, jobs().size)
        } finally {
            if (previous == null) settings.edit().remove("auto_sign").commit()
            else settings.edit().putBoolean("auto_sign", previous).commit()
        }
    }

    @Test fun assistantsAndThreadWhileSigningThenReturnToResults() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("readingFixtures") == "true")
        val screen = open()
        TiebaApi.testInstance = ReadingFixtures()
        try {
            screen.onActivity {
                it.startActivity(Intent(it, ForumActivity::class.java).putExtra("forum_name", "fixture"))
            }
            await("forum") { ui { (top() as? ForumActivity)?.currentForumId == "21" } }
            val forum = ui { top() as ForumActivity }
            ui { forum.myViewPager.setCurrentItem(0, false) }
            await("assistant preview") {
                ui { (forum.findViewById(R.id.assistants) as? TextView)?.text?.lines()?.size == 5 }
            }
            ui {
                assertTrue(forum.findViewById(R.id.assistants_toggle).performClick())
                assertEquals(6, (forum.findViewById(R.id.assistants) as TextView).text.lines().size)
                forum.myViewPager.setCurrentItem(1, false)
            }
            assertEquals(Phase.RUNNING, snapshot()!!.phase)
            server.respond.countDown()
            await("normal thread row") {
                ui { forum.findViewById(R.id.forum_item)?.performClick() == true }
            }
            await("thread content") {
                ui { (top() as? ThreadActivity)?.mAdapter?.dataCount == 12 }
            }
            checkCompleted()
            ui { (top() as ThreadActivity).onBackPressed() }
            await("back to forum") { ui { top() === forum } }
            ui { forum.finish() }
            await("return to sign status") { screen.state == Lifecycle.State.RESUMED }
            screen.onActivity {
                assertEquals(4, (it.findViewById(R.id.sign_progress) as ProgressBar).progress)
            }
        } finally {
            screen.close()
            TiebaApi.testInstance = null
        }
    }

    @Test fun cancelDuringWriteWithoutNotificationAccess() {
        if (Build.VERSION.SDK_INT >= 33) {
            val notifications = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            assertFalse("Deny notifications on the test device first", notifications.areNotificationsEnabled())
        }
        val screen = open()
        try {
            screen.onActivity { (it.findViewById(R.id.sign_action) as Button).performClick() }
            server.respond.countDown()
            await("cancelled work") { jobs().singleOrNull()?.state == WorkInfo.State.CANCELLED }
            screen.recreate()
            screen.onActivity {
                assertTrue((it.findViewById(R.id.sign_status) as TextView).text.contains("已取消"))
            }
            assertEquals(Phase.CANCELLED, snapshot()!!.phase)
            assertEquals(State.UNKNOWN, snapshot()!!.items.first().state)
            assertEquals(listOf("甲"), server.writes.toList())
        } finally {
            screen.close()
        }
    }
}
