package com.huanchengfly.tieba.post.sign

import android.content.Context
import com.huanchengfly.tieba.post.models.database.Account
import okhttp3.FormBody
import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

// Terminal interceptor. All profile, list and write requests stay inside this process.
internal class SignFixtures : SignSource, Interceptor {
    val uid = ThreadLocalRandom.current().nextLong(100000000000L, 999999999999L).toString()
    private val user = Account().setUid(uid).setBduss("synthetic-session")
    override fun account(context: Context) = user
    override val api = SignNetwork.createApi(SignNetwork.client.newBuilder().addInterceptor(this).build())

    val writes = CopyOnWriteArrayList<String>()
    val reads = AtomicInteger()
    val firstWrite = CountDownLatch(1)
    val respond = CountDownLatch(1)
    @Volatile var loseFirstResponse = false

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val json = when (request.url.encodedPath) {
            "/mo/q/newmoindex" ->
                """{"no":0,"data":{"is_login":true,"uid":$uid,"itb_tbs":"test-nonce","like_forum_num":4}}"""
            "/c/f/forum/forumrecommend" -> {
                reads.incrementAndGet()
                val rows = listOf("甲", "乙", "丙", "丁").mapIndexed { index, name ->
                    val signed = if (name == "丁" || name in writes) 1 else 0
                    """{"forum_id":${index + 1},"forum_name":"$name","is_sign":$signed}"""
                }
                """{"error_code":0,"like_forum":[${rows.joinToString(",")}]}"""
            }
            "/c/c/forum/sign" -> {
                val body = request.body as FormBody
                val name = body.value((0 until body.size).single { body.name(it) == "kw" })
                writes.add(name)
                if (writes.size == 1) {
                    firstWrite.countDown()
                    if (!respond.await(20, TimeUnit.SECONDS)) throw IOException("Test gate timed out")
                    if (loseFirstResponse) throw IOException("Acknowledgement lost")
                }
                """{"error_code":0,"user_info":{"user_id":$uid,"is_sign_in":1}}"""
            }
            else -> throw IOException("Unexpected request")
        }
        return Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(json.toResponseBody()).build()
    }
}
