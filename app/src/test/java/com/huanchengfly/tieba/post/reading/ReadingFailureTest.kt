package com.huanchengfly.tieba.post.reading

import com.google.gson.Gson
import com.google.gson.JsonSyntaxException
import com.google.gson.stream.MalformedJsonException
import com.huanchengfly.tieba.post.api.Error
import com.huanchengfly.tieba.post.api.models.CommonResponse
import com.huanchengfly.tieba.post.api.models.ForumPageBean
import com.huanchengfly.tieba.post.api.models.SubFloorListBean
import com.huanchengfly.tieba.post.api.models.ThreadContentBean
import com.huanchengfly.tieba.post.api.retrofit.exception.TiebaApiException
import com.huanchengfly.tieba.post.api.retrofit.exception.TiebaLocalException
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException

class ReadingFailureTest {
    private val gson = Gson()

    private fun http(status: Int) =
            readingFailure(HttpException(Response.error<Any>(status, "".toResponseBody())))

    private fun business(text: String?) =
            readingFailure(TiebaApiException(CommonResponse(123, text)))

    @Test fun httpAndLocalAuthenticationHaveDistinctFeedback() {
        assertEquals(ReadingFailure.LOGIN, http(401))
        assertEquals(ReadingFailure.FORBIDDEN, http(403))
        assertEquals(ReadingFailure.MISSING, http(404))
        assertEquals(ReadingFailure.MISSING, http(410))
        for (status in listOf(401, 403, 404, 410)) assertFalse(http(status).retry)
        for (code in listOf(Error.ERROR_NOT_LOGGED_IN, Error.ERROR_LOGGED_IN_EXPIRED)) {
            assertEquals(ReadingFailure.LOGIN, readingFailure(TiebaLocalException(code, "local")))
        }
    }

    @Test fun outagesAndUnknownErrorsRemainRetryable() {
        for (status in listOf(408, 429, 500, 503, 504)) assertTrue(http(status).retry)
        for (text in listOf(null, "未知错误", "服务维护中", "操作过于频繁", "暂时无法访问")) {
            assertTrue(business(text).retry)
        }
        assertTrue(readingFailure(null).retry)
        assertEquals(ReadingFailure.NETWORK, readingFailure(IOException("offline")))
    }

    @Test fun parserErrorsAreDifferentFromMissingContent() {
        for (error in listOf(JsonSyntaxException("bad"), MalformedJsonException("bad"),
                TiebaLocalException(Error.ERROR_PARSE, "bad"))) {
            val issue = readingFailure(error)
            assertEquals(ReadingFailure.INVALID, issue)
            assertTrue(issue.retry)
        }
    }

    @Test fun absentReplyAndDeletedThreadAreDifferent() {
        assertEquals(ReadingFailure.MISSING_REPLY, business("您查看的回复已被删除"))
        assertEquals(ReadingFailure.MISSING_REPLY, business("该楼层不存在"))
        assertEquals(ReadingFailure.MISSING, business("主题帖不存在"))
        assertEquals(ReadingFailure.MISSING, business("该贴子已被删除"))
        assertEquals(ReadingFailure.FORBIDDEN, business("没有权限查看该回复"))
        assertEquals(ReadingFailure.LOGIN, business("请先登录"))
    }

    @Test fun absentForumAndInvalidPageAreDifferent() {
        val absent = gson.fromJson("""{"error_code":0,"forum":{"is_exists":0}}""", ForumPageBean::class.java)
        assertEquals(ReadingFailure.MISSING_FORUM, readingFailure(rejectedPage(absent)))
        val invalid = gson.fromJson("""{"forum":{"is_exists":1},"thread_list":[]}""", ForumPageBean::class.java)
        assertNull(rejectedPage(invalid))
        assertNull(rejectedPage(null))
    }

    @Test fun nestedMessagePreservesAccessErrorForEachReadingEndpoint() {
        val json = """{"error_code":123,"error_msg":{"errmsg":"无权查看此内容"}}"""
        assertEquals("无权查看此内容", gson.fromJson(json, CommonResponse::class.java).errorMsg)
        for (type in listOf(ForumPageBean::class.java, ThreadContentBean::class.java, SubFloorListBean::class.java)) {
            val page = gson.fromJson(json, type)
            assertEquals(ReadingFailure.FORBIDDEN, readingFailure(rejectedPage(page)))
        }
    }

    @Test fun malformedMessageDoesNotHideTheStatusOrDiscardValidRows() {
        for (value in listOf("{}", "[]", """{"errmsg":null}""", """{"errmsg":{}}""")) {
            val response = gson.fromJson("""{"error_code":123,"error_msg":$value}""", CommonResponse::class.java)
            assertEquals(123, response.errorCode)
            assertNull(response.errorMsg)
            val page = gson.fromJson("""{"error_code":0,"error_msg":$value,"forum":{"id":3,"name":"demo"},
                "page":{"current_page":1,"total_page":1},"thread_list":[{"tid":1}]}""", ForumPageBean::class.java)
            assertEquals(PageWindow(1, 1, false), page.window("demo", PageTarget(1)))
        }
    }
}
