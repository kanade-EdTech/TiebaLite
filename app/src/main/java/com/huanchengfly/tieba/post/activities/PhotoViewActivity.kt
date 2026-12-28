package com.huanchengfly.tieba.post.activities

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.view.MenuItem
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.Toolbar
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.google.android.material.snackbar.Snackbar
import androidx.viewpager2.widget.ViewPager2
import androidx.viewpager2.widget.ViewPager2.OnPageChangeCallback
import butterknife.BindView
import com.google.android.material.bottomappbar.BottomAppBar
import com.huanchengfly.tieba.post.ui.theme.utils.ThemeUtils
import com.huanchengfly.tieba.post.api.TiebaApi.getInstance
import com.huanchengfly.tieba.post.api.models.PicPageBean
import com.huanchengfly.tieba.post.reading.ReadingIds
import com.huanchengfly.tieba.post.reading.nextPictures
import com.huanchengfly.tieba.post.utils.Util
import com.huanchengfly.tieba.post.R
import com.huanchengfly.tieba.post.adapters.PhotoViewAdapter
import com.huanchengfly.tieba.post.BaseApplication.ScreenInfo
import com.huanchengfly.tieba.post.fragments.PhotoViewFragment.OnChangeBottomBarVisibilityListener
import com.huanchengfly.tieba.post.models.PhotoViewBean
import com.huanchengfly.tieba.post.utils.AnimUtil
import com.huanchengfly.tieba.post.utils.ImageUtil
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response

// Preserve downloaded pages on rotation without putting the entire gallery in saved state.
internal class PhotoSession : ViewModel() {
    var photos: List<PhotoViewBean> = emptyList()
    var total: Int? = null
    var finished = false
    var loaded = false
}

class PhotoViewActivity : BaseActivity(), OnChangeBottomBarVisibilityListener, Toolbar.OnMenuItemClickListener {
    @BindView(R.id.counter)
    lateinit var mCounter: TextView
    @BindView(R.id.bottom_app_bar)
    lateinit var mAppBar: BottomAppBar
    @BindView(R.id.view_pager)
    lateinit var mViewPager: ViewPager2

    private lateinit var session: PhotoSession
    private lateinit var mAdapter: PhotoViewAdapter
    private var pending: Call<PicPageBean>? = null
    private val autoHideRunnable = Runnable { onHide() }

    private fun loadMore() {
        if (pending != null || session.finished || isFinishing || isDestroyed ||
                !intent.getBooleanExtra(EXTRA_IS_FRS, false)) return
        val forum = intent.getStringExtra(EXTRA_FORUM_ID)?.takeIf { ReadingIds.valid(it) } ?: return
        val name = intent.getStringExtra(EXTRA_FORUM_NAME)?.takeIf { it.isNotBlank() } ?: return
        val thread = intent.getStringExtra(EXTRA_THREAD_ID)?.takeIf { ReadingIds.valid(it) } ?: return
        val type = intent.getStringExtra(EXTRA_OBJ_TYPE) ?: return
        val last = session.photos.lastOrNull() ?: return
        val cursor = ImageUtil.getPicId(last.originUrl)
        val index = last.index?.toIntOrNull()?.takeIf { it > 0 }
        val request = getInstance().picPage(forum, name, thread, intent.getBooleanExtra(EXTRA_SEE_LZ, false),
                cursor, (index ?: session.photos.size).toString(), type, false)
        pending = request
        request.enqueue(object : Callback<PicPageBean> {
            override fun onResponse(call: Call<PicPageBean>, response: Response<PicPageBean>) {
                if (pending !== call || isFinishing || isDestroyed) return
                pending = null
                val page = response.body()?.takeIf { response.isSuccessful }
                        ?.nextPictures(forum, cursor, index, session.photos.size, ScreenInfo.EXACT_SCREEN_HEIGHT)
                        ?: return retryPictures()
                if (index == null && page.anchor != null) {
                    session.photos.forEachIndexed { i, photo ->
                        photo.index = (page.anchor - session.photos.lastIndex + i).toString()
                    }
                }
                session.loaded = true
                session.finished = page.finished
                session.total = page.total ?: session.total
                if (page.photos.isNotEmpty()) mAdapter.insert(page.photos)
                updateCounter(mViewPager.currentItem)
            }

            override fun onFailure(call: Call<PicPageBean>, t: Throwable) {
                if (pending !== call || isFinishing || isDestroyed) return
                pending = null
                retryPictures()
            }
        })
    }

