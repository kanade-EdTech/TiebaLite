package com.huanchengfly.tieba.post.reading

import com.huanchengfly.tieba.post.api.models.ThreadContentBean.ContentBean
import com.huanchengfly.tieba.post.api.models.ThreadContentBean.PostListItemBean
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlin.math.roundToInt

object ReadingContent {
    private const val MAX_PREVIEW_RATIO = 3f

    @JvmStatic fun number(value: String?) = value?.toIntOrNull()?.coerceAtLeast(0) ?: 0

    @JvmStatic fun directVideo(link: String?): Boolean {
        val path = link?.toHttpUrlOrNull()?.encodedPath ?: return false
        return path.endsWith(".mp4", true) || path.endsWith(".m4v", true) ||
                path.endsWith(".webm", true) || path.endsWith(".m3u8", true)
    }

    @JvmStatic fun usable(item: ContentBean?): Boolean {
        return when (item?.type) {
            null, "" -> false
            "0", "1", "4", "9" -> !item.text.isNullOrEmpty()
            "2" -> !item.c.isNullOrBlank()
            "3" -> !item.src.isNullOrBlank() || !item.originSrc.isNullOrBlank() ||
                    !item.cdnSrc.isNullOrBlank() || !item.cdnSrcActive.isNullOrBlank() || !item.bigCdnSrc.isNullOrBlank()
            "5" -> !item.link.isNullOrBlank() || !item.text.isNullOrBlank() || !item.src.isNullOrBlank()
            "10" -> !item.voiceMD5.isNullOrBlank()
            "20" -> !item.src.isNullOrBlank()
            else -> true
        }
    }

    @JvmStatic fun readable(post: PostListItemBean?): Boolean =
            post != null && ReadingIds.valid(post.id) && number(post.floor) > 0 &&
                    post.content.orEmpty().any { usable(it) }

    private fun aspectRatio(item: ContentBean): Float {
        val size = item.bsize?.split(',')
        val w = (size?.getOrNull(0) ?: item.width)?.toFloatOrNull()
        val h = (size?.getOrNull(1) ?: item.height)?.toFloatOrNull()
        if (w == null || h == null || !w.isFinite() || !h.isFinite() || w <= 0 || h <= 0) {
            return 0.5625f
        }
        return h / w
    }

    fun isLongPicture(item: ContentBean): Boolean =
            item.isLongPic == "1" || aspectRatio(item) > MAX_PREVIEW_RATIO

    @JvmStatic fun mediaHeight(item: ContentBean, maxWidth: Int): Int {
        val ratio = aspectRatio(item)
        val preview = if (item.type == "3") ratio.coerceAtMost(MAX_PREVIEW_RATIO) else ratio
        return (maxWidth * preview).coerceIn(1f, 32768f).roundToInt()
    }
}
