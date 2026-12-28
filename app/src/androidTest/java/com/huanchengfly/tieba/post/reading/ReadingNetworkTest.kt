package com.huanchengfly.tieba.post.reading

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaPlayer
import android.net.Uri
import android.os.AsyncTask
import android.os.Build
import android.os.SystemClock
import android.provider.MediaStore
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cn.jzvd.JZMediaSystem
import cn.jzvd.Jzvd
import com.huanchengfly.tieba.post.activities.ThreadActivity
import com.huanchengfly.tieba.post.api.TiebaApi
import com.huanchengfly.tieba.post.utils.AccountUtil
import com.huanchengfly.tieba.post.utils.ImageUtil
import com.huanchengfly.tieba.post.widgets.VideoPlayerStandard
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class ReadingNetworkTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val api = ReadingFixtures()
    private val wifiPrompt = Jzvd.WIFI_TIP_DIALOG_SHOWED
    private lateinit var server: LocalMediaServer
    private val fileStem = "network-fixture-${System.nanoTime()}"

    @Before fun setup() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("readingFixtures") == "true")
        assumeTrue(AccountUtil.getLoginInfo(context) == null)
        server = LocalMediaServer()
        TiebaApi.testInstance = api
        Jzvd.WIFI_TIP_DIALOG_SHOWED = true
    }

    @After fun teardown() {
        if (!::server.isInitialized) return
        server.close()
        TiebaApi.testInstance = null
        Jzvd.WIFI_TIP_DIALOG_SHOWED = wifiPrompt
    }

    private fun png(): ByteArray {
        val image = Bitmap.createBitmap(128, 64, Bitmap.Config.ARGB_8888)
        try {
            return ByteArrayOutputStream().use {
                image.compress(Bitmap.CompressFormat.PNG, 100, it)
                it.toByteArray()
            }
        } finally {
            image.recycle()
        }
    }

    private fun video(poster: Boolean = true, test: (VideoPlayerStandard) -> Unit) {
        val source = InstrumentationRegistry.getInstrumentation().context.assets
        server.content = source.open("playback/pattern.mp4").use { it.readBytes() }
        val file = File(context.cacheDir, "network-poster.png").apply { writeBytes(png()) }
        val preview = if (poster) ""","src":"${Uri.fromFile(file)}","width":480,"height":270""" else ""
        api.richContent = """{"type":5,"link":"${server.url}/$fileStem.mp4?source=fixture"$preview}"""
        val scenario = ActivityScenario.launch<ThreadActivity>(
                Intent(context, ThreadActivity::class.java).putExtra("tid", "1001"))
        try {
            val id = context.resources.getIdentifier("video_player", "id", context.packageName)
            await("thread in foreground") { top() is ThreadActivity }
            val thread = ui { top() as ThreadActivity }
            await("inline player") { thread.findViewById(id) is VideoPlayerStandard }
            val player = ui { thread.findViewById(id) as VideoPlayerStandard }
            ui { player.startButton.performClick() }
            await("HTTP video request") { server.requests.get() > 0 }
            test(player)
        } finally {
            server.unblock.countDown()
            scenario.close()
        }
    }

    private fun awaitPlaying(player: VideoPlayerStandard) {
        await("network decoder playback") {
            player.state == Jzvd.STATE_PLAYING && player.currentPositionWhenPlaying > 0
        }
    }

    private fun awaitRetry(player: VideoPlayerStandard, started: Long = SystemClock.elapsedRealtime()) {
        // The app times out after 12 s. Allow time for the main thread to render the retry UI.
        while (SystemClock.elapsedRealtime() - started < 16000 && !ui { player.mRetryBtn.isShown }) {
            SystemClock.sleep(100)
        }
        ui {
            assertTrue("stalled playback needs a visible retry", player.mRetryBtn.isShown)
            assertEquals(Jzvd.STATE_ERROR, player.state)
        }
    }

    @Test fun directVideoWithoutPosterPlaysInline() = video(poster = false) { awaitPlaying(it) }

    @Test fun duplicateBufferEventsDoNotLosePlaybackState() = video { player ->
        awaitPlaying(player)
        ui {
            player.onInfo(MediaPlayer.MEDIA_INFO_BUFFERING_START, 0)
            player.onInfo(MediaPlayer.MEDIA_INFO_BUFFERING_START, 0)
            player.onInfo(MediaPlayer.MEDIA_INFO_BUFFERING_END, 0)
            assertEquals(Jzvd.STATE_PLAYING, player.state)
            player.startButton.performClick()
            assertEquals(Jzvd.STATE_PAUSE, player.state)
            player.onInfo(MediaPlayer.MEDIA_INFO_BUFFERING_START, 0)
            player.onInfo(MediaPlayer.MEDIA_INFO_BUFFERING_END, 0)
            assertEquals(Jzvd.STATE_PAUSE, player.state)
        }
    }

    @Test fun unavailableVideoRecoversOnManualRetry() {
        server.mode = LocalMediaServer.Mode.UNAVAILABLE
        video { player ->
            awaitRetry(player)
            val previous = server.requests.get()
            server.mode = LocalMediaServer.Mode.OK
            ui { player.mRetryBtn.performClick() }
            awaitPlaying(player)
            assertTrue(server.requests.get() > previous)
        }
    }

    @Test fun stalledPreparationOffersRetryAndLateErrorIsIgnored() {
        server.mode = LocalMediaServer.Mode.HANG
        video { player ->
            val oldPlayer = ui { (player.mediaInterface as JZMediaSystem).mediaPlayer }
            assertNotNull(oldPlayer)
            awaitRetry(player)
            ui {
                server.mode = LocalMediaServer.Mode.OK
                player.mRetryBtn.performClick()
            }
            awaitPlaying(player)
            server.unblock.countDown()
            val position = ui {
                // The platform may discard a delayed response when release() cancels the socket.
                val media = player.mediaInterface as JZMediaSystem
                assertNotSame(oldPlayer, media.mediaPlayer)
                media.onError(oldPlayer, MediaPlayer.MEDIA_ERROR_UNKNOWN, MediaPlayer.MEDIA_ERROR_IO)
                player.currentPositionWhenPlaying
            }
            await("old 503 cannot stop new playback") {
                player.state == Jzvd.STATE_PLAYING && player.currentPositionWhenPlaying > position + 300
            }
        }
    }

    @Test fun repeatedBufferingDoesNotPostponeRetryForever() = video { player ->
        awaitPlaying(player)
        val started = SystemClock.elapsedRealtime()
        ui {
            // Suspend only the decoder to simulate a stall without a user pause.
            player.mediaInterface.pause()
            player.onInfo(MediaPlayer.MEDIA_INFO_BUFFERING_START, 0)
        }
        SystemClock.sleep(5500)
        ui { player.onInfo(MediaPlayer.MEDIA_INFO_BUFFERING_START, 0) }
        awaitRetry(player, started)
        ui { player.mRetryBtn.performClick() }
        awaitPlaying(player)
    }

    private val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI

    private fun saved(): List<Uri> {
        val rows = mutableListOf<Uri>()
        context.contentResolver.query(collection, arrayOf(MediaStore.Images.Media._ID),
                MediaStore.Images.Media.DISPLAY_NAME + " LIKE ?", arrayOf("$fileStem%"), null)!!.use {
            while (it.moveToNext()) rows.add(ContentUris.withAppendedId(collection, it.getLong(0)))
        }
        return rows
    }

    private fun save() {
        val finished = CountDownLatch(1)
        ui {
            ImageUtil.download(context, "${server.url}/$fileStem.jpg", false)
            AsyncTask.SERIAL_EXECUTOR.execute { finished.countDown() }
        }
        assertTrue(finished.await(20, TimeUnit.SECONDS))
        assertTrue(server.requests.get() > 0)
    }

    private fun withAlbum(test: () -> Unit) {
        assumeTrue(Build.VERSION.SDK_INT >= 29)
        assertTrue(saved().isEmpty())
        try {
            test()
        } finally {
            saved().forEach { context.contentResolver.delete(it, null, null) }
        }
    }

    @Test fun invalidDownloadIsNotPublishedAndSameUrlCanBeRetried() = withAlbum {
        server.mime = "text/html"
        server.content = "<html>try later</html>".toByteArray()
        save()
        assertTrue("error response saved as a picture", saved().isEmpty())
        assertEquals("one attempt per save", 1, server.requests.get())
        server.mime = "image/png"
        server.content = png()
        save()
        val uri = saved().single()
        assertEquals("image/png", context.contentResolver.getType(uri))
        assertArrayEquals(server.content, context.contentResolver.openInputStream(uri)!!.use { it.readBytes() })
    }

    @Test fun interruptedDownloadLeavesNoAlbumEntry() = withAlbum {
        server.mime = "image/png"
        server.content = png()
        server.mode = LocalMediaServer.Mode.DISCONNECT
        save()
        assertTrue(saved().isEmpty())
        server.mode = LocalMediaServer.Mode.OK
        save()
        val uri = saved().single()
        assertArrayEquals(server.content, context.contentResolver.openInputStream(uri)!!.use { it.readBytes() })
    }
}
