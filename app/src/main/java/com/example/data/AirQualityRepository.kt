package com.example.data

import android.content.Context
import android.location.Geocoder
import com.example.BuildConfig
import com.example.data.api.AirQualityResponse
import com.example.data.api.GeocodingResult
import com.example.data.api.GeminiContent
import com.example.data.api.GeminiPart
import com.example.data.api.GeminiRequest
import com.example.data.api.RetrofitClient
import com.example.data.db.AirQualityDao
import com.example.data.db.AqiHistoryEntity
import com.example.data.db.BookmarkedLocationEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.util.Locale

class AirQualityRepository(
    private val context: Context,
    private val dao: AirQualityDao
) {
    // Database Streams
    val allHistory: Flow<List<AqiHistoryEntity>> = dao.getAllHistory()
    val bookmarkedLocations: Flow<List<BookmarkedLocationEntity>> = dao.getBookmarkedLocations()

    /**
     * Get Air Quality from Open-Meteo Air Quality API
     */
    suspend fun getAirQuality(latitude: Double, longitude: Double): AirQualityResponse =
        withContext(Dispatchers.IO) {
            RetrofitClient.airQualityApi.getAirQuality(latitude, longitude)
        }

    /**
     * Search coordinates of a city using Open-Meteo Geocoding API
     */
    suspend fun searchCity(cityName: String): List<GeocodingResult> =
        withContext(Dispatchers.IO) {
            val response = RetrofitClient.geocodingApi.searchCity(cityName)
            response.results ?: emptyList()
        }

    /**
     * Get localized city name from coordinates using Android built-in Geocoder
     */
    suspend fun getCityNameFromCoords(latitude: Double, longitude: Double): String =
        withContext(Dispatchers.IO) {
            try {
                val geocoder = Geocoder(context, Locale.getDefault())
                val addresses = geocoder.getFromLocation(latitude, longitude, 1)
                if (!addresses.isNullOrEmpty()) {
                    val address = addresses[0]
                    // Prefer Locality (City) and AdminArea (State) or CountryName
                    val city = address.locality ?: address.subAdminArea ?: address.adminArea
                    val country = address.countryName
                    if (city != null) {
                        if (address.adminArea != null) {
                            "$city, ${address.adminArea}"
                        } else if (country != null) {
                            "$city, $country"
                        } else {
                            city
                        }
                    } else {
                        address.getAddressLine(0) ?: "Lat: ${String.format("%.2f", latitude)}, Lon: ${String.format("%.2f", longitude)}"
                    }
                } else {
                    "Location (${String.format("%.2f", latitude)}, ${String.format("%.2f", longitude)})"
                }
            } catch (e: Exception) {
                // Return descriptive coordinate fallback if offline or geocoder unavailable
                "Location (${String.format("%.2f", latitude)}, ${String.format("%.2f", longitude)})"
            }
        }

    /**
     * Ask Gemini AI for personalized health advice on current air quality and pollutants
     */
    suspend fun getAiHealthAdvisory(
        locationName: String,
        aqi: Int,
        pm25: Double,
        pm10: Double,
        co: Double,
        no2: Double,
        o3: Double,
        so2: Double
    ): String = withContext(Dispatchers.IO) {
        val apiKey = BuildConfig.GEMINI_API_KEY
        if (apiKey.isEmpty() || apiKey == "MY_GEMINI_API_KEY") {
            return@withContext "API Key is not configured. Clean air advice: When AQI is $aqi, sensitive individuals should limit prolonged outdoor exertion."
        }

        val prompt = """
            Provide a highly actionable, friendly, professional health advisory for the air quality in $locationName.
            Here are the current values:
            - US Air Quality Index (AQI): $aqi
            - PM2.5: $pm25 µg/m³
            - PM10: $pm10 µg/m³
            - Carbon Monoxide (CO): $co µg/m³
            - Nitrogen Dioxide (NO₂): $no2 µg/m³
            - Ozone (O₃): $o3 µg/m³
            - Sulphur Dioxide (SO₂): $so2 µg/m³

            Strict Guidelines for response:
            1. Keep it clear, friendly, and under 150 words.
            2. Categorize the safety level based on the US AQI of $aqi (Good: 0-50, Moderate: 51-100, Sensitive: 101-150, Unhealthy: 151-200, Very Unhealthy: 201-300, Hazardous: 301+).
            3. Provide 2-3 bullet points of specific actions for:
               - The general population
               - Sensitive groups (asthma, children, elderly)
            4. Make suggestions for outdoor workouts vs indoor alternatives.
            5. Return direct text, avoiding deep markdown tables or sales pitches.
        """.trimIndent()

        val request = GeminiRequest(
            contents = listOf(GeminiContent(parts = listOf(GeminiPart(text = prompt)))),
            systemInstruction = GeminiContent(parts = listOf(GeminiPart(text = "You are an expert environmental health advisor and air quality consultant. Be precise, highly caring, objective, and clear.")))
        )

        try {
            val response = RetrofitClient.geminiApi.generateContent(apiKey, request)
            response.candidates?.firstOrNull()?.content?.parts?.firstOrNull()?.text
                ?: "Unable to compile AI advice at this moment. Stay safe and monitor local air bulletins."
        } catch (e: Exception) {
            "AI Advisory is temporarily offline: ${e.localizedMessage ?: "Network error"}. Keep windows closed if you notice dust or smog."
        }
    }

    // --- History Database Mutations ---
    suspend fun saveToHistory(entry: AqiHistoryEntity) {
        dao.insertHistory(entry)
    }

    suspend fun deleteHistory(id: Long) {
        dao.deleteHistoryById(id)
    }

    suspend fun clearAllHistory() {
        dao.clearHistory()
    }

    // --- Bookmark Database Mutations ---
    suspend fun addBookmark(name: String, lat: Double, lon: Double) {
        val bookmark = BookmarkedLocationEntity(
            customName = name,
            latitude = lat,
            longitude = lon,
            dateAdded = System.currentTimeMillis()
        )
        dao.insertBookmark(bookmark)
    }

    suspend fun removeBookmark(id: Long) {
        dao.deleteBookmarkById(id)
    }

    suspend fun removeBookmarkByCoords(lat: Double, lon: Double) {
        dao.deleteBookmarkByCoords(lat, lon)
    }
}
