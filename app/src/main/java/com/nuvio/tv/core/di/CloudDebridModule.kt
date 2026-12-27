package com.nuvio.tv.core.di

import com.nuvio.tv.data.remote.api.AllDebridApi
import com.nuvio.tv.data.remote.api.RealDebridSignInApi
import com.squareup.moshi.Moshi
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Named
import javax.inject.Singleton
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory

/** The services behind Real-Debrid's and AllDebrid's cloud files. */
@Module
@InstallIn(SingletonComponent::class)
object CloudDebridModule {
    @Provides
    @Singleton
    fun provideAllDebridApi(@Named("directDebrid") client: OkHttpClient, moshi: Moshi): AllDebridApi =
        retrofit("https://api.alldebrid.com/", client, moshi).create(AllDebridApi::class.java)

    @Provides
    @Singleton
    fun provideRealDebridSignInApi(@Named("directDebrid") client: OkHttpClient, moshi: Moshi): RealDebridSignInApi =
        retrofit("https://api.real-debrid.com/", client, moshi).create(RealDebridSignInApi::class.java)

    private fun retrofit(baseUrl: String, client: OkHttpClient, moshi: Moshi): Retrofit =
        Retrofit.Builder().baseUrl(baseUrl).client(client).addConverterFactory(MoshiConverterFactory.create(moshi)).build()
}
