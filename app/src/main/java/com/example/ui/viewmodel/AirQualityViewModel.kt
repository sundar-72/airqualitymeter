package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.example.data.AirQualityRepository
import com.example.data.api.AirQualityResponse
import com.example.data.api.GeocodingResult
import com.example.data.db.AirQualityDatabase
import com.example.data.db.AqiHistoryEntity
import com.example.data.db.BookmarkedLocationEntity
import com.example.worker.AirQualityWorker
import com.google.android.gms.location.LocationServices
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

sealed interface AirQualityUiState {
    object Idle : AirQualityUiState
    object Loading : AirQualityUiState
    data class Success(
        val locationName: String,
        val latitude: Double,
        val longitude: Double,
        val response: AirQualityResponse
    ) : AirQualityUiState
    data class Error(val message: String) : AirQualityUiState
}

sealed interface AiAdvisoryState {
    object Idle : AiAdvisoryState
    object Loading : AiAdvisoryState
    data class Success(val advice: String) : AiAdvisoryState
    data class Error(val message: String) : AiAdvisoryState
}

class AirQualityViewModel(application: Application) : AndroidViewModel(application) {

    private val db = AirQualityDatabase.getDatabase(application)
    private val repository = AirQualityRepository(application, db.airQualityDao())

    // UI state for active Air Quality checkup
    private val _uiState = MutableStateFlow<AirQualityUiState>(AirQualityUiState.Idle)
    val uiState: StateFlow<AirQualityUiState> = _uiState.asStateFlow()

    // UI state for Gemini AI Advisory responses
    private val _aiState = MutableStateFlow<AiAdvisoryState>(AiAdvisoryState.Idle)
    val aiState: StateFlow<AiAdvisoryState> = _aiState.asStateFlow()

    // Location search result list
    private val _searchResults = MutableStateFlow<List<GeocodingResult>>(emptyList())
    val searchResults: StateFlow<List<GeocodingResult>> = _searchResults.asStateFlow()

    private val _isSearching = MutableStateFlow(false)
    val isSearching: StateFlow<Boolean> = _isSearching.asStateFlow()

    // Persisted state from Room DB (M3 dynamic updates)
    val aqiHistory: StateFlow<List<AqiHistoryEntity>> = repository.allHistory
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val bookmarks: StateFlow<List<BookmarkedLocationEntity>> = repository.bookmarkedLocations
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    // Configuration preferences: background alerts
    private val sharedPrefs = application.getSharedPreferences("air_quality_prefs", Context.MODE_PRIVATE)
    private val _backgroundAlertsEnabled = MutableStateFlow(sharedPrefs.getBoolean("bg_alerts_enabled", false))
    val backgroundAlertsEnabled: StateFlow<Boolean> = _backgroundAlertsEnabled.asStateFlow()

    init {
        // Automatically check the first bookmarked location or a default location on startup
        viewModelScope.launch {
            bookmarks.collect { list ->
                if (_uiState.value is AirQualityUiState.Idle) {
                    if (list.isNotEmpty()) {
                        val first = list.first()
                        checkAirQuality(first.latitude, first.longitude, first.customName)
                    } else {
                        // Default Fallback coordinates - San Francisco, CA
                        checkAirQuality(37.7749, -122.4194, "San Francisco, CA")
                    }
                }
            }
        }
    }

    /**
     * Fetch active location, parse Air Quality metrics, and log in Room history
     */
    fun checkAirQuality(latitude: Double, longitude: Double, knownName: String? = null) {
        viewModelScope.launch {
            _uiState.value = AirQualityUiState.Loading
            _aiState.value = AiAdvisoryState.Idle // Reset advice on location change
            try {
                // Resolve localized location name
                val name = knownName ?: repository.getCityNameFromCoords(latitude, longitude)

                // Fetch metrics from network
                val response = repository.getAirQuality(latitude, longitude)
                _uiState.value = AirQualityUiState.Success(
                    locationName = name,
                    latitude = latitude,
                    longitude = longitude,
                    response = response
                )

                // Auto-save this query to historical tracking
                val current = response.current
                val aqi = current.usAqi ?: 0
                val isUnhealthy = aqi > 100

                repository.saveToHistory(
                    AqiHistoryEntity(
                        timestamp = System.currentTimeMillis(),
                        locationName = name,
                        latitude = latitude,
                        longitude = longitude,
                        aqi = aqi,
                        pm25 = current.pm25 ?: 0.0,
                        pm10 = current.pm10 ?: 0.0,
                        co = current.carbonMonoxide ?: 0.0,
                        no2 = current.nitrogenDioxide ?: 0.0,
                        o3 = current.ozone ?: 0.0,
                        so2 = current.sulphurDioxide ?: 0.0,
                        alertTriggered = isUnhealthy
                    )
                )

            } catch (e: Exception) {
                Log.e("AirQualityVM", "Failed to retrieve AQI for ($latitude, $longitude)", e)
                _uiState.value = AirQualityUiState.Error(
                    e.localizedMessage ?: "Network error. Please check your connection."
                )
            }
        }
    }

