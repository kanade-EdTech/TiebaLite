package com.huanchengfly.tieba.post.reading

import com.google.gson.Gson
import com.huanchengfly.tieba.post.api.models.ForumPageBean
import com.huanchengfly.tieba.post.api.models.PicPageBean
import org.junit.Assert.*
import org.junit.Test

class PicturePageTest {
    private fun parse(json: String, index: Int? = null) =
            Gson().fromJson(json, PicPageBean::class.java).nextPictures("21", "a", index, 2, 1000)

    @Test fun forumSkipsInvalidThumbnailsAndKeepsGifWithOnlyLargeImage() {
        val thread = Gson().fromJson("""{"media":[null,{"type":3,"src_pic":" "},
            {"type":3,"big_pic":" big.jpg ","is_gif":1}]}""", ForumPageBean.ThreadBean::class.java)
        val photo = thread.media!!.single()
        assertEquals("big.jpg", photo.bigPic)
        assertEquals("1", photo.isGif)
    }

    @Test fun invalidPageCannotReplaceAlreadyVisibleImages() {
        for (json in listOf("{}", """{"error_code":4,"pic_list":[]}""",
                """{"forum":{"id":42},"pic_list":[]}""", """{"pic_list":[null,{},{"img":{}}]}""")) {
            assertNull(parse(json))
        }
        assertTrue(parse("""{"pic_list":[]}""")!!.finished)
    }

    @Test fun skipsBrokenAndOverlappingRowsWithoutMixingUpTheirMetadata() {
        val result = parse("""{"pic_amount":8,"pic_list":[
            {"overall_index":5,"img":{"original":{"id":"a","original_src":"a.jpg"}}},
            null,{"overall_index":6,"img":{}},
            {"overall_index":7,"img":{"medium":{"url":"b.jpg","height":"bad"}}},
            {"overall_index":7,"img":{"original":{"url":"repeat.jpg"}}},
            {"overall_index":8,"img":{"original":{"big_cdn_src":"c-small.jpg","original_src":"c.jpg","height":2200,"format":2}}}
        ]}""")!!
        assertEquals(5, result.anchor)
        assertEquals(listOf("b.jpg", "c.jpg"), result.photos.map { it.originUrl })
        assertEquals(listOf("7", "8"), result.photos.map { it.index })
        assertTrue(result.photos.last().isGif)
        assertFalse(result.photos.first().isLongPic)
        assertEquals(8, result.total)
        assertTrue(result.finished)
    }

    @Test fun firstPhotoIsKeptWhenServerDoesNotRepeatTheCursor() {
        val page = parse("""{"pic_amount":10,"pic_list":[
            {"overall_index":4,"img":{"original":{"url":"old.jpg"}}},
            {"overall_index":6,"img":{"original":{"original_src":"next.jpg"}}}
        ]}""", 5)!!
        assertEquals("next.jpg", page.photos.single().originUrl)
        assertFalse(page.finished)
    }

    @Test fun invalidTotalAndMissingIndexCannotTriggerAPagingLoop() {
        val result = parse("""{"pic_amount":"?","pic_list":[
            {"overall_index":2,"img":{"original":{"id":"a"}}},
            {"overall_index":"bad","img":{"screen":{"url":"local.jpg"}}}
        ]}""")!!
        assertEquals("local.jpg", result.photos.single().originUrl)
        assertNull(result.total)
        assertTrue(result.finished)
        val repeated = parse("""{"pic_amount":10,"pic_list":[
            {"overall_index":5,"img":{"original":{"id":"a","url":"a.jpg"}}}
        ]}""", 5)!!
        assertTrue(repeated.photos.isEmpty())
        assertTrue(repeated.finished)
    }
}
