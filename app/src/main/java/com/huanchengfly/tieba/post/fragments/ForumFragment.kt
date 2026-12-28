package com.huanchengfly.tieba.post.fragments

import android.os.Bundle
import android.view.View
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import butterknife.BindView
import com.billy.android.preloader.PreLoader
import com.bumptech.glide.Glide
import com.huanchengfly.tieba.post.api.ForumSortType
import com.huanchengfly.tieba.post.api.ForumSortType.Companion.valueOf
import com.huanchengfly.tieba.post.api.TiebaApi
import com.huanchengfly.tieba.post.api.models.ForumPageBean
import com.huanchengfly.tieba.post.api.retrofit.exception.TiebaException
import com.huanchengfly.tieba.post.R
import com.huanchengfly.tieba.post.adapters.ForumAdapter
import com.huanchengfly.tieba.post.components.MyLinearLayoutManager
import com.huanchengfly.tieba.post.components.dividers.ForumDivider
import com.huanchengfly.tieba.post.interfaces.OnSwitchListener
import com.huanchengfly.tieba.post.interfaces.Refreshable
import com.huanchengfly.tieba.post.interfaces.ScrollTopable
import com.huanchengfly.tieba.post.reading.*
import com.huanchengfly.tieba.post.utils.Util

class ForumFragment : BaseFragment(), Refreshable, OnSwitchListener, ScrollTopable {
    private val pager = ReadingPager()
    private val position = ReadingPosition()
    private var restored: PageTarget? = null
    private lateinit var status: ReadingStatus
    private var viewReady = false
    private var sortType: ForumSortType = ForumSortType.REPLY_TIME
    private var preload = false
    private var preloadId = 0
    private var isGood = false
    private var classifyId = ""
    private var forumName: String? = null
    private var mDataBean: ForumPageBean? = null

    lateinit var mAdapter: ForumAdapter
    @BindView(R.id.recycler_view)
    lateinit var mRecyclerView: RecyclerView
    @BindView(R.id.refresh)
    lateinit var mRefreshLayout: SwipeRefreshLayout

    override fun onFragmentFirstVisible() = ensureLoaded()

    override fun onFragmentVisibleChange(isVisible: Boolean) {
        if (isVisible) ensureLoaded()
    }

    private fun ensureLoaded() {
        if (!viewReady || pager.loading || pager.retry != null || mDataBean != null) return
        val target = restored ?: PageTarget(1)
        restored = null
        val initial = if (preload) preloadId else null
        preload = false
        request(target, initial)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(PARAM_FORUM_NAME, forumName)
        outState.putBoolean(PARAM_IS_GOOD, isGood)
        outState.putInt(PARAM_SORT_TYPE, sortType.value)
        outState.putString(PARAM_CLASSIFY, classifyId)
        if (viewReady) position.save(outState, mRecyclerView, mAdapter.allData.map { it.tid }, mAdapter.readingHeaders)
        super.onSaveInstanceState(outState)
    }

    fun setSortType(sortType: ForumSortType) {
        if (this.sortType == sortType) return
        this.sortType = sortType
        arguments?.putInt(PARAM_SORT_TYPE, sortType.value)
        clearFilter()
    }

    private fun clearFilter() {
        pager.clear()
        if (preload) PreLoader.destroy(preloadId)
        preload = false
        restored = null
        mDataBean = null
        if (viewReady) {
            mRefreshLayout.isRefreshing = false
            mAdapter.setNewData(emptyList())
        }
    }

    override fun onDestroyView() {
        viewReady = false
        pager.clear()
        mDataBean = null
        mRecyclerView.adapter = null
        super.onDestroyView()
    }

    override fun onDestroy() {
        if (preload) PreLoader.destroy(preloadId)
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bundle = savedInstanceState ?: arguments
        forumName = bundle?.getString(PARAM_FORUM_NAME)
        isGood = bundle?.getBoolean(PARAM_IS_GOOD, false) ?: false
        sortType = valueOf(bundle?.getInt(PARAM_SORT_TYPE) ?: 0)
        preload = savedInstanceState == null && bundle?.getBoolean(PARAM_PRELOAD) == true
        preloadId = bundle?.getInt(PARAM_PRELOAD_ID) ?: 0
        classifyId = if (isGood) bundle?.getString(PARAM_CLASSIFY) ?: DEFAULT_CLASSIFY_ID else ""
        restored = savedInstanceState?.readingTarget()
        mAdapter = ForumAdapter(attachContext, isGood).apply {
            setHasStableIds(true)
            setLoadingView(R.layout.layout_footer_loading)
            setLoadEndView(R.layout.layout_footer_loadend)
            setLoadFailedView(R.layout.layout_footer_load_failed)
            openAutoLoadMore()
            setOnLoadMoreListener { retry -> loadMore(retry) }
            if (isGood) setOnSwitchListener(this@ForumFragment)
        }
    }

