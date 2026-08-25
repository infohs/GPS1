package ir.infohh.gpslogger.network

import com.google.gson.Gson
import ir.infohh.gpslogger.model.LocationPayload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

object ApiClient {

    private const val API_URL = "https://www.infohh.ir/GpsApi.aspx"
    private const val HEADER_TOKEN_KEY = "X-GPS-TOKEN"
    private const val HEADER_TOKEN_VALUE = "GPS-INFOHH-2026"

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val gson = Gson()

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    suspend fun sendLocation(payload: LocationPayload): Result<String> = withContext(Dispatchers.IO) {
        try {
            val jsonBody = gson.toJson(payload)
            val requestBody = jsonBody.toRequestBody(jsonMediaType)

            val request = Request.Builder()
                .url(API_URL)
                .addHeader("Content-Type", "application/json")
                .addHeader(HEADER_TOKEN_KEY, HEADER_TOKEN_VALUE)
                .post(requestBody)
                .build()

            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val body = response.body?.string() ?: "OK"
                    Result.success(body)
                } else {
                    Result.failure(IOException("Server returned status code: ${response.code}"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}