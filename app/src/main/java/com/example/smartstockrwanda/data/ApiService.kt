package com.example.smartstockrwanda.data

import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST

interface ApiService {
    @POST("auth/register.php")
    suspend fun register(@Body request: RegisterRequest): Response<AuthResponse>

    @POST("auth/login.php")
    suspend fun login(@Body request: LoginRequest): Response<AuthResponse>

    @POST("sync/push.php")
    suspend fun push(
        @Header("Authorization") authorization: String,
        @Body request: SyncPushRequest
    ): Response<SyncPushResponse>

    @GET("sync/pull.php")
    suspend fun pull(@Header("Authorization") authorization: String): Response<SyncPullResponse>
}