    public override fun getLayoutId(): Int {
        return R.layout.fragment_forum
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        mRefreshLayout.apply {
            setOnRefreshListener { refresh() }
        }
        mRecyclerView.apply {
            isSaveEnabled = false
            layoutManager = MyLinearLayoutManager(attachContext)
            addItemDecoration(ForumDivider(attachContext, LinearLayoutManager.VERTICAL))
            adapter = mAdapter
            if (!appPreferences.loadPictureWhenScroll) {
                addOnScrollListener(object : RecyclerView.OnScrollListener() {
                    override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                        super.onScrollStateChanged(recyclerView, newState)
                        if (!Util.canLoadGlide(attachContext)) {
                            return
                        }
                        if (newState == RecyclerView.SCROLL_STATE_IDLE) {
                            Glide.with(attachContext)
                                    .resumeRequests()
                        } else {
                            Glide.with(attachContext)
                                    .pauseRequests()
                        }
                    }
                })
            }
        }
        status = ReadingStatus(mRecyclerView, mAdapter)
        viewReady = true
        super.onViewCreated(view, savedInstanceState)
        if (userVisibleHint) ensureLoaded()
    }

    private fun loadMore(retry: Boolean) {
        if (pager.loading) return
        val target = if (retry) pager.retry else pager.next()
        if (target == null) return
        if (retry && target.append) mAdapter.setLoadingView(R.layout.layout_footer_loading)
        request(target)
    }

    fun refresh() {
        if (viewReady) request(PageTarget(1))
    }

    private fun request(target: PageTarget, initial: Int? = null) {
        val name = forumName ?: return
        if (!target.append) mRefreshLayout.isRefreshing = true
        val category = classifyId.takeIf { isGood }
        val call = TiebaApi.getInstance().forumPage(name, target.number, sortType, category)
        pager.load(target, call, initial, inspect = { it.window(name, target, category) }, success = { bean, page ->
            mRefreshLayout.isRefreshing = false
            position.record(target, page.number, mAdapter.dataCount)
            if (target.append) {
                mAdapter.addData(bean)
            } else {
                mDataBean = bean
                bean.forum?.let { forum ->
                    forum.goodClassify = forum.goodClassify.orEmpty().filterNotNull().filter { !it.classId.isNullOrBlank() }
                }
                mAdapter.reset()
                mAdapter.setData(bean)
                mAdapter.selectCategory(classifyId)
                (mRecyclerView.layoutManager as LinearLayoutManager).restore(target,
                        mAdapter.allData.map { it.tid }, mAdapter.readingHeaders)
                (attachContext as? OnRefreshedListener)?.onSuccess(bean)
            }
            if (!page.more) mAdapter.loadEnd()
            if (mAdapter.dataCount == 0) {
                when {
                    page.more -> status.show(getString(R.string.reading_more)) { loadMore(false) }
                    isGood && classifyId != DEFAULT_CLASSIFY_ID ->
                        status.show(getString(R.string.reading_empty_category)) { switchCategory(DEFAULT_CLASSIFY_ID) }
                    else -> status.show(getString(R.string.tip_empty))
                }
            }
        }, failure = { error ->
            mRefreshLayout.isRefreshing = false
            if (!target.append) (attachContext as? OnRefreshedListener)?.onFailure(
                    (error as? TiebaException)?.code ?: -1, error?.message)
            status.failed(error, R.string.toast_cannot_view) { loadMore(true) }
        })
    }

    override fun onRefresh() {
        refresh()
    }

    override fun onSwitch(which: Int) {
        if (!isGood) return
        val id = mDataBean?.forum?.goodClassify?.getOrNull(which)?.classId ?: return
        switchCategory(id)
    }

    private fun switchCategory(id: String) {
        if (classifyId == id) return
        classifyId = id
        clearFilter()
        mAdapter.selectCategory(id)
        refresh()
    }

    override fun scrollToTop() {
        if (viewReady) mRecyclerView.layoutManager?.scrollToPosition(0)
    }

    interface OnRefreshedListener {
        fun onSuccess(forumPageBean: ForumPageBean)
        fun onFailure(errorCode: Int, errorMsg: String?)
    }

    companion object {
        const val PARAM_FORUM_NAME = "forum_name"
        const val PARAM_IS_GOOD = "is_good"
        const val PARAM_SORT_TYPE = "sort_type"
        const val PARAM_PRELOAD = "preload"
        const val PARAM_PRELOAD_ID = "preload_id"
        const val DEFAULT_CLASSIFY_ID = "0"
        private const val PARAM_CLASSIFY = "classify"
        fun newInstance(forumName: String?, isGood: Boolean, sortType: ForumSortType): ForumFragment {
            val args = Bundle()
            args.putString(PARAM_FORUM_NAME, forumName)
            args.putBoolean(PARAM_IS_GOOD, isGood)
            args.putInt(PARAM_SORT_TYPE, sortType.value)
            args.putBoolean(PARAM_PRELOAD, false)
            val fragment = ForumFragment()
            fragment.arguments = args
            return fragment
        }

        fun newInstance(forumName: String?, isGood: Boolean, sortType: ForumSortType, preloadId: Int): ForumFragment {
            val args = Bundle()
            args.putString(PARAM_FORUM_NAME, forumName)
            args.putBoolean(PARAM_IS_GOOD, isGood)
            args.putInt(PARAM_SORT_TYPE, sortType.value)
            args.putBoolean(PARAM_PRELOAD, true)
            args.putInt(PARAM_PRELOAD_ID, preloadId)
            val fragment = ForumFragment()
            fragment.arguments = args
            return fragment
        }
    }
}
