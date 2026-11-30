package com.example.smartstockrwanda.data

import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory

object RetrofitClient {
    fun api(address: String): ApiService {
        var baseUrl = address.trim().trimEnd('/')
        if (baseUrl.isBlank()) throw IllegalArgumentException("Enter the server address")
        if (!baseUrl.startsWith("http://", true) && !baseUrl.startsWith("https://", true)) {
            baseUrl = "http://$baseUrl"
        }
        if (!baseUrl.contains("/api", true)) baseUrl += "/smartstock/backend/api"
        baseUrl += "/"
        return Retrofit.Builder()
            .baseUrl(baseUrl)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(ApiService::class.java)
    }
}
