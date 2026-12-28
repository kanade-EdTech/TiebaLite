package com.huanchengfly.tieba.post.reading

import android.os.Handler
import android.os.Looper
import com.google.gson.Gson
import com.huanchengfly.tieba.post.api.ForumSortType
import com.huanchengfly.tieba.post.api.interfaces.ITiebaApi
import com.huanchengfly.tieba.post.api.interfaces.impls.MixedTiebaApiImpl
import com.huanchengfly.tieba.post.api.models.*
import com.huanchengfly.tieba.post.api.models.web.ForumBean
import okhttp3.Request
import okio.Timeout
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

// Intentionally deliver queued responses even after cancel to exercise the UI's stale callback guards.
internal class FixtureCall<T>(private val value: T?, private val delay: Long = 25,
                              private val problem: IOException? = null) : Call<T> {
    private var cancelled = false
    private var executed = false
    override fun cancel() { cancelled = true }
    override fun isCanceled() = cancelled
    override fun isExecuted() = executed
    override fun clone(): Call<T> = FixtureCall(value, delay, problem)
    override fun request() = Request.Builder().url("https://example.invalid/").build()
    override fun timeout() = Timeout.NONE
    override fun execute(): Response<T> {
        executed = true
        return Response.success(value ?: throw (problem ?: IOException("offline")))
    }
    override fun enqueue(callback: Callback<T>) {
        executed = true
        Handler(Looper.getMainLooper()).postDelayed({
            if (value == null) callback.onFailure(this, problem ?: IOException("offline"))
            else callback.onResponse(this, Response.success(value))
        }, delay)
    }
}

internal class ReadingFixtures : ITiebaApi by MixedTiebaApiImpl {
    private val gson = Gson()
    val secondPageAttempts = AtomicInteger()
    val wrongThreadOnce = AtomicBoolean()
    val wrongParentOnce = AtomicBoolean()
    val storeAttempts = mutableListOf<Int>()
    var richContent: String? = null
    var secondPostContent: String? = null
    var picturePage: String = """{"pic_list":[]}"""
    var pictureDelay = 25L
    val pictureRequests = mutableListOf<Pair<String, String>>()
    val floorRequests = mutableListOf<Pair<String?, Int>>()
    @Volatile var failNextForum = false

    override fun searchForum(keyword: String): Call<SearchForumBean> = FixtureCall(gson.fromJson(
            """{"data":{"exactMatch":{"forum_name":"fixture","forum_name_show":"fixture","forum_id":21},"fuzzyMatch":[]}}""",
            SearchForumBean::class.java))

    override fun forumRecommend(): Call<ForumRecommend> = FixtureCall(
            ForumRecommend("0", "", listOf(ForumRecommend.LikeForum("21", "fixture", "2", "0", ""))))

    override fun threadStore(page: Int, pageSize: Int): Call<ThreadStoreBean> {
        storeAttempts.add(page)
        if (page == 0 && storeAttempts.size == 1) return FixtureCall(ThreadStoreBean(errorCode = "1"))
        if (page == 1 && storeAttempts.count { it == 1 } == 1) return FixtureCall(null)
        val rows = when (page) {
            0 -> (1..pageSize).joinToString(",") {
                when (it) {
                    // Opening a favorite writes history. Keep it independent of the upgrade samples.
                    1 -> """{"thread_id":2001,"title":"Saved post","mark_pid":4015,"author":null}"""
                    2 -> """{"thread_id":2002,"is_deleted":1}"""
                    else -> """{"thread_id":${1000 + it},"title":"Thread $it","author":{"name":"Fixture"}}"""
                }
            }
            1 -> """null,{"thread_id":1020},{"thread_id":1021,"title":"Last"}"""
            else -> ""
        }
        return FixtureCall(gson.fromJson("""{"error_code":0,"store_thread":[$rows],"has_more":${if (page == 0) 1 else 0}}""",
                ThreadStoreBean::class.java))
    }

    override fun webForumPage(forumName: String, page: Int, goodClassifyId: String?,
                              sortType: ForumSortType, pageSize: Int): Call<ForumBean> =
            FixtureCall(gson.fromJson("""{"no":0,"data":{"frs_data":{"forum":{
                "id":"21","name":"fixture","is_exists":true,"member_num":"30","post_num":"90"
            }}}}""", ForumBean::class.java))