    /**
     * Request device coordinate check natively
     */
    fun checkMyDeviceLocation(context: Context) {
        viewModelScope.launch {
            try {
                _uiState.value = AirQualityUiState.Loading
                val fusedLocationClient = LocationServices.getFusedLocationProviderClient(context)
                fusedLocationClient.lastLocation
                    .addOnSuccessListener { location ->
                        if (location != null) {
                            checkAirQuality(location.latitude, location.longitude)
                        } else {
                            // If lastLocation is null (GPS may have been disabled), use default bookmarked or fallback
                            viewModelScope.launch {
                                val saved = bookmarks.value
                                if (saved.isNotEmpty()) {
                                    checkAirQuality(saved.first().latitude, saved.first().longitude, saved.first().customName)
                                } else {
                                    checkAirQuality(37.7749, -122.4194, "San Francisco, CA")
                                }
                            }
                        }
                    }
                    .addOnFailureListener { exception ->
                        _uiState.value = AirQualityUiState.Error(
                            "Unable to retrieve device GPS location: ${exception.localizedMessage}. Checking custom search instead."
                        )
                    }
            } catch (securityException: SecurityException) {
                _uiState.value = AirQualityUiState.Error("Location permissions denied. Please enable them in app settings.")
            } catch (e: Exception) {
                _uiState.value = AirQualityUiState.Error("Device GPS error: ${e.localizedMessage}")
            }
        }
    }

    /**
     * Search coordinates for bookmarking
     */
    fun searchCityCoordinates(cityName: String) {
        if (cityName.trim().isEmpty()) {
            _searchResults.value = emptyList()
            return
        }
        viewModelScope.launch {
            _isSearching.value = true
            try {
                val results = repository.searchCity(cityName)
                _searchResults.value = results
            } catch (e: Exception) {
                Log.e("AirQualityVM", "Failed city search", e)
                _searchResults.value = emptyList()
            } finally {
                _isSearching.value = false
            }
        }
    }

    fun clearSearchResults() {
        _searchResults.value = emptyList()
    }

    /**
     * Custom AI Advisory via Gemini Engine
     */
    fun askAiHealthAdvisor(
        locationName: String,
        aqi: Int,
        pm25: Double,
        pm10: Double,
        co: Double,
        no2: Double,
        o3: Double,
        so2: Double
    ) {
        viewModelScope.launch {
            _aiState.value = AiAdvisoryState.Loading
            try {
                val advice = repository.getAiHealthAdvisory(
                    locationName = locationName,
                    aqi = aqi,
                    pm25 = pm25,
                    pm10 = pm10,
                    co = co,
                    no2 = no2,
                    o3 = o3,
                    so2 = so2
                )
                _aiState.value = AiAdvisoryState.Success(advice)
            } catch (e: Exception) {
                _aiState.value = AiAdvisoryState.Error(e.localizedMessage ?: "AI compilation failed.")
            }
        }
    }

    // --- Bookmarking Actions ---
    fun toggleBookmark(name: String, lat: Double, lon: Double) {
        viewModelScope.launch {
            val isBookmarked = bookmarks.value.any {
                Math.abs(it.latitude - lat) < 0.001 && Math.abs(it.longitude - lon) < 0.001
            }
            if (isBookmarked) {
                repository.removeBookmarkByCoords(lat, lon)
            } else {
                repository.addBookmark(name, lat, lon)
            }
        }
    }

    fun removeBookmark(id: Long) {
        viewModelScope.launch {
            repository.removeBookmark(id)
        }
    }

    // --- History Actions ---
    fun deleteHistoryRecord(id: Long) {
        viewModelScope.launch {
            repository.deleteHistory(id)
        }
    }

    fun clearAllHistoryRecords() {
        viewModelScope.launch {
            repository.clearAllHistory()
        }
    }

    // --- Background Safety Warnings Configuration ---
    fun setBackgroundAlertsEnabled(enabled: Boolean) {
        _backgroundAlertsEnabled.value = enabled
        sharedPrefs.edit().putBoolean("bg_alerts_enabled", enabled).apply()

        val workManager = WorkManager.getInstance(getApplication())
        if (enabled) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            // Run periodic check every 2 hours
            val periodicWorkRequest = PeriodicWorkRequestBuilder<AirQualityWorker>(
                2, TimeUnit.HOURS,
                15, TimeUnit.MINUTES // Flex intervals to save battery
            )
                .setConstraints(constraints)
                .build()

            workManager.enqueueUniquePeriodicWork(
                "air_quality_alert_job",
                ExistingPeriodicWorkPolicy.UPDATE,
                periodicWorkRequest
            )
            Log.d("AirQualityVM", "Successfully scheduled periodic AirQualityWorker every 2 hours.")
        } else {
            workManager.cancelUniqueWork("air_quality_alert_job")
            Log.d("AirQualityVM", "Successfully cancelled periodic AirQualityWorker job.")
        }
    }
}
