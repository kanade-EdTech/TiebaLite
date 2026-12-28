package com.huanchengfly.tieba.post.reading

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.widget.PopupMenu
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.huanchengfly.tieba.post.R
import com.huanchengfly.tieba.post.activities.ForumActivity
import com.huanchengfly.tieba.post.activities.SearchActivity
import com.huanchengfly.tieba.post.activities.ThreadActivity
import com.huanchengfly.tieba.post.adapters.FragmentTabViewPagerAdapter
import com.huanchengfly.tieba.post.adapters.RecyclerFloorAdapter
import com.huanchengfly.tieba.post.api.ForumSortType
import com.huanchengfly.tieba.post.api.TiebaApi
import com.huanchengfly.tieba.post.fragments.FloorFragment
import com.huanchengfly.tieba.post.fragments.ForumFragment
import com.huanchengfly.tieba.post.fragments.ForumListFragment
import com.huanchengfly.tieba.post.utils.AccountUtil
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.FutureTask

internal fun <T> ui(block: () -> T): T {
    val task = FutureTask<T> { block() }
    InstrumentationRegistry.getInstrumentation().runOnMainSync(task)
    return task.get()
}

internal fun top(): Activity? = ActivityLifecycleMonitorRegistry.getInstance()
        .getActivitiesInStage(Stage.RESUMED).firstOrNull()

internal fun await(label: String, condition: () -> Boolean) {
    val deadline = SystemClock.elapsedRealtime() + 10000
    do {
        if (ui(condition)) return
        SystemClock.sleep(80)
    } while (SystemClock.elapsedRealtime() < deadline)
    fail("Timed out waiting for $label")
}

