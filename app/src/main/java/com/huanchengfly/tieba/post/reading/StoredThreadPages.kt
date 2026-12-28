package com.huanchengfly.tieba.post.reading

import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.huanchengfly.tieba.post.R
import com.huanchengfly.tieba.post.adapters.ThreadStoreAdapter
import com.huanchengfly.tieba.post.api.TiebaApi
import com.huanchengfly.tieba.post.api.models.ThreadStoreBean

/** The store endpoint uses zero-based offsets. ReadingPager commits one-based pages. */
internal class StoredThreadPages(private val list: RecyclerView,
                                 private val refresh: SwipeRefreshLayout,
                                 private val adapter: ThreadStoreAdapter) {
    private val pager = ReadingPager()
    private val status = ReadingStatus(list, adapter)

    fun refresh() = request(PageTarget(1))

    fun clear() = pager.clear()

    fun loadMore(retry: Boolean) {
        if (pager.loading) return
        val target = (if (retry) pager.retry else pager.next()) ?: return
        if (retry && target.append) adapter.setLoadingView(R.layout.layout_footer_loading)
        request(target)
    }

    private fun request(target: PageTarget) {
        if (!target.append) refresh.isRefreshing = true
        val call = TiebaApi.getInstance().threadStore(target.number - 1, 20)
        var rows = emptyList<ThreadStoreBean.ThreadStoreInfo>()
        pager.load(target, call, inspect = { data ->
            val seen = hashSetOf<String>()
            if (target.append) adapter.allData.mapTo(seen) { it.threadId }
            data.rows(seen)?.let {
                rows = it
                val more = rows.isNotEmpty() && data.hasMore != "0"
                PageWindow(target.number, if (more) target.number + 1 else target.number, more)
            }
        }, success = { _, window ->
            refresh.isRefreshing = false
            if (target.append) {
                adapter.setLoadMoreData(rows)
            } else {
                adapter.reset()
                adapter.setNewData(rows)
                list.scrollToPosition(0)
            }
            if (!window.more) adapter.loadEnd()
            if (adapter.dataCount == 0) status.show(list.context.getString(R.string.tip_empty))
        }, failure = { error ->
            refresh.isRefreshing = false
            status.failed(error, R.string.reading_store_error) { loadMore(true) }
        })
    }
}

internal fun ThreadStoreBean.rows(seen: MutableSet<String>): List<ThreadStoreBean.ThreadStoreInfo>? {
    if (errorCode != null && errorCode != "0" || error?.errorCode?.let { it != "0" } == true) return null
    val raw = storeThread ?: return null
    val valid = raw.filterNotNull().filter { ReadingIds.valid(it.threadId) }
    if (raw.isNotEmpty() && valid.isEmpty()) return null
    return valid.filter { seen.add(it.threadId) }
}
