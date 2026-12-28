package com.huanchengfly.tieba.post.reading

import com.google.gson.JsonParseException
import com.google.gson.stream.MalformedJsonException
import com.huanchengfly.tieba.post.R
import com.huanchengfly.tieba.post.api.Error
import com.huanchengfly.tieba.post.api.models.CommonResponse
import com.huanchengfly.tieba.post.api.models.ForumPageBean
import com.huanchengfly.tieba.post.api.models.SubFloorListBean
import com.huanchengfly.tieba.post.api.models.ThreadContentBean
import com.huanchengfly.tieba.post.api.retrofit.exception.TiebaApiException
import com.huanchengfly.tieba.post.api.retrofit.exception.TiebaException
import com.huanchengfly.tieba.post.api.retrofit.exception.TiebaLocalException
import retrofit2.HttpException
import java.io.IOException

internal enum class ReadingFailure(val messageId: Int, val retry: Boolean = false) {
    MISSING_FORUM(R.string.reading_missing_forum),
    MISSING(R.string.reading_missing),
    MISSING_REPLY(R.string.reading_missing_reply),
    FORBIDDEN(R.string.reading_forbidden),
    LOGIN(R.string.reading_login),
    INVALID(R.string.reading_invalid, true),
    NETWORK(R.string.toast_network_error, true),
    OTHER(0, true)
}

private class MissingForum : IOException()

// Some responses indicate a nonexistent forum without setting error_code.
// Preserve explicit business errors even when a call bypasses the HTTP interceptor.
internal fun rejectedPage(data: Any?): Throwable? {
    fun error(code: String?, message: String?): Throwable? {
        if (code.isNullOrBlank() || code == "0") return null
        return TiebaApiException(CommonResponse(code.toIntOrNull(), message))
    }
    return when (data) {
        is ForumPageBean -> error(data.errorCode, data.errorMsg)
                ?: if (data.forum?.isExists == "0") MissingForum() else null
        is ThreadContentBean -> error(data.errorCode, data.errorMsg)
        is SubFloorListBean -> error(data.errorCode, data.errorMsg)
        else -> null
    }
}

internal fun readingFailure(error: Throwable?): ReadingFailure = when (error) {
    is MissingForum -> ReadingFailure.MISSING_FORUM
    is HttpException -> when (error.code()) {
        401 -> ReadingFailure.LOGIN
        403 -> ReadingFailure.FORBIDDEN
        404, 410 -> ReadingFailure.MISSING
        else -> ReadingFailure.NETWORK
    }
    is TiebaLocalException -> when (error.code) {
        Error.ERROR_NOT_LOGGED_IN, Error.ERROR_LOGGED_IN_EXPIRED -> ReadingFailure.LOGIN
        Error.ERROR_PARSE -> ReadingFailure.INVALID
        else -> ReadingFailure.OTHER
    }
    is TiebaException -> {
        val text = error.message.orEmpty()
        fun contains(vararg phrases: String) = phrases.any { text.contains(it) }
        when {
            contains("请先登录", "登录后", "需要登录", "尚未登录") -> ReadingFailure.LOGIN
            contains("无权", "没有权限", "禁止访问", "没有访问权限", "仅限吧友") -> ReadingFailure.FORBIDDEN
            contains("不存在", "已删除", "已被删除", "已被删", "找不到该帖", "找不到该贴") ->
                if (contains("回复", "楼层", "楼中楼", "回帖")) ReadingFailure.MISSING_REPLY
                else ReadingFailure.MISSING
            else -> ReadingFailure.OTHER
        }
    }
    is JsonParseException, is MalformedJsonException -> ReadingFailure.INVALID
    is IOException -> ReadingFailure.NETWORK
    else -> ReadingFailure.OTHER
}
