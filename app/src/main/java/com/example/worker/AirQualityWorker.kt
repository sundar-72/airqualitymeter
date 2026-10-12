package com.example.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.MainActivity
import com.example.data.AirQualityRepository
import com.example.data.db.AirQualityDatabase
import com.example.data.db.AqiHistoryEntity
import com.google.android.gms.location.LocationServices
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class AirQualityWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    companion object {
        private const val TAG = "AirQualityWorker"
        const val CHANNEL_ID = "air_quality_alerts"
        const val NOTIFICATION_ID = 4001
    }

    override suspend fun doWork(): Result {
        Log.d(TAG, "Starting periodic background air quality check...")

        val database = AirQualityDatabase.getDatabase(applicationContext)
        val repository = AirQualityRepository(applicationContext, database.airQualityDao())

        // Default coordinates if location coordinates fail
        var latitude = 37.7749
        var longitude = -122.4194
        var locationName = "Current Location"

        try {
            // Check if user has granted location permission
            val hasFineLocation = ActivityCompat.checkSelfPermission(
                applicationContext,
                android.Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED

            val hasCoarseLocation = ActivityCompat.checkSelfPermission(
                applicationContext,
                android.Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED

            if (hasFineLocation || hasCoarseLocation) {
                // Get last known location
                val fusedLocationClient = LocationServices.getFusedLocationProviderClient(applicationContext)
                val location = fusedLocationClient.lastLocation.awaitNative()
                if (location != null) {
                    latitude = location.latitude
                    longitude = location.longitude
                }
            } else {
                Log.d(TAG, "Location permission not granted for background worker. Swiping fallback to first bookmarked city...")
                // Fallback to first bookmarked location if available
                repository.bookmarkedLocations.collect { bookmarks ->
                    if (bookmarks.isNotEmpty()) {
                        latitude = bookmarks.first().latitude
                        longitude = bookmarks.first().longitude
                        locationName = bookmarks.first().customName
                    }
                }
            }

            // Resolve location name if still generic
            if (locationName == "Current Location") {
                locationName = repository.getCityNameFromCoords(latitude, longitude)
            }

            Log.d(TAG, "Checking air quality for $locationName at ($latitude, $longitude)")
            val response = repository.getAirQuality(latitude, longitude)
            val current = response.current

            val aqi = current.usAqi ?: 0
            val pm25 = current.pm25 ?: 0.0
            val pm10 = current.pm10 ?: 0.0
            val co = current.carbonMonoxide ?: 0.0
            val no2 = current.nitrogenDioxide ?: 0.0
            val o3 = current.ozone ?: 0.0
            val so2 = current.sulphurDioxide ?: 0.0

            // Determine if unhealthy level is reached (>100)
            val isUnhealthy = aqi > 100

            // Save check in the local historical records
            val historyRecord = AqiHistoryEntity(
                timestamp = System.currentTimeMillis(),
                locationName = locationName,
                latitude = latitude,
                longitude = longitude,
                aqi = aqi,
                pm25 = pm25,
                pm10 = pm10,
                co = co,
                no2 = no2,
                o3 = o3,
                so2 = so2,
                alertTriggered = isUnhealthy
            )
            repository.saveToHistory(historyRecord)

            if (isUnhealthy) {
                Log.d(TAG, "Unhealthy Air Quality Detected! AQI: $aqi. Launching notification.")
                showNotification(locationName, aqi)
            }

            return Result.success()

        } catch (e: Exception) {
            Log.e(TAG, "Error checking air quality in background", e)
            return Result.retry()
        }
    }

    private fun showNotification(locationName: String, aqi: Int) {
        // Create Notification Channel for Oreo and higher
        createNotificationChannel()

        // Content description of the pollution banding
        val severity = when {
            aqi in 101..150 -> "Unhealthy for Sensitive Groups"
            aqi in 151..200 -> "Unhealthy"
            aqi in 201..300 -> "Very Unhealthy"
            else -> "Hazardous"
        }

        val title = "⚠️ Pollution Alert: Unhealthy Air Quality"
        val text = "AQI in $locationName is $aqi ($severity). Take health precautions."

        // Standard notification click intent
        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_alert) // Standard fallback warn icon
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)

        // Check Notification Permission on Android 13+
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val hasNotificationPermission = ActivityCompat.checkSelfPermission(
                applicationContext,
                android.Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED

            if (!hasNotificationPermission) {
                Log.w(TAG, "Cannot show notification. POST_NOTIFICATIONS permission not granted.")
                return
            }
        }

        with(NotificationManagerCompat.from(applicationContext)) {
            // ID of notification, used to update later if needed
            notify(NOTIFICATION_ID, builder.build())
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val name = "Air Quality Alerts"
            val descriptionText = "Notifications triggered when local Air Quality Index exceeds dangerous levels (>100 AQI)"
            val importance = NotificationManager.IMPORTANCE_HIGH
            val channel = NotificationChannel(CHANNEL_ID, name, importance).apply {
                description = descriptionText
            }
            // Register the channel with the system
            val notificationManager: NotificationManager =
                applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(channel)
        }
    }

    private suspend fun <T> Task<T>.awaitNative(): T? = suspendCancellableCoroutine { continuation ->
        addOnCompleteListener { task ->
            if (task.isSuccessful) {
                continuation.resume(task.result)
            } else {
                continuation.resumeWithException(task.exception ?: RuntimeException("Unknown Task error"))
            }
        }
    }
}
