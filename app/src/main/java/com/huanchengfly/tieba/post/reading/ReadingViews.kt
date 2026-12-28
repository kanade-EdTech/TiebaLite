package com.huanchengfly.tieba.post.reading

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.snackbar.Snackbar
import com.huanchengfly.tieba.post.R
import com.huanchengfly.tieba.post.api.retrofit.exception.TiebaException
import com.huanchengfly.tieba.post.utils.Util
import com.othershe.baseadapter.base.BaseAdapter

// BaseAdapter hides its footer when the data list is empty.
internal class ReadingStatus(private val list: RecyclerView, private val adapter: BaseAdapter<*>) {
    private val row by lazy {
        LayoutInflater.from(list.context).inflate(R.layout.layout_footer_load_failed, list, false)
    }

    fun show(message: String, action: (() -> Unit)? = null) {
        row.findViewById<TextView>(R.id.footer_tip).apply {
            isSingleLine = false
            text = message
        }
        row.setOnClickListener(if (action == null) null else View.OnClickListener { action() })
        row.isClickable = action != null
        adapter.setReloadView(row)
    }

    fun failed(error: Throwable?, fallback: Int, retry: () -> Unit) {
        val issue = readingFailure(error)
        val message = when {
            issue.messageId != 0 -> list.context.getString(issue.messageId)
            error is TiebaException -> error.message?.takeIf { it.isNotBlank() } ?: list.context.getString(fallback)
            else -> list.context.getString(fallback)
        }
        if (adapter.dataCount == 0) {
            if (issue.retry) show(list.context.getString(R.string.reading_retry, message), retry)
            else show(message)
        } else if (!issue.retry) {
            // Leave already loaded rows readable, without a retry footer for a denied page.
            adapter.loadEnd()
            Util.createSnackbar(list, message, Snackbar.LENGTH_LONG).show()
        } else {
            adapter.loadFailed()
            Util.createSnackbar(list, message, Snackbar.LENGTH_LONG)
                    .setAction(R.string.button_retry) { retry() }.show()
        }
    }
}

// Remember the page of the visible row, even after several pages have been appended.
internal class ReadingPosition {
    private val starts = linkedMapOf<Int, Int>()

    fun record(target: PageTarget, number: Int, previousSize: Int) {
        if (!target.append) starts.clear()
        starts[if (target.append) previousSize else 0] = number
    }

    fun save(out: Bundle, list: RecyclerView, ids: List<String?>, headers: Int = 0) {
        val manager = list.layoutManager as? LinearLayoutManager ?: return
        val position = manager.findFirstVisibleItemPosition()
        if (position < headers || ids.isEmpty()) return
        val index = (position - headers).coerceAtMost(ids.lastIndex)
        val start = starts.keys.lastOrNull { it <= index } ?: return
        out.putInt("reading_page", starts.getValue(start))
        out.putString("reading_id", ids[index])
        out.putInt("reading_index", index - start)
        out.putInt("reading_offset", (manager.findViewByPosition(index + headers)?.top ?: 0) - list.paddingTop)
    }
}

internal fun Bundle.readingTarget(reverse: Boolean = false): PageTarget? {
    val id = getString("reading_id") ?: return null
    return PageTarget(getInt("reading_page", 1), reverse = reverse, anchor = id,
            index = getInt("reading_index"), offset = getInt("reading_offset"))
}

internal fun LinearLayoutManager.restore(target: PageTarget, ids: List<String?>, headers: Int = 0) {
    val index = anchorIndex(ids, target.anchor, target.index)
    if (index < 0 || target.anchor == null) scrollToPositionWithOffset(0, 0)
    else scrollToPositionWithOffset(index + headers, if (ids[index] == target.anchor) target.offset else 0)
}
