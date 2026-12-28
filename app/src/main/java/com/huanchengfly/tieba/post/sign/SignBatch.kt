package com.huanchengfly.tieba.post.sign

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

enum class Phase(val label: String) {
    QUEUED("等待网络或系统调度"), RUNNING("正在签到"), WAITING("等待网络恢复或重试"),
    COMPLETE("签到完成"), PARTIAL("部分结果待处理"), CANCELLED("已取消"),
    LOGIN("请重新登录"), ERROR("获取签到信息失败"), EXPIRED("已跨日，请重新签到")
}

enum class State(val label: String) {
    PENDING("待签到"), SENDING("提交中"), SIGNED("签到成功"), ALREADY("已签到"),
    UNKNOWN("待确认"), FAILED("失败")
}

data class SignItem(val id: String, val name: String, var state: State, var reason: String = "")
data class ForumStatus(val id: String, val name: String, val signed: Boolean)
data class SignList(val forums: List<ForumStatus>, val incomplete: Boolean = false)
data class SignOutcome(val state: State, val reason: String = "", val stop: Phase? = null)

fun signDay(now: Date = Date()): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
    timeZone = TimeZone.getTimeZone("Asia/Shanghai")
}.format(now)

// Only this snapshot is persisted. Tokens and HTTP responses stay in the worker.
class SignBatch(val uid: String, val day: String, val token: String = UUID.randomUUID().toString()) {
    var phase = Phase.QUEUED
    var items = mutableListOf<SignItem>()
    var incomplete = false
    var readFailures = 0
    // Missing on older persisted batches whose WorkRequest may still require CONNECTED.
    var workerChecksNetwork = true
        private set
    val active get() = phase == Phase.QUEUED || phase == Phase.RUNNING || phase == Phase.WAITING
    val done get() = items.count { it.state != State.PENDING && it.state != State.SENDING }

    fun summary(): String {
        val counts = items.groupingBy { it.state }.eachCount()
        return "成功 ${counts[State.SIGNED] ?: 0} · 已签 ${counts[State.ALREADY] ?: 0} · " +
                "失败 ${counts[State.FAILED] ?: 0} · 待确认 ${counts[State.UNKNOWN] ?: 0}"
    }

    fun interrupt(why: Phase) {
        items.filter { it.state == State.SENDING }.forEach { it.state = State.UNKNOWN }
        phase = why
    }

    fun transportFailure(offline: Boolean) {
        if (!offline) readFailures++
        interrupt(if (readFailures <= 3) Phase.WAITING else Phase.ERROR)
    }

    fun restart(retryFailures: Boolean = true): SignBatch = SignBatch(uid, day).also { next ->
        next.incomplete = incomplete
        if (!retryFailures) next.readFailures = readFailures
        next.items = items.map { item ->
            when (item.state) {
                State.FAILED -> if (retryFailures) item.copy(state = State.PENDING, reason = "") else item.copy()
                State.SENDING -> item.copy(state = State.UNKNOWN)
                else -> item.copy()
            }
        }.toMutableList()
    }

    // Reconcile against the server before every run. Never retry a write with an unknown outcome.
    fun merge(list: SignList) {
        val previous = items.associateBy { it.id }
        val current = list.forums.associateBy { it.id }
        val signed = list.forums.filter { it.signed }.map { it.id }.toSet()
        incomplete = list.incomplete
        items = current.values.map { forum ->
            val old = previous[forum.id]
            when {
                old?.state == State.SIGNED -> old
                forum.id in signed -> SignItem(forum.id, forum.name, State.ALREADY)
                old?.state == State.SENDING -> old.copy(state = State.UNKNOWN)
                old != null -> old.copy(name = forum.name)
                else -> SignItem(forum.id, forum.name, State.PENDING)
            }
        }.toMutableList()
        for (missing in previous.values.filter { it.id !in current }) {
            incomplete = true
            items.add(if (missing.state == State.SENDING) missing.copy(state = State.UNKNOWN) else missing)
        }
    }

    fun run(list: SignList, save: () -> Unit, checkSession: () -> Unit,
            submit: (String) -> SignOutcome, pause: () -> Unit, verify: () -> SignList) {
        merge(list)
        phase = Phase.RUNNING
        save()
        val available = list.forums.map { it.id }.toSet()
        val pending = items.filter { it.state == State.PENDING && it.id in available }
        for ((index, item) in pending.withIndex()) {
            if (index > 0) pause()
            checkSession()
            item.state = State.SENDING
            save() // Write-ahead marker survives process death during the call.
            checkSession()
            val result = try {
                submit(item.name)
            } catch (offline: OfflineBeforeRequest) {
                item.state = State.PENDING
                throw offline
            }
            checkSession()
            item.state = result.state
            item.reason = result.reason
            if (result.stop != null) {
                phase = result.stop
                save()
                return
            }
            save()
        }
        if (items.any { it.state == State.UNKNOWN || it.state == State.FAILED }) {
            checkSession()
            val confirmed = verify().forums.filter { it.signed }.map { it.id }.toSet()
            items.filter { (it.state == State.UNKNOWN || it.state == State.FAILED) && it.id in confirmed }.forEach {
                it.state = State.ALREADY
                it.reason = ""
            }
        }
        phase = if (incomplete || items.any { it.state != State.ALREADY && it.state != State.SIGNED })
            Phase.PARTIAL else Phase.COMPLETE
        save()
    }
}
