package com.huanchengfly.tieba.post.sign

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Process
import android.os.SystemClock
import com.huanchengfly.tieba.post.models.database.Account
import okhttp3.FormBody
import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Only packaged in the opt-in recovery APK. Install the fake before WorkManager starts
 * in each new process. The journal stands in for server state across process death.
 */
class RecoveryFixture : ContentProvider(), SharedPreferences.OnSharedPreferenceChangeListener {
    private val uid = "900091"
    private val names = listOf("甲", "乙", "丙", "丁")
    private val journal get() = File(context!!.filesDir, "recovery-events")

    override fun onCreate(): Boolean {
        val app = context!!
        check(app.packageName == "com.huanchengfly.tieba.post.recovery")
        check(Build.HARDWARE == "ranchu" || Build.HARDWARE == "goldfish")
        SignJobs.testSource = object : SignSource {
            override fun account(context: Context) = Account().setUid(uid).setBduss("local-only")
            override val api by lazy {
                SignNetwork.createApi(SignNetwork.client.newBuilder().addInterceptor(object : Interceptor {
                    override fun intercept(chain: Interceptor.Chain) = respond(chain)
                }).build())
            }
        }
        record("PROCESS ${Process.myPid()}")
        SignJobs.preferences(app).registerOnSharedPreferenceChangeListener(this)
        return true
    }

    override fun onSharedPreferenceChanged(preferences: SharedPreferences, key: String?) {
        if (key != uid) return
        val batch = SignJobs.read(context!!, uid) ?: return
        record("STATE ${batch.phase} " + batch.items.joinToString(",") { it.state.name })
    }

    @Synchronized private fun record(event: String) {
        FileOutputStream(journal, true).use {
            it.write((event + "\n").toByteArray())
            it.fd.sync()
        }
    }

    @Synchronized private fun accepted() = journal.readLines().filter { it.startsWith("WRITE ") }

    // Terminal interceptor. No request proceeds to the external network.
    private fun respond(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val json = when (request.url.encodedPath) {
            "/mo/q/newmoindex" ->
                """{"no":0,"data":{"is_login":true,"uid":$uid,"itb_tbs":"fixture","like_forum_num":4}}"""
            "/c/f/forum/forumrecommend" -> {
                val writes = accepted()
                record("LIST ${writes.size}")
                val rows = names.mapIndexed { i, name ->
                    val signed = if (i == 3 || "WRITE ${i + 1}" in writes) 1 else 0
                    """{"forum_id":${i + 1},"forum_name":"$name","is_sign":$signed}"""
                }
                """{"error_code":0,"like_forum":[${rows.joinToString(",")}]}"""
            }
            "/c/c/forum/sign" -> {
                val body = request.body as FormBody
                val name = body.value((0 until body.size).single { body.name(it) == "kw" })
                val id = names.indexOf(name) + 1
                record("WRITE $id")
                if (id == 1 && accepted().size == 1) {
                    // Lose the process while the real worker is still awaiting the first response.
                    val deadline = SystemClock.elapsedRealtime() + 90000
                    while (SignConnection.canAttempt(context!!) && SystemClock.elapsedRealtime() < deadline) {
                        Thread.sleep(200)
                    }
                    if (SignConnection.canAttempt(context!!)) {
                        record("TIMEOUT 1")
                        throw IOException("Host did not disconnect")
                    }
                    record("INTERRUPT ${Process.myPid()}")
                    Process.killProcess(Process.myPid())
                    throw IOException("Process exit requested")
                }
                if (id == 2 && accepted().size == 2) {
                    CountDownLatch(1).await(150, TimeUnit.SECONDS)
                    record("TIMEOUT $id")
                    throw IOException("Host did not interrupt this write")
                }
                """{"error_code":0,"user_info":{"user_id":$uid,"is_sign_in":1}}"""
            }
            else -> throw IOException("Unexpected request")
        }
        return Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(json.toResponseBody()).build()
    }

    override fun getType(uri: Uri): String? = null
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                       selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?,
                        selectionArgs: Array<out String>?) = 0
}