    override fun forumTeam(forumId: String): Call<ForumTeam> {
        val people = (1..6).joinToString(",") {
            """{"forum_id":21,"user_id":$it,"role_name":"assist","name_show":"Assistant $it"}"""
        }
        return FixtureCall(gson.fromJson("""{"error_code":0,"bawu_team_info":{
            "total_num":6,"bawu_team_list":[{"role_name":"小吧主","role_info":[$people]}]
        }}""", ForumTeam::class.java))
    }

    override fun forumPage(forumName: String, page: Int, sortType: ForumSortType,
                           goodClassifyId: String?): Call<ForumPageBean> {
        if (failNextForum) {
            failNextForum = false
            return FixtureCall(null)
        }
        if (page == 2 && secondPageAttempts.incrementAndGet() == 1) return FixtureCall(null)
        val first = when {
            goodClassifyId == "6" -> 6000
            goodClassifyId != null -> 3000
            sortType == ForumSortType.SEND_TIME -> 2000
            else -> 1000
        }
        val rows = (1..12).joinToString(",") {
            val id = first + (page - 1) * 12 + it
            """{"id":$id,"tid":$id,"title":"Thread $id","reply_num":20,"author_id":7}"""
        }
        val bean = gson.fromJson("""{
            "forum":{"id":21,"name":"fixture","good_classify":[{"class_id":0,"class_name":"全部"},{"class_id":6,"class_name":"分类"}]},
            "page":{"current_page":$page,"total_page":3,"cur_good_id":0},
            "thread_list":[{"id":999,"tid":999,"is_top":1,"title":"Pinned"},$rows]
        }""", ForumPageBean::class.java)
        return FixtureCall<ForumPageBean>(bean, if (first == 2000) 600L else 25L)
    }

    private fun row(id: Int, floor: Int): String {
        val content = richContent?.takeIf { id == 4001 || id == 6001 }
                ?: secondPostContent?.takeIf { id == 4002 }
                ?: """{"type":0,"text":"Reply $id"}"""
        return """{"id":$id,"floor":$floor,"author_id":7,"time":"bad","content":[$content]}"""
    }

    override fun picPage(forumId: String, forumName: String, threadId: String, seeLz: Boolean,
                         picId: String, picIndex: String, objType: String, prev: Boolean): Call<PicPageBean> {
        pictureRequests.add(picId to picIndex)
        return FixtureCall(gson.fromJson(picturePage, PicPageBean::class.java), pictureDelay)
    }

    override fun threadContent(threadId: String, page: Int, seeLz: Boolean, reverse: Boolean): Call<ThreadContentBean> {
        val base = if (seeLz) 5000 else 4000
        val indexes = if (reverse) (12 downTo 1) else (1..12)
        val rows = indexes.joinToString(",") { val floor = (page - 1) * 12 + it
            row(base + floor, floor)
        }
        val actualThread = if (wrongThreadOnce.getAndSet(false)) "888" else threadId
        return FixtureCall(gson.fromJson("""{
            "thread":{"id":"$actualThread","title":"Thread","author":{"id":7}},
            "forum":{"id":21,"name":"fixture"},"page":{"current_page":$page,"total_page":3},
            "post_list":[$rows]}""", ThreadContentBean::class.java))
    }

    override fun threadContent(threadId: String, postId: String?, seeLz: Boolean, reverse: Boolean): Call<ThreadContentBean> {
        if (postId != "4015") return threadContent(threadId, 1, seeLz, reverse)
        // Locating a post can return just a fragment of its page.
        return FixtureCall(gson.fromJson("""{"thread":{"id":"$threadId"},"page":{"current_page":2,"total_page":3},
            "post_list":[${row(4015, 15)}]}""", ThreadContentBean::class.java))
    }

    override fun floor(threadId: String, page: Int, postId: String?, subPostId: String?): Call<SubFloorListBean> {
        val rows = (1..12).joinToString(",") { row(6000 + (page - 1) * 12 + it, it) }
        floorRequests.add(postId to page)
        val parent = if (wrongParentOnce.getAndSet(false)) 4003 else postId?.toIntOrNull() ?: 4002
        return FixtureCall(gson.fromJson("""{"thread":{"id":"$threadId"},"post":${row(parent, parent - 4000)},
            "page":{"current_page":$page,"total_page":2},"subpost_list":[$rows]}""", SubFloorListBean::class.java))
    }
}
