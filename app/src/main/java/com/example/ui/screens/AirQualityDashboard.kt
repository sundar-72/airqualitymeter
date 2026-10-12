package com.example.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.data.api.CurrentAirQuality
import com.example.data.db.AqiHistoryEntity
import com.example.data.db.BookmarkedLocationEntity
import com.example.ui.viewmodel.AiAdvisoryState
import com.example.ui.viewmodel.AirQualityUiState
import com.example.ui.viewmodel.AirQualityViewModel
import java.text.SimpleDateFormat
import java.util.*

// --- AQI Range Definition Helper ---
enum class AqiBand(
    val title: String,
    val color: Color,
    val onColor: Color,
    val description: String,
    val advisory: String
) {
    GOOD("Good", Color(0xFF2ECC71), Color.White, "0 - 50", "Air quality is satisfactory, and air pollution poses little or no risk."),
    MODERATE("Moderate", Color(0xFFF1C40F), Color(0xFF2C3E50), "51 - 100", "Air quality is acceptable. However, highly sensitive groups should inspect active pollutants."),
    SENSITIVE("Sensitive Groups", Color(0xFFE67E22), Color.White, "101 - 150", "Members of sensitive groups (asthma, children) should limit strenuous outdoor activities."),
    UNHEALTHY("Unhealthy", Color(0xFFE74C3C), Color.White, "151 - 200", "Everyone may begin to experience health effects. Limit prolonged outdoor exertion."),
    VERY_UNHEALTHY("Very Unhealthy", Color(0xFF9B59B6), Color.White, "201 - 300", "Health alert: Everyone should wear masks and avoid heavy outdoor exposure."),
    HAZARDOUS("Hazardous", Color(0xFF78281F), Color.White, "301+", "Health warning of emergency conditions. Stay indoors and keep windows closed.");

    companion object {
        fun fromAqi(aqi: Int): AqiBand {
            return when {
                aqi <= 50 -> GOOD
                aqi <= 100 -> MODERATE
                aqi <= 150 -> SENSITIVE
                aqi <= 200 -> UNHEALTHY
                aqi <= 300 -> VERY_UNHEALTHY
                else -> HAZARDOUS
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AirQualityDashboard(
    viewModel: AirQualityViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current

    val uiState by viewModel.uiState.collectAsState()
    val aiState by viewModel.aiState.collectAsState()
    val historyList by viewModel.aqiHistory.collectAsState()
    val bookmarksList by viewModel.bookmarks.collectAsState()
    val searchResults by viewModel.searchResults.collectAsState()
    val isSearching by viewModel.isSearching.collectAsState()
    val backgroundAlertsEnabled by viewModel.backgroundAlertsEnabled.collectAsState()

    var searchQuery by remember { mutableStateOf("") }
    var activeTab by remember { mutableIntStateOf(0) } // 0 = Dashboard, 1 = Pinned, 2 = Logs
    var showInfoDialog by remember { mutableStateOf(false) }

    // Multi-Permission Launchers
    val locationPermissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val fineGranted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true
        val coarseGranted = permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (fineGranted || coarseGranted) {
            viewModel.checkMyDeviceLocation(context)
            Toast.makeText(context, "Location permission granted. Updating AQI...", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(context, "Location permission denied. Showing fallback air quality.", Toast.LENGTH_LONG).show()
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            viewModel.setBackgroundAlertsEnabled(true)
            Toast.makeText(context, "Pollution warning notifications enabled!", Toast.LENGTH_SHORT).show()
        } else {
            viewModel.setBackgroundAlertsEnabled(false)
            Toast.makeText(context, "Notifications permission denied. Alerts disabled.", Toast.LENGTH_LONG).show()
        }
    }

    // Edge-to-Edge Container
    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Place,
                            contentDescription = "AeroCheck logo",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(end = 8.dp)
                        )
                        Column {
                            Text(
                                text = "AeroCheck",
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text(
                                text = "Air Quality Checkup",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                actions = {
                    IconButton(
                        onClick = { showInfoDialog = true },
                        modifier = Modifier.testTag("info_help_button")
                    ) {
                        Icon(Icons.Default.Info, contentDescription = "AQI Info")
                    }
                    IconButton(
                        onClick = {
                            val fineCheck = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                            val coarseCheck = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                            if (fineCheck || coarseCheck) {
                                viewModel.checkMyDeviceLocation(context)
                            } else {
                                locationPermissionsLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION
                                    )
                                )
                            }
                        },
                        modifier = Modifier.testTag("gps_locate_button")
                    ) {
                        Icon(Icons.Default.LocationOn, contentDescription = "GPS Refresh Check")
                    }
                },
                colors = TopAppBarDefaults.mediumTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceColorAtElevation(3.dp)
                )
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = activeTab == 0,
                    onClick = { activeTab = 0 },
                    icon = { Icon(Icons.Default.Home, contentDescription = "Dashboard") },
                    label = { Text("Dashboard") },
                    modifier = Modifier.testTag("nav_dashboard")
                )
                NavigationBarItem(
                    selected = activeTab == 1,
                    onClick = { activeTab = 1 },
                    icon = { Icon(Icons.Default.Favorite, contentDescription = "Pinned") },
                    label = { Text("Custom Locations") },
                    modifier = Modifier.testTag("nav_pinned")
                )
                NavigationBarItem(
                    selected = activeTab == 2,
                    onClick = { activeTab = 2 },
                    icon = { Icon(Icons.Default.List, contentDescription = "History") },
                    label = { Text("Query History") },
                    modifier = Modifier.testTag("nav_logs")
                )
            }
        }
    ) { innerPadding ->

        Box(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.surface,
                            MaterialTheme.colorScheme.surfaceColorAtElevation(1.dp)
                        )
                    )
                )
        ) {
            when (activeTab) {
                0 -> {
                    // Dashboard View (Current Air Quality checkup + AI Health Advisor)
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedKeep(16)
                    ) {
                        // Background Alerts Toggle Card
                        item {
                            NotificationPreferencesCard(
                                alertsEnabled = backgroundAlertsEnabled,
                                onToggle = { enabled ->
                                    if (enabled) {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            val postPermission = ContextCompat.checkSelfPermission(
                                                context,
                                                Manifest.permission.POST_NOTIFICATIONS
                                            ) == PackageManager.PERMISSION_GRANTED

                                            if (postPermission) {
                                                viewModel.setBackgroundAlertsEnabled(true)
                                            } else {
                                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                            }
                                        } else {
                                            viewModel.setBackgroundAlertsEnabled(true)
                                        }
                                    } else {
                                        viewModel.setBackgroundAlertsEnabled(false)
                                    }
                                }
                            )
                        }

                        // Air Quality Core Section
                        item {
                            when (val state = uiState) {
                                is AirQualityUiState.Idle -> {
                                    CenteredLoadingState("Initializing Air Quality Monitor...")
                                }
                                is AirQualityUiState.Loading -> {
                                    CenteredLoadingState("Checking air status index...")
                                }
                                is AirQualityUiState.Error -> {
                                    ErrorAlertCard(state.message) {
                                        viewModel.checkAirQuality(37.7749, -122.4194, "San Francisco, CA")
                                    }
                                }
                                is AirQualityUiState.Success -> {
                                    val current = state.response.current
                                    val aqi = current.usAqi ?: 0
                                    val band = AqiBand.fromAqi(aqi)
                                    val isPinned = bookmarksList.any {
                                        Math.abs(it.latitude - state.latitude) < 0.001 && Math.abs(it.longitude - state.longitude) < 0.001
                                    }

                                    Column(verticalArrangement = Arrangement.spacedKeep(16)) {
                                        // Active City card
                                        CurrentLocationHeaderCard(
                                            locationName = state.locationName,
                                            lat = state.latitude,
                                            lon = state.longitude,
                                            aqi = aqi,
                                            band = band,
                                            isPinned = isPinned,
                                            onTogglePin = {
                                                viewModel.toggleBookmark(
                                                    state.locationName,
                                                    state.latitude,
                                                    state.longitude
                                                )
                                            }
                                        )

                                        // Giant Dynamic AQI circular gauge
                                        AqiGaugeCard(aqi = aqi, band = band)

                                        // Title for Pollutant values
                                        Text(
                                            text = "Active Pollutant Breakdown",
                                            fontWeight = FontWeight.Bold,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.padding(top = 8.dp)
                                        )

                                        // Pollutants grid representation
                                        PollutantsMatrix(current = current)

                                        // Gemini AI Advisory Card
                                        AiAdvisorySection(
                                            state = state,
                                            aiState = aiState,
                                            onRequestAdvice = {
                                                viewModel.askAiHealthAdvisor(
                                                    locationName = state.locationName,
                                                    aqi = aqi,
                                                    pm25 = current.pm25 ?: 0.0,
                                                    pm10 = current.pm10 ?: 0.0,
                                                    co = current.carbonMonoxide ?: 0.0,
                                                    no2 = current.nitrogenDioxide ?: 0.0,
                                                    o3 = current.ozone ?: 0.0,
                                                    so2 = current.sulphurDioxide ?: 0.0
                                                )
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                1 -> {
                    // Custom Bookmarked Location view with incremental Geocoder search
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedKeep(16)
                    ) {
                        item {
                            Text(
                                text = "Search & Monitor Cities",
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text(
                                text = "Search globally, examine real-time AQI, and bookmark cities for background pollution updates.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        // Search Input
                        item {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = {
                                    searchQuery = it
                                    viewModel.searchCityCoordinates(it)
                                },
                                placeholder = { Text("e.g. London, Paris, New York...") },
                                label = { Text("Search location coordinates") },
                                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                                trailingIcon = {
                                    if (searchQuery.isNotEmpty()) {
                                        IconButton(onClick = {
                                            searchQuery = ""
                                            viewModel.clearSearchResults()
                                        }) {
                                            Icon(Icons.Default.Clear, contentDescription = "Clear")
                                        }
                                    }
                                },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("city_search_input"),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = {
                                    viewModel.searchCityCoordinates(searchQuery)
                                    keyboardController?.hide()
                                })
                            )
                        }

                        // Search Results Block
                        if (isSearching) {
                            item {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.testTag("search_indicator"))
                                }
                            }
                        } else if (searchResults.isNotEmpty()) {
                            item {
                                Text(
                                    text = "Matching Cities",
                                    fontWeight = FontWeight.SemiBold,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            items(searchResults) { result ->
                                val regionString = listOfNotNull(result.admin1, result.country).joinToString(", ")
                                Card(
                                    onClick = {
                                        viewModel.checkAirQuality(result.latitude, result.longitude, result.name)
                                        activeTab = 0 // return to main dashboard
                                        keyboardController?.hide()
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("search_result_${result.id}"),
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                    )
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(16.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = result.name,
                                                fontWeight = FontWeight.Bold,
                                                style = MaterialTheme.typography.bodyLarge
                                            )
                                            if (regionString.isNotEmpty()) {
                                                Text(
                                                    text = regionString,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Text(
                                                text = "Coordinates: ${String.format("%.3f", result.latitude)}, ${String.format("%.3f", result.longitude)}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                            )
                                        }
                                        Icon(
                                            imageVector = Icons.Default.KeyboardArrowRight,
                                            contentDescription = "Check Air Quality",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(24.dp)
                                        )
                                    }
                                }
                            }
                            item {
                                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                            }
                        }

                        // Bookmarks header
                        item {
                            Text(
                                text = "Bookmarked Monitoring Cities",
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleMedium
                            )
                        }

                        // Bookmarked item list
                        if (bookmarksList.isEmpty()) {
                            item {
                                EmptyStateCard(
                                    message = "No pinned locations yet. Search for cities above and click on the star/heart to bookmark them.",
                                    icon = Icons.Default.FavoriteBorder
                                )
                            }
                        } else {
                            items(bookmarksList) { bookmark ->
                                BookmarkedCityCard(
                                    bookmark = bookmark,
                                    onSelect = {
                                        viewModel.checkAirQuality(
                                            bookmark.latitude,
                                            bookmark.longitude,
                                            bookmark.customName
                                        )
                                        activeTab = 0
                                    },
                                    onDelete = {
                                        viewModel.removeBookmark(bookmark.id)
                                    }
                                )
                            }
                        }
                    }
                }
                2 -> {
                    // Logs/History View
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedKeep(16)
                    ) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        text = "Query Chronicles",
                                        fontWeight = FontWeight.Bold,
                                        style = MaterialTheme.typography.titleLarge
                                    )
                                    Text(
                                        text = "History of standard background alerts & manual coordinates checked.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (historyList.isNotEmpty()) {
                                    Button(
                                        onClick = { viewModel.clearAllHistoryRecords() },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.error,
                                            contentColor = MaterialTheme.colorScheme.onError
                                        ),
                                        modifier = Modifier.testTag("clear_history_btn")
                                    ) {
                                        Text("Clear Logs")
                                    }
                                }
                            }
                        }

                        if (historyList.isEmpty()) {
                            item {
                                EmptyStateCard(
                                    message = "No check history collected yet. Tap the GPS location on top or check bookmarked cities.",
                                    icon = Icons.Default.List
                                )
                            }
                        } else {
                            items(historyList) { record ->
                                HistoryRecordCard(
                                    record = record,
                                    onDelete = { viewModel.deleteHistoryRecord(record.id) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Explanatory Information alert dialog
    if (showInfoDialog) {
        AqiReferenceDialog(onDismiss = { showInfoDialog = false })
    }
}

// --- Specific UI Cards and Containers ---

@Composable
fun CenteredLoadingState(text: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(300.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(
                modifier = Modifier
                    .size(48.dp)
                    .testTag("main_loading_spinner"),
                strokeWidth = 4.dp
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun ErrorAlertCard(message: String, onRetry: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth().testTag("error_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                Icons.Default.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(36.dp)
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Failed to Fetch Air Quality",
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.8f),
                modifier = Modifier.padding(vertical = 4.dp)
            )
            Spacer(modifier = Modifier.height(12.dp))
            Button(
                onClick = onRetry,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                )
            ) {
                Text("Retry Default City")
            }
        }
    }
}

@Composable
fun NotificationPreferencesCard(
    alertsEnabled: Boolean,
    onToggle: (Boolean) -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(2.dp, RoundedCornerShape(16.dp))
            .testTag("notification_prefs_card"),
        colors = CardDefaults.cardColors(
            containerColor = if (alertsEnabled) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
            }
        ),
        shape = RoundedCornerShape(16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(
                            if (alertsEnabled) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.2f)
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Notifications,
                        contentDescription = null,
                        tint = if (alertsEnabled) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = "Dangerous Pollution Alerts",
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Alerts if AQI > 100 in background",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Switch(
                checked = alertsEnabled,
                onCheckedChange = onToggle,
                modifier = Modifier.testTag("notifications_switch")
            )
        }
    }
}

@Composable
fun CurrentLocationHeaderCard(
    locationName: String,
    lat: Double,
    lon: Double,
    aqi: Int,
    band: AqiBand,
    isPinned: Boolean,
    onTogglePin: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("location_header_card"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceColorAtElevation(1.dp)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.LocationOn,
                        contentDescription = "Current Checked Location",
                        tint = band.color,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = locationName,
                        fontWeight = FontWeight.ExtraBold,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Coordinates: ${String.format("%.3f", lat)}, ${String.format("%.3f", lon)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = onTogglePin,
                modifier = Modifier.testTag("bookmark_toggle_btn")
            ) {
                Icon(
                    imageVector = if (isPinned) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    contentDescription = "Pin Location Toggle",
                    tint = if (isPinned) HighlightRed else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(28.dp)
                )
            }
        }
    }
}

@Composable
fun AqiGaugeCard(aqi: Int, band: AqiBand) {
    var animateArc by remember { mutableStateOf(false) }
    LaunchedEffect(aqi) {
        animateArc = true
    }
    val animatedProgress by animateFloatAsState(
        targetValue = if (animateArc) (aqi.toFloat().coerceAtMost(500f) / 500f) else 0f,
        animationSpec = tween(1500, easing = LinearOutSlowInEasing),
        label = "guage_arc_animation"
    )

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(4.dp, RoundedCornerShape(24.dp))
            .testTag("aqi_gauge_card"),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier.size(200.dp),
                contentAlignment = Alignment.Center
            ) {
                // Background Track Arc
                Canvas(modifier = Modifier.size(190.dp)) {
                    drawArc(
                        color = Color.LightGray.copy(alpha = 0.2f),
                        startAngle = 135f,
                        sweepAngle = 270f,
                        useCenter = false,
                        style = Stroke(width = 16.dp.toPx(), cap = StrokeCap.Round)
                    )
                }

                // Foreground Value Arc with color corresponding to AQI band
                val strokeColor = band.color
                Canvas(modifier = Modifier.size(190.dp)) {
                    drawArc(
                        color = strokeColor,
                        startAngle = 135f,
                        sweepAngle = 270f * animatedProgress,
                        useCenter = false,
                        style = Stroke(width = 16.dp.toPx(), cap = StrokeCap.Round)
                    )
                }

                // Circular Inner Status Display
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "US AQI",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = aqi.toString(),
                        fontWeight = FontWeight.ExtraBold,
                        style = MaterialTheme.typography.displayMedium.copy(fontSize = 52.sp),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = band.title,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleMedium,
                        color = band.color,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(band.color.copy(alpha = 0.15f))
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = band.description,
                fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = band.advisory,
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }
    }
}

@Composable
fun PollutantsMatrix(current: CurrentAirQuality) {
    val pollutants = listOf(
        PollutantItem("PM₂.₅", "Particulate Matter <2.5µm", current.pm25, "µg/m³", 0.0, 50.0),
        PollutantItem("PM₁₀", "Particulate Matter <10µm", current.pm10, "µg/m³", 0.0, 100.0),
        PollutantItem("CO", "Carbon Monoxide", current.carbonMonoxide, "µg/m³", 0.0, 1000.0),
        PollutantItem("NO₂", "Nitrogen Dioxide", current.nitrogenDioxide, "µg/m³", 0.0, 100.0),
        PollutantItem("O₃", "Ozone", current.ozone, "µg/m³", 0.0, 120.0),
        PollutantItem("SO₂", "Sulphur Dioxide", current.sulphurDioxide, "µg/m³", 0.0, 80.0)
    )

    Column(verticalArrangement = Arrangement.spacedKeep(8)) {
        pollutants.chunked(2).forEach { rowList ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedKeep(8)
            ) {
                rowList.forEach { pollutant ->
                    Card(
                        modifier = Modifier
                            .weight(1f)
                            .shadow(1.dp, RoundedCornerShape(12.dp))
                            .testTag("pollutant_card_${pollutant.shortName.lowercase()}"),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
                        )
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = pollutant.shortName,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = pollutant.fullName,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Bottom
                            ) {
                                Text(
                                    text = if (pollutant.value != null) "${pollutant.value}" else "N/A",
                                    fontWeight = FontWeight.ExtraBold,
                                    style = MaterialTheme.typography.titleLarge
                                )
                                Text(
                                    text = pollutant.unit,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                    modifier = Modifier.padding(bottom = 2.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            // Small risk indication bar
                            val progressFactor = if (pollutant.value != null) {
                                (pollutant.value / pollutant.dangerThreshold).toFloat().coerceIn(0f, 1f)
                            } else {
                                0f
                            }
                            val barColor = when {
                                progressFactor < 0.4f -> Color(0xFF2ECC71) // Good
                                progressFactor < 0.8f -> Color(0xFFE67E22) // Moderate warn
                                else -> Color(0xFFE74C3C) // High pollution risk
                            }
                            LinearProgressIndicator(
                                progress = { progressFactor },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(CircleShape),
                                color = barColor,
                                trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f)
                            )
                        }
                    }
                }
            }
        }
    }
}

