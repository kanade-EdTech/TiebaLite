package com.huanchengfly.tieba.post.reading

import android.os.Handler
import android.os.Looper
import com.billy.android.preloader.PreLoader
import com.huanchengfly.tieba.post.api.models.ForumPageBean
import com.huanchengfly.tieba.post.api.models.SubFloorListBean
import com.huanchengfly.tieba.post.api.models.ThreadContentBean
import retrofit2.Call
import retrofit2.Callback
import retrofit2.HttpException
import retrofit2.Response

internal data class PageTarget(
        val number: Int,
        val append: Boolean = false,
        val reverse: Boolean = false,
        val locate: String? = null,
        val anchor: String? = null,
        val index: Int = 0,
        val offset: Int = 0
)

internal data class PageWindow(val number: Int, val total: Int, val more: Boolean)

// One pager per view and filter. All callbacks (including preloads) run on the main thread.
internal class ReadingPager(private val preloads: ReadingPreloads = AppPreloads) {
    private var pending: PageTarget? = null
    private var cancel: (() -> Unit)? = null
    private var reverse = false
    var page: PageWindow? = null
        private set
    var retry: PageTarget? = null
        private set
    val loading get() = pending != null

    fun begin(target: PageTarget): PageTarget {
        // Identity also distinguishes two requests for the same page after a retry.
        val ticket = target.copy()
        pending = ticket
        retry = null
        cancel?.invoke()
        cancel = null
        return ticket
    }

    fun clear() {
        pending = null
        retry = null
        page = null
        cancel?.invoke()
        cancel = null
    }

    fun commit(ticket: PageTarget, result: PageWindow): Boolean {
        if (pending !== ticket) return false
        pending = null
        cancel = null
        page = result
        reverse = ticket.reverse
        return true
    }

    fun fail(ticket: PageTarget): Boolean {
        if (pending !== ticket) return false
        pending = null
        cancel = null
        retry = ticket
        return true
    }

    fun next(): PageTarget? {
        val current = page ?: return null
        if (loading || retry != null || !current.more) return null
        val next = current.number + if (reverse) -1 else 1
        return PageTarget(next, append = true, reverse = reverse)
    }

    fun <T : Any> load(target: PageTarget, call: Call<T>, preload: Int? = null,
                       inspect: (T) -> PageWindow?, success: (T, PageWindow) -> Unit,
                       failure: (Throwable?) -> Unit) {
        val ticket = begin(target)
        fun deliver(data: T?): Boolean {
            if (pending !== ticket) return true
            val result = data?.let(inspect) ?: return false
            if (commit(ticket, result)) success(data, result)
            return true
        }
        fun network() {
            cancel = { call.cancel() }
            call.enqueue(object : Callback<T> {
                override fun onFailure(call: Call<T>, t: Throwable) {
                    if (fail(ticket)) failure(t)
                }

                override fun onResponse(call: Call<T>, response: Response<T>) {
                    if (!response.isSuccessful) {
                        if (fail(ticket)) failure(HttpException(response))
                    } else if (!deliver(response.body()) && fail(ticket)) {
                        failure(rejectedPage(response.body()))
                    }
                }
            })
        }
        if (preload == null) {
            network()
            return
        }
        // A registered listener may never receive a result. Permit just one handoff
        // to the normal request, including when a late preload races its timeout.
        var waiting = true
        var stopTimeout: (() -> Unit)? = null
        fun stopWaiting() {
            waiting = false
            stopTimeout?.invoke()
            preloads.destroy(preload)
        }
        fun received(data: T?) {
            if (!waiting || pending !== ticket) return
            stopWaiting()
            if (!deliver(data)) network()
        }
        cancel = { stopWaiting() }
        if (!preloads.listen<T>(preload, ::received)) received(null)
        if (waiting) stopTimeout = preloads.timeout { received(null) }
    }
}

