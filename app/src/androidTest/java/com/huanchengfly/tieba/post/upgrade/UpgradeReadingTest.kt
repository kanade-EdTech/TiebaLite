package com.huanchengfly.tieba.post.upgrade

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.widget.ListView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.huanchengfly.tieba.post.R
import com.huanchengfly.tieba.post.activities.HistoryActivity
import com.huanchengfly.tieba.post.activities.ThreadActivity
import com.huanchengfly.tieba.post.activities.UserCollectActivity
import com.huanchengfly.tieba.post.adapters.ThreadStoreAdapter
import com.huanchengfly.tieba.post.api.TiebaApi
import com.huanchengfly.tieba.post.models.database.History
import com.huanchengfly.tieba.post.reading.*
import com.huanchengfly.tieba.post.utils.AccountUtil
import com.huanchengfly.tieba.post.utils.HistoryHelper
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Run after the old APK's seed and the new APK's read-only verification, on the same device. */
@RunWith(AndroidJUnit4::class)
class UpgradeReadingTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val api = ReadingFixtures()

    @Before fun prepare() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("upgradeFixture") == "navigation")
        assertNull((context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).activeNetwork)
        assertTrue(AccountUtil.getUid(context) == "900001" && AccountUtil.getBduss(context) == "invalid-test-900001")
        TiebaApi.testInstance = api
    }

    @After fun restore() {
        TiebaApi.testInstance = null
    }

    private fun checkThread(tid: String, anchored: Boolean) {
        await("thread $tid") {
            val screen = top() as? ThreadActivity ?: return@await false
            screen.intent.getStringExtra("tid") == tid && !screen.mAdapter.isSeeLz &&
                    screen.mAdapter.dataCount == 12 && if (anchored) {
                screen.mAdapter.getData(0).id == "4013" && screen.mAdapter.getData(2).id == "4015" &&
                        screen.recyclerView.layoutManager?.findViewByPosition(2) != null
            } else screen.mAdapter.getData(0).id == "4001"
        }
        ui { (top() as ThreadActivity).onBackPressed() }
    }

    @Test fun oldHistoryOpensWithAndWithoutAPosition() {
        val scenario = ActivityScenario.launch<HistoryActivity>(Intent(context, HistoryActivity::class.java))
        try {
            val history = ui { top() as HistoryActivity }
            val list = ui { history.findViewById(R.id.history_list) as ListView }
            for (id in listOf("1002", "1001")) {
                await("history row $id") {
                    val index = (0 until list.count).firstOrNull {
                        (list.getItemAtPosition(it) as History).data == id
                    } ?: return@await false
                    val row = list.getChildAt(index - list.firstVisiblePosition) ?: return@await false
                    list.performItemClick(row, index, list.getItemIdAtPosition(index))
                }
                checkThread(id, id == "1001")
                await("return to history") { top() === history }
            }
        } finally {
            scenario.close()
        }
    }

    @Test fun repeatedNumericForumNameCannotOverwriteAThread() {
        val history = HistoryHelper(context)
        history.writeHistory("88881", "Numbered forum", HistoryHelper.TYPE_BA)
        history.writeHistory("88881", "Original thread", HistoryHelper.TYPE_THREAD)
        history.writeHistory("88881", "Updated thread", HistoryHelper.TYPE_THREAD)
        val rows = history.all.filter { it.data == "88881" }
        assertEquals(2, rows.size)
        assertEquals("Numbered forum", rows.single { it.type == HistoryHelper.TYPE_BA }.title)
        assertEquals("Updated thread", rows.single { it.type == HistoryHelper.TYPE_THREAD }.title)
    }

    @Test fun storedThreadUsesOldPreferenceAndRetriesSameOffset() {
        val screen = ActivityScenario.launch<UserCollectActivity>(Intent(context, UserCollectActivity::class.java))
        try {
            val activity = ui { top() as UserCollectActivity }
            val list = ui { activity.findViewById(R.id.thread_store_recycler_view) as RecyclerView }
            val adapter = ui { list.adapter as ThreadStoreAdapter }
            retry(list)
            await("20 stored posts") { adapter.dataCount == 20 && list.childCount >= 2 }
            ui {
                val deleted = list.findViewHolderForAdapterPosition(1)!!.itemView
                assertEquals(context.getString(R.string.tip_store_deleted),
                        deleted.findViewById<TextView>(R.id.collect_item_header_title).text.toString())
                assertTrue(deleted.performClick())
                assertSame(activity, top())
                assertTrue(list.findViewHolderForAdapterPosition(0)!!.itemView.performClick())
            }
            checkThread("2001", true)
            await("return to collections") { top() === activity }
            next(list)
            await("failed next offset") { api.storeAttempts.size == 3 }
            retry(list)
            await("deduplicated retry") { adapter.dataCount == 21 }
            ui {
                assertEquals("1021", adapter.getData(20).threadId)
                assertEquals(21, adapter.allData.distinctBy { it.threadId }.size)
                assertEquals(listOf(0, 0, 1, 1), api.storeAttempts)
            }
        } finally {
            screen.close()
        }
    }
}
