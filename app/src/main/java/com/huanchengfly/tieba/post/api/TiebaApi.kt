package com.huanchengfly.tieba.post.api

import androidx.annotation.VisibleForTesting
import com.huanchengfly.tieba.post.BuildConfig
import com.huanchengfly.tieba.post.api.interfaces.ITiebaApi
import com.huanchengfly.tieba.post.api.interfaces.impls.MixedTiebaApiImpl

object TiebaApi {
    @Volatile
    @VisibleForTesting
    internal var testInstance: ITiebaApi? = null

    @JvmStatic
    fun getInstance(): ITiebaApi = if (BuildConfig.DEBUG) testInstance ?: MixedTiebaApiImpl else MixedTiebaApiImpl
}
