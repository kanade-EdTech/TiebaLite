package com.huanchengfly.tieba.post.reading

import com.google.gson.Gson
import com.huanchengfly.tieba.post.api.interceptors.SortAndSignInterceptor
import com.huanchengfly.tieba.post.api.models.ThreadContentBean
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Timeout
import org.junit.Assert.*
import org.junit.Test
import retrofit2.Call
import retrofit2.Callback
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException

class ReadingRequestTest {
    private class DeferredCall : Call<Int> {
        private var listener: Callback<Int>? = null
        private var cancelled = false
        override fun cancel() { cancelled = true }
        override fun isCanceled() = cancelled
        override fun isExecuted() = listener != null
        override fun enqueue(callback: Callback<Int>) {
            check(!isExecuted)
            listener = callback
        }
        override fun clone() = DeferredCall()
        override fun request() = Request.Builder().url("https://example.invalid/").build()
        override fun timeout() = Timeout.NONE
        override fun execute(): Response<Int> = error("Only asynchronous use is expected")
        fun answer(value: Int?) = listener!!.onResponse(this, Response.success(value))
        fun offline() = listener!!.onFailure(this, IOException("offline"))
        fun forbidden() = listener!!.onResponse(this, Response.error(403, "".toResponseBody()))
    }

    private class Preloads : ReadingPreloads {
        val destroyed = mutableListOf<Int>()
        var ready: (Any?) -> Unit = {}
        var deadline: (() -> Unit)? = null
        override fun timeout(fallback: () -> Unit): () -> Unit {
            deadline = fallback
            return { deadline = null }
        }
        @Suppress("UNCHECKED_CAST")
        override fun <T> listen(id: Int, deliver: (T?) -> Unit): Boolean {
            ready = { deliver(it as T?) }
            return id > 0
        }
        override fun destroy(id: Int) { destroyed.add(id) }
    }

    private val cache = Preloads()
    private val pager = ReadingPager(cache)
    private val pages = mutableListOf<Int>()
    private val errors = mutableListOf<Throwable?>()

    private fun load(target: PageTarget, preload: Int? = null): DeferredCall {
        val call = DeferredCall()
        pager.load(target, call, preload, inspect = {
            if (it == target.number) PageWindow(it, 3, it < 3) else null
        }, success = { value, _ -> pages.add(value) }, failure = { errors.add(it) })
        return call
    }

    @Test fun missingNullWrongAndValidPreloads() {
        val missing = load(PageTarget(1), 0)
        assertTrue(missing.isExecuted)
        missing.answer(1)
        val empty = load(pager.next()!!, 1)
        cache.ready(null)
        assertTrue(empty.isExecuted)
        empty.answer(2)
        val wrong = load(pager.next()!!, 2)
        cache.ready(1)
        assertTrue(wrong.isExecuted)
        wrong.answer(3)
        val hit = load(PageTarget(1), 3)
        cache.ready(1)
        assertFalse(hit.isExecuted)
        assertEquals(listOf(1, 2, 3, 1), pages)
        assertEquals(listOf(0, 1, 2, 3), cache.destroyed)
        assertTrue(errors.isEmpty())
    }

    @Test fun lateNetworkAndPreloadCannotOverwriteOrStopNewRefresh() {
        val slow = load(PageTarget(1))
        val cached = load(PageTarget(1), 2)
        val fresh = load(PageTarget(1))
        assertTrue(slow.isCanceled)
        slow.answer(1)
        cache.ready(null)
        assertFalse(cached.isExecuted)
        assertTrue(pager.loading)
        fresh.answer(1)
        val pending = load(pager.next()!!)
        pager.clear()
        assertTrue(pending.isCanceled)
        pending.answer(2)
        assertEquals(listOf(1), pages)
        assertTrue(errors.isEmpty())
        assertNull(pager.page)
    }

