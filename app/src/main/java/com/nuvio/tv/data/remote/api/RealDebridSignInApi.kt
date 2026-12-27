package com.nuvio.tv.data.remote.api

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import retrofit2.Response
import retrofit2.http.Field
import retrofit2.http.FormUrlEncoded
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Query

/** Real-Debrid's sign-in for devices (https://api.real-debrid.com, "Authentication for applications"). */
interface RealDebridSignInApi {
    @GET("oauth/v2/device/code?new_credentials=yes")
    suspend fun start(@Query("client_id") clientId: String): Response<RealDebridDeviceCodeDto>

    /** 403 until the person has approved the code. */
    @GET("oauth/v2/device/credentials")
    suspend fun credentials(@Query("client_id") clientId: String, @Query("code") deviceCode: String): Response<RealDebridClientDto>

    /** [code] is the device code the first time, the refresh token after that. */
    @FormUrlEncoded
    @POST("oauth/v2/token")
    suspend fun token(
        @Field("client_id") clientId: String,
        @Field("client_secret") clientSecret: String,
        @Field("code") code: String,
        @Field("grant_type") grantType: String = "http://oauth.net/grant_type/device/1.0"
    ): Response<RealDebridTokenDto>
}

@JsonClass(generateAdapter = true)
data class RealDebridDeviceCodeDto(
    @Json(name = "device_code") val deviceCode: String? = null,
    @Json(name = "user_code") val userCode: String? = null,
    @Json(name = "interval") val interval: Int? = null,
    @Json(name = "expires_in") val expiresIn: Int? = null,
    @Json(name = "verification_url") val verificationUrl: String? = null,
    @Json(name = "direct_verification_url") val directVerificationUrl: String? = null
)

@JsonClass(generateAdapter = true)
data class RealDebridClientDto(
    @Json(name = "client_id") val clientId: String? = null,
    @Json(name = "client_secret") val clientSecret: String? = null
)

@JsonClass(generateAdapter = true)
data class RealDebridTokenDto(
    @Json(name = "access_token") val accessToken: String? = null,
    @Json(name = "expires_in") val expiresIn: Long? = null,
    @Json(name = "refresh_token") val refreshToken: String? = null
)
