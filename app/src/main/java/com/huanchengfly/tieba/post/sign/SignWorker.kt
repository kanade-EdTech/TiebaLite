package com.huanchengfly.tieba.post.sign

import android.content.Context
import android.os.SystemClock
import android.webkit.WebSettings
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.io.IOException
import java.util.concurrent.ThreadLocalRandom

class SignWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    @Volatile private var network: SignNetwork? = null
    private class NextBatch : Exception()
    private class DayEnded : Exception()

    override fun onStopped() {
        network?.cancel()
        val uid = inputData.getString("uid") ?: return
        val token = inputData.getString("token") ?: return
        SignJobs.waiting(applicationContext, uid, token)
    }

    override fun doWork(): Result {
        val context = applicationContext
        val uid = inputData.getString("uid") ?: return Result.failure()
        val batch = SignJobs.read(context, uid) ?: return Result.success()
        if (batch.token != inputData.getString("token") || !batch.active) return Result.success()
        val source = SignJobs.source
        val session = source.account(context)?.bduss
        val started = SystemClock.elapsedRealtime()
        fun checkSession() {
            if (isStopped) throw SessionEnded()
            val current = SignJobs.read(context, uid)
            if (current?.token != batch.token || !current.active) throw SessionEnded()
            if (signDay() != batch.day) throw DayEnded()
            val account = source.account(context)
            if (account?.uid != uid || session.isNullOrBlank() || account.bduss != session) throw LoginRequired()
        }
        fun save() {
            checkSession()
            SignJobs.update(context, batch)
        }
        fun requireNetwork() {
            if (!SignConnection.canAttempt(context)) throw OfflineBeforeRequest()
        }
        try {
            try {
                checkSession()
                requireNetwork()
                val client = SignNetwork(uid, session!!, ::checkSession, source.api, ::requireNetwork)
                network = client
                client.authenticate(WebSettings.getDefaultUserAgent(context))
                batch.run(client.list(), ::save, ::checkSession, client::submit, {
                    if (SystemClock.elapsedRealtime() - started > 240000L) throw NextBatch()
                    Thread.sleep(ThreadLocalRandom.current().nextLong(1000, 3500))
                }, client::list)
                return Result.success()
            } catch (_: NextBatch) {
                batch.interrupt(Phase.QUEUED)
            } catch (_: DayEnded) {
                batch.interrupt(Phase.EXPIRED)
            } catch (_: LoginRequired) {
                batch.interrupt(Phase.LOGIN)
            } catch (_: OfflineBeforeRequest) {
                batch.interrupt(Phase.WAITING)
            } catch (_: IOException) {
                // A link lost in flight leaves the result uncertain, but is not a server failure.
                batch.transportFailure(offline = !SignConnection.canAttempt(context))
            } catch (_: InvalidList) {
                batch.interrupt(Phase.ERROR)
            } catch (_: InterruptedException) {
                batch.interrupt(Phase.WAITING)
            } catch (_: RuntimeException) {
                // Parsing failures and WebView provider errors may contain sensitive input.
                batch.interrupt(Phase.ERROR)
            }
            if (!isStopped) SignJobs.update(context, batch)
            return if (batch.active) Result.retry() else Result.failure()
        } catch (_: SessionEnded) {
            return Result.success()
        } finally {
            network = null
        }
    }
}
