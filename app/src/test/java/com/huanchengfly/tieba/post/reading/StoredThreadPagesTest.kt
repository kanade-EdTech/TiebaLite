package com.huanchengfly.tieba.post.reading

import com.google.gson.Gson
import com.huanchengfly.tieba.post.api.models.ThreadStoreBean
import org.junit.Assert.*
import org.junit.Test

class StoredThreadPagesTest {
    private fun parse(json: String) = Gson().fromJson(json, ThreadStoreBean::class.java)

    @Test fun errorsAndMissingPayloadDoNotEndPagination() {
        for (json in listOf("{}", """{"error_code":1,"store_thread":[]}""",
                """{"error":{"errno":2},"store_thread":[]}""",
                """{"store_thread":[null,{},{"thread_id":0}]}""")) {
            assertNull(parse(json).rows(hashSetOf()))
        }
        assertEquals(emptyList<Any>(), parse("""{"error_code":0,"store_thread":[]}""").rows(hashSetOf()))
    }

    @Test fun handlesNullRowsDeletedAuthorsAndOverlappingOffsets() {
        val rows = parse("""{"store_thread":[{"thread_id":1},null,
            {"thread_id":2,"is_deleted":1},{"thread_id":2},{"thread_id":3,"mark_pid":17}]}""")
                .rows(hashSetOf("1"))!!
        assertEquals(listOf("2", "3"), rows.map { it.threadId })
        assertNull(rows.first().author)
        assertEquals("17", rows.last().markPid)
    }
}
