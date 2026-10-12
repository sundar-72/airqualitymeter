package com.example

import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import com.example.ui.screens.AirQualityDashboard
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.AirQualityViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            MyApplicationTheme {
                Surface(
                    modifier = Modifier.fillMaxSize()
                ) {
                    val viewModel: AirQualityViewModel = viewModel()
                    AirQualityDashboard(viewModel = viewModel)
                }
            }
        }

        // Inform the user immediately on start block about permissions status
        checkInitialPermissions()
    }

    private fun checkInitialPermissions() {
        val fineCheck = ContextCompat.checkSelfPermission(
            this,
            android.Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        val coarseCheck = ContextCompat.checkSelfPermission(
            this,
            android.Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (!fineCheck && !coarseCheck) {
            Toast.makeText(
                this,
                "Tap the geolocate icon at the top right to enable local GPS checks!",
                Toast.LENGTH_LONG
            ).show()
        }
    }
}
