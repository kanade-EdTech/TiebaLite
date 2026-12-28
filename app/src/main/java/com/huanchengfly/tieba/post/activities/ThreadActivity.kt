package com.huanchengfly.tieba.post.activities

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.*
import android.content.res.ColorStateList
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.text.TextUtils
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.ImageView
import android.widget.RelativeLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.Toolbar
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import butterknife.BindView
import cn.jzvd.Jzvd
import com.billy.android.preloader.PreLoader
import com.bumptech.glide.Glide
import com.google.android.material.snackbar.Snackbar
import com.huanchengfly.tieba.post.R
import com.huanchengfly.tieba.post.adapters.RecyclerThreadAdapter
import com.huanchengfly.tieba.post.api.TiebaApi
import com.huanchengfly.tieba.post.api.interfaces.CommonAPICallback
import com.huanchengfly.tieba.post.api.models.AgreeBean
import com.huanchengfly.tieba.post.api.models.CommonResponse
import com.huanchengfly.tieba.post.api.models.ThreadContentBean
import com.huanchengfly.tieba.post.api.models.ThreadContentBean.PostListItemBean
import com.huanchengfly.tieba.post.reading.*
import com.huanchengfly.tieba.post.api.retrofit.exception.TiebaException
import com.huanchengfly.tieba.post.components.MyLinearLayoutManager
import com.huanchengfly.tieba.post.components.dialogs.EditTextDialog
import com.huanchengfly.tieba.post.components.dividers.ThreadDivider
import com.huanchengfly.tieba.post.models.ReplyInfoBean
import com.huanchengfly.tieba.post.models.ThreadHistoryInfoBean
import com.huanchengfly.tieba.post.models.database.History
import com.huanchengfly.tieba.post.ui.theme.utils.ThemeUtils
import com.huanchengfly.tieba.post.utils.*
import com.huanchengfly.tieba.post.utils.preload.PreloadUtil
import com.huanchengfly.tieba.post.utils.preload.loaders.ThreadContentLoader
import me.imid.swipebacklayout.lib.SwipeBackLayout.SwipeListener
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response