data class PollutantItem(
    val shortName: String,
    val fullName: String,
    val value: Double?,
    val unit: String,
    val safeLower: Double,
    val dangerThreshold: Double
)

@Composable
fun AiAdvisorySection(
    state: AirQualityUiState.Success,
    aiState: AiAdvisoryState,
    onRequestAdvice: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(2.dp, RoundedCornerShape(16.dp))
            .testTag("ai_health_advisory_card"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.25f)
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.tertiary),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Face,
                        contentDescription = "Gemini Advisor",
                        tint = MaterialTheme.colorScheme.onTertiary
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = "Gemini AI Health Advisory",
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                    Text(
                        text = "Expert outdoor guidelines, activity advice, and exposure limits.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.8f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            when (aiState) {
                is AiAdvisoryState.Idle -> {
                    Button(
                        onClick = onRequestAdvice,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ask_ai_btn"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.tertiary,
                            contentColor = MaterialTheme.colorScheme.onTertiary
                        )
                    ) {
                        Icon(Icons.Default.Star, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Ask AI Health Expert")
                    }
                }
                is AiAdvisoryState.Loading -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator(
                            color = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.testTag("ai_loading_spinner")
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Consulting Gemini Environmental Engine...",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                }
                is AiAdvisoryState.Error -> {
                    Column {
                        Text(
                            text = aiState.message,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = onRequestAdvice,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Retry AI Consult")
                        }
                    }
                }
                is AiAdvisoryState.Success -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
                                RoundedCornerShape(12.dp)
                            )
                            .padding(16.dp)
                    ) {
                        Text(
                            text = "AI Response:",
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = aiState.advice,
                            style = MaterialTheme.typography.bodyMedium,
                            lineHeight = 22.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(
                                onClick = onRequestAdvice,
                                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.tertiary)
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Re-Analyze")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun BookmarkedCityCard(
    bookmark: BookmarkedLocationEntity,
    onSelect: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(1.dp, RoundedCornerShape(16.dp))
            .clickable(onClick = onSelect)
            .testTag("bookmark_card_${bookmark.id}"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)),
        shape = RoundedCornerShape(16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Place,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = bookmark.customName,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Text(
                        text = "Lat: ${String.format("%.4f", bookmark.latitude)}, Lon: ${String.format("%.4f", bookmark.longitude)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier.testTag("delete_bookmark_${bookmark.id}")
            ) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = "Remove Bookmark",
                    tint = MaterialTheme.colorScheme.error.copy(alpha = 0.8f)
                )
            }
        }
    }
}

