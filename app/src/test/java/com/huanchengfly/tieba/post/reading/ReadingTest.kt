package com.huanchengfly.tieba.post.reading

import com.google.gson.Gson
import com.huanchengfly.tieba.post.api.models.*
import org.junit.Assert.*
import org.junit.Test

class ReadingTest {
    private val gson = Gson()

    @Test fun failedAppendRetriesSamePageAndStopsAtEnd() {
        repeat(3) {
            val pager = ReadingPager()
            val first = pager.begin(PageTarget(1))
            assertTrue(pager.commit(first, PageWindow(1, 3, true)))
            val second = pager.begin(pager.next()!!)
            assertNull(pager.next())
            assertTrue(pager.fail(second))
            assertEquals(1, pager.page?.number)
            val retry = pager.begin(pager.retry!!)
            assertEquals(2, retry.number)
            assertTrue(retry.append)
            assertFalse(pager.commit(second, PageWindow(2, 3, true)))
            assertTrue(pager.commit(retry, PageWindow(2, 3, true)))
            val last = pager.begin(pager.next()!!)
            assertEquals(3, last.number)
            assertTrue(pager.commit(last, PageWindow(3, 3, false)))
            assertNull(pager.next())
        }
    }

    @Test fun newSortRefreshAndDestroyInvalidateEvenIdenticalRequests() {
        val pager = ReadingPager()
        val old = pager.begin(PageTarget(1))
        val fresh = pager.begin(PageTarget(1))
        assertFalse(pager.fail(old))
        assertFalse(pager.commit(old, PageWindow(1, 2, true)))
        assertTrue(pager.commit(fresh, PageWindow(1, 2, true)))
        val pending = pager.begin(pager.next()!!)
        pager.clear()
        assertFalse(pager.commit(pending, PageWindow(2, 2, false)))
        assertNull(pager.next())
    }

    @Test fun forumPageRequiresMatchingNameAndPageButNotPageSizeOrCategories() {
        fun forum(f: String) = gson.fromJson("""{"forum":{"name":"python","id":"1"},$f}""", ForumPageBean::class.java)
        val response = forum(""""page":{"current_page":1,"page_size":"bad","has_more":0},"thread_list":[]""")
        assertEquals(PageWindow(1, 1, false), response.window("Python", PageTarget(1)))
        assertNull(response.window("android", PageTarget(1)))
        assertNull(response.window("python", PageTarget(2)))
        assertNull(forum(""""page":{},"thread_list":[]""").window("python", PageTarget(1)))
        assertNull(forum(""""error_code":4,"page":{"current_page":1},"thread_list":[]""").window("python", PageTarget(1)))
        assertNull(response.forum?.goodClassify.orEmpty().getOrNull(0))
    }

    @Test fun reversePidAndDeletedPost() {
        fun thread(posts: String) = gson.fromJson("""{"thread":{"id":"99"},"page":{"current_page":3,"total_page":3,"has_more":1},"post_list":$posts}""", ThreadContentBean::class.java)
        val bean = thread("""[{"id":81,"floor":61,"content":[{"type":0,"text":"test"}]}]""")
        assertNull(bean.window("100", PageTarget(3)))
        assertNull(bean.window("99", PageTarget(2)))
        assertNull(thread("[]").window("99", PageTarget(3)))
        val pager = ReadingPager()
        val request = pager.begin(PageTarget(1, reverse = true, locate = "81"))
        assertTrue(pager.commit(request, bean.window("99", request)!!))
        assertEquals(2, pager.next()?.number)
        assertFalse(bean.window("99", PageTarget(3))!!.more)
    }

    @Test fun floorRejectsWrongParentOrThreadAndAcceptsEmptyReplies() {
        val bean = gson.fromJson("""{"thread":{"id":"9"},"post":{"id":"51","floor":2},"page":{"current_page":1,"total_page":0},"subpost_list":[]}""", SubFloorListBean::class.java)
        assertNull(bean.window("8", "51", PageTarget(1)))
        assertNull(bean.window("9", "50", PageTarget(1)))
        assertEquals(PageWindow(1, 1, false), bean.window("9", "51", PageTarget(1)))
    }

    @Test fun changingCategoryRejectsMismatchedResponse() {
        val bean = gson.fromJson("""{"forum":{"name":"python","id":"1"},"page":{"current_page":1,"total_page":1,"cur_good_id":9},"thread_list":[]}""", ForumPageBean::class.java)
        assertNull(bean.window("python", PageTarget(1), "3"))
        assertEquals(PageWindow(1, 1, false), bean.window("python", PageTarget(1), "9"))
    }

    @Test fun filteredResultsMayReportZeroCategory() {
        val bean = gson.fromJson("""{"forum":{"name":"android","id":"2"},"page":{"current_page":1,"total_page":3,"has_more":1,"cur_good_id":0},"thread_list":[{"tid":123}]}""", ForumPageBean::class.java)
        assertEquals(PageWindow(1, 3, true), bean.window("android", PageTarget(1), "9"))
    }

    @Test fun multiPageFloorRetriesOnlyTheFailedRepliesAndStops() {
        fun floor(number: Int) = gson.fromJson("""{"thread":{"id":9},"post":{"id":51,"floor":2},"page":{"current_page":$number,"total_page":2},"subpost_list":[{"id":$number}]}""", SubFloorListBean::class.java)
        val pager = ReadingPager()
        val first = pager.begin(PageTarget(1))
        assertTrue(pager.commit(first, floor(1).window("9", "51", first)!!))
        val next = pager.begin(pager.next()!!)
        assertNull(floor(1).window("9", "51", next))
        assertTrue(pager.fail(next))
        val retry = pager.begin(pager.retry!!)
        assertEquals(2, retry.number)
        assertTrue(pager.commit(retry, floor(2).window("9", "51", retry)!!))
        assertNull(pager.next())
    }

    @Test fun stableIdsAndDeletedAnchor() {
        val seen = ReadingIds()
        assertTrue(seen.add("12000000001"))
        assertFalse(seen.add("12000000001"))
        assertFalse(seen.add(null))
        assertFalse(seen.add("bad"))
        assertEquals(1, anchorIndex(listOf("11", "22", "33"), "22", 0))
        assertEquals(1, anchorIndex(listOf("11", "33"), "22", 4))
        assertEquals(-1, anchorIndex(emptyList(), "22", 0))
    }
}
