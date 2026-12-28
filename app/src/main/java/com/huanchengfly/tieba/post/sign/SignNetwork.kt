package com.huanchengfly.tieba.post.sign

import com.google.gson.annotations.SerializedName
import com.huanchengfly.tieba.post.api.retrofit.RetrofitTiebaApi
import com.huanchengfly.tieba.post.models.MyInfoBean
import okhttp3.OkHttpClient
import retrofit2.Call
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.*
import java.io.IOException
import java.util.concurrent.TimeUnit

internal class LoginRequired : Exception()
internal class InvalidList : Exception()
internal class SessionEnded : Exception()

// Separate from MINI_TIEBA_API: no cleartext, redirects, global account injection or automatic write retries.
internal interface SignApi {
    @GET("https://tieba.baidu.com/mo/q/newmoindex?need_user=1")
    fun profile(@Header("Cookie") cookie: String, @Header("User-Agent") agent: String): Call<MyInfoBean>

    @FormUrlEncoded
    @POST("c/f/forum/forumrecommend")
    fun forums(@Field("BDUSS") session: String, @Field("like_forum") likes: String = "1",
               @Field("recommend") recommend: String = "0", @Field("topic") topic: String = "0",
               @Field("_client_type") type: String = "2", @Field("_client_version") version: String = "12.64.1.1"): Call<SignForums>

    @FormUrlEncoded
    @POST("c/c/forum/sign")
    fun submit(@Field("BDUSS") session: String, @Field("kw") name: String, @Field("tbs") tbs: String,
               @Field("_client_type") type: String = "2", @Field("_client_version") version: String = "12.64.1.1"): Call<SignReply>
}

internal class SignForums {
    @SerializedName("error_code") val code: String? = null
    @SerializedName("like_forum") val forums: List<Entry?>? = null
    @SerializedName("has_more") val more: String? = null

    class Entry {
        @SerializedName("forum_id") val id: String? = null
        @SerializedName("forum_name") val name: String? = null
        @SerializedName("is_sign") val signed: String? = null
    }

    fun parse(expected: Int?): SignList {
        if (code != "0" || forums == null) throw InvalidList()
        val entries = forums.mapNotNull {
            if (it?.id.isNullOrBlank() || it?.name.isNullOrBlank() ||
                    it?.id == "0" || (it?.signed != "0" && it?.signed != "1")) null
            else ForumStatus(it.id!!, it.name!!, it.signed == "1")
        }
        val count = entries.distinctBy { it.id }.size
        return SignList(entries, more == "1" || entries.size != forums.size ||
                (expected != null && count < expected))
    }
}

internal class SignReply {
    @SerializedName("error_code") val code: String? = null
    @SerializedName("user_info") val user: User? = null
    class User {
        @SerializedName("user_id") val uid: String? = null
        @SerializedName("is_sign_in") val signed: String? = null
    }

    fun outcome(uid: String): SignOutcome {
        if (user?.uid != null && user.uid != uid) return SignOutcome(State.UNKNOWN, stop = Phase.LOGIN)
        val error = code?.toIntOrNull() ?: return SignOutcome(State.UNKNOWN)
        if (error != 0) return SignOutcome(State.FAILED, "错误码 $error")
        return if (user?.signed == "1") SignOutcome(State.SIGNED) else SignOutcome(State.UNKNOWN)
    }
}

internal class SignNetwork(private val uid: String, private val session: String,
                           private val check: () -> Unit, private val service: SignApi = api,
                           private val beforeRequest: () -> Unit = {}) {
    companion object {
        val client by lazy {
            OkHttpClient.Builder()
                    .connectTimeout(10, TimeUnit.SECONDS)
                    .callTimeout(25, TimeUnit.SECONDS)
                    .followRedirects(false)
                    .retryOnConnectionFailure(false)
                    .addInterceptor(RetrofitTiebaApi.sortAndSignInterceptor)
                    .build()
        }
        val api: SignApi by lazy { createApi(client) }

        fun createApi(client: OkHttpClient): SignApi = Retrofit.Builder()
                .baseUrl("https://tiebac.baidu.com/")
                .client(client).addConverterFactory(GsonConverterFactory.create())
                .build().create(SignApi::class.java)
    }

    @Volatile private var active: Call<*>? = null
    private lateinit var tbs: String
    private var expected: Int? = null
    fun cancel() { active?.cancel() }

    private fun <T> execute(call: Call<T>): T {
        active = call
        try {
            beforeRequest()
            check()
            val response = call.execute()
            check()
            if (response.code() == 401 || response.code() == 403) throw LoginRequired()
            if (!response.isSuccessful) throw IOException()
            return response.body() ?: throw InvalidList()
        } finally {
            active = null
        }
    }

    fun authenticate(agent: String) {
        val profile = execute(service.profile("BDUSS=$session", agent))
        val data = profile.data ?: throw LoginRequired()
        if (profile.errorCode != 0 || !data.isLogin || data.uid.toString() != uid ||
                data.itbTbs.isNullOrBlank()) throw LoginRequired()
        tbs = data.itbTbs
        expected = data.likeForumNum?.toIntOrNull()
    }

    fun list(): SignList = execute(service.forums(session)).parse(expected)

    fun submit(name: String): SignOutcome {
        return try {
            execute(service.submit(session, name, tbs)).outcome(uid)
        } catch (e: LoginRequired) {
            SignOutcome(State.UNKNOWN, stop = Phase.LOGIN)
        } catch (e: InvalidList) {
            SignOutcome(State.UNKNOWN)
        }
        // Transport errors propagate. The next worker reads the marker and reconciles before continuing.
    }
}