    private fun retryPictures() {
        Util.createSnackbar(mViewPager, R.string.reading_picture_error, Snackbar.LENGTH_LONG)
                .setAction(R.string.button_retry) { loadMore() }.show()
    }

    override fun onDestroy() {
        val request = pending
        pending = null
        request?.cancel()
        handler.removeCallbacks(autoHideRunnable)
        super.onDestroy()
    }

    override fun getLayoutId(): Int {
        return R.layout.activity_photo_view
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY)
        mAppBar.setOnMenuItemClickListener(this)
        val overflowIcon = mAppBar.overflowIcon
        if (overflowIcon != null) {
            mAppBar.overflowIcon = ThemeUtils.tintDrawable(overflowIcon, Color.WHITE)
        }
        session = ViewModelProvider(this).get(PhotoSession::class.java)
        var start = savedInstanceState?.getInt(EXTRA_POSITION) ?: intent.getIntExtra(EXTRA_POSITION, 0)
        if (session.photos.isEmpty()) {
            val initial = intent.getParcelableArrayExtra(EXTRA_BEANS).orEmpty()
            val valid = mutableListOf<PhotoViewBean>()
            var skipped = 0
            initial.forEachIndexed { i, item ->
                val photo = item as? PhotoViewBean
                if (photo == null || photo.originUrl.isNullOrBlank() && photo.url.isNullOrBlank()) {
                    if (i < start) skipped++
                } else {
                    if (photo.originUrl.isNullOrBlank()) photo.originUrl = photo.url
                    if (photo.url.isNullOrBlank()) photo.url = photo.originUrl
                    valid.add(photo)
                }
            }
            start -= skipped
            if (valid.isEmpty()) {
                Toast.makeText(this, R.string.toast_load_failed, Toast.LENGTH_SHORT).show()
                finish()
                return
            }
            session.photos = valid
        }
        mAdapter = PhotoViewAdapter(this, session.photos)
        session.photos = mAdapter.data
        mViewPager.adapter = mAdapter
        mViewPager.setCurrentItem(start.coerceIn(session.photos.indices), false)
        updateCounter(mViewPager.currentItem)
        mViewPager.registerOnPageChangeCallback(object : OnPageChangeCallback() {
            override fun onPageScrolled(position: Int, positionOffset: Float, positionOffsetPixels: Int) {
                onShow(true)
            }

            override fun onPageSelected(position: Int) {
                updateCounter(position)
                onShow(true)
                if (position == session.photos.lastIndex) {
                    loadMore()
                }
            }
        })
        if (!session.loaded || mViewPager.currentItem == session.photos.lastIndex) loadMore()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt(EXTRA_POSITION, mViewPager.currentItem)
        super.onSaveInstanceState(outState)
    }

    override fun isNeedImmersionBar(): Boolean {
        return false
    }

    override fun finish() {
        super.finish()
        overridePendingTransition(R.anim.anim_fade_in, R.anim.anim_fade_out)
    }

    override fun onBackPressed() {
        finish()
    }

    private fun updateCounter(position: Int) {
        val current = session.photos.getOrNull(position) ?: return
        onShow(true)
        val total = session.total
        val index = current.index?.toIntOrNull()
        mCounter.text = when {
            session.photos.size <= 1 && total == null -> null
            total != null && index != null && index in 1..total ->
                getString(R.string.tip_position, index.toString(), total.toString())
            else -> getString(R.string.tip_position, (position + 1).toString(), session.photos.size.toString())
        }
    }

    override fun onShow(autoHide: Boolean) {
        handler.removeCallbacks(autoHideRunnable)
        if (mAppBar.visibility == View.VISIBLE) {
            if (autoHide) {
                handler.postDelayed(autoHideRunnable, DEFAULT_HIDE_DELAY.toLong())
            }
            return
        }
        AnimUtil.alphaIn(mAppBar)
                .setListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        mAppBar.visibility = View.VISIBLE
                    }

                    override fun onAnimationEnd(animation: Animator, isReverse: Boolean) {
                        if (autoHide) {
                            handler.postDelayed(autoHideRunnable, DEFAULT_HIDE_DELAY.toLong())
                        }
                    }
                })
                .start()
    }

    override fun onHide() {
        if (mAppBar.visibility == View.GONE || mViewPager.orientation != ViewPager2.ORIENTATION_HORIZONTAL) {
            return
        }
        AnimUtil.alphaOut(mAppBar)
                .setListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        mAppBar.visibility = View.GONE
                    }
                })
                .start()
    }

    override fun onMenuItemClick(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.menu_toggle_orientation -> {
                item.setIcon(if (mViewPager.orientation == ViewPager2.ORIENTATION_HORIZONTAL) R.drawable.ic_round_view_day_white else R.drawable.ic_round_view_carousel_white)
                item.setTitle(if (mViewPager.orientation == ViewPager2.ORIENTATION_HORIZONTAL) R.string.title_comic_mode_on else R.string.title_comic_mode)
                Toast.makeText(this, if (mViewPager.orientation == ViewPager2.ORIENTATION_HORIZONTAL) R.string.toast_comic_mode_on else R.string.toast_comic_mode_off, Toast.LENGTH_SHORT).show()
                mViewPager.orientation = if (mViewPager.orientation == ViewPager2.ORIENTATION_HORIZONTAL) ViewPager2.ORIENTATION_VERTICAL else ViewPager2.ORIENTATION_HORIZONTAL
                return true
            }
            R.id.menu_save_image -> {
                ImageUtil.download(this, mAdapter.getBean(mViewPager.currentItem).originUrl, mAdapter.getBean(mViewPager.currentItem).isGif)
                return true
            }
            R.id.menu_share -> {
                Toast.makeText(this, R.string.toast_preparing_share_pic, Toast.LENGTH_SHORT).show()
                ImageUtil.download(this, mAdapter.getBean(mViewPager.currentItem).originUrl, mAdapter.getBean(mViewPager.currentItem).isGif, true) { uri: Uri? ->
                    if (uri == null || isFinishing || isDestroyed) return@download
                    val intent = Intent(Intent.ACTION_SEND)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                        intent.putExtra(Intent.EXTRA_STREAM, uri)
                        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    } else {
                        intent.putExtra(Intent.EXTRA_STREAM, uri)
                    }
                    intent.type = contentResolver.getType(uri) ?: "image/*"
                    val chooser = Intent.createChooser(intent, getString(R.string.title_share_pic))
                    if (intent.resolveActivity(packageManager) != null) {
                        startActivity(chooser)
                    }
                }
                return true
            }
        }
        return false
    }

    companion object {
        val TAG = PhotoViewActivity::class.java.simpleName
        const val EXTRA_BEANS = "beans"
        const val EXTRA_POSITION = "position"
        const val EXTRA_FORUM_ID = "forum_id"
        const val EXTRA_FORUM_NAME = "forum_name"
        const val EXTRA_THREAD_ID = "thread_id"
        const val EXTRA_SEE_LZ = "see_lz"
        const val EXTRA_IS_FRS = "is_frs"
        const val EXTRA_OBJ_TYPE = "obj_type"
        const val DEFAULT_HIDE_DELAY = 3000
        const val OBJ_TYPE_THREAD_PAGE = "pb"
        const val OBJ_TYPE_FORUM_PAGE = "frs"
        private val handler = Handler()

        @JvmStatic
        fun launch(context: Context, photoViewBean: PhotoViewBean) {
            launch(context, arrayOf(photoViewBean))
        }

        @JvmStatic
        fun launch(context: Context, photoViewBeanList: List<PhotoViewBean>) {
            launch(context, photoViewBeanList.toTypedArray(), 0)
        }

        @JvmStatic
        fun launch(context: Context, photoViewBeanList: List<PhotoViewBean>, position: Int) {
            launch(context, photoViewBeanList.toTypedArray(), position)
        }

        @JvmStatic
        @JvmOverloads
        fun launch(context: Context, photoViewBeans: Array<PhotoViewBean>, position: Int = 0) {
            context.startActivity(Intent(context, PhotoViewActivity::class.java)
                    .putExtra(EXTRA_BEANS, photoViewBeans)
                    .putExtra(EXTRA_POSITION, position)
                    .putExtra(EXTRA_IS_FRS, false))
        }

        @JvmStatic
        fun launch(context: Context,
                   photoViewBeans: Array<PhotoViewBean?>?,
                   position: Int,
                   forumName: String?,
                   forumId: String?,
                   threadId: String?,
                   seeLz: Boolean,
                   objType: String?) {
            context.startActivity(Intent(context, PhotoViewActivity::class.java)
                    .putExtra(EXTRA_BEANS, photoViewBeans)
                    .putExtra(EXTRA_POSITION, position)
                    .putExtra(EXTRA_IS_FRS, true)
                    .putExtra(EXTRA_FORUM_NAME, forumName)
                    .putExtra(EXTRA_FORUM_ID, forumId)
                    .putExtra(EXTRA_THREAD_ID, threadId)
                    .putExtra(EXTRA_SEE_LZ, seeLz)
                    .putExtra(EXTRA_OBJ_TYPE, objType))
        }
    }
}
