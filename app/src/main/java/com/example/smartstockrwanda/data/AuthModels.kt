package com.example.smartstockrwanda.data

import com.google.gson.annotations.SerializedName

data class RegisterRequest(
    @SerializedName("full_name") val fullName: String,
    val email: String,
    @SerializedName("shop_name") val shopName: String,
    val location: String,
    val password: String,
    @SerializedName("confirm_password") val confirmPassword: String
)

data class LoginRequest(
    val email: String,
    @SerializedName("shop_name") val shopName: String,
    val password: String
)

data class AuthUser(
    val id: Int?,
    @SerializedName("full_name") val fullName: String?,
    val email: String?
)

data class AuthShop(
    val id: Int?,
    @SerializedName("shop_name") val shopName: String?,
    val location: String?
)

data class AuthResponse(
    val success: Boolean,
    val message: String,
    val user: AuthUser?,
    val shop: AuthShop?,
    @SerializedName("user_id") val userId: Int?,
    @SerializedName("shop_id") val shopId: Int?,
    val token: String?
)

data class SyncProduct(
    val id: String,
    val name: String,
    val quantity: Int,
    val minimum: Int,
    val unitCost: Long,
    val sellingPrice: Long,
    val supplier: String,
    val expiry: String,
    val stockedAt: Long,
    val active: Boolean,
    val unit: String,
    val marketPrice: Long,
    val demand14: Int,
    val updatedAt: Long
)

data class SyncTransaction(
    val id: String,
    val kind: String,
    val name: String,
    val qty: Int,
    val amount: Long,
    val cost: Long,
    val time: Long,
    val productId: String,
    val unit: String
)

data class SyncPushRequest(
    @SerializedName("shop_name") val shopName: String,
    val capital: Long,
    val budget: Long,
    val products: List<SyncProduct>,
    val transactions: List<SyncTransaction>
)

data class SyncSettings(val capital: Long, val budget: Long)

data class SyncShop(
    val id: Int,
    @SerializedName("shop_name") val shopName: String,
    val location: String,
    val role: String
)

data class SyncPullResponse(
    val success: Boolean,
    val message: String,
    val products: List<SyncProduct> = emptyList(),
    val transactions: List<SyncTransaction> = emptyList(),
    val settings: SyncSettings? = null,
    val shop: SyncShop? = null
)

data class SyncPushResponse(val success: Boolean, val message: String)
