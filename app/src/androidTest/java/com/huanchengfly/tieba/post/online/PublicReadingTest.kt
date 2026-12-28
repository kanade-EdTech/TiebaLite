package com.huanchengfly.tieba.post.online

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.huanchengfly.tieba.post.R
import com.huanchengfly.tieba.post.activities.ForumActivity
import com.huanchengfly.tieba.post.activities.ThreadActivity
import com.huanchengfly.tieba.post.adapters.FragmentTabViewPagerAdapter
import com.huanchengfly.tieba.post.api.TiebaApi
import com.huanchengfly.tieba.post.fragments.ForumFragment
import com.huanchengfly.tieba.post.reading.next
import com.huanchengfly.tieba.post.reading.top
import com.huanchengfly.tieba.post.reading.ui
import com.huanchengfly.tieba.post.utils.AccountUtil
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Opt-in, anonymous, read-only public checks. Do not include in the offline suite. */
@RunWith(AndroidJUnit4::class)
class PublicReadingTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before fun requirePublicMode() {
        val arguments = InstrumentationRegistry.getArguments()
        assumeTrue(arguments.getString("publicReading") == "true")
        assumeTrue(arguments.getString("readingFixtures") != "true")
        assumeTrue(TiebaApi.testInstance == null && AccountUtil.getLoginInfo(context) == null)
    }

    private fun waitUntil(label: String, condition: () -> Boolean) {
        val start = SystemClock.elapsedRealtime()
        do {
            if (ui(condition)) {
                Log.i("PublicReading", "$label waitMs=${SystemClock.elapsedRealtime() - start}")
                return
            }
            SystemClock.sleep(125)
        } while (SystemClock.elapsedRealtime() - start < 30000)
        fail("Timeout: $label")
    }

    private fun forum(host: ForumActivity, index: Int) =
            (host.myViewPager.adapter as FragmentTabViewPagerAdapter).getItem(index) as ForumFragment

    @Test fun publicForumThreadBackPaginationAndGoodTab() {
        val intent = Intent(context, ForumActivity::class.java).putExtra("forum_name", "android")
        val scenario = ActivityScenario.launch<ForumActivity>(intent)
        try {
            waitUntil("forum activity") { top() is ForumActivity }
            val host = ui { top() as ForumActivity }
            val normal = ui { forum(host, 1) }
            waitUntil("public forum") {
                normal.view != null && normal.mAdapter.dataCount > 0 && !normal.mRefreshLayout.isRefreshing &&
                        normal.mRecyclerView.findViewById<View>(R.id.forum_item_top) != null
            }
            val count = ui { normal.mAdapter.dataCount }
            val row = ui { normal.mRecyclerView.findViewById<View>(R.id.forum_item_top)!! }
            val anchor = ui {
                val holder = normal.mRecyclerView.findContainingViewHolder(row)!!
                val index = holder.adapterPosition - normal.mAdapter.readingHeaders
                val tid = normal.mAdapter.getData(index).tid
                val offset = holder.itemView.top
                assertTrue(row.performClick())
                Triple(index, tid, offset)
            }
            waitUntil("thread rows") {
                val thread = top() as? ThreadActivity
                thread != null && thread.mAdapter.dataCount > 0 && !thread.refreshLayout.isRefreshing
            }
            ui {
                val thread = top() as ThreadActivity
                assertTrue(thread.intent.getStringExtra("tid") == anchor.second)
                Log.i("PublicReading", "forum=$count posts=${thread.mAdapter.dataCount}")
                thread.onBackPressed()
            }
            waitUntil("same item and offset") {
                top() === host && host.myViewPager.currentItem == 1 &&
                        normal.mAdapter.getData(anchor.first).tid == anchor.second &&
                        normal.mRecyclerView.layoutManager?.findViewByPosition(
                                anchor.first + normal.mAdapter.readingHeaders)?.top == anchor.third
            }
            next(normal.mRecyclerView)
            waitUntil("second page") { normal.mAdapter.dataCount > count }
            val total = ui {
                val all = normal.mAdapter.allData.map { it.tid }
                assertEquals(all.size, all.distinct().size)
                host.myViewPager.setCurrentItem(2, false)
                all.size
            }
            val good = ui { forum(host, 2) }
            waitUntil("featured posts") {
                good.view != null && good.mAdapter.dataCount > 0 && !good.mRefreshLayout.isRefreshing
            }
            ui {
                Log.i("PublicReading", "back=true paged=$total good=${good.mAdapter.dataCount}")
                host.myViewPager.setCurrentItem(1, false)
                assertEquals(total, normal.mAdapter.dataCount)
            }
        } finally {
            scenario.close()
        }
    }

    @Test fun missingThreadShowsAnExplanationAndCanExit() {
        val intent = Intent(context, ThreadActivity::class.java).putExtra("tid", "999999999999999")
        val scenario = ActivityScenario.launch<ThreadActivity>(intent)
        try {
            waitUntil("thread activity") { top() is ThreadActivity }
            val host = ui { top() as ThreadActivity }
            waitUntil("unavailable thread feedback") {
                val tip = host.recyclerView.findViewById<TextView>(R.id.footer_tip)
                !host.refreshLayout.isRefreshing && tip?.isShown == true && tip.text.isNotBlank()
            }
            ui {
                val text = host.recyclerView.findViewById<TextView>(R.id.footer_tip).text.toString()
                val generic = text.startsWith(context.getString(R.string.reading_thread_error))
                val missing = !generic && listOf("删除", "不存在", "找不到", "已被删").any { text.contains(it) }
                Log.i("PublicReading", "missing=$missing generic=$generic retry=${text.contains("重试")}")
                assertEquals(0, host.mAdapter.dataCount)
                assertTrue("Expected missing-thread feedback", missing)
                assertFalse("A missing thread should not offer the same request", text.contains("重试"))
                host.onBackPressed()
            }
            waitUntil("return from missing thread") { top() !== host }
        } finally {
            scenario.close()
        }
    }
}