internal fun next(list: RecyclerView) {
    ui {
        val last = list.adapter!!.itemCount - 1
        (list.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(last - 1, list.height - 100)
        list.post { list.smoothScrollToPosition(last) }
    }
}

internal fun retry(list: RecyclerView) {
    await("retry row") {
        var view: View? = list.findViewById(R.id.footer_tip)
        while (view != null && !view.isClickable) view = view.parent as? View
        view?.performClick() == true
    }
}

/** Run with -e readingFixtures true on a disposable emulator. Activities record local history. */
@RunWith(AndroidJUnit4::class)
class ReadingFlowTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val api = ReadingFixtures()

    @Before fun setup() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("readingFixtures") == "true")
        assumeTrue(AccountUtil.getLoginInfo(context) == null)
        TiebaApi.testInstance = api
    }

    @After fun teardown() {
        TiebaApi.testInstance = null
    }

    private fun forum(activity: ForumActivity, tab: Int = 1) =
            (activity.myViewPager.adapter as FragmentTabViewPagerAdapter).getItem(tab) as ForumFragment

    @Test fun forumRetryPageThreeRecreationAndLateSort() {
        api.failNextForum = true
        val intent = Intent(context, ForumActivity::class.java).putExtra("forum_name", "fixture")
        val scenario = ActivityScenario.launch<ForumActivity>(intent)
        try {
            var activity = ui { top() as ForumActivity }
            val page = ui { forum(activity) }
            retry(page.mRecyclerView)
            await("first 12 plus pinned") { page.mAdapter.dataCount == 13 && !page.mRefreshLayout.isRefreshing }
            next(page.mRecyclerView)
            await("failed second page") { api.secondPageAttempts.get() == 1 }
            retry(page.mRecyclerView)
            await("retried second page") { page.mAdapter.dataCount == 25 }
            next(page.mRecyclerView)
            await("third page") { page.mAdapter.dataCount == 37 }
            assertEquals(2, api.secondPageAttempts.get())
            ui {
                assertEquals(37, page.mAdapter.allData.map { it.tid }.distinct().size)
                (page.mRecyclerView.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(27, -15)
            }
            await("anchor before recreation") { page.mRecyclerView.layoutManager?.findViewByPosition(27)?.top == -15 }
            scenario.recreate()
            activity = ui { top() as ForumActivity }
            val restored = ui { forum(activity) }
            await("restored row and offset") {
                val index = restored.mAdapter.allData.indexOfFirst { it.tid == "1027" }
                index >= 0 && restored.mRecyclerView.layoutManager?.findViewByPosition(index)?.top == -15
            }
            ui {
                restored.setSortType(ForumSortType.SEND_TIME)
                restored.refresh()
                restored.setSortType(ForumSortType.REPLY_TIME)
                restored.refresh()
                activity.myViewPager.setCurrentItem(2, false)
            }
            val good = ui { forum(activity, 2) }
            await("all featured") { good.mAdapter.allData.getOrNull(1)?.tid == "3001" }
            ui { good.onSwitch(999); good.onSwitch(1) }
            await("selected category") { good.mAdapter.allData.getOrNull(1)?.tid == "6001" }
            ui { activity.myViewPager.setCurrentItem(1, false) }
            SystemClock.sleep(750)
            ui {
                assertEquals("1001", restored.mAdapter.getData(1).tid)
                assertFalse(restored.mRefreshLayout.isRefreshing)
            }
        } finally {
            scenario.close()
        }
    }

    @Test fun threadAndFloorPaginationFiltersAndRecreation() {
        val intent = Intent(context, ThreadActivity::class.java).putExtra("tid", "1001")
        val scenario = ActivityScenario.launch<ThreadActivity>(intent)
        try {
            var thread = ui { top() as ThreadActivity }
            await("post list") { thread.mAdapter.dataCount == 12 }
            next(thread.recyclerView)
            await("preloaded posts") { thread.mAdapter.dataCount == 24 }
            val floor = ui {
                FloorFragment.newInstance("1001", "4002").apply {
                    showNow(thread.supportFragmentManager, "fixture")
                }
            }
            await("floor parent plus replies") {
                (floor.recyclerView.adapter as? RecyclerFloorAdapter)?.dataCount == 13
            }
            next(floor.recyclerView)
            await("sub-replies without repeated parent") {
                (floor.recyclerView.adapter as RecyclerFloorAdapter).dataCount == 25
            }
            ui {
                floor.dismiss()
                thread.supportFragmentManager.executePendingTransactions()
                thread.onOptionsItemSelected(PopupMenu(thread, thread.recyclerView).menu.add(0, R.id.menu_see_lz, 0, ""))
            }
            await("only author") { thread.mAdapter.allData.firstOrNull()?.id == "5001" }
            ui { thread.onOptionsItemSelected(PopupMenu(thread, thread.recyclerView).menu.add(0, R.id.menu_sort, 0, "")) }
            await("reverse order") { thread.mAdapter.allData.firstOrNull()?.id == "5036" }
            scenario.recreate()
            thread = ui { top() as ThreadActivity }
            await("reverse and author restored") {
                thread.mAdapter.isSeeLz && thread.mAdapter.allData.firstOrNull()?.id == "5036"
            }
            next(thread.recyclerView)
            await("reverse pagination") { thread.mAdapter.allData.lastOrNull()?.id == "5013" }
        } finally {
            scenario.close()
        }
    }

    @Test fun locatePartialPageRejectMismatchedThreadAndFloorThenRetry() {
        api.wrongThreadOnce.set(true)
        api.wrongParentOnce.set(true)
        val intent = Intent(context, ThreadActivity::class.java)
                .putExtra("tid", "1001").putExtra("pid", "4015")
        val scenario = ActivityScenario.launch<ThreadActivity>(intent)
        try {
            val thread = ui { top() as ThreadActivity }
            retry(thread.recyclerView)
            await("full second page at requested post") {
                thread.mAdapter.dataCount == 12 && thread.mAdapter.getData(0).id == "4013" &&
                        thread.mAdapter.getData(2).id == "4015" &&
                        thread.recyclerView.layoutManager?.findViewByPosition(2) != null
            }
            val floor = ui {
                FloorFragment.newInstance("1001", "4015").apply {
                    showNow(thread.supportFragmentManager, "located")
                }
            }
            retry(floor.recyclerView)
            await("only matching parent and replies") {
                val adapter = floor.recyclerView.adapter as RecyclerFloorAdapter
                adapter.dataCount == 13 && adapter.getData(0).id == "4015"
            }
            ui { floor.dismiss() }
        } finally {
            scenario.close()
        }
    }

    @Test fun searchAndFollowedForumEntriesOpenAndReturn() {
        val intent = Intent(context, SearchActivity::class.java).putExtra("keyword", "fixture")
        val scenario = ActivityScenario.launch<SearchActivity>(intent)
        try {
            val host = ui { top() as SearchActivity }
            await("forum search result") { host.findViewById(R.id.item_search_forum)?.performClick() == true }
            await("search opened forum") { (top() as? ForumActivity)?.currentForumId == "21" }
            ui { (top() as ForumActivity).finish() }
            await("back to search") { top() === host }

            // Host the real home fragment without the first-launch login flow.
            val followed = ui {
                ForumListFragment().apply {
                    host.supportFragmentManager.beginTransaction().add(android.R.id.content, this).commitNow()
                }
            }
            await("followed forum") {
                followed.mRecyclerView.findViewHolderForAdapterPosition(1)?.itemView?.performClick() == true
            }
            await("preloaded forum") { (top() as? ForumActivity)?.currentForumId == "21" }
            val activity = ui { top() as ForumActivity }
            val list = ui { forum(activity).mRecyclerView }
            await("thread row") {
                list.findViewHolderForAdapterPosition(1)?.itemView?.findViewById<View>(R.id.forum_item)?.performClick() == true
            }
            await("matching thread") {
                val screen = top() as? ThreadActivity
                screen?.intent?.getStringExtra("tid") == "1001" && screen.mAdapter.dataCount == 12
            }
            ui { (top() as ThreadActivity).onBackPressed() }
            await("same forum and list after back") {
                top() === activity && forum(activity).mRecyclerView === list &&
                        (list.layoutManager as LinearLayoutManager).findFirstVisibleItemPosition() == 0
            }
            ui { activity.finish() }
        } finally {
            scenario.close()
        }
    }
}
