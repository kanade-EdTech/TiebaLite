package com.huanchengfly.tieba.post.reading

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PointF
import android.net.Uri
import android.os.Debug
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cn.jzvd.Jzvd
import com.bumptech.glide.load.resource.gif.GifDrawable
import com.davemorrissey.labs.subscaleview.SubsamplingScaleImageView
import com.huanchengfly.tieba.post.R
import com.huanchengfly.tieba.post.activities.PhotoViewActivity
import com.huanchengfly.tieba.post.activities.ThreadActivity
import com.huanchengfly.tieba.post.api.TiebaApi
import com.huanchengfly.tieba.post.models.PhotoViewBean
import com.huanchengfly.tieba.post.utils.AccountUtil
import com.huanchengfly.tieba.post.utils.ImageUtil
import com.huanchengfly.tieba.post.widgets.VideoPlayerStandard
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class ReadingPlaybackTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val api = ReadingFixtures()

    // These two cases also run against the previous APK for memory comparisons.
    // The additional video container changes the compiled resource IDs.
    private fun installedId(name: String) = context.resources.getIdentifier(name, "id", context.packageName)

    @Before fun setup() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("readingFixtures") == "true")
        assumeTrue(AccountUtil.getLoginInfo(context) == null)
        TiebaApi.testInstance = api
    }

    @After fun teardown() {
        TiebaApi.testInstance = null
    }

    private fun asset(name: String, target: String = name): String {
        val file = File(context.cacheDir, "fixture-$target")
        InstrumentationRegistry.getInstrumentation().context.assets.open("playback/$name").use { input ->
            file.outputStream().use { input.copyTo(it) }
        }
        return Uri.fromFile(file).toString()
    }

    private fun jpeg(file: File, height: Int): String {
        val bitmap = Bitmap.createBitmap(480, height, Bitmap.Config.RGB_565)
        try {
            bitmap.eraseColor(0xff28709a.toInt())
            file.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it)) }
            return Uri.fromFile(file).toString()
        } finally {
            bitmap.recycle()
        }
    }

    private fun gallery(vararg photos: PhotoViewBean) = ActivityScenario.launch<PhotoViewActivity>(
            Intent(context, PhotoViewActivity::class.java).putExtra(PhotoViewActivity.EXTRA_BEANS, photos))

    @Test fun tallPhotoKeepsSourceResolutionAndCanPanToLastRow() {
        val url = jpeg(File(context.cacheDir, "fixture-tall.jpg"), 16000)
        val before = Debug.getPss()
        val scaleView = installedId("scale_image_view")
        val scenario = gallery(PhotoViewBean(url, true))
        try {
            val viewer = ui { top() as PhotoViewActivity }
            await("long image ready") {
                (viewer.findViewById(scaleView) as? SubsamplingScaleImageView)?.isImageLoaded == true
            }
            val image = ui { viewer.findViewById(scaleView) as SubsamplingScaleImageView }
            await("initial position") { image.isReady && image.scale > 0f }
            // Record whole-process PSS for isolated runs only. It is not a stable assertion.
            SystemClock.sleep(500)
            val after = Debug.getPss()
            Log.i("ReadingPss", "beforeKiB=$before loadedKiB=$after deltaKiB=${after - before}")
            ui {
                assertEquals(16000, image.sHeight)
                assertEquals(480, image.sWidth)
                assertEquals(0f, image.viewToSourceCoord(0f, 0f)!!.y, 2f)
                assertFalse(image.canScrollVertically(-1))
                assertTrue(image.canScrollVertically(1))
                image.setScaleAndCenter(1.5f, PointF(240f, 16000f))
            }
            await("last row after zoom and pan") {
                image.viewToSourceCoord(0f, image.height.toFloat())?.y?.let { it >= 15998f } == true
            }
            ui {
                assertTrue(image.canScrollVertically(-1))
                assertFalse(image.canScrollVertically(1))
            }
        } finally {
            scenario.close()
        }
    }

    @Test fun tallPostWithoutLongFlagUsesBoundedPreviewAndTiledViewer() {
        val url = jpeg(File(context.cacheDir, "fixture-tall-post.jpg"), 16000)
        val body = installedId("thread_list_item_content_content")
        val scaleView = installedId("scale_image_view")
        api.richContent = """{"type":3,"origin_src":"$url","bsize":"480,16000"}"""
        val scenario = ActivityScenario.launch<ThreadActivity>(
                Intent(context, ThreadActivity::class.java).putExtra("tid", "1001"))
        try {
            val thread = ui { top() as ThreadActivity }
            fun preview(): ImageView? {
                val row = thread.recyclerView.findViewHolderForAdapterPosition(0)?.itemView ?: return null
                return row.findViewById<LinearLayout>(body).getChildAt(0) as? ImageView
            }
            await("bounded post preview") { (preview()?.width ?: 0) > 0 }
            ui {
                val view = preview()!!
                assertTrue(view.height in 1..view.width * 3)
                assertEquals(context.getString(R.string.reading_long_picture), view.contentDescription)
                assertTrue(view.performClick())
            }
            await("source resolution in viewer") {
                val viewer = top() as? PhotoViewActivity ?: return@await false
                val image = viewer.findViewById(scaleView) as? SubsamplingScaleImageView
                image?.isImageLoaded == true && image.sHeight == 16000
            }
        } finally {
            ui { (top() as? PhotoViewActivity)?.finish() }
            scenario.close()
        }
    }

    @Test fun corruptLongPhotoCanRetrySameFileAfterRepair() {
        val file = File(context.cacheDir, "fixture-bad-${SystemClock.elapsedRealtime()}.jpg")
        file.writeText("invalid image")
        val scenario = gallery(PhotoViewBean(Uri.fromFile(file).toString(), true))
        try {
            val viewer = ui { top() as PhotoViewActivity }
            await("corrupt source") { viewer.findViewById(R.id.photo_retry)?.isShown == true }
            jpeg(file, 3600)
            ui { viewer.findViewById(R.id.photo_retry).performClick() }
            await("repaired long image") {
                val img = viewer.findViewById(R.id.scale_image_view) as? SubsamplingScaleImageView
                img?.isImageLoaded == true && !viewer.findViewById(R.id.photo_retry).isShown
            }
            ui { assertEquals(3600, (viewer.findViewById(R.id.scale_image_view) as SubsamplingScaleImageView).sHeight) }
        } finally {
            scenario.close()
            file.delete()
        }
    }

    private fun animation(viewer: PhotoViewActivity) =
            (viewer.findViewById(R.id.photo_view) as? ImageView)?.drawable as? GifDrawable

    @Test fun gifWithoutMetadataDoesNotFreezeWhenMarkedLong() {
        val scenario = gallery(PhotoViewBean(asset("loop.gif", "unknown.jpg"), true))
        try {
            val viewer = ui { top() as PhotoViewActivity }
            await("GIF identified from bytes") { animation(viewer)?.isRunning == true }
            val gif = ui { animation(viewer)!! }
            val index = ui { gif.frameIndex }
            await("animated frames") { gif.frameIndex >= 0 && gif.frameIndex != index }
            ui { assertEquals(5, gif.frameCount) }
        } finally {
            scenario.close()
        }
    }

    @Test fun gifPreparedForSharingRetainsMimeTypeAndBytes() {
        assumeTrue(Build.VERSION.SDK_INT >= 29)
        val url = asset("loop.gif", "share.jpg")
        val result = LinkedBlockingQueue<Uri>()
        ui { ImageUtil.download(context, url, false, true) { result.offer(it) } }
        val uri = result.poll(10, TimeUnit.SECONDS) ?: throw AssertionError("Missing prepared GIF")
        val resolver = context.contentResolver
        try {
            assertEquals("image/gif", resolver.getType(uri))
            val expected = File(Uri.parse(url).path!!).readBytes()
            assertArrayEquals(expected, resolver.openInputStream(uri)!!.use { it.readBytes() })
        } finally {
            resolver.delete(uri, null, null)
        }
    }

    @Test fun gifPausesOffscreenAndRestartsOnReturn() {
        val gifUrl = asset("loop.gif")
        val other = jpeg(File(context.cacheDir, "fixture-still.jpg"), 240)
        val scenario = gallery(PhotoViewBean(gifUrl, gifUrl, true, null, true), PhotoViewBean(other, false))
        try {
            val viewer = ui { top() as PhotoViewActivity }
            await("playing GIF") { animation(viewer)?.isRunning == true }
            val gif = ui { animation(viewer)!! }
            ui { viewer.mViewPager.setCurrentItem(1, false) }
            await("previous GIF stopped") { !gif.isRunning }
            ui { viewer.mViewPager.setCurrentItem(0, false) }
            await("GIF resumed") { animation(viewer)?.isRunning == true }
        } finally {
            scenario.close()
        }
    }

    private fun openVideos(two: Boolean = false, duplicate: Boolean = false): ActivityScenario<ThreadActivity> {
        val poster = jpeg(File(context.cacheDir, "fixture-poster.jpg"), 180)
        fun video(name: String): String {
            val url = asset("pattern.mp4", name)
            return """{"type":5,"src":"$poster","link":"$url","width":480,"height":180}"""
        }
        val videos = if (two) video("first.mp4") + "," + video("second.mp4") else video("only.mp4")
        api.richContent = videos + """,{"type":0,"text":"After video"}"""
        if (duplicate) api.secondPostContent = videos
        return ActivityScenario.launch(Intent(context, ThreadActivity::class.java).putExtra("tid", "1001"))
    }

    private fun play(thread: ThreadActivity, index: Int, rowIndex: Int = 0): VideoPlayerStandard {
        fun player(): VideoPlayerStandard? {
            val row = thread.recyclerView.findViewHolderForAdapterPosition(rowIndex)?.itemView ?: return null
            return row.findViewById<LinearLayout>(R.id.thread_list_item_content_content)
                    .getChildAt(index)?.findViewById<VideoPlayerStandard>(R.id.video_player)
        }
        await("video in first post") { player() != null }
        val selected = ui { player()!!.apply { startButton.performClick() } }
        await("video decoding") {
            selected.state == Jzvd.STATE_PLAYING && selected.currentPositionWhenPlaying > 0
        }
        return selected
    }

    @Test fun scrollingAwayStopsSecondVideoInOnePost() {
        val scenario = openVideos(true)
        try {
            val thread = ui { top() as ThreadActivity }
            val playing = play(thread, 1)
            ui { (thread.recyclerView.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(9, 0) }
            await("playing row detached") { !playing.isAttachedToWindow }
            await("offscreen playback released") { Jzvd.CURRENT_JZVD == null }
        } finally {
            scenario.close()
        }
    }

    @Test fun anotherRowWithSameUrlCanDetachWithoutStoppingCurrentPlayer() {
        val scenario = openVideos(duplicate = true)
        try {
            val thread = ui { top() as ThreadActivity }
            val playing = play(thread, 0, 1)
            val first = ui { thread.recyclerView.findViewHolderForAdapterPosition(0)!!.itemView }
            ui { (thread.recyclerView.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(1, -40) }
            await("first video detached") { !first.isAttachedToWindow }
            ui {
                assertSame(playing, Jzvd.CURRENT_JZVD)
                assertEquals(Jzvd.STATE_PLAYING, playing.state)
            }
        } finally {
            scenario.close()
        }
    }

    @Test fun fullScreenVideoReturnsToThreadAndStopsInBackground() {
        val scenario = openVideos()
        try {
            val thread = ui { top() as ThreadActivity }
            val video = play(thread, 0)
            ui { video.fullscreenButton.performClick() }
            await("fullscreen") { video.screen == Jzvd.SCREEN_FULLSCREEN && video.state == Jzvd.STATE_PLAYING }
            ui { thread.onBackPressed() }
            await("same thread playing inline") {
                top() === thread && video.screen == Jzvd.SCREEN_NORMAL && video.state == Jzvd.STATE_PLAYING
            }
            ui {
                val first = thread.recyclerView.findViewHolderForAdapterPosition(0)!!.itemView
                val body = first.findViewById<LinearLayout>(R.id.thread_list_item_content_content)
                assertEquals("After video", (body.getChildAt(1) as? TextView)?.text?.toString())
            }
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
            ui { assertNull(Jzvd.CURRENT_JZVD) }
        } finally {
            scenario.close()
        }
    }
}
