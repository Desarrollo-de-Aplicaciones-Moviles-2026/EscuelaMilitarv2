package com.example.aplicacinejercito.data

import com.google.gson.annotations.SerializedName
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.GET
import retrofit2.http.Query
import java.util.concurrent.TimeUnit

/** Servicio externo independiente: nunca recibe las credenciales de deportes-api. */
interface ClimaApi {
    @GET("v1/forecast")
    suspend fun consultar(
        @Query("latitude") latitud: Double = -33.45,
        @Query("longitude") longitud: Double = -70.67,
        @Query("current") actual: String = "temperature_2m,weather_code,wind_speed_10m",
        @Query("daily") diario: String = "weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max",
        @Query("forecast_days") dias: Int = 3,
        @Query("timezone") zona: String = "America/Santiago",
        @Query("temperature_unit") temperatura: String = "celsius",
        @Query("wind_speed_unit") viento: String = "kmh"
    ): PronosticoDto
}

data class PronosticoDto(val current: ClimaActualDto?, val daily: ClimaDiarioDto?)
data class ClimaActualDto(
    val time: String?,
    @SerializedName("temperature_2m") val temperatura: Double?,
    @SerializedName("weather_code") val codigo: Int?,
    @SerializedName("wind_speed_10m") val viento: Double?
)
data class ClimaDiarioDto(
    val time: List<String?>?,
    @SerializedName("weather_code") val codigos: List<Int?>?,
    @SerializedName("temperature_2m_max") val maximas: List<Double?>?,
    @SerializedName("temperature_2m_min") val minimas: List<Double?>?,
    @SerializedName("precipitation_probability_max") val lluvias: List<Int?>?
)

fun crearClimaApi(url: String = "https://api.open-meteo.com/"): ClimaApi {
    val cliente = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS).callTimeout(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false).build()
    return Retrofit.Builder().baseUrl(url).client(cliente)
        .addConverterFactory(GsonConverterFactory.create()).build().create(ClimaApi::class.java)
}
