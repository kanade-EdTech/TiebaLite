package com.huanchengfly.tieba.post.sign

import com.google.gson.Gson
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.util.Date

class SignBatchTest {
    private val today = "2026-12-18"
    private val batch = SignBatch("101", today)
    private val one = ForumStatus("1", "甲", false)
    private val two = ForumStatus("2", "乙", false)
    private val three = ForumStatus("3", "丙", true)
    private val list = SignList(listOf(one, two, three))
    private val calls = mutableListOf<String>()
    private val success = SignOutcome(State.SIGNED)
    private var checkpoint = ""
    private val gson = Gson()

    private fun runBatch(job: SignBatch = batch, source: SignList = list, check: () -> Unit = {},
                         verify: () -> SignList = { source }, answer: (String) -> SignOutcome = { success }) {
        job.run(source, { checkpoint = gson.toJson(job) }, check, {
            calls.add(it)
            answer(it)
        }, {}, verify)
    }

    @Test fun duplicateEntriesAndAlreadySignedNeverSendTwice() {
        runBatch(source = SignList(listOf(one, one, two, two.copy(signed = true), three)))
        runBatch(batch.restart())
        assertEquals(listOf("甲"), calls)
        assertEquals(Phase.COMPLETE, batch.phase)
        assertEquals(3, batch.done)
        assertEquals("成功 1 · 已签 2 · 失败 0 · 待确认 0", batch.summary())
    }

    @Test fun finalFailureIsNotAllSuccessAndCanBeRetriedExplicitly() {
        runBatch { if (it == "乙") SignOutcome(State.FAILED, "错误码 1") else success }
        assertEquals(Phase.PARTIAL, batch.phase)
        assertEquals("成功 1 · 已签 1 · 失败 1 · 待确认 0", batch.summary())
        val manual = batch.restart()
        assertNotEquals(manual.token, batch.token)
        runBatch(manual)
        assertEquals(listOf("甲", "乙", "乙"), calls)
        assertEquals(Phase.COMPLETE, manual.phase)
    }

    @Test fun processDeathAfterWriteReconcilesBeforeContinuing() {
        try {
            runBatch { throw IOException("lost response") }
            fail()
        } catch (_: IOException) {}
        val restored = gson.fromJson(checkpoint, SignBatch::class.java)
        assertEquals(State.SENDING, restored.items.first().state)
        runBatch(restored, list.copy(forums = listOf(one.copy(signed = true), two, three)))
        assertEquals(listOf("甲", "乙"), calls)
        assertEquals(State.ALREADY, restored.items.first().state)
        assertEquals(Phase.COMPLETE, restored.phase)
    }

    @Test fun uncertainWriteCannotBeRepeatedEvenAfterManualRetry() {
        runBatch { SignOutcome(State.UNKNOWN) }
        assertEquals(Phase.PARTIAL, batch.phase)
        val restored = batch.restart()
        runBatch(restored)
        assertEquals(listOf("甲", "乙"), calls)
        assertEquals(State.UNKNOWN, restored.items.first().state)
        assertEquals(Phase.PARTIAL, restored.phase)
    }

    @Test fun confirmationReadCanResolveUncertainWrite() {
        runBatch(verify = { SignList(list.forums.map { it.copy(signed = true) }) }) {
            SignOutcome(State.UNKNOWN)
        }
        assertEquals(Phase.COMPLETE, batch.phase)
        assertTrue(batch.items.all { it.state == State.ALREADY })
    }

    @Test fun switchDuringWriteRejectsLateResultAndStopsRemainingWrites() {
        var current = "101"
        try {
            runBatch(check = { if (current != batch.uid) throw SessionEnded() }) {
                current = "102"
                success
            }
            fail()
        } catch (_: SessionEnded) {}
        val restored = gson.fromJson(checkpoint, SignBatch::class.java)
        restored.interrupt(Phase.CANCELLED)
        assertFalse(restored.active)
        assertEquals(State.UNKNOWN, restored.items.first().state)
        assertEquals(listOf("甲"), calls)
        assertFalse(checkpoint.contains("102"))
    }

    @Test fun cancelledBeforeTransmissionDoesNotWrite() {
        var checks = 0
        try {
            runBatch(check = { if (++checks == 2) throw SessionEnded() })
            fail()
        } catch (_: SessionEnded) {}
        assertTrue(calls.isEmpty())
    }

    @Test fun offlineDuringSendDoesNotConsumeTheErrorBudgetOrPermitAnotherWrite() {
        batch.items.add(SignItem("1", "甲", State.SENDING))
        batch.readFailures = 3
        repeat(6) { batch.transportFailure(offline = true) }
        assertEquals(3, batch.readFailures)
        assertEquals(Phase.WAITING, batch.phase)
        assertEquals(State.UNKNOWN, batch.items.single().state)
        runBatch(source = SignList(listOf(one)))
        assertTrue(calls.isEmpty())
        assertEquals(Phase.PARTIAL, batch.phase)
    }

    @Test fun onlineFailuresStillStopAfterThreeRetries() {
        repeat(3) {
            batch.transportFailure(offline = false)
            assertEquals(Phase.WAITING, batch.phase)
        }
        batch.transportFailure(offline = false)
        assertEquals(Phase.ERROR, batch.phase)
    }

    @Test fun replacingLegacyConstraintsPreservesTheCheckpointAndDoesNotRetryFailure() {
        batch.phase = Phase.RUNNING
        batch.readFailures = 2
        batch.items.add(SignItem("1", "甲", State.SENDING))
        batch.items.add(SignItem("2", "乙", State.FAILED, "error"))
        val oldJson = gson.toJsonTree(batch).asJsonObject.apply { remove("workerChecksNetwork") }
        val legacy = gson.fromJson(oldJson, SignBatch::class.java)
        assertFalse(legacy.workerChecksNetwork)
        val migrated = legacy.restart(retryFailures = false)
        assertTrue(migrated.workerChecksNetwork)
        assertNotEquals(legacy.token, migrated.token)
        assertEquals(2, migrated.readFailures)
        runBatch(migrated)
        assertEquals(listOf(State.UNKNOWN, State.FAILED, State.ALREADY), migrated.items.map { it.state })
        assertTrue(calls.isEmpty())
    }

    @Test fun emptyAndFullySignedListsAreTerminal() {
        runBatch(source = SignList(emptyList()))
        assertEquals(Phase.COMPLETE, batch.phase)
        runBatch(source = SignList(listOf(three)))
        assertEquals(Phase.COMPLETE, batch.phase)
        assertTrue(calls.isEmpty())
    }

    @Test fun incompleteListDoesNotClaimSuccessOrSubmitAbsentForum() {
        batch.merge(list)
        runBatch(source = SignList(listOf(two), true))
        assertEquals(listOf("乙"), calls)
        assertEquals(Phase.PARTIAL, batch.phase)
        assertTrue(batch.incomplete)
    }

    @Test fun loginFailureStopsQueue() {
        runBatch { SignOutcome(State.UNKNOWN, stop = Phase.LOGIN) }
        assertEquals(Phase.LOGIN, batch.phase)
        assertEquals(listOf("甲"), calls)
    }

    @Test fun dayUsesFullShanghaiCalendarDate() {
        assertEquals("1970-01-01", signDay(Date(57599999L)))
        assertEquals("1970-01-02", signDay(Date(57600000L)))
        assertEquals("1970-02-01", signDay(Date(31L * 86400000L)))
    }
}
