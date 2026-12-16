package com.rtiqa.core.network.client

import com.rtiqa.core.network.BuildConfig

object RestApiConfig {
    fun getBaseUrl(): String = BuildConfig.API_URL
}
