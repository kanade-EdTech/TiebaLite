package com.huanchengfly.tieba.post.reading

import com.google.gson.Gson
import com.huanchengfly.tieba.post.api.models.ForumPageBean
import com.huanchengfly.tieba.post.api.models.PersonalizedBean
import com.huanchengfly.tieba.post.api.models.web.ForumBean
import org.junit.Assert.*
import org.junit.Test

class ReadingVideoTest {
    private val gson = Gson()

    @Test fun directLinksUseThePathNotTheQueryOrFragment() {
        assertTrue(ReadingContent.directVideo("https://example.org/clip.MP4?x=1#t=5"))
        assertTrue(ReadingContent.directVideo("http://example.org/video/list.m3u8"))
        assertTrue(ReadingContent.directVideo("https://example.org/file.webm"))
        assertFalse(ReadingContent.directVideo("https://example.org/watch?name=video.mp4"))
        assertFalse(ReadingContent.directVideo("https://example.org/#demo.mp4"))
        assertFalse(ReadingContent.directVideo("file:///storage/video.mp4"))
        assertFalse(ReadingContent.directVideo(null))
    }

    @Test fun malformedVideoDoesNotDiscardEitherThreadList() {
        for (value in listOf("[]", "true", "null", "{}", """{"video_url":[]}""",
                """{"video_url":"file:///data/clip.mp4","origin_video_url":42}""")) {
            val json = """{"thread_list":[{"title":"one","video_info":$value},{"title":"two"}]}"""
            val forum = gson.fromJson(json, ForumPageBean::class.java).threadList!!
            val feed = gson.fromJson(json, PersonalizedBean::class.java).threadList!!
            assertEquals(listOf("one", "two"), forum.map { it.title })
            assertEquals(listOf("one", "two"), feed.map { it.title })
            assertNull(forum.first().videoInfo)
            assertNull(feed.first().videoInfo)
        }
    }

    @Test fun brokenThumbnailAndPlaybackUrlAllowOriginalVideo() {
        val original = "https://example.org/play?file=3"
        val json = """{"video_info":{"video_url":false,"origin_video_url":" $original ","thumbnail_url":{}}}"""
        val videos = listOf(
                gson.fromJson(json, ForumPageBean.ThreadBean::class.java).videoInfo,
                gson.fromJson(json, PersonalizedBean.ThreadBean::class.java).videoInfo,
                gson.fromJson(json, ForumBean.FrsThreadBean::class.java).videoInfo)
        for (video in videos) {
            assertEquals(original, video!!.videoUrl)
            assertNull(video.thumbnailUrl)
        }
    }

    @Test fun validPlaybackAddressKeepsItsParametersAndTakesPriority() {
        val video = "https://example.org/clip?key=a%2Bb&variant=2"
        val original = "https://example.org/original.mp4"
        val json = """{"video_info":{"video_url":"$video","origin_video_url":"$original"}}"""
        val info = gson.fromJson(json, ForumPageBean.ThreadBean::class.java).videoInfo!!
        assertEquals(video, info.videoUrl)
        assertEquals(original, info.originVideoUrl)
    }
}
