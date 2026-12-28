package com.huanchengfly.tieba.post.api.models

import com.google.gson.annotations.SerializedName

/** Public getBawuInfo form response. total_num counts all roles, not just assistants. */
class ForumTeam {
    @SerializedName("error_code") private val errorCode: String? = null
    @SerializedName("is_private_forum") private val privateForum: String? = null
    @SerializedName("bawu_team_info") private val team: Team? = null

    private class Team {
        @SerializedName("total_num") val total: String? = null
        @SerializedName("bawu_team_list") val groups: List<Group?>? = null
    }

    private class Group {
        @SerializedName("role_name") val title: String? = null
        @SerializedName("role_info") val members: List<Member?>? = null
    }

    private class Member {
        @SerializedName("forum_id") val forumId: String? = null
        @SerializedName("user_id") val uid: String? = null
        @SerializedName("role_name") val role: String? = null
        @SerializedName("name_show") val displayName: String? = null
        @SerializedName("user_name") val username: String? = null
    }

    class Assistant(val uid: String, val name: String)
    enum class Status { COMPLETE, PARTIAL, UNAVAILABLE, RESTRICTED }
    class Roster(val status: Status, val assistants: List<Assistant> = emptyList())

    fun assistantsFor(forumId: String): Roster {
        if (privateForum == "1") return Roster(Status.RESTRICTED)
        val unavailable = Roster(Status.UNAVAILABLE)
        if (errorCode != "0" || !validId(forumId)) return unavailable
        val groups = team?.groups ?: return unavailable
        val expected = team.total?.toIntOrNull()
        val assistants = linkedMapOf<String, Assistant>()
        var seen = 0
        var complete = true
        for (group in groups) {
            val members = group?.members
            if (members == null || group.title.isNullOrBlank()) {
                complete = false
                continue
            }
            for (member in members) {
                if (member == null || member.role.isNullOrBlank()) {
                    complete = false
                    continue
                }
                // The endpoint can return a placeholder team for forum 0 on invalid requests.
                if (member.forumId != forumId) return unavailable
                seen++
                if ((group.title == "小吧主") != (member.role == "assist")) {
                    complete = false
                    continue
                }
                if (member.role != "assist") continue
                val uid = member.uid
                if (uid == null || !validId(uid)) {
                    complete = false
                    continue
                }
                val name = member.displayName?.trim().takeUnless { it.isNullOrEmpty() }
                        ?: member.username?.trim().takeUnless { it.isNullOrEmpty() } ?: uid
                if (uid !in assistants) assistants[uid] = Assistant(uid, name)
            }
        }
        if (expected != seen) complete = false
        if (!complete && assistants.isEmpty()) return unavailable
        return Roster(if (complete) Status.COMPLETE else Status.PARTIAL, assistants.values.toList())
    }

    companion object {
        @JvmStatic
        fun validId(id: String?): Boolean = id != null && id.toLongOrNull()?.let {
            it > 0 && it.toString() == id
        } == true
    }
}
