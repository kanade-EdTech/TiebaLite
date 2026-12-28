package com.huanchengfly.tieba.post.reading

import com.huanchengfly.tieba.post.api.models.PicPageBean
import com.huanchengfly.tieba.post.models.PhotoViewBean

internal data class PicturePage(val photos: List<PhotoViewBean>, val anchor: Int?,
                                val total: Int?, val finished: Boolean)

private fun String?.positive() = this?.toIntOrNull()?.takeIf { it > 0 }

private fun PicPageBean.ImgBean.versions() = listOfNotNull(original, screen, medium)

private fun PicPageBean.ImgInfoBean.source() =
        listOf(originalSrc, url, bigCdnSrc, waterUrl).firstOrNull { !it.isNullOrBlank() }

private fun PicPageBean.PicBean.matches(cursor: String): Boolean =
        img?.versions().orEmpty().any {
            it.id == cursor || it.source()?.substringBefore('?')?.substringAfterLast('/')?.removeSuffix(".jpg") == cursor
        }

// An initial window opened from a later post page can start well past picture #1.
// Only trust a remote offset once its cursor has been identified.
internal fun PicPageBean.nextPictures(forumId: String, cursor: String, knownIndex: Int?,
                                     localCount: Int, screenHeight: Int): PicturePage? {
    if (errorCode != null && errorCode != "0" || forum?.id?.let { it != forumId } == true) return null
    val rows = picList ?: return null
    val first = rows.firstOrNull { it != null }
    val overlaps = first?.matches(cursor) == true &&
            (knownIndex == null || first.overAllIndex.positive() == knownIndex)
    val anchor = knownIndex ?: first?.takeIf { overlaps }?.overAllIndex.positive()?.takeIf { it >= localCount }
    var lastIndex = anchor ?: localCount
    var missingIndex = false
    var recognized = rows.isEmpty() || overlaps
    val photos = mutableListOf<PhotoViewBean>()
    for (row in rows) {
        if (row == null || overlaps && row === first) continue
        val image = row.img?.versions()?.firstOrNull { it.source() != null } ?: continue
        val original = image.source() ?: continue
        val index = row.overAllIndex.positive()
        recognized = true
        if (index != null && index <= lastIndex) continue
        if (index == null) missingIndex = true else lastIndex = index
        val preview = image.bigCdnSrc?.takeIf { it.isNotBlank() } ?: original
        val gif = image.format == "2"
        photos.add(PhotoViewBean(preview, original,
                !gif && screenHeight > 0 && ReadingContent.number(image.height) > screenHeight,
                index?.toString(), gif))
    }
    if (!recognized) return null
    val total = picAmount.positive()?.takeIf { it >= lastIndex && it >= localCount + photos.size }
    return PicturePage(photos, anchor, total, photos.isEmpty() || missingIndex || lastIndex == total)
}
