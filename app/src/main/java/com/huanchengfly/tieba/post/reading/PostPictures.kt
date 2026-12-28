package com.huanchengfly.tieba.post.reading

import android.content.Context
import com.huanchengfly.tieba.post.R
import com.huanchengfly.tieba.post.activities.PhotoViewActivity
import com.huanchengfly.tieba.post.api.models.ThreadContentBean
import com.huanchengfly.tieba.post.api.models.ThreadContentBean.ContentBean
import com.huanchengfly.tieba.post.models.PhotoViewBean
import com.huanchengfly.tieba.post.utils.ImageUtil
import com.huanchengfly.tieba.post.widgets.MarkedImageView
import java.util.IdentityHashMap

/** One entry per content block, even when multiple blocks share the same URL. */
internal class PostPictures(private val context: Context) {
    private val items = mutableListOf<PhotoViewBean>()
    private val positions = IdentityHashMap<ContentBean, Int>()

    fun addPosts(posts: List<ThreadContentBean.PostListItemBean>) {
        // The picture endpoint paginates in ascending floor order, even in a reversed thread.
        posts.sortedBy { ReadingContent.number(it.floor) }.forEach { add(it.content) }
    }

    fun add(content: List<ContentBean?>?) {
        for (block in content.orEmpty()) {
            if (block?.type != "3") continue
            val original = sequenceOf(block.originSrc, block.bigCdnSrc, block.cdnSrcActive, block.cdnSrc, block.src)
                    .firstOrNull { !it.isNullOrBlank() } ?: continue
            val preview = ImageUtil.getUrl(context, true, original, block.bigCdnSrc, block.cdnSrcActive, block.cdnSrc)
                    ?.takeUnless { it.isBlank() } ?: original
            positions[block] = items.size
            items.add(PhotoViewBean(preview, original, ReadingContent.isLongPicture(block), null, block.isGif == "1"))
        }
    }

    fun bind(view: MarkedImageView, block: ContentBean, thread: ThreadContentBean?, seeLz: Boolean): Boolean {
        val position = positions[block] ?: return false
        val photo = items[position]
        val label = when {
            photo.isGif -> "GIF"
            photo.isLongPic -> context.getString(R.string.reading_long_picture)
            else -> null
        }
        view.setMarkText(label)
        view.setMarkVisible(label != null)
        view.contentDescription = label
        ImageUtil.load(view, ImageUtil.LOAD_TYPE_SMALL_PIC, photo.url)
        val forum = thread?.forum
        val tid = thread?.thread?.id ?: thread?.thread?.threadId
        if (forum?.name.isNullOrBlank() || !ReadingIds.valid(forum?.id) || !ReadingIds.valid(tid)) {
            ImageUtil.initImageView(view, items, position)
        } else {
            ImageUtil.initImageView(view, items, position, forum?.name, forum?.id, tid, seeLz,
                    PhotoViewActivity.OBJ_TYPE_THREAD_PAGE)
        }
        return true
    }
}
