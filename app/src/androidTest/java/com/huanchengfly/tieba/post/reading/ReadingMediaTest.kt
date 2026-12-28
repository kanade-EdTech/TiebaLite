package com.huanchengfly.tieba.post.reading

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Parcel
import android.os.SystemClock
import android.text.Spanned
import android.text.style.ClickableSpan
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.huanchengfly.tieba.post.R
import com.huanchengfly.tieba.post.activities.PhotoViewActivity
import com.huanchengfly.tieba.post.activities.ThreadActivity
import com.huanchengfly.tieba.post.adapters.PhotoViewAdapter
import com.huanchengfly.tieba.post.adapters.RecyclerFloorAdapter
import com.huanchengfly.tieba.post.api.TiebaApi
import com.huanchengfly.tieba.post.fragments.FloorFragment
import com.huanchengfly.tieba.post.models.PhotoViewBean
import com.huanchengfly.tieba.post.utils.AccountUtil
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class ReadingMediaTest {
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

    private fun picture(name: String): String {
        val file = File(context.cacheDir, "fixture-$name.jpg")
        val bitmap = Bitmap.createBitmap(64, 32, Bitmap.Config.ARGB_8888)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        bitmap.recycle()
        return Uri.fromFile(file).toString()
    }

    private fun openThread() = ActivityScenario.launch<ThreadActivity>(
            Intent(context, ThreadActivity::class.java).putExtra("tid", "1001"))

    private fun images(list: RecyclerView, index: Int): List<ImageView> {
        val row = list.findViewHolderForAdapterPosition(index)?.itemView ?: return emptyList()
        val content = row.findViewById<LinearLayout>(R.id.thread_list_item_content_content)
        return (0 until content.childCount).map { content.getChildAt(it) }.filterIsInstance<ImageView>()
    }

    private fun closePhoto() {
        ui { (top() as? PhotoViewActivity)?.onBackPressed() }
        await("return to thread") { top() is ThreadActivity }
    }

    private fun openGallery(): ActivityScenario<PhotoViewActivity> {
        val first = PhotoViewBean(picture("one"), false)
        val second = PhotoViewBean(picture("two"), false)
        return ActivityScenario.launch(Intent(context, PhotoViewActivity::class.java)
                .putExtra(PhotoViewActivity.EXTRA_POSITION, 1)
                .putExtra(PhotoViewActivity.EXTRA_BEANS, arrayOf(first, second))
                .putExtra(PhotoViewActivity.EXTRA_IS_FRS, true)
                .putExtra(PhotoViewActivity.EXTRA_FORUM_ID, "21")
                .putExtra(PhotoViewActivity.EXTRA_FORUM_NAME, "fixture")
                .putExtra(PhotoViewActivity.EXTRA_THREAD_ID, "1001")
                .putExtra(PhotoViewActivity.EXTRA_OBJ_TYPE, PhotoViewActivity.OBJ_TYPE_THREAD_PAGE))
    }

    @Test fun missingFileCanBeRetriedAtSamePosition() {
        val id = "retry-${SystemClock.elapsedRealtime()}"
        val url = Uri.fromFile(File(context.cacheDir, "fixture-$id.jpg")).toString()
        val scenario = ActivityScenario.launch<PhotoViewActivity>(Intent(context, PhotoViewActivity::class.java)
                .putExtra(PhotoViewActivity.EXTRA_BEANS, arrayOf(PhotoViewBean(url, false))))
        try {
            val viewer = ui { top() as PhotoViewActivity }
            await("retry button") { viewer.findViewById(R.id.photo_retry)?.isShown == true }
            assertEquals(url, picture(id))
            ui { assertTrue(viewer.findViewById(R.id.photo_retry).performClick()) }
            await("image loaded without leaving gallery") {
                (viewer.findViewById(R.id.photo_view) as? ImageView)?.drawable != null &&
                        viewer.findViewById(R.id.photo_retry)?.isShown == false && viewer.mViewPager.currentItem == 0
            }
        } finally {
            scenario.close()
        }
    }

    private fun content(list: RecyclerView, position: Int): CharSequence? {
        val row = list.findViewHolderForAdapterPosition(position)?.itemView ?: return null
        val body = row.findViewById<LinearLayout>(R.id.thread_list_item_content_content)
        return (body.getChildAt(0) as? TextView)?.text
    }

    @Test fun missingLinkAndMentionTargetsKeepPlainText() {
        fun plainText(text: CharSequence?): Boolean {
            if (text?.toString() != "link @name") return false
            return text !is Spanned || text.getSpans(0, text.length, ClickableSpan::class.java).isEmpty()
        }
        api.richContent = """{"type":1,"text":"link "},{"type":4,"text":"@name","uid":"0"}"""
        val scenario = openThread()
        try {
            val thread = ui { top() as ThreadActivity }
            await("plain text in post") { plainText(content(thread.recyclerView, 0)) }
            val floor = ui { FloorFragment.newInstance("1001", "4002").apply {
                showNow(thread.supportFragmentManager, "plain")
            } }
            await("plain text in reply") { plainText(content(floor.recyclerView, 1)) }
            ui { floor.dismiss() }
        } finally {
            scenario.close()
        }
    }

    @Test fun unavailableReplyDoesNotHideNextReply() {
        api.richContent = """{"type":999},{"type":2},{"type":5},{"type":10},{"type":20}"""
        val fallback = context.getString(R.string.reading_unavailable_content)
        val scenario = openThread()
        try {
            val thread = ui { top() as ThreadActivity }
            await("post placeholder") { content(thread.recyclerView, 0)?.toString() == fallback }
            val floor = ui { FloorFragment.newInstance("1001", "4002").apply {
                showNow(thread.supportFragmentManager, "unavailable")
            } }
            await("reply placeholder followed by readable reply") {
                content(floor.recyclerView, 1)?.toString() == fallback &&
                        content(floor.recyclerView, 2)?.toString() == "Reply 6002"
            }
            ui { floor.dismiss() }
        } finally {
            scenario.close()
        }
    }

    @Test fun malformedPicturePageKeepsSelectionAndRetriesTheSameCursor() {
        val third = picture("three")
        val fourth = picture("four")
        api.picturePage = """{"pic_amount":"bad","pic_list":[null,{"img":{}}]}"""
        val scenario = openGallery()
        try {
            var activity = ui { top() as PhotoViewActivity }
            await("retry picture page") {
                activity.findViewById(com.google.android.material.R.id.snackbar_action)?.isShown == true
            }
            ui {
                assertEquals(1, activity.mViewPager.currentItem)
                assertEquals(2, activity.mViewPager.adapter!!.itemCount)
                api.picturePage = """{"pic_amount":7,"pic_list":[
                    {"overall_index":4,"img":{"original":{"id":"fixture-two"}}},
                    {"overall_index":5,"img":{}},
                    {"overall_index":6,"img":{"original":{"original_src":"$third","height":"broken"}}}]}"""
                activity.findViewById(com.google.android.material.R.id.snackbar_action).performClick()
            }
            await("same selection with corrected global index") {
                activity.mViewPager.adapter!!.itemCount == 3 && activity.mCounter.text.toString() == "4 / 7"
            }
            ui {
                assertEquals(listOf("fixture-two" to "2", "fixture-two" to "2"), api.pictureRequests)
                api.picturePage = """{"pic_amount":7,"pic_list":[
                    {"overall_index":6,"img":{"original":{"original_src":"$third"}}},
                    {"overall_index":7,"img":{"screen":{"url":"$fourth"}}}]}"""
                activity.mViewPager.setCurrentItem(2, false)
            }
            await("four unique pictures") { activity.mViewPager.adapter!!.itemCount == 4 }
            ui {
                assertEquals("fixture-three" to "6", api.pictureRequests.last())
                activity.mViewPager.setCurrentItem(3, false)
            }
            await("last picture before recreation") { activity.mCounter.text.toString() == "7 / 7" }
            scenario.recreate()
            activity = ui { top() as PhotoViewActivity }
            await("last picture after recreation") {
                activity.mViewPager.currentItem == 3 && activity.mCounter.text.toString() == "7 / 7"
            }
            ui {
                val adapter = activity.mViewPager.adapter as PhotoViewAdapter
                assertEquals(fourth, adapter.getBean(3).originUrl)
                assertEquals(3, api.pictureRequests.size)
            }
        } finally {
            scenario.close()
        }
    }

    @Test fun delayedOldPicturePageCannotAppendAfterRecreation() {
        val extra = picture("stale")
        api.pictureDelay = 1400
        api.picturePage = """{"pic_amount":3,"pic_list":[{"overall_index":3,"img":{"original":{"url":"$extra"}}}]}"""
        val scenario = openGallery()
        try {
            await("first gallery request") { api.pictureRequests.size == 1 }
            ui {
                api.pictureDelay = 25
                api.picturePage = """{"pic_list":[]}"""
            }
            scenario.recreate()
            await("request for restored gallery") { api.pictureRequests.size == 2 }
            SystemClock.sleep(1500)
            ui {
                val viewer = top() as PhotoViewActivity
                assertEquals(2, viewer.mViewPager.adapter!!.itemCount)
                assertEquals(1, viewer.mViewPager.currentItem)
                assertEquals("2 / 2", viewer.mCounter.text.toString())
            }
        } finally {
            scenario.close()
        }
    }

    @Test fun repeatedPhotoUsesItsOwnIndexThenReturnsToTheSameLongPost() {
        val same = picture("same")
        val last = picture("last")
        api.richContent = """{"type":0,"text":"${"长帖".repeat(600)}"},
            {"type":3,"origin_src":"$same","bsize":"64,32"},null,
            {"type":0,"text":"中间的文字"},{"type":3,"origin_src":"$same","bsize":"NaN,0"},
            {"type":3,"src":"$last"},{"type":0,"text":"最后一段"}"""
        val scenario = openThread()
        try {
            val thread = ui { top() as ThreadActivity }
            val list = thread.recyclerView
            await("three images") { images(list, 0).size == 3 }
            ui { (list.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(0, -240) }
            await("long post offset") { list.layoutManager?.findViewByPosition(0)?.top == -240 }
            ui { assertTrue(images(list, 0)[1].performClick()) }
            await("photo viewer") { top() is PhotoViewActivity }
            ui {
                val activity = top() as PhotoViewActivity
                assertEquals(1, activity.mViewPager.currentItem)
                assertEquals(3, activity.mViewPager.adapter!!.itemCount)
            }
            closePhoto()
            ui {
                assertSame(thread, top())
                assertEquals(-240, list.layoutManager!!.findViewByPosition(0)!!.top)
            }
        } finally {
            ui { (top() as? PhotoViewActivity)?.finish() }
            scenario.close()
        }
    }

    @Test fun cdnOnlyAndSourceOnlyPicturesOpenFromPostAndReply() {
        val one = picture("cdn")
        val two = picture("source")
        api.richContent = """{"type":3,"cdn_src":"$one","bsize":"64,10","is_gif":1},
            {"type":3,"src":"$two","bsize":"64,10"}"""
        val scenario = openThread()
        try {
            val thread = ui { top() as ThreadActivity }
            await("two thumbnails") { images(thread.recyclerView, 0).size == 2 }
            ui { assertTrue(images(thread.recyclerView, 0).first().performClick()) }
            await("thumbnail gallery") { top() is PhotoViewActivity }
            ui {
                val activity = top() as PhotoViewActivity
                val photos = activity.intent.getParcelableArrayExtra(PhotoViewActivity.EXTRA_BEANS)!!
                assertEquals(listOf(one, two), photos.map { (it as PhotoViewBean).originUrl })
                assertTrue((photos.first() as PhotoViewBean).isGif)
            }
            closePhoto()
            val floor = ui { FloorFragment.newInstance("1001", "4002").apply {
                showNow(thread.supportFragmentManager, "images")
            } }
            await("two pictures in nested reply") { images(floor.recyclerView, 1).size == 2 }
            ui { assertTrue(images(floor.recyclerView, 1).last().performClick()) }
            await("reply gallery") { top() is PhotoViewActivity }
            ui {
                val activity = top() as PhotoViewActivity
                assertEquals(2, activity.mViewPager.adapter!!.itemCount)
                assertEquals(1, activity.mViewPager.currentItem)
            }
            closePhoto()
            ui { assertTrue(floor.isShowing); floor.dismiss() }
        } finally {
            ui { (top() as? PhotoViewActivity)?.finish() }
            scenario.close()
        }
    }

    @Test fun replyLinkKeepsResolvedParentAndPageAfterRecreation() {
        val scenario = openThread()
        try {
            val thread = ui { top() as ThreadActivity }
            await("thread loaded") { thread.mAdapter.dataCount == 12 }
            val floor = ui { FloorFragment.newInstance("1001", null, "6003").apply {
                showNow(thread.supportFragmentManager, "nested")
            } }
            await("reply link") { (floor.recyclerView.adapter as? RecyclerFloorAdapter)?.dataCount == 13 }
            next(floor.recyclerView)
            await("second reply page") { (floor.recyclerView.adapter as RecyclerFloorAdapter).dataCount == 25 }
            ui { (floor.recyclerView.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(15, -18) }
            await("reply offset") { floor.recyclerView.layoutManager?.findViewByPosition(15)?.top == -18 }
            scenario.recreate()
            val restored = ui { (top() as ThreadActivity).supportFragmentManager.findFragmentByTag("nested") as FloorFragment }
            await("restored reply list") { (restored.recyclerView.adapter as? RecyclerFloorAdapter)?.dataCount == 13 }
            ui {
                assertEquals("4002" to 2, api.floorRequests.last())
                val adapter = restored.recyclerView.adapter as RecyclerFloorAdapter
                assertEquals("6015", adapter.getData(3).id)
                assertEquals(-18, restored.recyclerView.layoutManager!!.findViewByPosition(3)!!.top)
                restored.dismiss()
            }
        } finally {
            scenario.close()
        }
    }

    @Test fun photoParcelPreservesGifMetadata() {
        val parcel = Parcel.obtain()
        try {
            PhotoViewBean("preview", "original", false, "9", true).writeToParcel(parcel, 0)
            parcel.setDataPosition(0)
            assertTrue(PhotoViewBean.CREATOR.createFromParcel(parcel).isGif)
        } finally {
            parcel.recycle()
        }
    }
}