internal interface ReadingPreloads {
    fun <T> listen(id: Int, deliver: (T?) -> Unit): Boolean
    fun timeout(fallback: () -> Unit): () -> Unit
    fun destroy(id: Int)
}

private object AppPreloads : ReadingPreloads {
    // A cache hit can be synchronous, including inside RecyclerView.onScrolled.
    private val main by lazy { Handler(Looper.getMainLooper()) }

    override fun <T> listen(id: Int, deliver: (T?) -> Unit) =
            PreLoader.listenData(id) { data: T? -> main.post { deliver(data) } }

    override fun timeout(fallback: () -> Unit): () -> Unit {
        val timeout = Runnable { fallback() }
        main.postDelayed(timeout, 5000L)
        return { main.removeCallbacks(timeout) }
    }

    override fun destroy(id: Int) {
        PreLoader.destroy(id)
    }
}

private fun pageWindow(current: String?, total: String?, hasMore: String?, target: PageTarget,
                       empty: Boolean, allowUnknownTotal: Boolean = false): PageWindow? {
    val number = current?.toIntOrNull()?.takeIf { it > 0 } ?: return null
    if (target.locate == null && number != target.number) return null
    val count = when {
        empty && total == "0" && number == 1 -> 1
        total == null && allowUnknownTotal && hasMore == "0" -> number
        total == null && allowUnknownTotal && hasMore == "1" && number < Int.MAX_VALUE -> number + 1
        else -> total?.toIntOrNull() ?: return null
    }
    if (count < number) return null
    val more = hasMore != "0" && if (target.reverse) number > 1 else number < count
    if (empty && more) return null
    return PageWindow(number, count, more)
}

internal fun ForumPageBean.window(name: String, target: PageTarget, category: String? = null): PageWindow? {
    val info = forum ?: return null
    if (errorCode != null && errorCode != "0" || info.isExists == "0" ||
            !name.equals(info.name, ignoreCase = true) || info.id.isNullOrBlank()) return null
    val actualCategory = page?.curGoodId
    // The API can return 0 even for a filtered result. Only a concrete non-zero ID is authoritative.
    if (category != null && !actualCategory.isNullOrBlank() && actualCategory != "0" && category != actualCategory) return null
    val rows = threadList ?: return null
    if (rows.isNotEmpty() && rows.filterNotNull().none { ReadingIds.valid(it.tid) || ReadingIds.valid(it.id) }) return null
    return pageWindow(page?.currentPage, page?.totalPage, page?.hasMore, target, rows.isEmpty(), true)
}

internal fun ThreadContentBean.window(tid: String, target: PageTarget): PageWindow? {
    if (errorCode != null && errorCode != "0" || (thread?.id ?: thread?.threadId) != tid) return null
    if (postList.orEmpty().none { ReadingContent.readable(it) }) return null
    return pageWindow(page?.currentPage, page?.totalPage, page?.hasMore, target, false)
}

internal fun SubFloorListBean.window(tid: String, pid: String, target: PageTarget): PageWindow? {
    if (!errorCode.isNullOrEmpty() && errorCode != "0" || thread?.id != tid ||
            post == null || !ReadingIds.valid(post.id) || pid.isNotBlank() && post.id != pid) return null
    return pageWindow(page?.currentPage, page?.totalPage, null, target, subPostList.isNullOrEmpty())
}

class ReadingIds {
    private val seen = HashSet<String>()
    fun add(id: String?): Boolean = id != null && valid(id) && seen.add(id)
    fun clear() = seen.clear()

    companion object {
        @JvmStatic fun valid(id: String?) = (id?.toLongOrNull() ?: 0L) > 0L
    }
}

internal fun anchorIndex(ids: List<String?>, anchor: String?, fallback: Int): Int {
    if (ids.isEmpty()) return -1
    val found = if (anchor == null) -1 else ids.indexOf(anchor)
    return if (found >= 0) found else fallback.coerceIn(0, ids.lastIndex)
}