    @Test fun silentPreloadFallsBackOnceAndLateHitCannotWin() {
        val call = load(PageTarget(1), 10)
        assertFalse(call.isExecuted)
        val timeout = cache.deadline!!
        timeout()
        assertTrue(call.isExecuted)
        assertNull(cache.deadline)
        cache.ready(1)
        timeout()
        assertTrue(pager.loading)
        assertTrue(pages.isEmpty())
        call.answer(1)
        assertEquals(listOf(1), pages)
        assertEquals(listOf(10), cache.destroyed)
    }

    @Test fun hitAndViewDestructionRemovePreloadTimeout() {
        val hit = load(PageTarget(1), 10)
        cache.ready(1)
        assertNull(cache.deadline)
        assertFalse(hit.isExecuted)
        val gone = load(pager.next()!!, 11)
        val timeout = cache.deadline!!
        pager.clear()
        assertNull(cache.deadline)
        timeout()
        cache.ready(2)
        assertFalse(gone.isExecuted)
        assertEquals(listOf(1), pages)
        assertEquals(listOf(10, 11), cache.destroyed)
    }

    @Test fun networkFailureEmptyWrongPageAndHttpFailureRetryWithoutSkipping() {
        load(PageTarget(1)).answer(1)
        load(pager.next()!!).offline()
        load(pager.retry!!).answer(null)
        load(pager.retry!!).answer(3)
        load(pager.retry!!).forbidden()
        assertEquals(1, pager.page?.number)
        assertFalse(pager.loading)
        assertNull(pager.next())
        assertEquals(4, errors.size)
        assertEquals(403, (errors.last() as HttpException).code())
        load(pager.retry!!).answer(2)
        load(pager.next()!!).answer(3)
        assertEquals(listOf(1, 2, 3), pages)
        assertNull(pager.next())
    }

    @Test fun invalidMediaAndMissingContentAreSafe() {
        fun image(size: String) = Gson().fromJson("""{"type":3,"bsize":"$size","src":"broken"}""",
                ThreadContentBean.ContentBean::class.java)
        for (size in listOf("", "x", "NaN,1", "0,300", "12,-5", "1,Infinity")) {
            assertEquals(180, ReadingContent.mediaHeight(image(size), 320))
        }
        assertEquals(640, ReadingContent.mediaHeight(image("100,200"), 320))
        assertEquals(960, ReadingContent.mediaHeight(image("480,16000"), 320))
        assertTrue(ReadingContent.isLongPicture(image("480,16000")))
        assertFalse(ReadingContent.isLongPicture(image("100,200")))
        assertFalse(ReadingContent.isLongPicture(image("0,16000")))
        assertFalse(ReadingContent.usable(null))
        val empty = Gson().fromJson("""{"floor":1,"id":5,"content":[null,{},{"type":0}]}""",
                ThreadContentBean.PostListItemBean::class.java)
        assertFalse(ReadingContent.readable(empty))
    }

    @Test fun onlyPublicHttpsReadingPathsGetAnAnonymousSignature() {
        val client = OkHttpClient.Builder()
                .addInterceptor(SortAndSignInterceptor("test"))
                .addInterceptor(object : okhttp3.Interceptor {
                    override fun intercept(chain: okhttp3.Interceptor.Chain) = okhttp3.Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                            .code(200).message("fixture").body("".toResponseBody()).build()
                }).build()
        fun fields(url: String): List<String> {
            val request = Request.Builder().url(url).post(FormBody.Builder().add("pn","1").build()).build()
            client.newCall(request).execute().use {
                val body = it.request.body as FormBody
                return (0 until body.size).map { i -> body.name(i) }
            }
        }
        for (path in listOf("frs/page", "pb/page", "pb/floor", "pb/picpage")) {
            assertEquals(listOf("pn", "sign"), fields("https://tiebac.baidu.com/c/f/$path"))
        }
        assertEquals(listOf("pn"), fields("https://example.invalid/c/f/pb/page"))
        assertEquals(listOf("pn"), fields("https://tiebac.baidu.com/c/c/forum/sign"))
    }
}
