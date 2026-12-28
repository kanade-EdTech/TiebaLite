package com.huanchengfly.tieba.post.sign

import android.content.Context
import android.content.Intent
import android.widget.Button
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.gson.Gson
import com.huanchengfly.tieba.post.R
import com.huanchengfly.tieba.post.activities.OKSignActivity
import com.huanchengfly.tieba.post.utils.AccountUtil
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class SignJobsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test fun notificationOnlyOpensResultsWithoutStartingWork() {
        assumeTrue(AccountUtil.getLoginInfo(context) == null)
        val before = SignJobs.preferences(context).all
        val intent = Intent(context, OKSignActivity::class.java).setAction(SignJobs.VIEW_RESULTS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val scenario = ActivityScenario.launch<OKSignActivity>(intent)
        try {
            scenario.recreate()
            scenario.onActivity {
                assertEquals("登录", (it.findViewById(R.id.sign_action) as Button).text.toString())
            }
            assertEquals(before, SignJobs.preferences(context).all)
        } finally {
            scenario.close()
        }
    }

    @Test fun cancellingPersistedWorkRejectsStaleUpdates() {
        assumeTrue(AccountUtil.getLoginInfo(context) == null)
        val uid = "test-" + UUID.randomUUID()
        val prefs = SignJobs.preferences(context)
        val running = SignBatch(uid, signDay()).apply {
            phase = Phase.RUNNING
            items.add(SignItem("1", "合成数据", State.SENDING))
        }
        try {
            prefs.edit().putString(uid, Gson().toJson(running)).commit()
            SignJobs.cancel(context, uid, false)
            val stopped = SignJobs.read(context, uid)!!
            assertEquals(Phase.CANCELLED, stopped.phase)
            assertEquals(State.UNKNOWN, stopped.items.single().state)
            try {
                SignJobs.update(context, running)
                fail("Stale worker overwrote cancellation")
            } catch (_: Exception) {
                assertEquals(Phase.CANCELLED, SignJobs.read(context, uid)!!.phase)
            }
        } finally {
            prefs.edit().remove(uid).commit()
        }
    }
}