@Composable
fun HistoryRecordCard(
    record: AqiHistoryEntity,
    onDelete: () -> Unit
) {
    val dateString = remember(record.timestamp) {
        val sdf = SimpleDateFormat("MMM d, yyyy h:mm a", Locale.getDefault())
        sdf.format(Date(record.timestamp))
    }
    val band = AqiBand.fromAqi(record.aqi)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("history_card_${record.id}"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Colored Indicator circle representing AQI
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(band.color),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = record.aqi.toString(),
                            fontWeight = FontWeight.Bold,
                            color = band.onColor,
                            fontSize = 18.sp
                        )
                        Text(
                            text = "AQI",
                            color = band.onColor.copy(alpha = 0.8f),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Spacer(modifier = Modifier.width(16.dp))

                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = record.locationName,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (record.alertTriggered) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "ALERT",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Black,
                                color = MaterialTheme.colorScheme.onError,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(HighlightRed)
                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                    }
                    Text(
                        text = dateString,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "PM2.5: ${record.pm25} · PM10: ${record.pm10} · Ozone: ${record.o3}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                    )
                }
            }

            IconButton(
                onClick = onDelete,
                modifier = Modifier.testTag("delete_log_${record.id}")
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Remove checked log entry",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                )
            }
        }
    }
}

@Composable
fun EmptyStateCard(message: String, icon: ImageVector) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 16.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(54.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
            )
        }
    }
}

@Composable
fun AqiReferenceDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("AQI Index Reference Guide") },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedKeep(8)) {
                item {
                    Text(
                        text = "AeroCheck interprets air toxicity parameters using the official United States Environmental Protection Agency US AQI scales:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
                items(AqiBand.values()) { band ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(band.color.copy(alpha = 0.15f))
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(band.color)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = band.title,
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = band.color
                                )
                                Text(
                                    text = band.description,
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Text(
                                text = band.advisory,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Dismiss Guide")
            }
        }
    )
}

// --- Dynamic Theme Colors Extensions ---

private val HighlightRed = Color(0xFFE74C3C)

// Helper Arrangement replacement to support compilation on some older compiler setups
private fun Arrangement.spacedKeep(size: Int) = Arrangement.spacedBy(size.dp)
