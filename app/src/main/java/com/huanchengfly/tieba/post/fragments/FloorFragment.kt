package com.huanchengfly.tieba.post.fragments

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.widget.Toolbar
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import butterknife.BindView
import butterknife.OnClick
import com.google.android.material.appbar.AppBarLayout
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetBehavior.BottomSheetCallback
import com.huanchengfly.tieba.post.R
import com.huanchengfly.tieba.post.activities.ReplyActivity
import com.huanchengfly.tieba.post.activities.ThreadActivity
import com.huanchengfly.tieba.post.adapters.RecyclerFloorAdapter
import com.huanchengfly.tieba.post.api.TiebaApi
import com.huanchengfly.tieba.post.api.models.SubFloorListBean
import com.huanchengfly.tieba.post.components.MyLinearLayoutManager
import com.huanchengfly.tieba.post.components.dividers.ThreadDivider
import com.huanchengfly.tieba.post.components.transformations.RadiusTransformation
import com.huanchengfly.tieba.post.models.ReplyInfoBean
import com.huanchengfly.tieba.post.utils.AccountUtil
import com.huanchengfly.tieba.post.utils.ThemeUtil
import com.huanchengfly.tieba.post.reading.*

class FloorFragment : BaseBottomSheetDialogFragment() {
    @BindView(R.id.toolbar)
    lateinit var toolbar: Toolbar
    @BindView(R.id.appbar)
    lateinit var appBarLayout: AppBarLayout
    private var dataBean: SubFloorListBean? = null
    @BindView(R.id.floor_recycler_view)
    lateinit var recyclerView: RecyclerView
    private var recyclerViewAdapter: RecyclerFloorAdapter? = null
    private var tid = ""
    private var pid = ""
    private var spid: String? = null
    private var jump = false
    private val pager = ReadingPager()
    private val position = ReadingPosition()
    private lateinit var status: ReadingStatus
    private var restored: PageTarget? = null
    private var mLayoutManager: LinearLayoutManager? = null
    private val replyReceiver: BroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val action = intent.action
            if (action != null && action == ThreadActivity.ACTION_REPLY_SUCCESS) {
                val pid = intent.getStringExtra("pid")
                if (pid == this@FloorFragment.pid) {
                    refresh()
                }
            }
        }
    }

    @OnClick(R.id.floor_reply_bar)
    fun onReplyBarClick(view: View) {
        val data = dataBean ?: return
        val post = data.post ?: return
        val forum = data.forum ?: return
        val account = AccountUtil.getLoginInfo(attachContext)
        val tbs = data.anti?.tbs
        if (account == null || tbs.isNullOrBlank()) {
            Toast.makeText(attachContext, R.string.toast_please_login, Toast.LENGTH_SHORT).show()
            return
        }
        val floor = post.floor?.toIntOrNull() ?: return
        val pn = floor - floor % 30
        startActivity(Intent(attachContext, ReplyActivity::class.java).putExtra("data",
                ReplyInfoBean(tid, forum.id, forum.name, tbs, post.id, post.floor,
                        post.author?.nameShow.orEmpty(), account.nameShow).setPn(pn.toString()).toString()))
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter()
        filter.addAction(ThreadActivity.ACTION_REPLY_SUCCESS)
        attachContext.registerReceiver(replyReceiver, filter)
    }

    override fun onStop() {
        super.onStop()
        attachContext.unregisterReceiver(replyReceiver)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val args = arguments
        if (args != null) {
            tid = args.getString(PARAM_TID).orEmpty()
            // A direct reply link may have supplied only spid. Later pages require the resolved pid.
            pid = savedInstanceState?.getString(PARAM_PID) ?: args.getString(PARAM_PID).orEmpty()
            spid = args.getString(PARAM_SUB_POST_ID, null)
            jump = args.getBoolean(PARAM_JUMP, false)
            restored = savedInstanceState?.readingTarget()
        }
    }

    override fun initView() {
        ThemeUtil.setTranslucentThemeBackground(rootView.findViewById(R.id.background),
                false,
                false,
                RadiusTransformation(attachContext,
                        8,
                        RadiusTransformation.CORNER_TOP_LEFT or RadiusTransformation.CORNER_TOP_RIGHT))
        toolbar.apply {
            setTitle(R.string.title_floor)
            setNavigationIcon(R.drawable.ic_round_close)
            setNavigationOnClickListener { close() }
        }
        appBarLayout.setBackgroundResource(R.drawable.bg_toolbar)
        mLayoutManager = MyLinearLayoutManager(attachContext)
        recyclerViewAdapter = RecyclerFloorAdapter(attachContext).apply {
            setLoadingView(R.layout.layout_footer_loading)
            setLoadEndView(R.layout.layout_footer_loadend)
            setLoadFailedView(R.layout.layout_footer_load_failed)
            openAutoLoadMore()
            setOnLoadMoreListener { retry -> loadMore(retry) }
        }
        recyclerView.apply {
            addItemDecoration(ThreadDivider(attachContext))
            layoutManager = mLayoutManager
            adapter = recyclerViewAdapter
        }
        recyclerView.isSaveEnabled = false
        status = ReadingStatus(recyclerView, requireNotNull(recyclerViewAdapter))
        if (ReadingIds.valid(tid) && (ReadingIds.valid(pid) || ReadingIds.valid(spid))) {
            request(restored ?: PageTarget(1, locate = spid?.takeIf { ReadingIds.valid(it) }))
            restored = null
        } else status.show(getString(R.string.reading_floor_error))
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(PARAM_PID, pid)
        recyclerViewAdapter?.let { position.save(outState, recyclerView, it.allData.map { row -> row.id }) }
        super.onSaveInstanceState(outState)
    }

    override fun onDestroyView() {
        pager.clear()
        dataBean = null
        recyclerViewAdapter = null
        super.onDestroyView()
    }

    override fun onCreatedBehavior(behavior: BottomSheetBehavior<*>) {
        behavior.state = BottomSheetBehavior.STATE_EXPANDED
        behavior.skipCollapsed = true
        behavior.setBottomSheetCallback(object : BottomSheetCallback() {
            override fun onStateChanged(bottomSheet: View, newState: Int) {
                if (newState == BottomSheetBehavior.STATE_EXPANDED) {
                    appBarLayout.setBackgroundResource(R.drawable.bg_toolbar)
                } else {
                    appBarLayout.setBackgroundResource(R.drawable.bg_toolbar_round)
                    if (newState == BottomSheetBehavior.STATE_HIDDEN) {
                        close()
                    }
                }
            }

            override fun onSlide(bottomSheet: View, slideOffset: Float) {}
        })
    }

    override fun getLayoutId(): Int {
        return R.layout.fragment_floor
    }

    private fun refresh() = request(PageTarget(1))

    private fun loadMore(retry: Boolean) {
        if (pager.loading) return
        val target = if (retry) pager.retry else pager.next()
        if (target == null) return
        if (retry && target.append) recyclerViewAdapter?.setLoadingView(R.layout.layout_footer_loading)
        request(target)
    }

    private fun request(target: PageTarget) {
        val adapter = recyclerViewAdapter ?: return
        if (adapter.dataCount == 0) status.show(getString(R.string.tip_loading))
        val call = TiebaApi.getInstance().floor(tid, target.number, pid, target.locate)
        pager.load(target, call, inspect = { it.window(tid, pid, target) }, success = { bean, page ->
            dataBean = bean
            pid = bean.post?.id ?: pid
            position.record(target, page.number, adapter.dataCount)
            if (target.append) {
                adapter.addData(bean)
            } else {
                adapter.reset()
                adapter.setData(bean)
                toolbar.title = getString(R.string.title_floor_loaded, bean.post?.floor.orEmpty())
                if (target.anchor != null || target.locate != null) {
                    mLayoutManager?.restore(target.copy(anchor = target.anchor ?: target.locate), adapter.allData.map { it.id })
                } else if (jump && adapter.dataCount > 1) {
                    mLayoutManager?.scrollToPositionWithOffset(1, 0)
                }
                jump = false
            }
            if (!page.more) adapter.loadEnd()
        }, failure = { error ->
            status.failed(error, R.string.reading_floor_error) { loadMore(true) }
        })
    }

    companion object {
        const val PARAM_TID = "tid"
        const val PARAM_PID = "pid"
        const val PARAM_SUB_POST_ID = "spid"
        const val PARAM_JUMP = "jump"
        @JvmStatic
        @JvmOverloads
        fun newInstance(tid: String?, pid: String?, spid: String? = null, jump: Boolean = false): FloorFragment {
            val fragment = FloorFragment()
            val bundle = Bundle()
            bundle.putString(PARAM_TID, tid)
            bundle.putString(PARAM_PID, pid)
            bundle.putString(PARAM_SUB_POST_ID, spid ?: "")
            bundle.putBoolean(PARAM_JUMP, jump)
            fragment.arguments = bundle
            return fragment
        }
    }
}
