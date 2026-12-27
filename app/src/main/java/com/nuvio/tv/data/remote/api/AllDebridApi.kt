package com.nuvio.tv.data.remote.api

import com.nuvio.tv.data.remote.dto.AllDebridDelayedDto
import com.nuvio.tv.data.remote.dto.AllDebridEnvelopeDto
import com.nuvio.tv.data.remote.dto.AllDebridLinksDto
import com.nuvio.tv.data.remote.dto.AllDebridMagnetsDto
import com.nuvio.tv.data.remote.dto.AllDebridPinCheckDto
import com.nuvio.tv.data.remote.dto.AllDebridPinDto
import com.nuvio.tv.data.remote.dto.AllDebridUnlockDto
import retrofit2.Response
import retrofit2.http.Field
import retrofit2.http.FormUrlEncoded
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST

/** https://docs.alldebrid.com. A refused request still answers 200, with status "error". */
interface AllDebridApi {
    @GET("v4.1/pin/get")
    suspend fun startPin(): Response<AllDebridEnvelopeDto<AllDebridPinDto>>

    @FormUrlEncoded
    @POST("v4/pin/check")
    suspend fun checkPin(@Field("pin") pin: String, @Field("check") check: String): Response<AllDebridEnvelopeDto<AllDebridPinCheckDto>>

    @FormUrlEncoded
    @POST("v4.1/magnet/status")
    suspend fun magnets(
        @Header("Authorization") authorization: String,
        @Field("status") status: String = "ready"
    ): Response<AllDebridEnvelopeDto<AllDebridMagnetsDto>>

    @FormUrlEncoded
    @POST("v4/magnet/files")
    suspend fun magnetFiles(
        @Header("Authorization") authorization: String,
        @Field("id[]") ids: List<String>
    ): Response<AllDebridEnvelopeDto<AllDebridMagnetsDto>>

    @GET("v4/user/links")
    suspend fun savedLinks(@Header("Authorization") authorization: String): Response<AllDebridEnvelopeDto<AllDebridLinksDto>>

    @FormUrlEncoded
    @POST("v4/link/unlock")
    suspend fun unlock(
        @Header("Authorization") authorization: String,
        @Field("link") link: String
    ): Response<AllDebridEnvelopeDto<AllDebridUnlockDto>>

    @FormUrlEncoded
    @POST("v4/link/delayed")
    suspend fun delayed(
        @Header("Authorization") authorization: String,
        @Field("id") id: String
    ): Response<AllDebridEnvelopeDto<AllDebridDelayedDto>>
}