class ThreadActivity : BaseActivity(), View.OnClickListener {
    @BindView(R.id.toolbar)
    lateinit var toolbar: Toolbar
    private var dataBean: ThreadContentBean? = null
    @BindView(R.id.thread_refresh_view)
    lateinit var refreshLayout: SwipeRefreshLayout
    private var historyHelper: HistoryHelper? = null
    @BindView(R.id.thread_bottom_bar_agree_btn)
    lateinit var agreeBtn: ImageView
    @BindView(R.id.thread_bottom_bar_agree_num)
    lateinit var agreeNumTextView: TextView
    private var agreeNum = 0
    @BindView(R.id.thread_recycler_view)
    lateinit var recyclerView: RecyclerView
    lateinit var mAdapter: RecyclerThreadAdapter
    lateinit var mLayoutManager: MyLinearLayoutManager
    private var tid: String? = ""
    private var pid = ""
    private var from = ""
    private var maxPid: String? = ""
    private var tip = false
    private var seeLz = false
    private var sort = false
    private var collect = false
    private var agree = false
    private val pager = ReadingPager()
    private val position = ReadingPosition()
    private lateinit var status: ReadingStatus
    private var preloadId: Int? = null
    private val page get() = pager.page?.number ?: 1
    private val totalPage get() = pager.page?.total ?: 1
    private val replyReceiver: BroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val action = intent.action
            if (action != null && action == ACTION_REPLY_SUCCESS) {
                val pid = intent.getStringExtra("pid")
                if (pid != null) refreshByPid(pid) else refresh(false)
            }
        }
    }
    private var navigationHelper: NavigationHelper? = null
    public override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("tid", tid)
        outState.putString("pid", pid)
        outState.putString("from", from)
        outState.putBoolean("seeLz", seeLz)
        outState.putBoolean("tip", tip)
        outState.putBoolean("sort", sort)
        outState.putBoolean("collect", collect)
        outState.putString("max_pid", maxPid)
        outState.putBoolean("pure", mAdapter.isImmersive)
        position.save(outState, recyclerView, mAdapter.allData.map { it.id })
        super.onSaveInstanceState(outState)
    }

    private val isTitleVisible: Boolean
        get() {
            if (recyclerView.childCount <= 0) {
                return false
            }
            if (firstVisibleItemPosition > 0) {
                return true
            }
            val child = recyclerView.getChildAt(0)
            if (recyclerView.getChildViewHolder(child).itemViewType == RecyclerThreadAdapter.TYPE_REPLY) {
                return true
            }
            val title = child.findViewById<View>(R.id.thread_list_item_content_title)
            return title != null && !title.getGlobalVisibleRect(Rect())
        }

    private fun refreshTitle() {
        if (dataBean != null && dataBean!!.thread != null && isTitleVisible) {
            toolbar.title = dataBean!!.thread?.title
            //toolbar.setSubtitle(getString(R.string.title_forum, dataBean.getForum().getName()));
        } else {
            toolbar.title = null
            //toolbar.setSubtitle(null);
        }
    }

    override fun getLayoutId(): Int {
        return R.layout.activity_thread
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        navigationHelper = NavigationHelper.newInstance(this)
        swipeBackLayout.addSwipeListener(object : SwipeListener {
            override fun onScrollStateChange(state: Int, scrollPercent: Float) {}
            override fun onEdgeTouch(edgeFlag: Int) {
                exit()
            }

            override fun onScrollOverThreshold() {}
        })
        ThemeUtil.setTranslucentThemeBackground(findViewById(R.id.background))
        refreshLayout.apply {
            isNestedScrollingEnabled = true
            setOnRefreshListener { refresh() }
            ThemeUtil.setThemeForSwipeRefreshLayout(this)
        }
        val replyBar = findViewById(R.id.thread_reply_bar) as RelativeLayout
        val agreeBtnHolder = findViewById(R.id.thread_bottom_bar_agree) as RelativeLayout
        agreeBtnHolder.setOnClickListener(this)
        toolbar.setOnClickListener(this)
        historyHelper = HistoryHelper(this)
        mLayoutManager = MyLinearLayoutManager(this)
        mAdapter = RecyclerThreadAdapter(this).apply {
            openAutoLoadMore()
            setOnLoadMoreListener { retry -> loadMore(retry) }
        }
        status = ReadingStatus(recyclerView, mAdapter)
        recyclerView.apply {
            isSaveEnabled = false
            addItemDecoration(ThreadDivider(this@ThreadActivity))
            layoutManager = mLayoutManager
            adapter = mAdapter
            if (!appPreferences.loadPictureWhenScroll) {
                addOnScrollListener(object : RecyclerView.OnScrollListener() {
                    override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                        super.onScrollStateChanged(recyclerView, newState)
                        if (!Util.canLoadGlide(this@ThreadActivity)) {
                            return
                        }
                        if (newState == RecyclerView.SCROLL_STATE_IDLE) {
                            Glide.with(this@ThreadActivity)
                                    .resumeRequests()
                        } else {
                            Glide.with(this@ThreadActivity)
                                    .pauseRequests()
                        }
                    }
                })
            }
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                    refreshTitle()
                }

                override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                    refreshTitle()
                }
            })
        }
        replyBar.setOnClickListener(this)
        setSupportActionBar(toolbar)
        val actionBar = supportActionBar
        if (actionBar != null) {
            actionBar.title = null
            actionBar.setDisplayHomeAsUpEnabled(true)
        }
        val uri = intent.getStringExtra("url")?.let { Uri.parse(it) }
        when {
            savedInstanceState != null -> {
                tid = savedInstanceState.getString("tid")
                pid = savedInstanceState.getString("pid").orEmpty()
                from = savedInstanceState.getString("from").orEmpty()
                maxPid = savedInstanceState.getString("max_pid")
                seeLz = savedInstanceState.getBoolean("seeLz")
                sort = savedInstanceState.getBoolean("sort")
                tip = savedInstanceState.getBoolean("tip")
                collect = savedInstanceState.getBoolean("collect")
                mAdapter.isImmersive = savedInstanceState.getBoolean("pure")
            }
            uri == null -> {
                tid = intent.getStringExtra("tid")
                pid = intent.getStringExtra("pid").orEmpty()
                seeLz = intent.getBooleanExtra("seeLz", false)
                from = intent.getStringExtra("from").orEmpty()
                maxPid = intent.getStringExtra("max_pid")
            }
            uri.isHierarchical -> {
                tid = when {
                    uri.pathSegments.firstOrNull() == "p" -> uri.pathSegments.getOrNull(1)
                    uri.path == "/mo/q/m" || uri.path == "/f" -> uri.getQueryParameter("kz")
                    else -> null
                }
                seeLz = uri.getQueryParameter("see_lz") == "1"
                pid = uri.getQueryParameter("sc").orEmpty()
            }
        }
        if (!ReadingIds.valid(tid)) {
            Toast.makeText(this, R.string.toast_param_error, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        mAdapter.isShowForum = FROM_FORUM != from
        mAdapter.isSeeLz = seeLz
        val saved = savedInstanceState?.readingTarget(sort)
        when {
            saved != null -> request(saved)
            ReadingIds.valid(pid) -> refreshByPid(pid)
            savedInstanceState == null && PreloadUtil.isPreloading(this) ->
                request(PageTarget(1), PreloadUtil.getPreloadId(this))
            else -> refresh()
        }
        refreshTitle()
    }

    private fun dropPreload() {
        preloadId?.let { PreLoader.destroy(it) }
        preloadId = null
    }

    private fun loadMore(retry: Boolean) {
        if (pager.loading) return
        val target = if (retry) pager.retry else pager.next()
        if (target == null) return
        if (retry && target.append) mAdapter.setLoadingView(R.layout.layout_footer_loading)
        request(target)
    }

    private fun request(target: PageTarget, initial: Int? = null) {
        val id = tid ?: return
        val preload = if (target.append) preloadId else initial
        if (target.append) preloadId = null else {
            dropPreload()
            refreshLayout.isRefreshing = true
        }
        val call = if (target.locate != null) {
            TiebaApi.getInstance().threadContent(id, target.locate, seeLz, target.reverse)
        } else TiebaApi.getInstance().threadContent(id, target.number, seeLz, target.reverse)
        pager.load(target, call, preload, inspect = { it.window(id, target) }, success = { bean, window ->
            // The pid endpoint can return a partial page spanning two page boundaries.
            if (target.locate != null) {
                request(target.copy(number = window.number, anchor = target.locate, locate = null))
            } else if (target.reverse && target.number == 1 && dataBean == null &&
                    target.anchor == null && window.total > 1) {
                request(target.copy(number = window.total))
            } else {
                showPage(target, bean, window)
            }
        }, failure = { error ->
            refreshLayout.isRefreshing = false
            if (target.locate != null && (error == null || readingFailure(error) == ReadingFailure.MISSING_REPLY)) {
                pid = ""
                Toast.makeText(this, R.string.reading_open_original, Toast.LENGTH_SHORT).show()
                refresh()
            } else {
                status.failed(error, R.string.reading_thread_error) { loadMore(true) }
            }
        })
    }

    private fun showPage(target: PageTarget, bean: ThreadContentBean, window: PageWindow) {
        refreshLayout.isRefreshing = false
        position.record(target, window.number, mAdapter.dataCount)
        dataBean = bean
        if (target.append) {
            mAdapter.addData(bean)
        } else {
            mAdapter.reset()
            mAdapter.setData(bean)
            title = bean.thread?.title
            collect = bean.thread?.collectStatus == "1"
            agree = bean.thread?.agree?.hasAgree == "1"
            agreeNum = bean.thread?.agreeNum?.toIntOrNull() ?: 0
            agreeNumTextView.text = agreeNum.toString()
            invalidateOptionsMenu()
            mLayoutManager.restore(target, mAdapter.allData.map { it.id })
            target.anchor?.let { showAnchorTip(it) }
            refreshTitle()
        }
        if (!window.more) mAdapter.loadEnd()
        if (mAdapter.dataCount == 0) {
            if (window.more) status.show(getString(R.string.reading_more)) { loadMore(false) }
            else status.show(getString(R.string.tip_empty))
        }
        if (window.more && !sort) {
            tid?.let { preloadId = PreLoader.preLoad(ThreadContentLoader(it, window.number + 1, seeLz)) }
        }
    }

    private fun showAnchorTip(id: String) {
        val item = mAdapter.allData.firstOrNull { it.id == id }
        if (item == null) {
            Toast.makeText(this, R.string.reading_anchor_missing, Toast.LENGTH_SHORT).show()
            return
        }
        if (!tip) when {
            FROM_COLLECT == from && !maxPid.isNullOrBlank() -> {
                tip = true
                if (id != maxPid) {
                    Util.createSnackbar(recyclerView, getString(R.string.tip_collect, item.floor), Snackbar.LENGTH_LONG)
                            .setAction(R.string.button_load_new) { maxPid?.let { refreshByPid(it) } }
                            .show()
                }
            }
            FROM_HISTORY == from && "1" != item.floor -> {
                tip = true
                Util.createSnackbar(recyclerView, getString(R.string.tip_from_history, item.floor), Snackbar.LENGTH_LONG)
                        .setAction(R.string.button_load_top) {
                            if (page <= 1) {
                                recyclerView.scrollToPosition(0)
                            } else {
                                refresh()
                            }
                        }
                        .show()
            }
        }
    }

    @JvmOverloads
    fun refresh(reset: Boolean = true) {
        request(PageTarget(if (!reset) page else if (sort) totalPage else 1, reverse = sort))
    }

    private fun changeFilter(anchor: String? = null, start: Int = 1) {
        pager.clear()
        dataBean = null
        pid = ""
        mAdapter.isSeeLz = seeLz
        mAdapter.setNewData(emptyList())
        invalidateOptionsMenu()
        if (anchor != null) refreshByPid(anchor) else request(PageTarget(start, reverse = sort))
    }

    override fun onDestroy() {
        pager.clear()
        dropPreload()
        super.onDestroy()
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter()
        filter.addAction(ACTION_REPLY_SUCCESS)
        registerReceiver(replyReceiver, filter)
    }

    override fun onStop() {
        super.onStop()
        unregisterReceiver(replyReceiver)
    }

    val url: String
        get() = "https://tieba.baidu.com/p/$tid?see_lz=${if (seeLz) "1" else "0"}"

    private fun refreshByPid(pid: String) {
        if (ReadingIds.valid(pid)) request(PageTarget(1, reverse = sort, locate = pid))
        else refresh()
    }

    override fun setTitle(newTitle: String) {
        toolbar.title = newTitle
    }

    private fun isLz(postListItemBean: PostListItemBean?): Boolean {
        val author = dataBean?.thread?.author?.id ?: return false
        return author == postListItemBean?.authorId
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (dataBean == null && item.itemId !in listOf(android.R.id.home, R.id.menu_share, R.id.menu_sort,
                        R.id.menu_see_lz, R.id.menu_pure_read)) return true
        if ((item.itemId == R.id.menu_collect || item.itemId == R.id.menu_delete) &&
                (dataBean?.anti?.tbs.isNullOrBlank() || !AccountUtil.isLoggedIn(this))) {
            Toast.makeText(this, R.string.toast_please_login, Toast.LENGTH_SHORT).show()
            return true
        }
        when (item.itemId) {
            R.id.menu_report -> navigationHelper!!.navigationByData(NavigationHelper.ACTION_URL,
                    getString(R.string.url_post_report,
                            dataBean!!.forum?.id,
                            dataBean!!.thread?.threadId,
                            dataBean!!.thread?.postId))
            R.id.menu_share -> TiebaUtil.shareText(this, url, if (dataBean == null) null else dataBean!!.thread?.title)
            R.id.menu_jump_page -> {
                val dialog = EditTextDialog(this)
                        .setInputType(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_NORMAL)
                        .setHelperText(String.format(getString(R.string.tip_jump_page), page, totalPage))
                        .setOnSubmitListener { page: String? ->
                            val pn = page?.trim()?.toIntOrNull()
                            if (pn != null && pn in 1..totalPage) {
                                request(PageTarget(pn, reverse = sort))
                            } else {
                                Toast.makeText(this@ThreadActivity, R.string.toast_jump_page_too_big, Toast.LENGTH_SHORT).show()
                            }
                        }
                dialog.setTitle(R.string.title_jump_page)
                dialog.show()
            }
            R.id.menu_see_lz -> {
                val anchor = firstVisibleItem?.takeIf { isLz(it) }?.id
                seeLz = !seeLz
                changeFilter(anchor)
            }
            R.id.menu_sort -> {
                sort = !sort
                changeFilter(start = if (sort) totalPage else 1)
            }
            R.id.menu_pure_read -> if (!mAdapter.isImmersive) {
                mAdapter.isImmersive = true
                if (!seeLz) {
                    seeLz = true
                    changeFilter()
                }
            } else {
                mAdapter.isImmersive = false
            }
            R.id.menu_delete -> TiebaApi.getInstance().delThread(dataBean!!.forum?.id!!, dataBean!!.forum?.name!!, dataBean!!.thread?.id!!, dataBean!!.anti?.tbs!!).enqueue(object : Callback<CommonResponse> {
                override fun onFailure(call: Call<CommonResponse>, t: Throwable) {
                    Toast.makeText(this@ThreadActivity, getString(R.string.toast_delete_error, t.message), Toast.LENGTH_SHORT).show()
                }

                override fun onResponse(call: Call<CommonResponse>, response: Response<CommonResponse>) {
                    Toast.makeText(this@ThreadActivity, R.string.toast_delete_thread_success, Toast.LENGTH_SHORT).show()
                    finish()
                }

            })
            R.id.menu_collect -> {
                if (dataBean != null) {
                    if (collect) {
                        TiebaApi.getInstance().removeStore(tid!!, dataBean!!.anti?.tbs!!).enqueue(object : Callback<CommonResponse> {
                            override fun onFailure(call: Call<CommonResponse>, t: Throwable) {
                                Toast.makeText(this@ThreadActivity, getString(R.string.toast_collect_remove_error, t.message), Toast.LENGTH_SHORT).show()
                            }

                            override fun onResponse(call: Call<CommonResponse>, response: Response<CommonResponse>) {
                                Toast.makeText(this@ThreadActivity, R.string.toast_collect_remove_success, Toast.LENGTH_SHORT).show()
                                collect = !collect
                                invalidateOptionsMenu()
                            }

                        })
                    } else {
                        collect(object : CommonAPICallback<CommonResponse> {
                            override fun onSuccess(data: CommonResponse) {
                                Toast.makeText(this@ThreadActivity, R.string.toast_collect_add_success, Toast.LENGTH_SHORT).show()
                                collect = !collect
                                invalidateOptionsMenu()
                            }

                            override fun onFailure(code: Int, error: String) {
                                Toast.makeText(this@ThreadActivity, getString(R.string.toast_collect_add_error) + " " + error, Toast.LENGTH_SHORT).show()
                            }
                        }, false)
                    }
                }
                return true
            }
        }
        return super.onOptionsItemSelected(item)
    }

    private val firstVisibleItemPosition: Int
        get() = mLayoutManager.findFirstVisibleItemPosition().coerceAtLeast(0)

    private val firstVisibleItem: PostListItemBean?
        get() = mAdapter.allData.getOrNull(firstVisibleItemPosition.coerceAtMost(mAdapter.dataCount - 1))

    private val lastVisibleItem: PostListItemBean?
        get() = mAdapter.allData.getOrNull(mLayoutManager.findLastVisibleItemPosition().coerceAtMost(mAdapter.dataCount - 1))

    private fun collect(commonAPICallback: CommonAPICallback<CommonResponse>?, update: Boolean) {
        val id = tid ?: return
        val tbs = dataBean?.anti?.tbs ?: return
        val postId = firstVisibleItem?.id ?: return
        TiebaApi.getInstance().addStore(id, postId, tbs = tbs).enqueue(object : Callback<CommonResponse> {
            override fun onFailure(call: Call<CommonResponse>, t: Throwable) {
                if (t is TiebaException) {
                    commonAPICallback?.onFailure(t.code, t.message)
                } else {
                    commonAPICallback?.onFailure(-1, t.message)
                }
            }

            override fun onResponse(call: Call<CommonResponse>, response: Response<CommonResponse>) {
                val body = response.body()
                if (response.isSuccessful && body != null) commonAPICallback?.onSuccess(body)
                else commonAPICallback?.onFailure(response.code(), getString(R.string.error_unknown))
            }

        })
        if (!update) Util.miuiFav(this, getString(R.string.title_miui_fav, dataBean!!.thread?.title), url)
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_tie_toolbar, menu)
        return super.onCreateOptionsMenu(menu)
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        val itemSeeLz = menu.findItem(R.id.menu_see_lz)
        val itemSort = menu.findItem(R.id.menu_sort)
        val itemCollect = menu.findItem(R.id.menu_collect)
        val itemPure = menu.findItem(R.id.menu_pure_read)
        val itemDelete = menu.findItem(R.id.menu_delete)
        if (seeLz) {
            itemSeeLz.setIcon(R.drawable.ic_round_account_circle)
            itemSeeLz.setTitle(R.string.title_see_lz_on)
            itemSeeLz.isChecked = true
        } else {
            itemSeeLz.setIcon(R.drawable.ic_outline_account_circle)
            itemSeeLz.setTitle(R.string.title_see_lz)
            itemSeeLz.isChecked = false
        }
        mAdapter.isSeeLz = seeLz
        if (sort) {
            itemSort.setTitle(R.string.title_sort_on)
        } else {
            itemSort.setTitle(R.string.title_sort)
        }
        if (collect) {
            itemCollect.title = getString(R.string.title_collect_on)
        } else {
            itemCollect.title = getString(R.string.title_collect)
        }
        if (agree) {
            agreeBtn.setImageResource(R.drawable.ic_twotone_like)
            agreeBtn.imageTintList = ColorStateList.valueOf(ThemeUtils.getColorByAttr(this, R.attr.colorAccent))
            agreeNumTextView.setTextColor(ColorStateList.valueOf(ThemeUtils.getColorByAttr(this, R.attr.colorAccent)))
            agreeBtn.contentDescription = getString(R.string.title_agreed)
        } else {
            agreeBtn.setImageResource(R.drawable.ic_outline_like)
            agreeBtn.imageTintList = ColorStateList.valueOf(ThemeUtil.getTextColor(this))
            agreeNumTextView.setTextColor(ColorStateList.valueOf(ThemeUtil.getTextColor(this)))
            agreeBtn.contentDescription = getString(R.string.title_agree)
        }
        if (mAdapter.isImmersive) {
            itemPure.setTitle(R.string.title_pure_read_on)
        } else {
            itemPure.setTitle(R.string.title_pure_read)
        }
        itemDelete.isVisible = dataBean?.user?.id != null && dataBean?.anti?.tbs != null && dataBean?.forum?.id != null && TextUtils.equals(dataBean!!.user?.id, dataBean!!.thread?.author?.id)
        return super.onPrepareOptionsMenu(menu)
    }

    override fun finish() {
        if (dataBean != null && dataBean!!.thread != null) {
            val postListItemBean = lastVisibleItem
            var extras = ""
            if (postListItemBean != null) {
                extras = ThreadHistoryInfoBean()
                        .setPid(postListItemBean.id)
                        .setSeeLz(seeLz)
                        .toString()
            }
            val history = History()
                    .setData(tid)
                    .setExtras(extras)
                    .setTitle(dataBean!!.thread?.title)
                    .setType(HistoryHelper.TYPE_THREAD)
            if (dataBean!!.thread?.author != null) {
                history.avatar = dataBean!!.thread?.author?.portrait
                history.username = dataBean!!.thread?.author?.nameShow
            }
            historyHelper!!.writeHistory(history)
        }
        super.finish()
    }

    private fun exit(): Boolean {
        if (collect && firstVisibleItem != null && !dataBean?.anti?.tbs.isNullOrBlank()) {
            DialogUtil.build(this)
                    .setMessage(R.string.message_update_store_floor)
                    .setPositiveButton(R.string.button_yes) { dialog: DialogInterface, _ ->
                        collect(object : CommonAPICallback<CommonResponse> {
                            override fun onSuccess(data: CommonResponse) {
                                Toast.makeText(this@ThreadActivity, R.string.toast_collect_update_success, Toast.LENGTH_SHORT).show()
                                dialog.cancel()
                                finish()
                            }

                            override fun onFailure(code: Int, error: String) {
                                Toast.makeText(this@ThreadActivity, getString(R.string.toast_collect_update_error, error), Toast.LENGTH_SHORT).show()
                            }
                        }, true)
                    }
                    .setNegativeButton(R.string.button_no) { dialog: DialogInterface, _ ->
                        dialog.cancel()
                        finish()
                    }
                    .setNeutralButton(R.string.button_cancel, null)
                    .create()
                    .show()
            return false
        }
        return true
    }

    override fun onBackPressed() {
        if (Jzvd.backPress()) {
            return
        }
        if (exit()) {
            super.onBackPressed()
        }
    }

    override fun onClick(v: View) {
        if (v.id != R.id.toolbar && !AccountUtil.isLoggedIn(this)) {
            Toast.makeText(this, R.string.toast_please_login, Toast.LENGTH_SHORT).show()
            return
        }
        when (v.id) {
            R.id.thread_reply_bar -> if (dataBean != null && dataBean!!.thread != null) {
                startActivity(Intent(this@ThreadActivity, ReplyActivity::class.java)
                        .putExtra("data", ReplyInfoBean(dataBean!!.thread?.id,
                                dataBean!!.forum?.id,
                                dataBean!!.forum?.name,
                                dataBean!!.anti?.tbs,
                                dataBean!!.user?.nameShow).setPn(dataBean!!.page?.offset).toString()))
            }
            R.id.toolbar -> recyclerView.scrollToPosition(0)
            R.id.thread_bottom_bar_agree -> if (dataBean != null && dataBean!!.thread != null) {
                val id = dataBean?.thread?.threadInfo?.threadId ?: tid ?: return
                val first = dataBean?.thread?.threadInfo?.firstPostId ?: dataBean?.thread?.postId ?: return
                if (AccountUtil.getSToken(this) == null) return
                if (!agree) {
                    agree = true
                    agreeNum += 1
                    invalidateAgreeStatus()
                    TiebaApi.getInstance().agree(id, first).enqueue(object : Callback<AgreeBean> {
                        override fun onFailure(call: Call<AgreeBean>, t: Throwable) {
                            agree = false
                            agreeNum -= 1
                            Toast.makeText(this@ThreadActivity, getString(R.string.toast_agree_failed, t.message), Toast.LENGTH_SHORT).show()
                            invalidateAgreeStatus()
                        }

                        override fun onResponse(call: Call<AgreeBean>, response: Response<AgreeBean>) {
                            if (!agree) {
                                agree = true
                                invalidateAgreeStatus()
                            }
                        }
                    })
                } else {
                    agree = false
                    agreeNum -= 1
                    invalidateAgreeStatus()
                    TiebaApi.getInstance().disagree(id, first).enqueue(object : Callback<AgreeBean> {
                        override fun onFailure(call: Call<AgreeBean>, t: Throwable) {
                            agree = true
                            agreeNum += 1
                            invalidateAgreeStatus()
                            Toast.makeText(this@ThreadActivity, getString(R.string.toast_unagree_failed, t.message), Toast.LENGTH_SHORT).show()
                        }

                        override fun onResponse(call: Call<AgreeBean>, response: Response<AgreeBean>) {
                            if (agree) {
                                agree = false
                                invalidateAgreeStatus()
                            }
                        }
                    })
                }
            }
        }
    }

    fun invalidateAgreeStatus() {
        val color = ThemeUtils.getColorByAttr(this, R.attr.colorAccent)
        if (agreeBtn.imageTintList != null) {
            val agreeBtnAnimator: ValueAnimator
            val agreeNumAnimator: ValueAnimator
            if (agree) {
                agreeNumAnimator = colorAnim(agreeNumTextView, ThemeUtil.getTextColor(this@ThreadActivity), color)
                agreeBtnAnimator = colorAnim(agreeBtn, ThemeUtil.getTextColor(this@ThreadActivity), color)
                agreeNumAnimator.addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        agreeNumTextView.setTextColor(color)
                        super.onAnimationEnd(animation)
                    }

                    override fun onAnimationStart(animation: Animator) {
                        agreeNumTextView.text = agreeNum.toString()
                        super.onAnimationStart(animation)
                    }
                })
                agreeBtnAnimator.addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        agreeBtn.imageTintList = ColorStateList.valueOf(color)
                        agreeBtn.contentDescription = getString(R.string.title_agreed)
                        super.onAnimationEnd(animation)
                    }

                    override fun onAnimationStart(animation: Animator) {
                        agreeBtn.setImageResource(R.drawable.ic_twotone_like)
                        super.onAnimationStart(animation)
                    }
                })
            } else {
                agreeNumAnimator = colorAnim(agreeNumTextView, color, ThemeUtil.getTextColor(this@ThreadActivity))
                agreeBtnAnimator = colorAnim(agreeBtn, color, ThemeUtil.getTextColor(this@ThreadActivity))
                agreeNumAnimator.addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        agreeNumTextView.setTextColor(ThemeUtil.getTextColor(this@ThreadActivity))
                        super.onAnimationEnd(animation)
                    }

                    override fun onAnimationStart(animation: Animator) {
                        agreeNumTextView.text = agreeNum.toString()
                        super.onAnimationStart(animation)
                    }
                })
                agreeBtnAnimator.addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        agreeBtn.imageTintList = ColorStateList.valueOf(ThemeUtil.getTextColor(this@ThreadActivity))
                        agreeBtn.contentDescription = getString(R.string.title_agree)
                        super.onAnimationEnd(animation)
                    }

                    override fun onAnimationStart(animation: Animator) {
                        agreeBtn.setImageResource(R.drawable.ic_outline_like)
                        super.onAnimationStart(animation)
                    }
                })
            }
            agreeNumAnimator.setDuration(150).start()
            agreeBtnAnimator.setDuration(150).start()
        } else {
            if (agree) {
                agreeBtn.setImageResource(R.drawable.ic_twotone_like)
                agreeBtn.imageTintList = ColorStateList.valueOf(color)
                agreeNumTextView.setTextColor(ColorStateList.valueOf(color))
                agreeBtn.contentDescription = getString(R.string.title_agreed)
            } else {
                agreeBtn.setImageResource(R.drawable.ic_outline_like)
                agreeBtn.imageTintList = ColorStateList.valueOf(ThemeUtil.getTextColor(this))
                agreeNumTextView.setTextColor(ColorStateList.valueOf(ThemeUtil.getTextColor(this)))
                agreeBtn.contentDescription = getString(R.string.title_agree)
            }
        }
    }

    companion object {
        const val ACTION_REPLY_SUCCESS = "com.huanchengfly.tieba.post.action.REPLY_SUCCESS"
        const val FROM_COLLECT = "collect"
        const val FROM_HISTORY = "history"
        const val FROM_FORUM = "forum"
    }
}
