package com.huanchengfly.tieba.post.api.models

import com.google.gson.Gson
import com.huanchengfly.tieba.post.api.caster.ForumBeanCaster
import com.huanchengfly.tieba.post.api.models.ForumTeam.Status
import com.huanchengfly.tieba.post.api.models.web.ForumBean
import com.huanchengfly.tieba.post.api.retrofit.RetrofitTiebaApi
import okhttp3.FormBody
import org.junit.Assert.*
import org.junit.Test

class ForumTeamTest {
    private val gson = Gson()
    private val assistant = """{"forum_id":"42","user_id":"12345678901","role_name":"assist","name_show":"同名"}"""
    private val group = """{"role_name":"小吧主","role_info":[$assistant]}"""
    private val manager = """{"role_name":"吧主","role_info":[{"forum_id":42,"user_id":12,"role_name":"manager"}]}"""

    private fun parse(json: String) = gson.fromJson(json, ForumTeam::class.java).assistantsFor("42")
    private fun roster(groups: String, count: Int) = parse(
            """{"error_code":"0","is_private_forum":"0","bawu_team_info":{"total_num":"$count","bawu_team_list":[$groups]}}""")

    @Test fun selectsAssistantsOnlyAndKeepsDistinctAccountsWithSameName() {
        val helper = """{"role_name":"吧主助手","role_info":[{"forum_id":42,"role_name":"forum_helper"}]}"""
        val other = group.replace("12345678901", "34")
        val result = roster("$manager,$helper,$group,$group,$other", 5)
        assertEquals(Status.COMPLETE, result.status)
        assertEquals(listOf("12345678901", "34"), result.assistants.map { it.uid })
        assertEquals(listOf("同名", "同名"), result.assistants.map { it.name })
    }

    @Test fun fallsBackToUsernameOrUid() {
        val fallback = group.replace("name_show", "user_name")
        assertEquals("同名", roster(fallback, 1).assistants.single().name)
        assertEquals("12345678901", roster(group.replace("同名", " "), 1).assistants.single().name)
    }

    @Test fun onlyCompleteResponseConfirmsNoAssistants() {
        assertEquals(Status.COMPLETE, roster("", 0).status)
        assertTrue(roster(manager, 1).assistants.isEmpty())
        assertEquals(Status.COMPLETE, roster(manager, 1).status)
        assertEquals(Status.UNAVAILABLE, roster(manager, 2).status)
        assertEquals(Status.UNAVAILABLE, parse("""{"error_code":0}""").status)
        assertEquals(Status.UNAVAILABLE, parse("""{"error_code":1}""").status)
        assertEquals(Status.RESTRICTED, parse("""{"is_private_forum":"1"}""").status)
    }

    @Test fun partialRosterRetainsOnlyVerifiedPeople() {
        val result = roster("$group,null", 3)
        assertEquals(Status.PARTIAL, result.status)
        assertEquals(1, result.assistants.size)
        assertEquals(Status.PARTIAL, roster(group, 2).status)
    }

    @Test fun rejectsMismatchedForumAndPlaceholderForumZero() {
        for (id in listOf("0", "43")) {
            val result = roster(group + "," + manager.replace("42", id), 2)
            assertEquals(Status.UNAVAILABLE, result.status)
            assertTrue(result.assistants.isEmpty())
        }
    }

    @Test fun unknownOrConflictingRoleAndBadUidAreNotEmptyRosters() {
        for (bad in listOf(group.replace("小吧主", "吧主"), group.replace("assist", "manager"),
                group.replace("role_name", "missing"), group.replace("12345678901", "0"))) {
            assertEquals(Status.UNAVAILABLE, roster(bad, 1).status)
        }
    }

    @Test fun requestIsAnonymousAndUsesForumId() {
        val request = RetrofitTiebaApi.forumTeam("42").request()
        assertEquals("https://tiebac.baidu.com/c/f/forum/getBawuInfo", request.url.toString())
        assertNull(request.header("Cookie"))
        val form = request.body as FormBody
        assertEquals(listOf("_client_type", "_client_version", "forum_id", "sign"),
                (0 until form.size).map { form.name(it) })
        assertEquals("42", form.value(2))
        assertTrue(form.value(3).isNotBlank())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidForumIdBeforeRequest() {
        RetrofitTiebaApi.forumTeam("0")
    }

    @Test fun infoTabDoesNotDependOnThreadsOrOptionalAttrs() {
        val info = gson.fromJson("""{"no":0,"data":{"frs_data":{"forum":{"id":"42","name":"示例"}}}}""",
                ForumBean::class.java)
        assertEquals("42", ForumBeanCaster().castInfo(info).forum?.id)
        assertNull(ForumBeanCaster().castInfo(null))
    }
}
