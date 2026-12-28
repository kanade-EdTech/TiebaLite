package com.huanchengfly.tieba.post.reading

import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.gson.Gson
import com.google.gson.stream.MalformedJsonException
import com.huanchengfly.tieba.post.R
import com.huanchengfly.tieba.post.activities.ForumActivity
import com.huanchengfly.tieba.post.activities.ThreadActivity
import com.huanchengfly.tieba.post.adapters.FragmentTabViewPagerAdapter
import com.huanchengfly.tieba.post.api.ForumSortType
import com.huanchengfly.tieba.post.api.TiebaApi
import com.huanchengfly.tieba.post.api.interfaces.ITiebaApi
import com.huanchengfly.tieba.post.api.models.*
import com.huanchengfly.tieba.post.api.retrofit.exception.TiebaApiException
import com.huanchengfly.tieba.post.fragments.FloorFragment
import com.huanchengfly.tieba.post.fragments.ForumFragment
import com.huanchengfly.tieba.post.utils.AccountUtil
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import retrofit2.Call
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class ReadingUnavailableTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val normal = ReadingFixtures()
    private var failure: IOException? = null
    private var locateFailure: IOException? = null
    @Volatile private var denyNextPage = false
    private val reads = AtomicInteger()
    private val unavailable = object : ITiebaApi by normal {
        override fun forumPage(forumName: String, page: Int, sortType: ForumSortType,
                               goodClassifyId: String?): Call<ForumPageBean> {
            val data = """{"error_code":0,"forum":{"is_exists":0,"name":"fixture"}}"""
            return FixtureCall(Gson().fromJson(data, ForumPageBean::class.java))
        }

        override fun threadContent(threadId: String, page: Int, seeLz: Boolean,
                                   reverse: Boolean): Call<ThreadContentBean> {
            if (page == 1) {
                reads.incrementAndGet()
                failure?.let { return FixtureCall(null, problem = it) }
            } else if (denyNextPage) {
                return FixtureCall(null, problem = apiError("没有权限查看此内容"))
            }
            return normal.threadContent(threadId, page, seeLz, reverse)
        }

        override fun threadContent(threadId: String, postId: String?, seeLz: Boolean,
                                   reverse: Boolean): Call<ThreadContentBean> {
            return FixtureCall(null, problem = locateFailure)
        }

        override fun floor(threadId: String, page: Int, postId: String?, subPostId: String?) =
                FixtureCall<SubFloorListBean>(null, problem = apiError("没有权限查看此楼层"))
    }

    private fun apiError(message: String) = TiebaApiException(CommonResponse(123, message))

    @Before fun setup() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("readingFixtures") == "true")
        assumeTrue(AccountUtil.getLoginInfo(context) == null)
        TiebaApi.testInstance = unavailable
    }

    @After fun teardown() {
        if (TiebaApi.testInstance === unavailable) TiebaApi.testInstance = null
    }

    private fun thread(locate: Boolean = false, run: (ThreadActivity) -> Unit) {
        val intent = Intent(context, ThreadActivity::class.java).putExtra("tid", "1001")
        if (locate) intent.putExtra("pid", "4015")
        val scenario = ActivityScenario.launch<ThreadActivity>(intent)
        try {
            await("activity") { top() is ThreadActivity }
            run(ui { top() as ThreadActivity })
        } finally {
            scenario.close()
        }
    }

    private fun tip(list: RecyclerView): String =
            list.findViewById<TextView>(R.id.footer_tip)?.text?.toString().orEmpty()

    private fun checkUnavailable(list: RecyclerView, vararg words: String) {
        await("unavailable explanation") {
            val text = tip(list)
            text.isNotBlank() && text != context.getString(R.string.tip_loading)
        }
        ui {
            val message = tip(list)
            assertFalse("unavailable content has a retry action", message.contains("重试"))
            assertTrue("wrong explanation", words.any { message.contains(it) })
            var row: View? = list.findViewById(R.id.footer_tip)
            while (row != null && row !== list) {
                assertFalse("retry listener still active", row.hasOnClickListeners())
                row = row.parent as? View
            }
        }
    }

    @Test fun nonexistentForumEndsLoadingWithoutRetry() {
        val intent = Intent(context, ForumActivity::class.java).putExtra("forum_name", "fixture")
        val scenario = ActivityScenario.launch<ForumActivity>(intent)
        try {
            val page = ui {
                val host = top() as ForumActivity
                (host.myViewPager.adapter as FragmentTabViewPagerAdapter).getItem(1) as ForumFragment
            }
            await("forum view created") { page.view != null }
            checkUnavailable(page.mRecyclerView, "不存在")
            ui { assertFalse(page.mRefreshLayout.isRefreshing) }
        } finally {
            scenario.close()
        }
    }

    @Test fun deletedThreadWithLocationDoesNotRefetchTheWholeThread() {
        locateFailure = apiError("该主题帖已被删除")
        thread(locate = true) { host ->
            await("deleted thread outcome") { reads.get() > 0 || tip(host.recyclerView).isNotEmpty() }
            assertEquals(0, reads.get())
            checkUnavailable(host.recyclerView, "删除", "不存在")
        }
    }

    @Test fun missingReplyCanStillOpenTheRestOfTheThread() {
        locateFailure = apiError("该回复不存在")
        thread(locate = true) { host ->
            await("fallback to first page") { host.mAdapter.dataCount == 12 && !host.refreshLayout.isRefreshing }
            assertEquals(1, reads.get())
        }
    }

    @Test fun accessDeniedDoesNotOfferAnotherAttempt() {
        failure = apiError("无权查看该主题")
        thread { host ->
            checkUnavailable(host.recyclerView, "权限", "无权")
            ui { assertFalse(host.refreshLayout.isRefreshing) }
            assertEquals(1, reads.get())
        }
    }

    @Test fun deniedNextPageKeepsLoadedPostsWithoutRetryAction() {
        denyNextPage = true
        thread { host ->
            await("first page") { host.mAdapter.dataCount == 12 && !host.refreshLayout.isRefreshing }
            val ids = ui { host.mAdapter.allData.map { it.id } }
            next(host.recyclerView)
            await("permission message") {
                host.window.decorView.findViewById<TextView>(R.id.snackbar_text)
                        ?.text?.contains("权限") == true
            }
            ui {
                assertEquals(ids, host.mAdapter.allData.map { it.id })
                assertFalse(host.window.decorView.findViewById<View>(R.id.snackbar_action)?.isShown == true)
                assertFalse(tip(host.recyclerView).contains("重试"))
            }
        }
    }

    @Test fun unavailableFloorDismissesToTheSamePost() = thread { host ->
        await("posts") { host.mAdapter.dataCount == 12 }
        val floor = ui {
            FloorFragment.newInstance("1001", "4002").apply {
                showNow(host.supportFragmentManager, "denied")
            }
        }
        checkUnavailable(floor.recyclerView, "权限", "无权")
        ui {
            floor.dismiss()
            host.supportFragmentManager.executePendingTransactions()
            assertSame(host, top())
            assertEquals(12, host.mAdapter.dataCount)
        }
    }

    @Test fun offlineThenDeletedClearsOldRetryAction() {
        failure = IOException("offline")
        thread { host ->
            await("network retry") { tip(host.recyclerView).contains("重试") }
            ui { failure = apiError("贴子已被删除") }
            retry(host.recyclerView)
            await("updated message") { tip(host.recyclerView).contains("删除") }
            checkUnavailable(host.recyclerView, "删除")
            assertEquals(2, reads.get())
        }
    }

    @Test fun malformedResponseExplainsFailureAndRetryRecovers() {
        failure = MalformedJsonException("untrusted payload")
        thread { host ->
            await("response retry") { tip(host.recyclerView).contains("重试") }
            ui {
                val text = tip(host.recyclerView)
                assertFalse(text.contains("untrusted"))
                assertTrue("bad response mislabeled as offline", text.contains("数据") || text.contains("响应"))
                failure = null
            }
            retry(host.recyclerView)
            await("retry recovered") { host.mAdapter.dataCount == 12 && !host.refreshLayout.isRefreshing }
            assertEquals(2, reads.get())
        }
    }
}
