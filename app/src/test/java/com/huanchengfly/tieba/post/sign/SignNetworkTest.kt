package com.huanchengfly.tieba.post.sign

import com.google.gson.Gson
import okhttp3.FormBody
import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class SignNetworkTest {
    @Test fun onlyAnUnrestrictedInternetConnectionCanBeTried() {
        assertTrue(SignConnection.usable(true, true, false))
        assertFalse(SignConnection.usable(false, true, false))
        assertFalse(SignConnection.usable(true, false, false))
        assertFalse(SignConnection.usable(true, true, true))
    }

    @Test fun networkPolicyDoesNotDependOnTheConnectionAtEnqueueTime() {
        for (sdk in 21..25) assertTrue(SignConnection.useSystemConstraint(sdk))
        for (sdk in 26..36) assertFalse(SignConnection.useSystemConstraint(sdk))
    }

    private val gson = Gson()
    private fun reply(json: String) = gson.fromJson(json, SignReply::class.java).outcome("101")
    private fun forums(json: String) = gson.fromJson(json, SignForums::class.java).parse(2)

    @Test fun checksBusinessStatusAndIdentity() {
        assertEquals(State.SIGNED, reply("""{"error_code":"0","user_info":{"user_id":101,"is_sign_in":1}}""").state)
        assertEquals(Phase.LOGIN, reply("""{"error_code":"0","user_info":{"user_id":102,"is_sign_in":1}}""").stop)
        assertEquals(State.FAILED, reply("""{"error_code":42,"error_msg":"do not persist"}""").state)
        assertFalse(reply("""{"error_code":42,"error_msg":"do not persist"}""").reason.contains("persist"))
        assertEquals(State.UNKNOWN, reply("""{"error_code":"0"}""").state)
        assertEquals(State.UNKNOWN, reply("{}").state)
    }

    @Test fun listCompletenessAndSignFlags() {
        val one = """{"forum_id":1,"forum_name":"甲","is_sign":0}"""
        val two = """{"forum_id":2,"forum_name":"乙","is_sign":1}"""
        val full = forums("""{"error_code":"0","like_forum":[$one,$two]}""")
        assertFalse(full.incomplete)
        assertEquals(listOf(false, true), full.forums.map { it.signed })
        assertTrue(forums("""{"error_code":"0","like_forum":[$one]}""").incomplete)
        assertTrue(forums("""{"error_code":"0","like_forum":[$one,$two],"has_more":"1"}""").incomplete)
        assertTrue(forums("""{"error_code":"0","like_forum":[null,{}]}""").forums.isEmpty())
    }

    @Test(expected = InvalidList::class)
    fun missingListDoesNotMeanAllSigned() {
        forums("""{"error_code":"0"}""")
    }

    @Test fun syntheticSessionRunsThroughActualInterceptorsAndConverters() {
        assertFalse(SignNetwork.client.followRedirects)
        assertFalse(SignNetwork.client.retryOnConnectionFailure)
        var writes = 0
        fun simulate(chain: Interceptor.Chain): Response {
            val request = chain.request()
            val json = if (request.url.host == "tieba.baidu.com") {
                assertEquals("BDUSS=sample-A", request.header("Cookie"))
                """{"no":0,"data":{"is_login":true,"uid":101,"itb_tbs":"nonce","like_forum_num":2}}"""
            } else {
                val body = request.body as FormBody
                val params = (0 until body.size).associate { body.name(it) to body.value(it) }
                assertTrue(params.containsKey("sign"))
                assertEquals("sample-A", params["BDUSS"])
                if (request.url.encodedPath.endsWith("/sign")) {
                    assertEquals("nonce", params["tbs"])
                    assertEquals("甲", params["kw"])
                    writes++
                    """{"error_code":"0","user_info":{"user_id":"101","is_sign_in":"1"}}"""
                } else {
                    """{"error_code":0,"like_forum":[{"forum_id":1,"forum_name":"甲","is_sign":0},
                        {"forum_id":2,"forum_name":"乙","is_sign":1}]}"""
                }
            }
            return Response.Builder().code(200).protocol(Protocol.HTTP_1_1).message("OK")
                    .request(request).body(json.toResponseBody()).build()
        }
        val client = SignNetwork.client.newBuilder().addInterceptor(object : Interceptor {
            override fun intercept(chain: Interceptor.Chain) = simulate(chain)
        }).build()
        var allowNetwork = true
        val network = SignNetwork("101", "sample-A", {}, SignNetwork.createApi(client)) {
            if (!allowNetwork) throw OfflineBeforeRequest()
        }
        network.authenticate("test")
        val batch = SignBatch("101", "2026-12-18")
        val initial = network.list()
        allowNetwork = false
        try {
            batch.run(initial, {}, {}, network::submit, {}, network::list)
            fail("An offline submission must not reach the transport")
        } catch (_: OfflineBeforeRequest) {
            batch.interrupt(Phase.WAITING)
        }
        assertEquals(0, writes)
        assertEquals(State.PENDING, batch.items.first().state)
        allowNetwork = true
        batch.run(network.list(), {}, {}, network::submit, {}, network::list)
        assertEquals(Phase.COMPLETE, batch.phase)
        assertEquals(1, writes)
        assertFalse(gson.toJson(batch).contains("sample-A"))
        assertFalse(gson.toJson(batch).contains("nonce"))
    }

    @Test fun pinnedSessionAndHttpsRequestsWithoutRealNetwork() {
        val api = SignNetwork.api
        val reads = api.forums("sample-A").request()
        val write = api.submit("sample-A", "例子", "sample-token").request()
        val profile = api.profile("BDUSS=sample-A", "test").request()
        assertEquals("tieba.baidu.com", profile.url.host)
        for (request in listOf(profile, reads, write)) {
            assertTrue(request.url.isHttps)
            assertFalse(request.url.toString().contains("sample-"))
        }
        for (request in listOf(reads, write)) {
            assertEquals("tiebac.baidu.com", request.url.host)
            val body = request.body as FormBody
            assertEquals("sample-A", body.value((0 until body.size).single { body.name(it) == "BDUSS" }))
        }
    }
}
