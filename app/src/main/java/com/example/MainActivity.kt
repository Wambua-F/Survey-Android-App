package com.example

import com.example.ui.curve.CircularCurveCalculator
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.text.selection.SelectionContainer
import kotlinx.coroutines.flow.update
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.SurveyPoint
import com.example.ui.theme.MyApplicationTheme
import com.example.util.CoordinateUtils
import com.example.util.CoordinateUtils.METERS_TO_FEET
import com.example.util.TraverseLegInput
import com.example.util.TraverseLegResult
import com.example.util.TraverseResult
import com.example.viewmodel.SurveyViewModel
import kotlin.math.max
import kotlin.math.min

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val viewModel: SurveyViewModel = viewModel()
            val isDarkMode by viewModel.isDarkMode.collectAsStateWithLifecycle()
            MyApplicationTheme(darkTheme = isDarkMode) {
                MainScreen(viewModel = viewModel)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(viewModel: SurveyViewModel = viewModel()) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current

    val points by viewModel.allPoints.collectAsStateWithLifecycle()
    val gpsLat by viewModel.gpsLatitude.collectAsStateWithLifecycle()
    val gpsLon by viewModel.gpsLongitude.collectAsStateWithLifecycle()
    val gpsUtm by viewModel.gpsUtmResult.collectAsStateWithLifecycle()
    val isFetchingLoc by viewModel.isFetchingLocation.collectAsStateWithLifecycle()
    val locError by viewModel.locationError.collectAsStateWithLifecycle()
    val isMetric by viewModel.isMetric.collectAsStateWithLifecycle()
    val isDarkMode by viewModel.isDarkMode.collectAsStateWithLifecycle()

    var activeTab by remember { mutableStateOf(0) } // 0: GPS & Conversions, 1: COGO (Fwd/Bwd), 2: Intersections, 3: Resection & Triangulation, 4: Points Library
    var showAddPointDialog by remember { mutableStateOf(false) }
    var pointsToSaveName by remember { mutableStateOf("") }
    var pointsToSaveE by remember { mutableStateOf("") }
    var pointsToSaveN by remember { mutableStateOf("") }
    var pointsToSaveElev by remember { mutableStateOf("") }
    var pointsToSaveDesc by remember { mutableStateOf("") }

    // Launcher for Location permissions
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val fineGranted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true
        val coarseGranted = permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (fineGranted || coarseGranted) {
            viewModel.fetchCurrentLocation()
        } else {
            Toast.makeText(context, "Location permission is required for auto-zone detection.", Toast.LENGTH_LONG).show()
        }
    }

    // Storage Access Framework launcher to create a CSV document
    val csvExporterLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.openOutputStream(uri)?.use { outputStream ->
                    outputStream.write(viewModel.generateCsvContent().toByteArray(Charsets.UTF_8))
                }
                Toast.makeText(context, "Exported successfully!", Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                Toast.makeText(context, "Failed to export: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    val triggerCsvExport = {
        csvExporterLauncher.launch("survey_export_${System.currentTimeMillis()}.csv")
    }

    // Storage Access Framework launcher to import/read a CSV file
    val csvImporterLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.openInputStream(uri)?.use { inputStream ->
                    val text = inputStream.bufferedReader().readText()
                    val count = viewModel.importPointsFromCsv(text)
                    if (count > 0) {
                        Toast.makeText(context, "Successfully imported $count points from CSV!", Toast.LENGTH_LONG).show()
                    } else {
                        Toast.makeText(context, "No valid coordinate points found in CSV file.", Toast.LENGTH_LONG).show()
                    }
                }
            } catch (e: Exception) {
                Toast.makeText(context, "Failed to import CSV: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    val triggerCsvImport = {
        csvImporterLauncher.launch("*/*")
    }

    Scaffold(
        modifier = Modifier.fillMaxSize().testTag("main_scaffold"),
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Explore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(end = 10.dp).size(24.dp)
                        )
                        androidx.compose.ui.text.buildAnnotatedString {
                            append("SurveyPro ")
                            pushStyle(androidx.compose.ui.text.SpanStyle(
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Normal
                            ))
                            append("Precision")
                            pop()
                        }.let { annotatedString ->
                            Text(
                                text = annotatedString,
                                fontWeight = FontWeight.Bold,
                                fontSize = 20.sp,
                                letterSpacing = 0.15.sp
                            )
                        }
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.toggleTheme() },
                        modifier = Modifier.testTag("theme_toggle_btn")
                    ) {
                        Icon(
                            imageVector = if (isDarkMode) Icons.Default.LightMode else Icons.Default.DarkMode,
                            contentDescription = if (isDarkMode) "Switch to Light Mode" else "Switch to Dark Mode",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    OutlinedButton(
                        onClick = { viewModel.toggleUnits() },
                        modifier = Modifier.padding(end = 4.dp).height(32.dp).testTag("unit_toggle_btn"),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Text(
                            text = if (isMetric) "METRIC (m)" else "IMPERIAL (sft)",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    IconButton(
                        onClick = {
                            triggerCsvExport()
                        },
                        modifier = Modifier.testTag("export_csv_top_button")
                    ) {
                        Icon(Icons.Default.Download, contentDescription = "Export to CSV", tint = MaterialTheme.colorScheme.primary)
                    }
                    IconButton(
                        onClick = {
                            val hasPermission = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                            if (hasPermission) {
                                viewModel.fetchCurrentLocation()
                            } else {
                                locationPermissionLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION
                                    )
                                )
                            }
                        },
                        modifier = Modifier.testTag("gps_refresh_button")
                    ) {
                        if (isFetchingLoc) {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.primary)
                        } else {
                            Icon(Icons.Default.MyLocation, contentDescription = "Get GPS Location", tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                    IconButton(
                        onClick = {
                            pointsToSaveName = "Point ${points.size + 1}"
                            pointsToSaveE = ""
                            pointsToSaveN = ""
                            pointsToSaveElev = "0.0"
                            pointsToSaveDesc = ""
                            showAddPointDialog = true
                        },
                        modifier = Modifier.testTag("add_point_top_button")
                    ) {
                        Icon(Icons.Default.AddLocationAlt, contentDescription = "Add Point", tint = MaterialTheme.colorScheme.primary)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        bottomBar = {
            NavigationBar(
                modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars).testTag("navigation_bar")
            ) {
                NavigationBarItem(
                    selected = activeTab == 0,
                    onClick = { activeTab = 0 },
                    icon = { Icon(Icons.Default.Transform, contentDescription = "UTM Converter") },
                    label = { Text("Converter", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                )
                NavigationBarItem(
                    selected = activeTab == 1,
                    onClick = { activeTab = 1 },
                    icon = { Icon(Icons.Default.Calculate, contentDescription = "COGO") },
                    label = { Text("COGO", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                )
                NavigationBarItem(
                    selected = activeTab == 2,
                    onClick = { activeTab = 2 },
                    icon = { Icon(Icons.Default.CallSplit, contentDescription = "Intersections") },
                    label = { Text("Intersect", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                )
                NavigationBarItem(
                    selected = activeTab == 3,
                    onClick = { activeTab = 3 },
                    icon = { Icon(Icons.Default.Architecture, contentDescription = "Resection") },
                    label = { Text("Resect/Tri", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                )
                NavigationBarItem(
                    selected = activeTab == 4,
                    onClick = { activeTab = 4 },
                    icon = { Icon(Icons.Default.FormatListNumbered, contentDescription = "Points") },
                    label = { Text("Points", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                )
            }
        }
    ) { innerPadding ->
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Sophisticated Dark Location & UTM Status Card
                val utmZoneVal = gpsUtm?.let { "${it.zone}${if (it.isNorthernHemisphere) "N" else "S"}" } ?: "32N"
                val epsgVal = gpsUtm?.let { "EPSG:${32600 + it.zone}" } ?: "EPSG:32632"
                val latVal = gpsLat?.let { String.format("%.6f° %s", kotlin.math.abs(it), if (it >= 0) "N" else "S") } ?: "48.858422° N"
                val lonVal = gpsLon?.let { String.format("%.6f° %s", kotlin.math.abs(it), if (it >= 0) "E" else "W") } ?: "2.294474° E"
                val factor = if (isMetric) 1.0 else CoordinateUtils.METERS_TO_FEET
                val suffix = if (isMetric) "m" else "sft"
                val eastingVal = gpsUtm?.let { String.format("%.1f %s", it.easting * factor, suffix) } ?: "${String.format("%.1f", 448265.5 * factor)} $suffix"
                val northingVal = gpsUtm?.let { String.format("%.1f %s", it.northing * factor, suffix) } ?: "${String.format("%.1f", 5411987.3 * factor)} $suffix"
                val isDemo = gpsUtm == null

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("utm_status_card"),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    ),
                    shape = RoundedCornerShape(24.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            Column {
                                Text(
                                    text = "CURRENT UTM ZONE",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    letterSpacing = 1.sp
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Row(verticalAlignment = Alignment.Bottom) {
                                    Text(
                                        text = utmZoneVal,
                                        style = MaterialTheme.typography.headlineMedium,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = epsgVal,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                        fontFamily = FontFamily.Monospace,
                                        modifier = Modifier.padding(bottom = 2.dp)
                                    )
                                }
                            }

                            // Badge
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(if (isDemo) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.primary)
                                    .clickable {
                                        val hasPermission = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                                        if (hasPermission) {
                                            viewModel.fetchCurrentLocation()
                                        } else {
                                            locationPermissionLauncher.launch(
                                                arrayOf(
                                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                                )
                                            )
                                        }
                                    }
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(RoundedCornerShape(50))
                                            .background(if (isDemo) MaterialTheme.colorScheme.primary else Color(0xFF4CAF50))
                                    )
                                    Text(
                                        text = if (isDemo) "DEMO" else "LIVE",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isDemo) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onPrimary
                                    )
                                }
                            }
                        }

                        Divider(color = MaterialTheme.colorScheme.background.copy(alpha = 0.3f), thickness = 1.dp)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "LATITUDE",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                                )
                                Text(
                                    text = latVal,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "LONGITUDE",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                                )
                                Text(
                                    text = lonVal,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "EASTING",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                                )
                                Text(
                                    text = eastingVal,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "NORTHING",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                                )
                                Text(
                                    text = northingVal,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(
                                onClick = {
                                    val pointName = if (isDemo) "DEMO_EIFFEL" else "GPS_${utmZoneVal}"
                                    val actualEasting = if (isDemo) 448265.5 else (gpsUtm?.easting ?: 0.0)
                                    val actualNorthing = if (isDemo) 5411987.3 else (gpsUtm?.northing ?: 0.0)
                                    val actualLat = if (isDemo) 48.858422 else (gpsLat ?: 0.0)
                                    val actualLon = if (isDemo) 2.294474 else (gpsLon ?: 0.0)
                                    viewModel.savePoint(
                                        name = pointName,
                                        easting = actualEasting,
                                        northing = actualNorthing,
                                        elev = 35.0,
                                        desc = if (isDemo) "Paris Eiffel Tower Demo" else "Saved from live GPS",
                                        lat = actualLat,
                                        lon = actualLon,
                                        utmZone = utmZoneVal
                                    )
                                    Toast.makeText(context, "Saved Point: $pointName", Toast.LENGTH_SHORT).show()
                                },
                                contentPadding = PaddingValues(0.dp)
                            ) {
                                Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Save coordinates to library", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }

                locError?.let { err ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.4f))
                    ) {
                        Text(
                            err,
                            modifier = Modifier.padding(12.dp),
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                // Sub-screens according to Tab
                Box(modifier = Modifier.fillMaxSize().weight(1f)) {
                    when (activeTab) {
                        0 -> ConverterTab(viewModel, points)
                        1 -> CogoTab(viewModel, points)
                        2 -> IntersectionsTab(viewModel, points)
                        3 -> ResectionsTab(viewModel, points)
                        4 -> PointsTab(viewModel, points, triggerCsvExport, triggerCsvImport)
                    }
                }
            }
        }
    }

    // Add Point Dialog
    if (showAddPointDialog) {
        AlertDialog(
            onDismissRequest = { showAddPointDialog = false },
            title = { Text("Add Survey Point") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = pointsToSaveName,
                        onValueChange = { pointsToSaveName = it },
                        label = { Text("Point ID / Name") },
                        modifier = Modifier.fillMaxWidth().testTag("point_name_field")
                    )
                    OutlinedTextField(
                        value = pointsToSaveE,
                        onValueChange = { pointsToSaveE = it },
                        label = { Text("Easting (${if (isMetric) "m" else "sft"})") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth().testTag("point_easting_field")
                    )
                    OutlinedTextField(
                        value = pointsToSaveN,
                        onValueChange = { pointsToSaveN = it },
                        label = { Text("Northing (${if (isMetric) "m" else "sft"})") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth().testTag("point_northing_field")
                    )
                    OutlinedTextField(
                        value = pointsToSaveElev,
                        onValueChange = { pointsToSaveElev = it },
                        label = { Text("Elevation (${if (isMetric) "m" else "sft"}) [Optional]") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = pointsToSaveDesc,
                        onValueChange = { pointsToSaveDesc = it },
                        label = { Text("Description [Optional]") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val e = pointsToSaveE.toDoubleOrNull()
                        val n = pointsToSaveN.toDoubleOrNull()
                        val el = pointsToSaveElev.toDoubleOrNull() ?: 0.0
                        if (pointsToSaveName.trim().isEmpty()) {
                            Toast.makeText(context, "Please enter a valid Point ID", Toast.LENGTH_SHORT).show()
                        } else if (e == null || n == null) {
                            Toast.makeText(context, "Easting and Northing must be valid decimal numbers", Toast.LENGTH_SHORT).show()
                        } else {
                            val factor = if (isMetric) 1.0 else CoordinateUtils.FEET_TO_METERS
                            val eastingMeters = e * factor
                            val northingMeters = n * factor
                            val elevationMeters = el * factor
                            // Compute Lat/Lon using a standard zone (e.g. Zone 30N/31N or convert using a default zone)
                            // We can just leave them 0.0 or convert back if a default zone is supplied
                            val latLon = CoordinateUtils.utmToLatLon(eastingMeters, northingMeters, 30, true)
                            viewModel.savePoint(
                                name = pointsToSaveName.trim(),
                                easting = eastingMeters,
                                northing = northingMeters,
                                elev = elevationMeters,
                                desc = pointsToSaveDesc.trim(),
                                lat = latLon.latitude,
                                lon = latLon.longitude,
                                utmZone = "30N"
                            )
                            showAddPointDialog = false
                            Toast.makeText(context, "Saved Point ${pointsToSaveName.trim()}", Toast.LENGTH_SHORT).show()
                        }
                    },
                    modifier = Modifier.testTag("point_save_confirm")
                ) {
                    Text("Save Point")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddPointDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

// ==================== SCREEN COMPONENTS ====================

@Composable
fun ConverterTab(viewModel: SurveyViewModel, points: List<SurveyPoint>) {
    var subTab by remember { mutableStateOf(0) } // 0: UTM Converter, 1: Scale Factor, 2: Area Tracker

    Column(modifier = Modifier.fillMaxSize()) {
        ScrollableTabRow(selectedTabIndex = subTab) {
            Tab(selected = subTab == 0, onClick = { subTab = 0 }, text = { Text("Coordinate Converter") })
            Tab(selected = subTab == 1, onClick = { subTab = 1 }, text = { Text("Scale Factor Correction") })
            Tab(selected = subTab == 2, onClick = { subTab = 2 }, text = { Text("Google Maps Area Tracker") })
        }

        Box(modifier = Modifier.fillMaxSize().weight(1f)) {
            if (subTab == 0) {
                val context = LocalContext.current
                val clipboardManager = LocalClipboardManager.current

                val isMetric by viewModel.isMetric.collectAsStateWithLifecycle()

                val convLat by viewModel.convLat.collectAsStateWithLifecycle()
                val convLon by viewModel.convLon.collectAsStateWithLifecycle()
                val convUtmResult by viewModel.convUtmResult.collectAsStateWithLifecycle()

                val convEasting by viewModel.convEasting.collectAsStateWithLifecycle()
                val convNorthing by viewModel.convNorthing.collectAsStateWithLifecycle()
                val convZone by viewModel.convZone.collectAsStateWithLifecycle()
                val convIsNorth by viewModel.convIsNorth.collectAsStateWithLifecycle()
                val convLatLonResult by viewModel.convLatLonResult.collectAsStateWithLifecycle()

                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    item {
                        Text(
                            "High-Precision Coordinate Conversions",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            "Convert between geodetic (Latitude/Longitude) and projection (UTM) coordinates utilizing highly precise Krueger projection equations.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    // Lat/Lon to UTM Card
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(
                                    "Latitude / Longitude ➔ UTM",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )

                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    OutlinedTextField(
                                        value = convLat,
                                        onValueChange = {
                                            viewModel.convLat.value = it
                                            viewModel.calculateLatLonToUtm()
                                        },
                                        label = { Text("Latitude (°)") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier.weight(1f).testTag("lat_input_field")
                                    )
                                    OutlinedTextField(
                                        value = convLon,
                                        onValueChange = {
                                            viewModel.convLon.value = it
                                            viewModel.calculateLatLonToUtm()
                                        },
                                        label = { Text("Longitude (°)") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier.weight(1f).testTag("lon_input_field")
                                    )
                                }

                                convUtmResult?.let { res ->
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(MaterialTheme.colorScheme.surfaceColorAtElevation(4.dp))
                                            .padding(12.dp)
                                    ) {
                                        Column {
                                            Text("Calculated UTM Coordinates:", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary)
                                            SelectionContainer {
                                                Text(
                                                    res.format(isMetric),
                                                    style = MaterialTheme.typography.bodyLarge,
                                                    fontFamily = FontFamily.Monospace,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                            Spacer(modifier = Modifier.height(8.dp))
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Button(
                                                    onClick = {
                                                        viewModel.savePoint(
                                                            name = "UTM_${res.zone}${if (res.isNorthernHemisphere) "N" else "S"}_${points.size + 1}",
                                                            easting = res.easting,
                                                            northing = res.northing,
                                                            lat = convLat.toDoubleOrNull() ?: 0.0,
                                                            lon = convLon.toDoubleOrNull() ?: 0.0,
                                                            utmZone = "${res.zone}${if (res.isNorthernHemisphere) "N" else "S"}"
                                                        )
                                                        Toast.makeText(context, "Added to Points Database!", Toast.LENGTH_SHORT).show()
                                                    },
                                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text("Save Point")
                                                }
                                                OutlinedButton(
                                                    onClick = {
                                                        clipboardManager.setText(AnnotatedString(res.format(isMetric)))
                                                        Toast.makeText(context, "Copied coordinates!", Toast.LENGTH_SHORT).show()
                                                    },
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    Icon(Icons.Default.CopyAll, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text("Copy")
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // UTM to Lat/Lon Card
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(
                                    "UTM ➔ Latitude / Longitude",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )

                                OutlinedTextField(
                                    value = convEasting,
                                    onValueChange = {
                                        viewModel.convEasting.value = it
                                        viewModel.calculateUtmToLatLon()
                                    },
                                    label = { Text("Easting (${if (isMetric) "m" else "sft"})") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.fillMaxWidth().testTag("conv_e_field")
                                )

                                OutlinedTextField(
                                    value = convNorthing,
                                    onValueChange = {
                                        viewModel.convNorthing.value = it
                                        viewModel.calculateUtmToLatLon()
                                    },
                                    label = { Text("Northing (${if (isMetric) "m" else "sft"})") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.fillMaxWidth().testTag("conv_n_field")
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedTextField(
                                        value = convZone,
                                        onValueChange = {
                                            viewModel.convZone.value = it
                                            viewModel.calculateUtmToLatLon()
                                        },
                                        label = { Text("UTM Zone") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier.weight(1f).testTag("conv_zone_field")
                                    )

                                    Row(
                                        modifier = Modifier
                                            .weight(1.2f)
                                            .clip(RoundedCornerShape(8.dp))
                                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp)),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        TextButton(
                                            onClick = {
                                                viewModel.convIsNorth.value = true
                                                viewModel.calculateUtmToLatLon()
                                            },
                                            modifier = Modifier.weight(1f),
                                            colors = ButtonDefaults.textButtonColors(
                                                containerColor = if (convIsNorth) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
                                            )
                                        ) {
                                            Text("North", color = if (convIsNorth) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface)
                                        }
                                        TextButton(
                                            onClick = {
                                                viewModel.convIsNorth.value = false
                                                viewModel.calculateUtmToLatLon()
                                            },
                                            modifier = Modifier.weight(1f),
                                            colors = ButtonDefaults.textButtonColors(
                                                containerColor = if (!convIsNorth) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
                                            )
                                        ) {
                                            Text("South", color = if (!convIsNorth) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface)
                                        }
                                    }
                                }

                                convLatLonResult?.let { res ->
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(MaterialTheme.colorScheme.surfaceColorAtElevation(4.dp))
                                            .padding(12.dp)
                                    ) {
                                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(
                                                "High-Precision WGS84 Geodetic Results:",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            HorizontalDivider()
                                            SelectionContainer {
                                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                    Text(
                                                        "Latitude:  ${String.format("%.8f", res.latitude)}°  (${CoordinateUtils.decimalToDMS(res.latitude)})",
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontFamily = FontFamily.Monospace,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                    Text(
                                                        "Longitude: ${String.format("%.8f", res.longitude)}°  (${CoordinateUtils.decimalToDMS(res.longitude)})",
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontFamily = FontFamily.Monospace,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                }
                                            }
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Button(
                                                    onClick = {
                                                        viewModel.savePoint(
                                                            name = "GEO_${points.size + 1}",
                                                            easting = convEasting.toDoubleOrNull() ?: 0.0,
                                                            northing = convNorthing.toDoubleOrNull() ?: 0.0,
                                                            lat = res.latitude,
                                                            lon = res.longitude,
                                                            utmZone = "$convZone${if (convIsNorth) "N" else "S"}"
                                                        )
                                                        Toast.makeText(context, "Added to Points Database!", Toast.LENGTH_SHORT).show()
                                                    },
                                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text("Save Point")
                                                }
                                                OutlinedButton(
                                                    onClick = {
                                                        val textToCopy = "${String.format("%.8f", res.latitude)}, ${String.format("%.8f", res.longitude)}"
                                                        clipboardManager.setText(AnnotatedString(textToCopy))
                                                        Toast.makeText(context, "Copied Decimal Degrees!", Toast.LENGTH_SHORT).show()
                                                    },
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    Icon(Icons.Default.CopyAll, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text("Copy Lat/Lon")
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else if (subTab == 1) {
                com.example.ui.scalefactor.ScaleFactorCalculator(viewModel, points)
            } else {
                GoogleMapsAreaTracker(viewModel, points)
            }
        }
    }
}

@Composable
fun CogoTab(viewModel: SurveyViewModel, points: List<SurveyPoint>) {
    var subTab by remember { mutableStateOf(0) } // 0: Forward, 1: Backward, 2: Traverse, 3: Circular Curve

    Column(modifier = Modifier.fillMaxSize()) {
        ScrollableTabRow(selectedTabIndex = subTab, edgePadding = 0.dp, modifier = Modifier.testTag("cogo_tab_row")) {
            Tab(selected = subTab == 0, onClick = { subTab = 0 }, text = { Text("Forward (Direct)") }, modifier = Modifier.testTag("cogo_tab_fwd"))
            Tab(selected = subTab == 1, onClick = { subTab = 1 }, text = { Text("Inverse (Backward)") }, modifier = Modifier.testTag("cogo_tab_bwd"))
            Tab(selected = subTab == 2, onClick = { subTab = 2 }, text = { Text("Traverse") }, modifier = Modifier.testTag("cogo_tab_traverse"))
            Tab(selected = subTab == 3, onClick = { subTab = 3 }, text = { Text("Circular Curve") }, modifier = Modifier.testTag("cogo_tab_curve"))
        }

        Box(modifier = Modifier.fillMaxSize().weight(1f)) {
            when (subTab) {
                0 -> ForwardCalculator(viewModel, points)
                1 -> BackwardCalculator(viewModel, points)
                2 -> TraverseCalculator(viewModel, points)
                else -> CircularCurveCalculator(viewModel, points)
            }
        }
    }
}

@Composable
fun ForwardCalculator(viewModel: SurveyViewModel, points: List<SurveyPoint>) {
    val context = LocalContext.current
    val isMetric by viewModel.isMetric.collectAsStateWithLifecycle()
    val suffix = if (isMetric) "m" else "sft"

    val fwdStartPointId by viewModel.fwdStartPointId.collectAsStateWithLifecycle()
    val fwdE by viewModel.fwdEasting.collectAsStateWithLifecycle()
    val fwdN by viewModel.fwdNorthing.collectAsStateWithLifecycle()
    val fwdAzimuth by viewModel.fwdAzimuthDMS.collectAsStateWithLifecycle()
    val fwdDist by viewModel.fwdDistance.collectAsStateWithLifecycle()
    val fwdResult by viewModel.fwdResult.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                "Forward Computation",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                "Calculate coordinates of a new point given a start coordinate, bearing/azimuth, and horizontal distance.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Select Starting Point (or type coordinates below)", style = MaterialTheme.typography.labelMedium)
                    PointsDropdown(
                        points = points,
                        selectedPointId = fwdStartPointId,
                        onPointSelected = { viewModel.setFwdStartPoint(it) }
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = fwdE,
                            onValueChange = {
                                viewModel.fwdEasting.value = it
                                viewModel.fwdStartPointId.value = null
                                viewModel.calculateForward()
                            },
                            label = { Text("Easting E1 ($suffix)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f).testTag("fwd_e_field")
                        )
                        OutlinedTextField(
                            value = fwdN,
                            onValueChange = {
                                viewModel.fwdNorthing.value = it
                                viewModel.fwdStartPointId.value = null
                                viewModel.calculateForward()
                            },
                            label = { Text("Northing N1 ($suffix)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f).testTag("fwd_n_field")
                        )
                    }

                    OutlinedTextField(
                        value = fwdAzimuth,
                        onValueChange = {
                            viewModel.fwdAzimuthDMS.value = it
                            viewModel.calculateForward()
                        },
                        label = { Text("Azimuth / Bearing (DMS or DecDeg)") },
                        placeholder = { Text("e.g., 45° 30' 15\" or 45.504") },
                        modifier = Modifier.fillMaxWidth().testTag("fwd_az_field")
                    )

                    OutlinedTextField(
                        value = fwdDist,
                        onValueChange = {
                            viewModel.fwdDistance.value = it
                            viewModel.calculateForward()
                        },
                        label = { Text("Horizontal Distance ($suffix)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth().testTag("fwd_dist_field")
                    )
                }
            }
        }

        fwdResult?.let { (e2, n2) ->
            item {
                val parsedAz = CoordinateUtils.parseDMSToDecimal(fwdAzimuth) ?: 0.0

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f))
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Projected Point (P2) Coordinates:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        HorizontalDivider()
                        Text("Easting (E2): ${String.format("%.4f", e2)} $suffix", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                        Text("Northing (N2): ${String.format("%.4f", n2)} $suffix", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.height(2.dp))
                        Text("Bearing Used: ${CoordinateUtils.decimalToDMS(parsedAz)} (${CoordinateUtils.azimuthToQuadrantBearing(parsedAz)})", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                        Text("Distance Projected: $fwdDist $suffix", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)

                        Spacer(modifier = Modifier.height(4.dp))
                        Button(
                            onClick = {
                                val factor = if (isMetric) 1.0 else CoordinateUtils.FEET_TO_METERS
                                viewModel.savePoint(
                                    name = "FWD_${points.size + 1}",
                                    easting = e2 * factor,
                                    northing = n2 * factor,
                                    desc = "Projected Point from (E:${fwdE}, N:${fwdN}) @ Az:${CoordinateUtils.decimalToDMS(parsedAz)}, Dist:${fwdDist}${suffix}"
                                )
                                Toast.makeText(context, "Saved Point to library!", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Save, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Save Projected Point to Library")
                        }
                    }
                }
            }

            // Visual Plotter of Forward Computation
            item {
                val startE = fwdE.toDoubleOrNull() ?: 0.0
                val startN = fwdN.toDoubleOrNull() ?: 0.0
                SurveyPlotter(
                    points = listOf(
                        Pair("Start P1", Pair(startE, startN)),
                        Pair("Computed P2", Pair(e2, n2))
                    ),
                    lines = listOf(Pair(Pair(startE, startN), Pair(e2, n2))),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp)
                        .clip(RoundedCornerShape(8.dp))
                )
            }
        }
    }
}

@Composable
fun BackwardCalculator(viewModel: SurveyViewModel, points: List<SurveyPoint>) {
    val context = LocalContext.current
    val isMetric by viewModel.isMetric.collectAsStateWithLifecycle()
    val suffix = if (isMetric) "m" else "sft"

    val bwdPointAId by viewModel.bwdPointAId.collectAsStateWithLifecycle()
    val bwdPointBId by viewModel.bwdPointBId.collectAsStateWithLifecycle()
    val bwdEA by viewModel.bwdEA.collectAsStateWithLifecycle()
    val bwdNA by viewModel.bwdNA.collectAsStateWithLifecycle()
    val bwdEB by viewModel.bwdEB.collectAsStateWithLifecycle()
    val bwdNB by viewModel.bwdNB.collectAsStateWithLifecycle()
    val bwdResult by viewModel.bwdResult.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                "Backward (Inverse) Computation",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                "Determine the distance and azimuth (bearing) between two known coordinates.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Point A inputs
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Point A (Start)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    PointsDropdown(
                        points = points,
                        selectedPointId = bwdPointAId,
                        onPointSelected = { viewModel.setBwdPointA(it) }
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = bwdEA,
                            onValueChange = {
                                viewModel.bwdEA.value = it
                                viewModel.bwdPointAId.value = null
                                viewModel.calculateBackward()
                            },
                            label = { Text("Easting A ($suffix)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f).testTag("bwd_ea_field")
                        )
                        OutlinedTextField(
                            value = bwdNA,
                            onValueChange = {
                                viewModel.bwdNA.value = it
                                viewModel.bwdPointAId.value = null
                                viewModel.calculateBackward()
                            },
                            label = { Text("Northing A ($suffix)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f).testTag("bwd_na_field")
                        )
                    }
                }
            }
        }

        // Point B inputs
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Point B (End)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    PointsDropdown(
                        points = points,
                        selectedPointId = bwdPointBId,
                        onPointSelected = { viewModel.setBwdPointB(it) }
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = bwdEB,
                            onValueChange = {
                                viewModel.bwdEB.value = it
                                viewModel.bwdPointBId.value = null
                                viewModel.calculateBackward()
                            },
                            label = { Text("Easting B ($suffix)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f).testTag("bwd_eb_field")
                        )
                        OutlinedTextField(
                            value = bwdNB,
                            onValueChange = {
                                viewModel.bwdNB.value = it
                                viewModel.bwdPointBId.value = null
                                viewModel.calculateBackward()
                            },
                            label = { Text("Northing B ($suffix)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f).testTag("bwd_nb_field")
                        )
                    }
                }
            }
        }

        bwdResult?.let { (dist, az) ->
            item {
                val backAz = (az + 180.0) % 360.0
                val ea = bwdEA.toDoubleOrNull() ?: 0.0
                val na = bwdNA.toDoubleOrNull() ?: 0.0
                val eb = bwdEB.toDoubleOrNull() ?: 0.0
                val nb = bwdNB.toDoubleOrNull() ?: 0.0
                val deltaE = eb - ea
                val deltaN = nb - na

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f))
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Inverse / COGO Results:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        HorizontalDivider()
                        Text("Horizontal Distance: ${String.format("%.4f", dist)} $suffix", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                        Text("Forward Azimuth (DMS): ${CoordinateUtils.decimalToDMS(az)}", style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                        Text("Quadrant Bearing: ${CoordinateUtils.azimuthToQuadrantBearing(az)}", style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace)
                        Text("Back Azimuth: ${CoordinateUtils.decimalToDMS(backAz)} (${String.format("%.4f", backAz)}°)", style = MaterialTheme.typography.bodySmall)
                        Spacer(modifier = Modifier.height(2.dp))
                        Text("ΔEasting (E_B - E_A): ${String.format("%.4f", deltaE)} $suffix", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                        Text("ΔNorthing (N_B - N_A): ${String.format("%.4f", deltaN)} $suffix", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    }
                }
            }

            // Visual Plotter of Backward Computation
            item {
                val ea = bwdEA.toDoubleOrNull() ?: 0.0
                val na = bwdNA.toDoubleOrNull() ?: 0.0
                val eb = bwdEB.toDoubleOrNull() ?: 0.0
                val nb = bwdNB.toDoubleOrNull() ?: 0.0
                SurveyPlotter(
                    points = listOf(
                        Pair("Point A", Pair(ea, na)),
                        Pair("Point B", Pair(eb, nb))
                    ),
                    lines = listOf(Pair(Pair(ea, na), Pair(eb, nb))),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp)
                        .clip(RoundedCornerShape(8.dp))
                )
            }
        }
    }
}

@Composable
fun D3TraversePlotter(
    traverseResult: TraverseResult?,
    legs: List<TraverseLegInput>,
    startName: String,
    startEastingStr: String,
    startNorthingStr: String,
    isClosedLoop: Boolean,
    targetEastingStr: String,
    targetNorthingStr: String,
    showAdjusted: Boolean,
    isMetric: Boolean,
    modifier: Modifier = Modifier
) {
    val factor = if (isMetric) 1.0 else METERS_TO_FEET
    val unitSuffix = if (isMetric) "m" else "sft"

    val startE = (startEastingStr.toDoubleOrNull() ?: 500000.0)
    val startN = (startNorthingStr.toDoubleOrNull() ?: 4000000.0)
    val targetE = if (isClosedLoop) startE else (targetEastingStr.toDoubleOrNull() ?: startE)
    val targetN = if (isClosedLoop) startN else (targetNorthingStr.toDoubleOrNull() ?: startN)

    // Build JSON for legs
    val legsJson = buildString {
        append("[")
        if (traverseResult != null && traverseResult.legResults.isNotEmpty()) {
            traverseResult.legResults.forEachIndexed { idx, legRes ->
                if (idx > 0) append(",")
                val eVal = if (showAdjusted) legRes.adjustedEasting * factor else legRes.unadjustedEasting * factor
                val nVal = if (showAdjusted) legRes.adjustedNorthing * factor else legRes.unadjustedNorthing * factor
                val unadjE = legRes.unadjustedEasting * factor
                val unadjN = legRes.unadjustedNorthing * factor
                append("""{"stationName":"${legRes.stationName}","e":$eVal,"n":$nVal,"unadjE":$unadjE,"unadjN":$unadjN,"bearing":"${legRes.formattedBearing}","dist":${legRes.distance * factor}}""")
            }
        }
        append("]")
    }

    // Build JSON for closing error
    val closingErrorJson = if (traverseResult != null && traverseResult.linearClosingError > 1e-6) {
        val ratioStr = if (traverseResult.relativePrecisionRatio.isInfinite()) "1 : ∞" else "1 : ${String.format("%,d", traverseResult.relativePrecisionRatio.toInt())}"
        val lastE = traverseResult.legResults.lastOrNull()?.let { (if (showAdjusted) it.adjustedEasting else it.unadjustedEasting) * factor } ?: (traverseResult.startEasting * factor)
        val lastN = traverseResult.legResults.lastOrNull()?.let { (if (showAdjusted) it.adjustedNorthing else it.unadjustedNorthing) * factor } ?: (traverseResult.startNorthing * factor)
        buildString {
            append("{")
            append("\"hasError\": true,")
            append("\"deltaE\": ${traverseResult.closingErrorEasting * factor},")
            append("\"deltaN\": ${traverseResult.closingErrorNorthing * factor},")
            append("\"linearError\": ${traverseResult.linearClosingError * factor},")
            append("\"precisionRatio\": \"$ratioStr\",")
            append("\"bearingDms\": \"${traverseResult.closingBearingDms}\",")
            append("\"fromE\": $lastE,")
            append("\"fromN\": $lastN,")
            append("\"toE\": ${traverseResult.targetEasting * factor},")
            append("\"toN\": ${traverseResult.targetNorthing * factor}")
            append("}")
        }
    } else {
        """{"hasError": false}"""
    }

    val htmlContent = generateD3TraverseHtml(
        startName = startName.ifBlank { "STA-0" },
        startE = startE,
        startN = startN,
        isClosedLoop = isClosedLoop,
        targetE = targetE,
        targetN = targetN,
        legsJson = legsJson,
        closingErrorJson = closingErrorJson,
        unitSuffix = unitSuffix,
        showAdjusted = showAdjusted
    )

    AndroidView(
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.setSupportZoom(true)
                settings.builtInZoomControls = false
                webViewClient = WebViewClient()
                loadDataWithBaseURL("https://d3js.org/", htmlContent, "text/html", "UTF-8", null)
            }
        },
        update = { webView ->
            webView.loadDataWithBaseURL("https://d3js.org/", htmlContent, "text/html", "UTF-8", null)
        },
        modifier = modifier.testTag("d3_traverse_webview")
    )
}

fun generateD3TraverseHtml(
    startName: String,
    startE: Double,
    startN: Double,
    isClosedLoop: Boolean,
    targetE: Double,
    targetN: Double,
    legsJson: String,
    closingErrorJson: String,
    unitSuffix: String,
    showAdjusted: Boolean
): String {
    return """
<!DOCTYPE html>
<html>
<head>
    <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no" />
    <style>
        * { box-sizing: border-box; margin: 0; padding: 0; font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif; }
        body { background-color: #0F172A; color: #F8FAFC; width: 100vw; height: 100vh; overflow: hidden; display: flex; flex-direction: column; }
        #chart-container { flex: 1; width: 100%; height: 100%; position: relative; }
        svg { width: 100%; height: 100%; background-color: #0F172A; }
        .grid line { stroke: #334155; stroke-opacity: 0.6; stroke-dasharray: 2,2; }
        .grid path { stroke-width: 0; }
        .axis text { fill: #94A3B8; font-size: 10px; font-weight: 500; }
        .axis path, .axis line { stroke: #475569; }
        
        .traverse-line { fill: none; stroke: #38BDF8; stroke-width: 3.5px; stroke-linejoin: round; stroke-linecap: round; }
        .traverse-line-unadj { fill: none; stroke: #64748B; stroke-width: 2px; stroke-dasharray: 4,4; }
        .closing-error-line { fill: none; stroke: #EF4444; stroke-width: 4px; stroke-dasharray: 6,4; }
        
        .station-node { stroke: #0F172A; stroke-width: 2px; cursor: pointer; }
        .station-start { fill: #10B981; }
        .station-leg { fill: #38BDF8; }
        .station-end { fill: #F59E0B; }
        .station-target { fill: #EC4899; }
        
        .station-label { fill: #F8FAFC; font-size: 11px; font-weight: 700; text-anchor: middle; pointer-events: none; text-shadow: 0 1px 3px rgba(0,0,0,0.9); }
        
        .tooltip {
            position: absolute;
            padding: 8px 12px;
            background: rgba(15, 23, 42, 0.95);
            border: 1px solid #38BDF8;
            border-radius: 8px;
            color: #F8FAFC;
            font-size: 11px;
            pointer-events: none;
            opacity: 0;
            transition: opacity 0.15s ease-in-out;
            box-shadow: 0 10px 15px -3px rgba(0, 0, 0, 0.5);
            z-index: 100;
        }
        
        .error-badge {
            position: absolute;
            top: 8px;
            left: 8px;
            right: 8px;
            background: rgba(239, 68, 68, 0.18);
            border: 1px solid #EF4444;
            color: #FCA5A5;
            padding: 6px 10px;
            border-radius: 6px;
            font-size: 11px;
            font-weight: 600;
            display: flex;
            align-items: center;
            justify-content: space-between;
            z-index: 10;
        }

        .controls {
            position: absolute;
            bottom: 8px;
            right: 8px;
            display: flex;
            gap: 6px;
            z-index: 10;
        }
        .btn {
            background: #1E293B;
            color: #38BDF8;
            border: 1px solid #334155;
            padding: 5px 9px;
            border-radius: 6px;
            font-size: 10px;
            font-weight: 600;
            cursor: pointer;
        }
        .btn:active { background: #334155; }
    </style>
    <script src="https://cdnjs.cloudflare.com/ajax/libs/d3/7.8.5/d3.min.js"></script>
</head>
<body>
    <div id="chart-container">
        <div id="error-badge" class="error-badge" style="display:none;"></div>
        <div id="tooltip" class="tooltip"></div>
        <div class="controls">
            <button class="btn" onclick="resetZoom()">Reset Zoom</button>
        </div>
        <svg id="d3-svg"></svg>
    </div>

    <script>
        const startName = "$startName";
        const startE = $startE;
        const startN = $startN;
        const isClosedLoop = $isClosedLoop;
        const targetE = $targetE;
        const targetN = $targetN;
        const unit = "$unitSuffix";
        const showAdjusted = $showAdjusted;
        
        const legs = $legsJson;
        const closingError = $closingErrorJson;

        let zoomBehavior, svg, gMain, xDomainInitial, yDomainInitial;

        function renderD3() {
            if (typeof d3 === 'undefined') {
                setTimeout(renderD3, 100);
                return;
            }

            const container = document.getElementById('chart-container');
            const width = container.clientWidth || 360;
            const height = container.clientHeight || 280;

            d3.select("#d3-svg").selectAll("*").remove();

            svg = d3.select("#d3-svg")
                .attr("width", width)
                .attr("height", height);

            const defs = svg.append("defs");
            defs.append("marker")
                .attr("id", "arrow-traverse")
                .attr("viewBox", "0 0 10 10")
                .attr("refX", 18)
                .attr("refY", 5)
                .attr("markerWidth", 6)
                .attr("markerHeight", 6)
                .attr("orient", "auto-start-reverse")
                .append("path")
                .attr("d", "M 0 0 L 10 5 L 0 10 z")
                .attr("fill", "#38BDF8");

            defs.append("marker")
                .attr("id", "arrow-error")
                .attr("viewBox", "0 0 10 10")
                .attr("refX", 12)
                .attr("refY", 5)
                .attr("markerWidth", 7)
                .attr("markerHeight", 7)
                .attr("orient", "auto-start-reverse")
                .append("path")
                .attr("d", "M 0 0 L 10 5 L 0 10 z")
                .attr("fill", "#EF4444");

            let points = [{ name: startName, e: startE, n: startN, type: "start" }];
            let unadjPoints = [{ name: startName, e: startE, n: startN }];

            legs.forEach((leg, i) => {
                points.push({
                    name: leg.stationName,
                    e: leg.e,
                    n: leg.n,
                    unadjE: leg.unadjE,
                    unadjN: leg.unadjN,
                    bearing: leg.bearing,
                    dist: leg.dist,
                    type: (i === legs.length - 1) ? "end" : "leg"
                });
                unadjPoints.push({
                    name: leg.stationName,
                    e: leg.unadjE,
                    n: leg.unadjN
                });
            });

            if (!isClosedLoop) {
                points.push({ name: "Target Station", e: targetE, n: targetN, type: "target" });
            }

            let allE = points.map(p => p.e).concat(unadjPoints.map(p => p.e));
            let allN = points.map(p => p.n).concat(unadjPoints.map(p => p.n));
            if (!isClosedLoop) { allE.push(targetE); allN.push(targetN); }

            let minE = d3.min(allE), maxE = d3.max(allE);
            let minN = d3.min(allN), maxN = d3.max(allN);

            let rangeE = (maxE - minE) || 10;
            let rangeN = (maxN - minN) || 10;
            let padE = rangeE * 0.20;
            let padN = rangeN * 0.20;

            xDomainInitial = [minE - padE, maxE + padE];
            yDomainInitial = [minN - padN, maxN + padN];

            const margin = { top: 35, right: 20, bottom: 35, left: 55 };
            const innerWidth = width - margin.left - margin.right;
            const innerHeight = height - margin.top - margin.bottom;

            const xScale = d3.scaleLinear().domain(xDomainInitial).range([0, innerWidth]);
            const yScale = d3.scaleLinear().domain(yDomainInitial).range([innerHeight, 0]);

            const gChart = svg.append("g")
                .attr("transform", "translate(" + margin.left + "," + margin.top + ")");

            defs.append("clipPath")
                .attr("id", "clip")
                .append("rect")
                .attr("width", innerWidth)
                .attr("height", innerHeight);

            const xAxisG = gChart.append("g")
                .attr("class", "axis x-axis")
                .attr("transform", "translate(0," + innerHeight + ")");

            const yAxisG = gChart.append("g")
                .attr("class", "axis y-axis");

            const gridG = gChart.append("g")
                .attr("class", "grid")
                .attr("clip-path", "url(#clip)");

            gMain = gChart.append("g")
                .attr("clip-path", "url(#clip)");

            function updateAxes(newXScale, newYScale) {
                const xAxis = d3.axisBottom(newXScale).ticks(5).tickFormat(d3.format(",.1f"));
                const yAxis = d3.axisLeft(newYScale).ticks(5).tickFormat(d3.format(",.1f"));
                xAxisG.call(xAxis);
                yAxisG.call(yAxis);

                gridG.selectAll("*").remove();
                gridG.append("g")
                    .call(d3.axisBottom(newXScale).ticks(5).tickSize(innerHeight).tickFormat(""))
                    .selectAll("line").attr("stroke", "#334155").attr("stroke-dasharray", "2,2");
                gridG.append("g")
                    .call(d3.axisLeft(newYScale).ticks(5).tickSize(-innerWidth).tickFormat(""))
                    .selectAll("line").attr("stroke", "#334155").attr("stroke-dasharray", "2,2");
            }

            updateAxes(xScale, yScale);

            const lineGen = d3.line()
                .x(function(d) { return xScale(d.e); })
                .y(function(d) { return yScale(d.n); });

            if (showAdjusted && legs.length > 0) {
                gMain.append("path")
                    .datum(unadjPoints)
                    .attr("class", "traverse-line-unadj")
                    .attr("d", lineGen);
            }

            gMain.append("path")
                .datum(points)
                .attr("class", "traverse-line")
                .attr("marker-mid", "url(#arrow-traverse)")
                .attr("d", lineGen);

            if (closingError && closingError.hasError) {
                const errLineData = [
                    { e: closingError.fromE, n: closingError.fromN },
                    { e: closingError.toE, n: closingError.toN }
                ];

                gMain.append("path")
                    .datum(errLineData)
                    .attr("class", "closing-error-line")
                    .attr("marker-end", "url(#arrow-error)")
                    .attr("d", lineGen);

                gMain.append("circle")
                    .attr("cx", xScale(closingError.fromE))
                    .attr("cy", yScale(closingError.fromN))
                    .attr("r", 9)
                    .attr("fill", "none")
                    .attr("stroke", "#EF4444")
                    .attr("stroke-width", 2.5);

                const badge = document.getElementById("error-badge");
                badge.style.display = "flex";
                badge.innerHTML = "<span>⚠️ <b>Closing Error:</b> " + closingError.linearError.toFixed(4) + " " + unit + " (" + closingError.precisionRatio + ")</span> <span>Brg: " + closingError.bearingDms + "</span>";
            } else {
                document.getElementById("error-badge").style.display = "none";
            }

            const nodesG = gMain.selectAll(".station-node-group")
                .data(points)
                .enter()
                .append("g")
                .attr("class", "station-node-group")
                .attr("transform", function(d) { return "translate(" + xScale(d.e) + "," + yScale(d.n) + ")"; });

            nodesG.append("circle")
                .attr("r", function(d) { return d.type === "start" ? 7 : 5; })
                .attr("class", function(d) {
                    if (d.type === "start") return "station-node station-start";
                    if (d.type === "target") return "station-node station-target";
                    if (d.type === "end") return "station-node station-end";
                    return "station-node station-leg";
                })
                .on("mouseover", function(event, d) { showTooltip(event, d); })
                .on("mouseout", hideTooltip);

            nodesG.append("text")
                .attr("class", "station-label")
                .attr("y", -11)
                .text(function(d) { return d.name; });

            zoomBehavior = d3.zoom()
                .scaleExtent([0.3, 20])
                .on("zoom", function(event) {
                    const newX = event.transform.rescaleX(xScale);
                    const newY = event.transform.rescaleY(yScale);
                    updateAxes(newX, newY);
                    gMain.attr("transform", event.transform);
                });

            svg.call(zoomBehavior);

            svg.append("text")
                .attr("x", width / 2)
                .attr("y", height - 6)
                .attr("text-anchor", "middle")
                .attr("fill", "#94A3B8")
                .attr("font-size", "10px")
                .text("Easting (" + unit + ")");

            svg.append("text")
                .attr("transform", "rotate(-90)")
                .attr("x", -height / 2)
                .attr("y", 14)
                .attr("text-anchor", "middle")
                .attr("fill", "#94A3B8")
                .attr("font-size", "10px")
                .text("Northing (" + unit + ")");
        }

        function showTooltip(event, d) {
            const tt = document.getElementById("tooltip");
            tt.style.opacity = "1";
            tt.style.left = Math.min(event.clientX + 10, window.innerWidth - 150) + "px";
            tt.style.top = Math.max(10, event.clientY - 40) + "px";

            let content = "<b>Station:</b> " + d.name + "<br/>";
            content += "<b>Easting:</b> " + d.e.toFixed(3) + " " + unit + "<br/>";
            content += "<b>Northing:</b> " + d.n.toFixed(3) + " " + unit;
            if (d.bearing) {
                content += "<br/><b>Bearing:</b> " + d.bearing + "<br/><b>Distance:</b> " + d.dist.toFixed(3) + " " + unit;
            }
            tt.innerHTML = content;
        }

        function hideTooltip() {
            document.getElementById("tooltip").style.opacity = "0";
        }

        function resetZoom() {
            if (svg && zoomBehavior) {
                svg.transition().duration(500).call(zoomBehavior.transform, d3.zoomIdentity);
            }
        }

        window.onload = renderD3;
        window.onresize = renderD3;
    </script>
</body>
</html>
    """.trimIndent()
}


@Composable
fun TraverseCalculator(viewModel: SurveyViewModel, points: List<SurveyPoint>) {
    val context = LocalContext.current
    val isMetric by viewModel.isMetric.collectAsStateWithLifecycle()
    val suffix = if (isMetric) "m" else "sft"

    val startPointId by viewModel.traverseStartPointId.collectAsStateWithLifecycle()
    val startPointName by viewModel.traverseStartPointName.collectAsStateWithLifecycle()
    val startEasting by viewModel.traverseStartEasting.collectAsStateWithLifecycle()
    val startNorthing by viewModel.traverseStartNorthing.collectAsStateWithLifecycle()
    val startElevation by viewModel.traverseStartElevation.collectAsStateWithLifecycle()

    val isClosedLoop by viewModel.traverseIsClosedLoop.collectAsStateWithLifecycle()
    val targetEasting by viewModel.traverseTargetEasting.collectAsStateWithLifecycle()
    val targetNorthing by viewModel.traverseTargetNorthing.collectAsStateWithLifecycle()
    val targetElevation by viewModel.traverseTargetElevation.collectAsStateWithLifecycle()

    val legs by viewModel.traverseLegs.collectAsStateWithLifecycle()
    val traverseResult by viewModel.traverseResult.collectAsStateWithLifecycle()

    var newLegName by remember { mutableStateOf("") }
    var newLegBearing by remember { mutableStateOf("") }
    var newLegDist by remember { mutableStateOf("") }
    var newLegDeltaElev by remember { mutableStateOf("0.0") }

    var showAdjusted by remember { mutableStateOf(true) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Surveyor's Traverse & Closure Analysis",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Button(
                            onClick = { viewModel.loadSampleTraverse() },
                            modifier = Modifier.testTag("traverse_sample_btn")
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Sample Loop")
                        }
                    }
                    Text(
                        "Input bearings and horizontal distances for sequential traverse legs to compute coordinates, closing error, precision ratio, and Bowditch (Compass Rule) corrections.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // --- Start Point & Traverse Mode Setup ---
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("1. Traverse Mode & Initial Station", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)

                    // Mode Selection
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = isClosedLoop,
                            onClick = {
                                viewModel.traverseIsClosedLoop.value = true
                                viewModel.calculateTraverse()
                            },
                            label = { Text("Closed Loop") },
                            leadingIcon = if (isClosedLoop) { { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) } } else null,
                            modifier = Modifier.testTag("traverse_mode_closed_loop")
                        )
                        FilterChip(
                            selected = !isClosedLoop,
                            onClick = {
                                viewModel.traverseIsClosedLoop.value = false
                                viewModel.calculateTraverse()
                            },
                            label = { Text("Closed Link (Target Station)") },
                            leadingIcon = if (!isClosedLoop) { { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) } } else null,
                            modifier = Modifier.testTag("traverse_mode_closed_link")
                        )
                    }

                    // Select Initial Point from Library
                    if (points.isNotEmpty()) {
                        var expandedStart by remember { mutableStateOf(false) }
                        Box {
                            OutlinedButton(
                                onClick = { expandedStart = true },
                                modifier = Modifier.fillMaxWidth().testTag("traverse_start_point_dropdown")
                            ) {
                                Text(if (startPointId != null) "Start Point: $startPointName" else "Select Start Point from Library")
                                Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                            }
                            DropdownMenu(
                                expanded = expandedStart,
                                onDismissRequest = { expandedStart = false },
                                modifier = Modifier.fillMaxWidth(0.9f)
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Custom Coordinates (Manual Entry)") },
                                    onClick = {
                                        viewModel.selectTraverseStartPoint(null)
                                        expandedStart = false
                                    }
                                )
                                HorizontalDivider()
                                points.forEach { pt ->
                                    DropdownMenuItem(
                                        text = { Text("${pt.name} (E:${String.format("%.1f", pt.easting)}, N:${String.format("%.1f", pt.northing)})") },
                                        onClick = {
                                            viewModel.selectTraverseStartPoint(pt)
                                            expandedStart = false
                                            viewModel.calculateTraverse()
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // Initial Station Coordinate Fields
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = startPointName,
                            onValueChange = {
                                viewModel.traverseStartPointName.value = it
                                viewModel.calculateTraverse()
                            },
                            label = { Text("Station Name") },
                            modifier = Modifier.weight(1f).testTag("traverse_start_name_input")
                        )
                        OutlinedTextField(
                            value = startElevation,
                            onValueChange = {
                                viewModel.traverseStartElevation.value = it
                                viewModel.calculateTraverse()
                            },
                            label = { Text("Elev ($suffix)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f).testTag("traverse_start_elev_input")
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = startEasting,
                            onValueChange = {
                                viewModel.traverseStartEasting.value = it
                                viewModel.calculateTraverse()
                            },
                            label = { Text("Start Easting ($suffix)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f).testTag("traverse_start_easting_input")
                        )
                        OutlinedTextField(
                            value = startNorthing,
                            onValueChange = {
                                viewModel.traverseStartNorthing.value = it
                                viewModel.calculateTraverse()
                            },
                            label = { Text("Start Northing ($suffix)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f).testTag("traverse_start_northing_input")
                        )
                    }

                    // If Closed Link, show Target Coordinates
                    if (!isClosedLoop) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                        Text("Target End Station Coordinates", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = targetEasting,
                                onValueChange = {
                                    viewModel.traverseTargetEasting.value = it
                                    viewModel.calculateTraverse()
                                },
                                label = { Text("Target Easting ($suffix)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f).testTag("traverse_target_easting_input")
                            )
                            OutlinedTextField(
                                value = targetNorthing,
                                onValueChange = {
                                    viewModel.traverseTargetNorthing.value = it
                                    viewModel.calculateTraverse()
                                },
                                label = { Text("Target Northing ($suffix)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f).testTag("traverse_target_northing_input")
                            )
                        }
                    }
                }
            }
        }

        // --- Section 2: Add Traverse Leg ---
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("2. Add Traverse Leg", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = newLegName,
                            onValueChange = { newLegName = it },
                            label = { Text("Station Name") },
                            placeholder = { Text("e.g. STA-${legs.size + 1}") },
                            modifier = Modifier.weight(1f).testTag("traverse_leg_name_input")
                        )
                        OutlinedTextField(
                            value = newLegBearing,
                            onValueChange = { newLegBearing = it },
                            label = { Text("Bearing / Azimuth") },
                            placeholder = { Text("N 45°30'E or 125.5") },
                            modifier = Modifier.weight(1.5f).testTag("traverse_leg_bearing_input")
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = newLegDist,
                            onValueChange = { newLegDist = it },
                            label = { Text("Distance ($suffix)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f).testTag("traverse_leg_dist_input")
                        )
                        OutlinedTextField(
                            value = newLegDeltaElev,
                            onValueChange = { newLegDeltaElev = it },
                            label = { Text("Δ Elevation ($suffix)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f).testTag("traverse_leg_delev_input")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Formats: '125.5', '125 30 00', 'N 45°30\'E', 'S 30 W'",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                        Button(
                            onClick = {
                                if (newLegBearing.isNotBlank() && newLegDist.isNotBlank()) {
                                    val defaultName = if (newLegName.isNotBlank()) newLegName else "STA-${legs.size + 1}"
                                    viewModel.addTraverseLeg(
                                        stationName = defaultName,
                                        bearingOrAzimuth = newLegBearing,
                                        distanceStr = newLegDist,
                                        deltaElevStr = if (newLegDeltaElev.isNotBlank()) newLegDeltaElev else "0.0"
                                    )
                                    newLegName = ""
                                    newLegBearing = ""
                                    newLegDist = ""
                                    newLegDeltaElev = "0.0"
                                } else {
                                    Toast.makeText(context, "Please enter bearing/azimuth and distance", Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier.testTag("traverse_add_leg_btn")
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Add Leg")
                        }
                    }
                }
            }
        }

        // --- Section 3: Legs List ---
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "3. Traverse Legs (${legs.size} legs)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        if (legs.isNotEmpty()) {
                            TextButton(
                                onClick = { viewModel.clearTraverseLegs() },
                                modifier = Modifier.testTag("traverse_clear_btn")
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Clear All", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }

                    if (legs.isEmpty()) {
                        Text(
                            "No legs added yet. Enter bearings & distances above or click 'Sample Loop'.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    } else {
                        legs.forEachIndexed { index, leg ->
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(24.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Text("${index + 1}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimary)
                                            }
                                        }
                                        Column {
                                            Text(
                                                "Station: ${leg.stationName}",
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                "Bearing: ${leg.bearingOrAzimuth} | Dist: ${String.format("%.3f", leg.distance)} $suffix",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = { viewModel.removeTraverseLeg(index) },
                                        modifier = Modifier.testTag("traverse_delete_leg_$index")
                                    ) {
                                        Icon(Icons.Default.Close, contentDescription = "Delete Leg", tint = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // --- Real-Time D3.js Traverse Line-Graph Preview Card ---
        item {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                modifier = Modifier.fillMaxWidth().testTag("traverse_d3_preview_card")
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.Default.ShowChart,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                "Real-Time D3.js Traverse Path Preview",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                "${legs.size} Segments",
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    Text(
                        "Interactive D3.js vector line graph updating in real time as segments are added, highlighting station nodes, directional leg vectors, and the closing error misclosure vector.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    D3TraversePlotter(
                        traverseResult = traverseResult,
                        legs = legs,
                        startName = startPointName,
                        startEastingStr = startEasting,
                        startNorthingStr = startNorthing,
                        isClosedLoop = isClosedLoop,
                        targetEastingStr = targetEasting,
                        targetNorthingStr = targetNorthing,
                        showAdjusted = showAdjusted,
                        isMetric = isMetric,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(340.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                    )
                }
            }
        }

        // --- Section 4: Results & Closure Error Analysis ---
        if (traverseResult != null) {
            val res = traverseResult!!
            item {
                val factor = if (isMetric) 1.0 else METERS_TO_FEET
                val totalDistConv = res.totalDistance * factor
                val linErrConv = res.linearClosingError * factor
                val errEastingConv = res.closingErrorEasting * factor
                val errNorthingConv = res.closingErrorNorthing * factor

                val ratioFormatted = if (res.relativePrecisionRatio.isInfinite()) "1 : ∞ (Exact Closure)" else "1 : ${String.format("%,d", res.relativePrecisionRatio.toInt())}"

                val isHighPrecision = res.relativePrecisionRatio >= 5000.0

                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (isHighPrecision) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f) else MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f)
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("traverse_results_card")
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Traverse Closure & Error Analysis",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (isHighPrecision) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                            )
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (isHighPrecision) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                            ) {
                                Text(
                                    ratioFormatted,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        HorizontalDivider()

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text("Total Perimeter:", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                                Text("${String.format("%.3f", totalDistConv)} $suffix", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                            }
                            Column {
                                Text("Linear Misclosure:", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                                Text("${String.format("%.4f", linErrConv)} $suffix", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                            }
                            Column {
                                Text("Error Bearing:", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                                Text(res.closingBearingDms, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Easting Error (ΔE): ${String.format("%.4f", errEastingConv)} $suffix", style = MaterialTheme.typography.bodySmall)
                            Text("Northing Error (ΔN): ${String.format("%.4f", errNorthingConv)} $suffix", style = MaterialTheme.typography.bodySmall)
                        }

                        HorizontalDivider()

                        // Adjustment Mode Toggle
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Coordinate Table Display:", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilterChip(
                                    selected = showAdjusted,
                                    onClick = { showAdjusted = true },
                                    label = { Text("Bowditch Adjusted") },
                                    modifier = Modifier.testTag("traverse_toggle_adjusted")
                                )
                                FilterChip(
                                    selected = !showAdjusted,
                                    onClick = { showAdjusted = false },
                                    label = { Text("Raw Unadjusted") },
                                    modifier = Modifier.testTag("traverse_toggle_unadjusted")
                                )
                            }
                        }

                        // Station Coordinates Table
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            // Header row
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .padding(6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Station", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(0.8f))
                                Text("Easting ($suffix)", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1.2f))
                                Text("Northing ($suffix)", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1.2f))
                                Text("Elev ($suffix)", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(0.8f))
                            }

                            // Start station
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(res.startPointName, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(0.8f))
                                Text(String.format("%.4f", res.startEasting * factor), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1.2f))
                                Text(String.format("%.4f", res.startNorthing * factor), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1.2f))
                                Text(String.format("%.2f", res.startElevation * factor), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(0.8f))
                            }

                            // Legs
                            res.legResults.forEach { legRes ->
                                val eVal = if (showAdjusted) legRes.adjustedEasting else legRes.unadjustedEasting
                                val nVal = if (showAdjusted) legRes.adjustedNorthing else legRes.unadjustedNorthing
                                val elVal = if (showAdjusted) legRes.adjustedElevation else legRes.unadjustedElevation

                                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(legRes.stationName, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(0.8f))
                                    Text(String.format("%.4f", eVal * factor), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1.2f))
                                    Text(String.format("%.4f", nVal * factor), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1.2f))
                                    Text(String.format("%.2f", elVal * factor), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(0.8f))
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(4.dp))

                        // Action Buttons: Save to Library
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    val count = viewModel.saveTraverseStationsToDatabase(saveAdjusted = showAdjusted)
                                    Toast.makeText(context, "Saved $count traverse stations to Points Library!", Toast.LENGTH_LONG).show()
                                },
                                modifier = Modifier.weight(1f).testTag("traverse_save_points_btn")
                            ) {
                                Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Save Stations to Library")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun IntersectionsTab(viewModel: SurveyViewModel, points: List<SurveyPoint>) {
    val isMetric by viewModel.isMetric.collectAsStateWithLifecycle()
    val suffix = if (isMetric) "m" else "sft"

    val method by viewModel.intersectMethod.collectAsStateWithLifecycle()
    val intPointAId by viewModel.intPointAId.collectAsStateWithLifecycle()
    val intPointBId by viewModel.intPointBId.collectAsStateWithLifecycle()
    val intEA by viewModel.intEA.collectAsStateWithLifecycle()
    val intNA by viewModel.intNA.collectAsStateWithLifecycle()
    val intEB by viewModel.intEB.collectAsStateWithLifecycle()
    val intNB by viewModel.intNB.collectAsStateWithLifecycle()

    // Methods sub-params
    val intAzA by viewModel.intAzA_DMS.collectAsStateWithLifecycle()
    val intAzB by viewModel.intAzB_DMS.collectAsStateWithLifecycle()
    val bbResult by viewModel.intBBResult.collectAsStateWithLifecycle()

    val intDistA by viewModel.intDistA.collectAsStateWithLifecycle()
    val intDistB by viewModel.intDistB.collectAsStateWithLifecycle()
    val ddResult by viewModel.intDDResult.collectAsStateWithLifecycle()

    val intAzA_BD by viewModel.intAzA_BD_DMS.collectAsStateWithLifecycle()
    val intDistB_BD by viewModel.intDistB_BD.collectAsStateWithLifecycle()
    val bdResult by viewModel.intBDResult.collectAsStateWithLifecycle()

    // Line-Line 4-Point Intersection sub-params
    val intLLP1Id by viewModel.intLLP1Id.collectAsStateWithLifecycle()
    val intLLP2Id by viewModel.intLLP2Id.collectAsStateWithLifecycle()
    val intLLP3Id by viewModel.intLLP3Id.collectAsStateWithLifecycle()
    val intLLP4Id by viewModel.intLLP4Id.collectAsStateWithLifecycle()

    val intLLE1 by viewModel.intLLE1.collectAsStateWithLifecycle()
    val intLLN1 by viewModel.intLLN1.collectAsStateWithLifecycle()
    val intLLE2 by viewModel.intLLE2.collectAsStateWithLifecycle()
    val intLLN2 by viewModel.intLLN2.collectAsStateWithLifecycle()

    val intLLE3 by viewModel.intLLE3.collectAsStateWithLifecycle()
    val intLLN3 by viewModel.intLLN3.collectAsStateWithLifecycle()
    val intLLE4 by viewModel.intLLE4.collectAsStateWithLifecycle()
    val intLLN4 by viewModel.intLLN4.collectAsStateWithLifecycle()

    val llResult by viewModel.intLLResult.collectAsStateWithLifecycle()

    val context = LocalContext.current

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                "Coordinate Intersections",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                "Calculate crossing coordinates using Line-Line (4 points), Bearing-Bearing, Distance-Distance, or Bearing-Distance models.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Method Selection
        item {
            ScrollableTabRow(
                selectedTabIndex = method,
                edgePadding = 0.dp,
                modifier = Modifier.fillMaxWidth().testTag("intersection_tabs")
            ) {
                Tab(selected = method == 0, onClick = { viewModel.intersectMethod.value = 0; viewModel.calculateIntersection() }, text = { Text("Bearing-Bearing") })
                Tab(selected = method == 1, onClick = { viewModel.intersectMethod.value = 1; viewModel.calculateIntersection() }, text = { Text("Distance-Distance") })
                Tab(selected = method == 2, onClick = { viewModel.intersectMethod.value = 2; viewModel.calculateIntersection() }, text = { Text("Bearing-Distance") })
                Tab(selected = method == 3, onClick = { viewModel.intersectMethod.value = 3; viewModel.calculateIntersection() }, text = { Text("Line-Line (4-Point)") })
            }
        }

        if (method == 3) {
            // Line 1 inputs (P1 & P2)
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Line 1 (Points 1 & 2)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        Text("Point 1 (Start)", style = MaterialTheme.typography.labelMedium)
                        PointsDropdown(points, intLLP1Id) { viewModel.setIntLLP1(it) }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = intLLE1,
                                onValueChange = { viewModel.intLLE1.value = it; viewModel.intLLP1Id.value = null; viewModel.calculateIntersection() },
                                label = { Text("Easting 1 ($suffix)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = intLLN1,
                                onValueChange = { viewModel.intLLN1.value = it; viewModel.intLLP1Id.value = null; viewModel.calculateIntersection() },
                                label = { Text("Northing 1 ($suffix)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                        }

                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                        Text("Point 2 (End)", style = MaterialTheme.typography.labelMedium)
                        PointsDropdown(points, intLLP2Id) { viewModel.setIntLLP2(it) }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = intLLE2,
                                onValueChange = { viewModel.intLLE2.value = it; viewModel.intLLP2Id.value = null; viewModel.calculateIntersection() },
                                label = { Text("Easting 2 ($suffix)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = intLLN2,
                                onValueChange = { viewModel.intLLN2.value = it; viewModel.intLLP2Id.value = null; viewModel.calculateIntersection() },
                                label = { Text("Northing 2 ($suffix)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            // Line 2 inputs (P3 & P4)
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Line 2 (Points 3 & 4)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        Text("Point 3 (Start)", style = MaterialTheme.typography.labelMedium)
                        PointsDropdown(points, intLLP3Id) { viewModel.setIntLLP3(it) }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = intLLE3,
                                onValueChange = { viewModel.intLLE3.value = it; viewModel.intLLP3Id.value = null; viewModel.calculateIntersection() },
                                label = { Text("Easting 3 ($suffix)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = intLLN3,
                                onValueChange = { viewModel.intLLN3.value = it; viewModel.intLLP3Id.value = null; viewModel.calculateIntersection() },
                                label = { Text("Northing 3 ($suffix)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                        }

                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                        Text("Point 4 (End)", style = MaterialTheme.typography.labelMedium)
                        PointsDropdown(points, intLLP4Id) { viewModel.setIntLLP4(it) }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = intLLE4,
                                onValueChange = { viewModel.intLLE4.value = it; viewModel.intLLP4Id.value = null; viewModel.calculateIntersection() },
                                label = { Text("Easting 4 ($suffix)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = intLLN4,
                                onValueChange = { viewModel.intLLN4.value = it; viewModel.intLLP4Id.value = null; viewModel.calculateIntersection() },
                                label = { Text("Northing 4 ($suffix)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        } else {
            // Point A inputs
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Point A Reference", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        PointsDropdown(
                            points = points,
                            selectedPointId = intPointAId,
                            onPointSelected = { viewModel.setIntPointA(it) }
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = intEA,
                                onValueChange = {
                                    viewModel.intEA.value = it
                                    viewModel.intPointAId.value = null
                                    viewModel.calculateIntersection()
                                },
                                label = { Text("Easting A ($suffix)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f).testTag("int_ea_field")
                            )
                            OutlinedTextField(
                                value = intNA,
                                onValueChange = {
                                    viewModel.intNA.value = it
                                    viewModel.intPointAId.value = null
                                    viewModel.calculateIntersection()
                                },
                                label = { Text("Northing A ($suffix)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f).testTag("int_na_field")
                            )
                        }
                    }
                }
            }

            // Point B inputs
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Point B Reference", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        PointsDropdown(
                            points = points,
                            selectedPointId = intPointBId,
                            onPointSelected = { viewModel.setIntPointB(it) }
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = intEB,
                                onValueChange = {
                                    viewModel.intEB.value = it
                                    viewModel.intPointBId.value = null
                                    viewModel.calculateIntersection()
                                },
                                label = { Text("Easting B ($suffix)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f).testTag("int_eb_field")
                            )
                            OutlinedTextField(
                                value = intNB,
                                onValueChange = {
                                    viewModel.intNB.value = it
                                    viewModel.intPointBId.value = null
                                    viewModel.calculateIntersection()
                                },
                                label = { Text("Northing B ($suffix)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f).testTag("int_nb_field")
                            )
                        }
                    }
                }
            }

            // Method parameters
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Intersection Inputs", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)

                        if (method == 0) {
                            OutlinedTextField(
                                value = intAzA,
                                onValueChange = {
                                    viewModel.intAzA_DMS.value = it
                                    viewModel.calculateIntersection()
                                },
                                label = { Text("Azimuth from Point A (DMS or DecDeg)") },
                                modifier = Modifier.fillMaxWidth().testTag("int_az_a_field")
                            )
                            OutlinedTextField(
                                value = intAzB,
                                onValueChange = {
                                    viewModel.intAzB_DMS.value = it
                                    viewModel.calculateIntersection()
                                },
                                label = { Text("Azimuth from Point B (DMS or DecDeg)") },
                                modifier = Modifier.fillMaxWidth().testTag("int_az_b_field")
                            )
                        } else if (method == 1) {
                            OutlinedTextField(
                                value = intDistA,
                                onValueChange = {
                                    viewModel.intDistA.value = it
                                    viewModel.calculateIntersection()
                                },
                                label = { Text("Distance from Point A ($suffix)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.fillMaxWidth().testTag("int_dist_a_field")
                            )
                            OutlinedTextField(
                                value = intDistB,
                                onValueChange = {
                                    viewModel.intDistB.value = it
                                    viewModel.calculateIntersection()
                                },
                                label = { Text("Distance from Point B ($suffix)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.fillMaxWidth().testTag("int_dist_b_field")
                            )
                        } else {
                            OutlinedTextField(
                                value = intAzA_BD,
                                onValueChange = {
                                    viewModel.intAzA_BD_DMS.value = it
                                    viewModel.calculateIntersection()
                                },
                                label = { Text("Azimuth from Point A (DMS or DecDeg)") },
                                modifier = Modifier.fillMaxWidth().testTag("int_az_abd_field")
                            )
                            OutlinedTextField(
                                value = intDistB_BD,
                                onValueChange = {
                                    viewModel.intDistB_BD.value = it
                                    viewModel.calculateIntersection()
                                },
                                label = { Text("Distance from Point B ($suffix)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.fillMaxWidth().testTag("int_dist_bbd_field")
                            )
                        }
                    }
                }
            }
        }

        // Results Section
        item {
            val eaVal = intEA.toDoubleOrNull() ?: 0.0
            val naVal = intNA.toDoubleOrNull() ?: 0.0
            val ebVal = intEB.toDoubleOrNull() ?: 0.0
            val nbVal = intNB.toDoubleOrNull() ?: 0.0

            when (method) {
                0 -> { // Bearing-Bearing
                    bbResult?.let { (eC, nC) ->
                        IntersectionResultCard(eC, nC, "C", viewModel, points, context)

                        SurveyPlotter(
                            points = listOf(
                                Pair("A", Pair(eaVal, naVal)),
                                Pair("B", Pair(ebVal, nbVal)),
                                Pair("Intersection C", Pair(eC, nC))
                            ),
                            lines = listOf(
                                Pair(Pair(eaVal, naVal), Pair(eC, nC)),
                                Pair(Pair(ebVal, nbVal), Pair(eC, nC))
                            ),
                            modifier = Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(8.dp))
                        )
                    } ?: Text("No intersection or lines are parallel.", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(8.dp))
                }
                1 -> { // Distance-Distance
                    ddResult?.let { (sol1, sol2) ->
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            IntersectionResultCard(sol1.first, sol1.second, "C1 (Solution 1)", viewModel, points, context)
                            IntersectionResultCard(sol2.first, sol2.second, "C2 (Solution 2)", viewModel, points, context)

                            SurveyPlotter(
                                points = listOf(
                                    Pair("A", Pair(eaVal, naVal)),
                                    Pair("B", Pair(ebVal, nbVal)),
                                    Pair("Sol 1", Pair(sol1.first, sol1.second)),
                                    Pair("Sol 2", Pair(sol2.first, sol2.second))
                                ),
                                lines = listOf(
                                    Pair(Pair(eaVal, naVal), Pair(sol1.first, sol1.second)),
                                    Pair(Pair(ebVal, nbVal), Pair(sol1.first, sol1.second)),
                                    Pair(Pair(eaVal, naVal), Pair(sol2.first, sol2.second)),
                                    Pair(Pair(ebVal, nbVal), Pair(sol2.first, sol2.second))
                                ),
                                modifier = Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(8.dp))
                            )
                        }
                    } ?: Text("Circles do not intersect.", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(8.dp))
                }
                2 -> { // Bearing-Distance
                    if (bdResult.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            bdResult.forEachIndexed { index, (e, n) ->
                                IntersectionResultCard(e, n, "Solution ${index + 1}", viewModel, points, context)
                            }

                            val plotPoints = mutableListOf(Pair("A", Pair(eaVal, naVal)), Pair("B", Pair(ebVal, nbVal)))
                            val plotLines = mutableListOf<Pair<Pair<Double, Double>, Pair<Double, Double>>>()
                            bdResult.forEachIndexed { i, (e, n) ->
                                plotPoints.add(Pair("Sol ${i+1}", Pair(e, n)))
                                plotLines.add(Pair(Pair(eaVal, naVal), Pair(e, n)))
                                plotLines.add(Pair(Pair(ebVal, nbVal), Pair(e, n)))
                            }

                            SurveyPlotter(
                                points = plotPoints,
                                lines = plotLines,
                                modifier = Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(8.dp))
                            )
                        }
                    } else {
                        Text("No intersection found.", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(8.dp))
                    }
                }
                3 -> { // Line-Line (4-Point)
                    llResult?.let { res ->
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f))
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("Line-Line Crossing Point", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                    HorizontalDivider()
                                    Text("Intersection Easting: ${String.format("%.4f", res.easting)} $suffix", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                                    Text("Intersection Northing: ${String.format("%.4f", res.northing)} $suffix", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)

                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text("Line 1 Bearing: ${CoordinateUtils.decimalToDMS(res.azimuth1Deg)}", style = MaterialTheme.typography.bodySmall)
                                    Text("Line 2 Bearing: ${CoordinateUtils.decimalToDMS(res.azimuth2Deg)}", style = MaterialTheme.typography.bodySmall)
                                    Text("Crossing Angle: ${CoordinateUtils.decimalToDMS(res.intersectionAngleDeg)}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)

                                    val status1 = if (res.isWithinSegment1) "On Line 1 Segment (P1-P2)" else "On Line 1 Extension"
                                    val status2 = if (res.isWithinSegment2) "On Line 2 Segment (P3-P4)" else "On Line 2 Extension"
                                    Text("Status Line 1: $status1", style = MaterialTheme.typography.bodySmall, color = if (res.isWithinSegment1) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary)
                                    Text("Status Line 2: $status2", style = MaterialTheme.typography.bodySmall, color = if (res.isWithinSegment2) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary)

                                    Spacer(modifier = Modifier.height(4.dp))
                                    Button(
                                        onClick = {
                                            val factor = if (isMetric) 1.0 else CoordinateUtils.FEET_TO_METERS
                                            viewModel.savePoint(
                                                name = "P_INT_${points.size + 1}",
                                                easting = res.easting * factor,
                                                northing = res.northing * factor,
                                                desc = "Line-Line Crossing Point"
                                            )
                                            Toast.makeText(context, "Saved crossing point to library!", Toast.LENGTH_SHORT).show()
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Save Point to Library")
                                    }
                                }
                            }

                            val e1 = intLLE1.toDoubleOrNull() ?: 0.0
                            val n1 = intLLN1.toDoubleOrNull() ?: 0.0
                            val e2 = intLLE2.toDoubleOrNull() ?: 0.0
                            val n2 = intLLN2.toDoubleOrNull() ?: 0.0
                            val e3 = intLLE3.toDoubleOrNull() ?: 0.0
                            val n3 = intLLN3.toDoubleOrNull() ?: 0.0
                            val e4 = intLLE4.toDoubleOrNull() ?: 0.0
                            val n4 = intLLN4.toDoubleOrNull() ?: 0.0

                            SurveyPlotter(
                                points = listOf(
                                    Pair("P1", Pair(e1, n1)),
                                    Pair("P2", Pair(e2, n2)),
                                    Pair("P3", Pair(e3, n3)),
                                    Pair("P4", Pair(e4, n4)),
                                    Pair("Intersection", Pair(res.easting, res.northing))
                                ),
                                lines = listOf(
                                    Pair(Pair(e1, n1), Pair(e2, n2)),
                                    Pair(Pair(e3, n3), Pair(e4, n4))
                                ),
                                modifier = Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(8.dp))
                            )
                        }
                    } ?: Text("Lines are parallel or coincident.", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(8.dp))
                }
            }
        }
    }
}

@Composable
fun IntersectionResultCard(
    e: Double, n: Double, label: String,
    viewModel: SurveyViewModel, points: List<SurveyPoint>, context: Context
) {
    val isMetric by viewModel.isMetric.collectAsStateWithLifecycle()
    val suffix = if (isMetric) "m" else "sft"

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f))
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Adjust, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Result $label Coordinates:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            }
            Text("Easting (E): ${String.format("%.4f", e)} $suffix", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
            Text("Northing (N): ${String.format("%.4f", n)} $suffix", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)

            Button(
                onClick = {
                    val factor = if (isMetric) 1.0 else CoordinateUtils.FEET_TO_METERS
                    viewModel.savePoint(
                        name = "INT_${label.replace(" ", "")}_${points.size + 1}",
                        easting = e * factor,
                        northing = n * factor,
                        desc = "Computed via intersection"
                    )
                    Toast.makeText(context, "Saved Point $label to library!", Toast.LENGTH_SHORT).show()
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary)
            ) {
                Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Save Point $label")
            }
        }
    }
}

@Composable
fun ResectionsTab(viewModel: SurveyViewModel, points: List<SurveyPoint>) {
    var resectionSubTab by remember { mutableStateOf(0) } // 0: 3-Point Angle, 1: Multi-Point Free Station, 2: Triangulation

    Column(modifier = Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = resectionSubTab) {
            Tab(selected = resectionSubTab == 0, onClick = { resectionSubTab = 0 }, text = { Text("3-Point Angle") })
            Tab(selected = resectionSubTab == 1, onClick = { resectionSubTab = 1 }, text = { Text("Multi-Point (Free Station)") })
            Tab(selected = resectionSubTab == 2, onClick = { resectionSubTab = 2 }, text = { Text("Triangulation") })
        }

        Box(modifier = Modifier.fillMaxSize().weight(1f)) {
            when (resectionSubTab) {
                0 -> ThreePointResectionView(viewModel, points)
                1 -> MultiPointResectionView(viewModel, points)
                else -> TriangulationView(viewModel, points)
            }
        }
    }
}

@Composable
fun ThreePointResectionView(viewModel: SurveyViewModel, points: List<SurveyPoint>) {
    val context = LocalContext.current
    val isMetric by viewModel.isMetric.collectAsStateWithLifecycle()
    val suffix = if (isMetric) "m" else "sft"

    val resAId by viewModel.resPointAId.collectAsStateWithLifecycle()
    val resBId by viewModel.resPointBId.collectAsStateWithLifecycle()
    val resCId by viewModel.resPointCId.collectAsStateWithLifecycle()

    val resEA by viewModel.resEA.collectAsStateWithLifecycle()
    val resNA by viewModel.resNA.collectAsStateWithLifecycle()
    val resEB by viewModel.resEB.collectAsStateWithLifecycle()
    val resNB by viewModel.resNB.collectAsStateWithLifecycle()
    val resEC by viewModel.resEC.collectAsStateWithLifecycle()
    val resNC by viewModel.resNC.collectAsStateWithLifecycle()

    val alpha by viewModel.resAlpha_DMS.collectAsStateWithLifecycle()
    val beta by viewModel.resBeta_DMS.collectAsStateWithLifecycle()
    val resResult by viewModel.resResult.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                "3-Point Resection (Tienstra's Method)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                "Calculate coordinates of an unknown station (P) by observing horizontal angles (alpha, beta) from P to three known baseline points (A, B, C).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Point A
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Baseline Point A", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    PointsDropdown(points, resAId) { viewModel.setResPointA(it) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = resEA, onValueChange = { viewModel.resEA.value = it; viewModel.resPointAId.value = null; viewModel.calculateResection() }, label = { Text("Easting A ($suffix)") }, modifier = Modifier.weight(1f).testTag("res_ea_field"))
                        OutlinedTextField(value = resNA, onValueChange = { viewModel.resNA.value = it; viewModel.resPointAId.value = null; viewModel.calculateResection() }, label = { Text("Northing A ($suffix)") }, modifier = Modifier.weight(1f).testTag("res_na_field"))
                    }
                }
            }
        }

        // Point B
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Baseline Point B", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    PointsDropdown(points, resBId) { viewModel.setResPointB(it) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = resEB, onValueChange = { viewModel.resEB.value = it; viewModel.resPointBId.value = null; viewModel.calculateResection() }, label = { Text("Easting B ($suffix)") }, modifier = Modifier.weight(1f).testTag("res_eb_field"))
                        OutlinedTextField(value = resNB, onValueChange = { viewModel.resNB.value = it; viewModel.resPointBId.value = null; viewModel.calculateResection() }, label = { Text("Northing B ($suffix)") }, modifier = Modifier.weight(1f).testTag("res_nb_field"))
                    }
                }
            }
        }

        // Point C
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Baseline Point C", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    PointsDropdown(points, resCId) { viewModel.setResPointC(it) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = resEC, onValueChange = { viewModel.resEC.value = it; viewModel.resPointCId.value = null; viewModel.calculateResection() }, label = { Text("Easting C ($suffix)") }, modifier = Modifier.weight(1f).testTag("res_ec_field"))
                        OutlinedTextField(value = resNC, onValueChange = { viewModel.resNC.value = it; viewModel.resPointCId.value = null; viewModel.calculateResection() }, label = { Text("Northing C ($suffix)") }, modifier = Modifier.weight(1f).testTag("res_nc_field"))
                    }
                }
            }
        }

        // Observed Angles at P
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Observed Angles at Station P", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = alpha,
                        onValueChange = { viewModel.resAlpha_DMS.value = it; viewModel.calculateResection() },
                        label = { Text("Angle APB (Alpha DMS)") },
                        modifier = Modifier.fillMaxWidth().testTag("res_alpha_field")
                    )
                    OutlinedTextField(
                        value = beta,
                        onValueChange = { viewModel.resBeta_DMS.value = it; viewModel.calculateResection() },
                        label = { Text("Angle BPC (Beta DMS)") },
                        modifier = Modifier.fillMaxWidth().testTag("res_beta_field")
                    )
                }
            }
        }

        resResult?.let { (eP, nP) ->
            item {
                IntersectionResultCard(eP, nP, "P (Observer Station)", viewModel, points, context)
            }

            // Map/Plot visualization of Resection
            item {
                val ea = resEA.toDoubleOrNull() ?: 0.0
                val na = resNA.toDoubleOrNull() ?: 0.0
                val eb = resEB.toDoubleOrNull() ?: 0.0
                val nb = resNB.toDoubleOrNull() ?: 0.0
                val ec = resEC.toDoubleOrNull() ?: 0.0
                val nc = resNC.toDoubleOrNull() ?: 0.0

                SurveyPlotter(
                    points = listOf(
                        Pair("A", Pair(ea, na)),
                        Pair("B", Pair(eb, nb)),
                        Pair("C", Pair(ec, nc)),
                        Pair("Station P", Pair(eP, nP))
                    ),
                    lines = listOf(
                        Pair(Pair(eP, nP), Pair(ea, na)),
                        Pair(Pair(eP, nP), Pair(eb, nb)),
                        Pair(Pair(eP, nP), Pair(ec, nc))
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp)
                        .clip(RoundedCornerShape(8.dp))
                )
            }
        } ?: item {
            Text("Enter valid baseline coordinates and non-zero observed angles. Note: Tienstra's method will fail if P lies exactly on the danger circle passing through A, B, and C.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary, modifier = Modifier.padding(8.dp))
        }
    }
}

@Composable
fun MultiPointResectionView(viewModel: SurveyViewModel, points: List<SurveyPoint>) {
    val context = LocalContext.current
    val isMetric by viewModel.isMetric.collectAsStateWithLifecycle()
    val suffix = if (isMetric) "m" else "sft"

    // Multi-point observation state
    var obsList by remember {
        mutableStateOf(
            listOf(
                com.example.util.ControlPointObservation("CP-1", 0.0, 0.0, observedDistance = 100.0),
                com.example.util.ControlPointObservation("CP-2", 100.0, 0.0, observedDistance = 100.0),
                com.example.util.ControlPointObservation("CP-3", 50.0, 100.0, observedDistance = 100.0)
            )
        )
    }

    var selectedPointIds by remember { mutableStateOf(listOf<Int?>(null, null, null)) }
    var resultState by remember { mutableStateOf<com.example.util.ResectionResult?>(null) }
    var calcError by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                "Multi-Point Resection (Free Stationing)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                "Calculate instrument station coordinates by observing distances or angles to at least 3 known control points using Least Squares adjustment.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Control point input rows
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                obsList.forEachIndexed { index, obs ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Control Point ${index + 1}: ${obs.name}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                if (obsList.size > 3) {
                                    IconButton(
                                        onClick = {
                                            obsList = obsList.filterIndexed { i, _ -> i != index }
                                            selectedPointIds = selectedPointIds.filterIndexed { i, _ -> i != index }
                                        },
                                        modifier = Modifier.size(24.dp)
                                    ) {
                                        Icon(Icons.Default.Delete, contentDescription = "Remove point", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }

                            // Dropdown to pick from database
                            PointsDropdown(points, selectedPointIds.getOrNull(index)) { pt ->
                                val updatedIds = selectedPointIds.toMutableList()
                                if (index < updatedIds.size) updatedIds[index] = pt?.id else updatedIds.add(pt?.id)
                                selectedPointIds = updatedIds

                                if (pt != null) {
                                    val factor = if (isMetric) 1.0 else CoordinateUtils.METERS_TO_FEET
                                    val updatedList = obsList.toMutableList()
                                    updatedList[index] = obs.copy(
                                        name = pt.name,
                                        easting = pt.easting * factor,
                                        northing = pt.northing * factor,
                                        elevation = pt.elevation * factor
                                    )
                                    obsList = updatedList
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = if (obs.easting == 0.0) "" else String.format("%.3f", obs.easting),
                                    onValueChange = { str -> val v = str.toDoubleOrNull() ?: 0.0; val l = obsList.toMutableList(); l[index] = obs.copy(easting = v); obsList = l },
                                    label = { Text("Easting ($suffix)") },
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = if (obs.northing == 0.0) "" else String.format("%.3f", obs.northing),
                                    onValueChange = { str -> val v = str.toDoubleOrNull() ?: 0.0; val l = obsList.toMutableList(); l[index] = obs.copy(northing = v); obsList = l },
                                    label = { Text("Northing ($suffix)") },
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            OutlinedTextField(
                                value = obs.observedDistance?.let { if (it == 0.0) "" else String.format("%.3f", it) } ?: "",
                                onValueChange = { str -> val v = str.toDoubleOrNull(); val l = obsList.toMutableList(); l[index] = obs.copy(observedDistance = v); obsList = l },
                                label = { Text("Observed Horizontal Distance ($suffix)") },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        val newIdx = obsList.size + 1
                        obsList = obsList + com.example.util.ControlPointObservation("CP-$newIdx", 0.0, 0.0, observedDistance = 100.0)
                        selectedPointIds = selectedPointIds + null
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Add Control Point")
                }

                Button(
                    onClick = {
                        val res = CoordinateUtils.resectionFromControlPoints(obsList)
                        if (res != null) {
                            resultState = res
                            calcError = null
                        } else {
                            resultState = null
                            calcError = "Calculation failed. Ensure at least 3 control points have valid coordinates and observed distances or angles."
                        }
                    },
                    modifier = Modifier.weight(1.2f)
                ) {
                    Icon(Icons.Default.Calculate, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Calculate Station")
                }
            }
        }

        calcError?.let { err ->
            item {
                Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }

        resultState?.let { res ->
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f))
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(res.methodUsed, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        HorizontalDivider()
                        Text("Instrument Station Easting (E): ${String.format("%.4f", res.stationEasting)} $suffix", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                        Text("Instrument Station Northing (N): ${String.format("%.4f", res.stationNorthing)} $suffix", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                        if (res.stdError > 0) {
                            Text("Position Standard Error: ±${String.format("%.4f", res.stdError)} $suffix", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                        }

                        if (res.residuals.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text("Measurement Residuals:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                            res.residuals.forEach { (k, v) ->
                                Text("$k: ${String.format("%+.4f", v)}", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                            }
                        }

                        Spacer(modifier = Modifier.height(4.dp))
                        Button(
                            onClick = {
                                val factor = if (isMetric) 1.0 else CoordinateUtils.FEET_TO_METERS
                                viewModel.savePoint(
                                    name = "STN_${points.size + 1}",
                                    easting = res.stationEasting * factor,
                                    northing = res.stationNorthing * factor,
                                    desc = "Resection station (${res.methodUsed})"
                                )
                                Toast.makeText(context, "Saved Instrument Station to library!", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Save Station Point")
                        }
                    }
                }
            }

            // Plot
            item {
                val plotPts = obsList.map { Pair(it.name, Pair(it.easting, it.northing)) } + Pair("Station", Pair(res.stationEasting, res.stationNorthing))
                val plotLines = obsList.map { Pair(Pair(res.stationEasting, res.stationNorthing), Pair(it.easting, it.northing)) }

                SurveyPlotter(
                    points = plotPts,
                    lines = plotLines,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp)
                        .clip(RoundedCornerShape(8.dp))
                )
            }
        }
    }
}

@Composable
fun TriangulationView(viewModel: SurveyViewModel, points: List<SurveyPoint>) {
    val context = LocalContext.current
    val isMetric by viewModel.isMetric.collectAsStateWithLifecycle()
    val suffix = if (isMetric) "m" else "sft"

    val triAId by viewModel.triPointAId.collectAsStateWithLifecycle()
    val triBId by viewModel.triPointBId.collectAsStateWithLifecycle()

    val triEA by viewModel.triEA.collectAsStateWithLifecycle()
    val triNA by viewModel.triNA.collectAsStateWithLifecycle()
    val triEB by viewModel.triEB.collectAsStateWithLifecycle()
    val triNB by viewModel.triNB.collectAsStateWithLifecycle()

    val angleA by viewModel.triAngleA_DMS.collectAsStateWithLifecycle()
    val angleB by viewModel.triAngleB_DMS.collectAsStateWithLifecycle()
    val isRight by viewModel.triIsRight.collectAsStateWithLifecycle()
    val triResult by viewModel.triResult.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                "Triangulation",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                "Determine the coordinates of Point C by measuring baseline AB and the internal angles from A and B.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Point A
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Baseline Point A", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    PointsDropdown(points, triAId) { viewModel.setTriPointA(it) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = triEA, onValueChange = { viewModel.triEA.value = it; viewModel.triPointAId.value = null; viewModel.calculateTriangulation() }, label = { Text("Easting A ($suffix)") }, modifier = Modifier.weight(1f).testTag("tri_ea_field"))
                        OutlinedTextField(value = triNA, onValueChange = { viewModel.triNA.value = it; viewModel.triPointAId.value = null; viewModel.calculateTriangulation() }, label = { Text("Northing A ($suffix)") }, modifier = Modifier.weight(1f).testTag("tri_na_field"))
                    }
                }
            }
        }

        // Point B
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Baseline Point B", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    PointsDropdown(points, triBId) { viewModel.setTriPointB(it) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = triEB, onValueChange = { viewModel.triEB.value = it; viewModel.triPointBId.value = null; viewModel.calculateTriangulation() }, label = { Text("Easting B ($suffix)") }, modifier = Modifier.weight(1f).testTag("tri_eb_field"))
                        OutlinedTextField(value = triNB, onValueChange = { viewModel.triNB.value = it; viewModel.triPointBId.value = null; viewModel.calculateTriangulation() }, label = { Text("Northing B ($suffix)") }, modifier = Modifier.weight(1f).testTag("tri_nb_field"))
                    }
                }
            }
        }

        // Angles
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Interior Baseline Angles", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = angleA,
                        onValueChange = { viewModel.triAngleA_DMS.value = it; viewModel.calculateTriangulation() },
                        label = { Text("Interior Angle at A") },
                        modifier = Modifier.fillMaxWidth().testTag("tri_ang_a_field")
                    )
                    OutlinedTextField(
                        value = angleB,
                        onValueChange = { viewModel.triAngleB_DMS.value = it; viewModel.calculateTriangulation() },
                        label = { Text("Interior Angle at B") },
                        modifier = Modifier.fillMaxWidth().testTag("tri_ang_b_field")
                    )

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Point C position relative to AB baseline:", style = MaterialTheme.typography.bodySmall)
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = isRight,
                            onCheckedChange = { viewModel.triIsRight.value = it; viewModel.calculateTriangulation() },
                            modifier = Modifier.testTag("tri_side_switch")
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (isRight) "Right Side" else "Left Side", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        triResult?.let { (eC, nC) ->
            item {
                IntersectionResultCard(eC, nC, "C (Target Point)", viewModel, points, context)
            }

            // Map/Plot visualization of Triangulation
            item {
                val ea = triEA.toDoubleOrNull() ?: 0.0
                val na = triNA.toDoubleOrNull() ?: 0.0
                val eb = triEB.toDoubleOrNull() ?: 0.0
                val nb = triNB.toDoubleOrNull() ?: 0.0

                SurveyPlotter(
                    points = listOf(
                        Pair("A", Pair(ea, na)),
                        Pair("B", Pair(eb, nb)),
                        Pair("Target C", Pair(eC, nC))
                    ),
                    lines = listOf(
                        Pair(Pair(ea, na), Pair(eb, nb)),
                        Pair(Pair(ea, na), Pair(eC, nC)),
                        Pair(Pair(eb, nb), Pair(eC, nC))
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp)
                        .clip(RoundedCornerShape(8.dp))
                )
            }
        } ?: item {
            Text("Enter baseline coordinates and angles to view results.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary, modifier = Modifier.padding(8.dp))
        }
    }
}

@Composable
fun PointsTab(
    viewModel: SurveyViewModel,
    points: List<SurveyPoint>,
    onExportCsv: () -> Unit,
    onImportCsv: () -> Unit
) {
    val isMetric by viewModel.isMetric.collectAsStateWithLifecycle()
    val canUndoPoints by viewModel.canUndoPoints.collectAsStateWithLifecycle()
    val canRedoPoints by viewModel.canRedoPoints.collectAsStateWithLifecycle()
    val lastUndoDesc by viewModel.lastUndoDescription.collectAsStateWithLifecycle()
    val lastRedoDesc by viewModel.lastRedoDescription.collectAsStateWithLifecycle()
    val undoStatusMsg by viewModel.pointUndoStatusMessage.collectAsStateWithLifecycle()

    var showAddManual by remember { mutableStateOf(false) }
    var showBulkPasteDialog by remember { mutableStateOf(false) }
    var bulkPasteText by remember { mutableStateOf("") }
    var isMapExpanded by remember { mutableStateOf(true) }
    var searchQuery by remember { mutableStateOf("") }
    var mName by remember { mutableStateOf("") }
    var mE by remember { mutableStateOf("") }
    var mN by remember { mutableStateOf("") }
    var mElev by remember { mutableStateOf("0.0") }
    var mDesc by remember { mutableStateOf("") }
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current

    LaunchedEffect(undoStatusMsg) {
        undoStatusMsg?.let { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            viewModel.clearPointUndoStatusMessage()
        }
    }

    // Filter points based on search query
    val filteredPoints = remember(points, searchQuery) {
        if (searchQuery.isBlank()) points
        else points.filter {
            it.name.contains(searchQuery, ignoreCase = true) ||
            it.description.contains(searchQuery, ignoreCase = true) ||
            it.utmZone.contains(searchQuery, ignoreCase = true)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Survey Points Database", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Text("${points.size} points stored locally with UTM & Google Maps links", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.secondary)
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { viewModel.undoPointOperation() },
                    enabled = canUndoPoints,
                    modifier = Modifier.testTag("undo_point_btn")
                ) {
                    Icon(
                        imageVector = Icons.Default.Undo,
                        contentDescription = lastUndoDesc ?: "Undo Point Operation",
                        tint = if (canUndoPoints) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                    )
                }
                IconButton(
                    onClick = { viewModel.redoPointOperation() },
                    enabled = canRedoPoints,
                    modifier = Modifier.testTag("redo_point_btn")
                ) {
                    Icon(
                        imageVector = Icons.Default.Redo,
                        contentDescription = lastRedoDesc ?: "Redo Point Operation",
                        tint = if (canRedoPoints) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                    )
                }
                OutlinedButton(
                    onClick = onImportCsv,
                    modifier = Modifier.testTag("import_csv_btn")
                ) {
                    Icon(Icons.Default.FileUpload, contentDescription = "Import CSV File")
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Import")
                }
                OutlinedButton(
                    onClick = onExportCsv,
                    modifier = Modifier.testTag("export_csv_btn")
                ) {
                    Icon(Icons.Default.Download, contentDescription = null)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Export")
                }
                Button(
                    onClick = {
                        mName = "P-${points.size + 1}"
                        mE = ""
                        mN = ""
                        mElev = "0.0"
                        mDesc = ""
                        showAddManual = true
                    },
                    modifier = Modifier.testTag("add_point_btn")
                ) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Add")
                }
            }
        }

        if (canUndoPoints || canRedoPoints) {
            Card(
                modifier = Modifier.fillMaxWidth().testTag("undo_redo_banner"),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)),
                shape = RoundedCornerShape(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                        Text(
                            text = lastUndoDesc?.let { "Undo available: $it" } ?: lastRedoDesc?.let { "Redo available: $it" } ?: "History active",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (canUndoPoints) {
                            TextButton(
                                onClick = { viewModel.undoPointOperation() },
                                modifier = Modifier.testTag("banner_undo_btn"),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Icon(Icons.Default.Undo, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Undo", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        if (canRedoPoints) {
                            TextButton(
                                onClick = { viewModel.redoPointOperation() },
                                modifier = Modifier.testTag("banner_redo_btn"),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Icon(Icons.Default.Redo, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Redo", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceColorAtElevation(1.dp)),
            shape = RoundedCornerShape(16.dp),
            onClick = { isMapExpanded = !isMapExpanded }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Map, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("Interactive Spatial Grid Map", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                Icon(
                    imageVector = if (isMapExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (isMapExpanded) "Collapse Map" else "Expand Map"
                )
            }
        }

        AnimatedVisibility(
            visible = isMapExpanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            InteractiveSurveyMap(
                points = points,
                viewModel = viewModel,
                modifier = Modifier.padding(bottom = 8.dp)
            )
        }

        if (showAddManual) {
            val isMetricVal = isMetric
            val suffix = if (isMetricVal) "m" else "sft"
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceColorAtElevation(1.dp)),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Create New Survey Point", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    OutlinedTextField(value = mName, onValueChange = { mName = it }, label = { Text("Point Name / ID") }, modifier = Modifier.fillMaxWidth().testTag("point_add_name"))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = mE, onValueChange = { mE = it }, label = { Text("Easting E ($suffix)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f).testTag("point_add_easting"))
                        OutlinedTextField(value = mN, onValueChange = { mN = it }, label = { Text("Northing N ($suffix)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f).testTag("point_add_northing"))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = mElev, onValueChange = { mElev = it }, label = { Text("Elevation ($suffix)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                        OutlinedTextField(value = mDesc, onValueChange = { mDesc = it }, label = { Text("Description") }, modifier = Modifier.weight(1.5f))
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { showAddManual = false }) { Text("Cancel") }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                val e = mE.toDoubleOrNull()
                                val n = mN.toDoubleOrNull()
                                val el = mElev.toDoubleOrNull() ?: 0.0
                                if (mName.trim().isEmpty()) {
                                    Toast.makeText(context, "Please enter a valid Point ID", Toast.LENGTH_SHORT).show()
                                } else if (e == null || n == null) {
                                    Toast.makeText(context, "Easting and Northing must be valid decimal numbers", Toast.LENGTH_SHORT).show()
                                } else {
                                    val factorToMeters = if (isMetricVal) 1.0 else CoordinateUtils.FEET_TO_METERS
                                    viewModel.savePoint(mName.trim(), e * factorToMeters, n * factorToMeters, el * factorToMeters, mDesc.trim())
                                    showAddManual = false
                                    Toast.makeText(context, "Point saved successfully", Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier.testTag("point_add_save")
                        ) { Text("Save") }
                    }
                }
            }
        }

        if (points.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().weight(1f), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.LocationOff, contentDescription = null, modifier = Modifier.size(64.dp), tint = MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f))
                    Text("No Saved Points Yet", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("Compute Forward/Intersections or tap 'Add' to store coordinates locally in the Room Database.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp))
                }
            }
        } else {
            val isMetricVal = isMetric
            val factor = if (isMetricVal) 1.0 else CoordinateUtils.METERS_TO_FEET
            val suffix = if (isMetricVal) "m" else "sft"

            // Search bar & Batch Google Maps Actions
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Filter stored points by name, desc, or UTM zone...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Default.Clear, contentDescription = "Clear search")
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().testTag("points_search_input"),
                    singleLine = true
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            val summaryText = points.joinToString("\n\n") { pt ->
                                var lat = pt.latitude
                                var lon = pt.longitude
                                var zoneStr = pt.utmZone
                                if ((lat == 0.0 && lon == 0.0) && zoneStr.isNotEmpty()) {
                                    val isNorth = !zoneStr.endsWith("S", ignoreCase = true)
                                    val zoneNum = zoneStr.filter { it.isDigit() }.toIntOrNull() ?: 10
                                    val res = CoordinateUtils.utmToLatLon(pt.easting, pt.northing, zoneNum, isNorth)
                                    lat = res.latitude
                                    lon = res.longitude
                                } else if (lat != 0.0 || lon != 0.0) {
                                    val utm = CoordinateUtils.latLonToUtm(lat, lon)
                                    zoneStr = "${utm.zone}${if (utm.isNorthernHemisphere) "N" else "S"}"
                                }

                                val eFormatted = String.format("%.3f %s", pt.easting * factor, suffix)
                                val nFormatted = String.format("%.3f %s", pt.northing * factor, suffix)
                                val mapsLink = if (lat != 0.0 || lon != 0.0) "https://www.google.com/maps?q=$lat,$lon" else "N/A"

                                "${pt.name}\nUTM: ${if (zoneStr.isNotEmpty()) "Zone $zoneStr " else ""}E: $eFormatted, N: $nFormatted\nGoogle Maps: $mapsLink"
                            }
                            clipboardManager.setText(AnnotatedString(summaryText))
                            Toast.makeText(context, "Copied all points summary & Google Maps links to clipboard!", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.weight(1f).testTag("copy_all_maps_btn")
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Copy All Links", fontSize = 12.sp)
                    }

                    val pointsWithGps = points.mapNotNull { pt ->
                        if (pt.latitude != 0.0 || pt.longitude != 0.0) {
                            pt.latitude to pt.longitude
                        } else if (pt.utmZone.isNotEmpty()) {
                            val isNorth = !pt.utmZone.endsWith("S", ignoreCase = true)
                            val zoneNum = pt.utmZone.filter { it.isDigit() }.toIntOrNull() ?: 10
                            val res = CoordinateUtils.utmToLatLon(pt.easting, pt.northing, zoneNum, isNorth)
                            res.latitude to res.longitude
                        } else null
                    }

                    Button(
                        onClick = {
                            if (pointsWithGps.isEmpty()) {
                                Toast.makeText(context, "No valid GPS/UTM coordinates available for route.", Toast.LENGTH_SHORT).show()
                            } else {
                                val baseUrl = "https://www.google.com/maps/dir/"
                                val pathCoords = pointsWithGps.joinToString("/") { "${it.first},${it.second}" }
                                val routeUrl = "$baseUrl$pathCoords"
                                try {
                                    val intent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(routeUrl))
                                    context.startActivity(intent)
                                } catch (e: Exception) {
                                    Toast.makeText(context, "Could not open Google Maps", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        modifier = Modifier.weight(1.1f).testTag("view_route_maps_btn")
                    ) {
                        Icon(Icons.Default.Route, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Open Route Map", fontSize = 12.sp)
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize().weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filteredPoints) { point ->
                    // Derive Lat/Lon & UTM representation
                    var lat = point.latitude
                    var lon = point.longitude
                    var zoneStr = point.utmZone

                    if ((lat == 0.0 && lon == 0.0) && zoneStr.isNotEmpty()) {
                        val isNorth = !zoneStr.endsWith("S", ignoreCase = true)
                        val zoneNum = zoneStr.filter { it.isDigit() }.toIntOrNull() ?: 10
                        val res = CoordinateUtils.utmToLatLon(point.easting, point.northing, zoneNum, isNorth)
                        lat = res.latitude
                        lon = res.longitude
                    } else if (lat != 0.0 || lon != 0.0) {
                        val utm = CoordinateUtils.latLonToUtm(lat, lon)
                        if (zoneStr.isEmpty()) {
                            zoneStr = "${utm.zone}${if (utm.isNorthernHemisphere) "N" else "S"}"
                        }
                    }

                    val hasLocation = lat != 0.0 || lon != 0.0
                    val googleMapsUrl = if (hasLocation) "https://www.google.com/maps/search/?api=1&query=$lat,$lon" else null

                    Card(
                        modifier = Modifier.fillMaxWidth().testTag("point_item_${point.name}"),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            // Header: Name, Desc, Actions
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.PinDrop, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(point.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    if (zoneStr.isNotEmpty()) {
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Surface(
                                            color = MaterialTheme.colorScheme.primaryContainer,
                                            shape = RoundedCornerShape(4.dp)
                                        ) {
                                            Text(
                                                "UTM Zone $zoneStr",
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer
                                            )
                                        }
                                    }
                                }
                                IconButton(
                                    onClick = { viewModel.deletePoint(point) },
                                    modifier = Modifier.size(28.dp).testTag("delete_point_${point.name}")
                                ) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete Point", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                                }
                            }

                            if (point.description.isNotEmpty()) {
                                Text(point.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }

                            // UTM Coordinates Box
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceColorAtElevation(2.dp))
                                    .padding(8.dp)
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        "UTM Projection Coordinates:",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        "Easting (E):  ${String.format("%,.3f", point.easting * factor)} $suffix\nNorthing (N): ${String.format("%,.3f", point.northing * factor)} $suffix${if (point.elevation != 0.0) "\nElevation:   ${String.format("%,.3f", point.elevation * factor)} $suffix" else ""}",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                            }

                            // Geodetic Coordinates & Google Maps Link Section
                            if (hasLocation) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            "WGS84 Lat/Lon:",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.secondary
                                        )
                                        Text(
                                            "Lat: ${String.format("%.6f", lat)}° (${CoordinateUtils.decimalToDMS(lat)})\nLon: ${String.format("%.6f", lon)}° (${CoordinateUtils.decimalToDMS(lon)})",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontFamily = FontFamily.Monospace
                                        )
                                    }

                                    Column(
                                        horizontalAlignment = Alignment.End,
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Button(
                                            onClick = {
                                                try {
                                                    val intent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(googleMapsUrl))
                                                    context.startActivity(intent)
                                                } catch (e: Exception) {
                                                    Toast.makeText(context, "Could not open Google Maps", Toast.LENGTH_SHORT).show()
                                                }
                                            },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                            modifier = Modifier.height(32.dp).testTag("open_maps_${point.name}")
                                        ) {
                                            Icon(Icons.Default.Map, contentDescription = null, modifier = Modifier.size(14.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Google Maps", fontSize = 11.sp)
                                        }

                                        OutlinedButton(
                                            onClick = {
                                                val copyUrl = "https://www.google.com/maps?q=$lat,$lon"
                                                clipboardManager.setText(AnnotatedString(copyUrl))
                                                Toast.makeText(context, "Copied Google Maps URL for ${point.name}!", Toast.LENGTH_SHORT).show()
                                            },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                            modifier = Modifier.height(28.dp).testTag("copy_maps_${point.name}")
                                        ) {
                                            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(12.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Copy Link", fontSize = 10.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ==================== DROPDOWNS & CUSTOM WIDGETS ====================

@Composable
fun PointsDropdown(
    points: List<SurveyPoint>,
    selectedPointId: Int?,
    onPointSelected: (SurveyPoint?) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedPoint = points.find { it.id == selectedPointId }

    Box(modifier = Modifier.fillMaxWidth()) {
        OutlinedCard(
            onClick = { expanded = !expanded },
            modifier = Modifier.fillMaxWidth().testTag("points_dropdown_trigger")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = selectedPoint?.let { "${it.name} (E: ${String.format("%.1f", it.easting)}, N: ${String.format("%.1f", it.northing)})" } ?: "Select a Point from Library...",
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Icon(Icons.Default.ArrowDropDown, contentDescription = null)
            }
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.fillMaxWidth(0.9f)
        ) {
            DropdownMenuItem(
                text = { Text("None (Manual Coordinates)") },
                onClick = {
                    onPointSelected(null)
                    expanded = false
                }
            )
            points.forEach { pt ->
                DropdownMenuItem(
                    text = { Text("${pt.name} - E: ${String.format("%.2f", pt.easting)}, N: ${String.format("%.2f", pt.northing)}") },
                    onClick = {
                        onPointSelected(pt)
                        expanded = false
                    }
                )
            }
        }
    }
}

/**
 * Custom Plotter Drawing Canvas
 * Visualizes surveying points and linking traverses/lines with proper coordinate scaling.
 */
@Composable
fun SurveyPlotter(
    points: List<Pair<String, Pair<Double, Double>>>,
    lines: List<Pair<Pair<Double, Double>, Pair<Double, Double>>> = emptyList(),
    modifier: Modifier = Modifier
) {
    val plotBgColor = MaterialTheme.colorScheme.surfaceColorAtElevation(1.dp)
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    val pointColor = MaterialTheme.colorScheme.primary
    val labelTextColor = MaterialTheme.colorScheme.onSurface
    val lineColor = MaterialTheme.colorScheme.secondary

    Box(
        modifier = modifier
            .background(plotBgColor)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            val canvasW = size.width
            val canvasH = size.height

            if (points.isEmpty()) {
                // Draw a simple placeholder crosshair
                drawLine(gridColor, Offset(0f, canvasH / 2f), Offset(canvasW, canvasH / 2f))
                drawLine(gridColor, Offset(canvasW / 2f, 0f), Offset(canvasW / 2f, canvasH))
                return@Canvas
            }

            // Find bounds of Easting and Northing
            var minE = Double.MAX_VALUE
            var maxE = -Double.MAX_VALUE
            var minN = Double.MAX_VALUE
            var maxN = -Double.MAX_VALUE

            points.forEach { (_, coord) ->
                val (e, n) = coord
                if (e < minE) minE = e
                if (e > maxE) maxE = e
                if (n < minN) minN = n
                if (n > maxN) maxN = n
            }

            // Also check lines for bounds
            lines.forEach { (pt1, pt2) ->
                val (e1, n1) = pt1
                val (e2, n2) = pt2
                if (e1 < minE) minE = e1
                if (e1 > maxE) maxE = e1
                if (n1 < minN) minN = n1
                if (n1 > maxN) maxN = n1
                if (e2 < minE) minE = e2
                if (e2 > maxE) maxE = e2
                if (n2 < minN) minN = n2
                if (n2 > maxN) maxN = n2
            }

            var rangeE = maxE - minE
            var rangeN = maxN - minN

            // Prevent divide by zero if all points are the same
            if (rangeE < 1.0) rangeE = 10.0
            if (rangeN < 1.0) rangeN = 10.0

            // Apply a 15% margin around the bounding box
            val marginFactor = 0.15
            val padE = rangeE * marginFactor
            val padN = rangeN * marginFactor

            val plotMinE = minE - padE
            val plotMaxE = maxE + padE
            val plotMinN = minN - padN
            val plotMaxN = maxN + padN

            val plotRangeE = plotMaxE - plotMinE
            val plotRangeN = plotMaxN - plotMinN

            // Helper mapper functions (survey Northing goes UP on y-axis, Easting goes RIGHT on x-axis)
            fun mapEToX(easting: Double): Float {
                return ((easting - plotMinE) / plotRangeE * canvasW).toFloat()
            }

            fun mapNToY(northing: Double): Float {
                return (canvasH - ((northing - plotMinN) / plotRangeN * canvasH)).toFloat()
            }

            // Draw a subtle coordinate grid inside the plotter
            val gridLines = 5
            for (i in 0..gridLines) {
                val gridX = (canvasW / gridLines) * i
                val gridY = (canvasH / gridLines) * i
                // Vertical grid lines
                drawLine(gridColor, Offset(gridX, 0f), Offset(gridX, canvasH), strokeWidth = 1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f), 0f))
                // Horizontal grid lines
                drawLine(gridColor, Offset(0f, gridY), Offset(canvasW, gridY), strokeWidth = 1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f), 0f))
            }

            // Draw connecting lines (Traverse / Bearings)
            lines.forEach { (pt1, pt2) ->
                val x1 = mapEToX(pt1.first)
                val y1 = mapNToY(pt1.second)
                val x2 = mapEToX(pt2.first)
                val y2 = mapNToY(pt2.second)
                drawLine(
                    color = lineColor,
                    start = Offset(x1, y1),
                    end = Offset(x2, y2),
                    strokeWidth = 3f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(15f, 10f), 0f)
                )
            }

            // Draw Point markers & labels
            points.forEach { (label, coord) ->
                val x = mapEToX(coord.first)
                val y = mapNToY(coord.second)

                // Circle marker (Survey hub style - circle with crosshair)
                drawCircle(
                    color = pointColor,
                    radius = 8f,
                    center = Offset(x, y)
                )
                drawCircle(
                    color = plotBgColor,
                    radius = 4f,
                    center = Offset(x, y)
                )
                drawLine(pointColor, Offset(x - 12f, y), Offset(x + 12f, y), strokeWidth = 2f)
                drawLine(pointColor, Offset(x, y - 12f), Offset(x, y + 12f), strokeWidth = 2f)
            }
        }

        // Compass Rose graphic overlay in the top-right corner
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp)
                .size(36.dp)
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.8f))
                .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f), RoundedCornerShape(50)),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text("N", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Icon(Icons.Default.Navigation, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@OptIn(ExperimentalTextApi::class)
@Composable
fun InteractiveSurveyMap(
    points: List<SurveyPoint>,
    viewModel: SurveyViewModel,
    modifier: Modifier = Modifier
) {
    val isMetric by viewModel.isMetric.collectAsStateWithLifecycle()
    var scale by remember { mutableStateOf(1.0f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var selectedPointOnMap by remember { mutableStateOf<Any?>(null) }

    val context = LocalContext.current
    val textMeasurer = rememberTextMeasurer()

    val fwdResultState by viewModel.fwdResult.collectAsStateWithLifecycle()
    val bwdResultState by viewModel.bwdResult.collectAsStateWithLifecycle()
    val intBBResultState by viewModel.intBBResult.collectAsStateWithLifecycle()
    val intDDResultState by viewModel.intDDResult.collectAsStateWithLifecycle()
    val intBDResultState by viewModel.intBDResult.collectAsStateWithLifecycle()
    val triResultState by viewModel.triResult.collectAsStateWithLifecycle()
    val resResultState by viewModel.resResult.collectAsStateWithLifecycle()
    val intersectMethodState by viewModel.intersectMethod.collectAsStateWithLifecycle()

    val fwdEState by viewModel.fwdEasting.collectAsStateWithLifecycle()
    val fwdNState by viewModel.fwdNorthing.collectAsStateWithLifecycle()
    val bwdEAState by viewModel.bwdEA.collectAsStateWithLifecycle()
    val bwdNAState by viewModel.bwdNA.collectAsStateWithLifecycle()
    val bwdEBState by viewModel.bwdEB.collectAsStateWithLifecycle()
    val bwdNBState by viewModel.bwdNB.collectAsStateWithLifecycle()
    
    val intEAState by viewModel.intEA.collectAsStateWithLifecycle()
    val intNAState by viewModel.intNA.collectAsStateWithLifecycle()
    val intEBState by viewModel.intEB.collectAsStateWithLifecycle()
    val intNBState by viewModel.intNB.collectAsStateWithLifecycle()

    val triEAState by viewModel.triEA.collectAsStateWithLifecycle()
    val triNAState by viewModel.triNA.collectAsStateWithLifecycle()
    val triEBState by viewModel.triEB.collectAsStateWithLifecycle()
    val triNBState by viewModel.triNB.collectAsStateWithLifecycle()

    val resEAState by viewModel.resEA.collectAsStateWithLifecycle()
    val resNAState by viewModel.resNA.collectAsStateWithLifecycle()
    val resEBState by viewModel.resEB.collectAsStateWithLifecycle()
    val resNBState by viewModel.resNB.collectAsStateWithLifecycle()
    val resECState by viewModel.resEC.collectAsStateWithLifecycle()
    val resNCState by viewModel.resNC.collectAsStateWithLifecycle()

    val calcPoints = remember(
        fwdResultState, bwdResultState, intBBResultState, intDDResultState, intBDResultState, triResultState, resResultState, intersectMethodState,
        fwdEState, fwdNState, bwdEAState, bwdNAState, bwdEBState, bwdNBState,
        intEAState, intNAState, intEBState, intNBState,
        triEAState, triNAState, triEBState, triNBState,
        resEAState, resNAState, resEBState, resNBState, resECState, resNCState
    ) {
        val list = mutableListOf<Pair<String, Pair<Double, Double>>>()
        
        fun parseDouble(s: String): Double? = s.toDoubleOrNull()
        
        // FWD
        val fwdE = parseDouble(fwdEState)
        val fwdN = parseDouble(fwdNState)
        fwdResultState?.let { res ->
            if (fwdE != null && fwdN != null) {
                list.add("FWD Start" to (fwdE to fwdN))
            }
            list.add("FWD Result" to res)
        }
        
        // BWD
        val bwdEAVal = parseDouble(bwdEAState)
        val bwdNAVal = parseDouble(bwdNAState)
        val bwdEBVal = parseDouble(bwdEBState)
        val bwdNBVal = parseDouble(bwdNBState)
        bwdResultState?.let { _ ->
            if (bwdEAVal != null && bwdNAVal != null) {
                list.add("BWD A" to (bwdEAVal to bwdNAVal))
            }
            if (bwdEBVal != null && bwdNBVal != null) {
                list.add("BWD B" to (bwdEBVal to bwdNBVal))
            }
        }
        
        // Intersects
        val intEAVal = parseDouble(intEAState)
        val intNAVal = parseDouble(intNAState)
        val intEBVal = parseDouble(intEBState)
        val intNBVal = parseDouble(intNBState)
        val hasIntPtA = intEAVal != null && intNAVal != null
        val hasIntPtB = intEBVal != null && intNBVal != null
        
        if (hasIntPtA || hasIntPtB) {
            when (intersectMethodState) {
                0 -> {
                    intBBResultState?.let { res ->
                        if (hasIntPtA) list.add("Int A" to (intEAVal!! to intNAVal!!))
                        if (hasIntPtB) list.add("Int B" to (intEBVal!! to intNBVal!!))
                        list.add("Intersect BB" to res)
                    }
                }
                1 -> {
                    intDDResultState?.let { res ->
                        if (hasIntPtA) list.add("Int A" to (intEAVal!! to intNAVal!!))
                        if (hasIntPtB) list.add("Int B" to (intEBVal!! to intNBVal!!))
                        list.add("Intersect DD 1" to res.first)
                        list.add("Intersect DD 2" to res.second)
                    }
                }
                2 -> {
                    val bdRes = intBDResultState
                    if (bdRes.isNotEmpty()) {
                        if (hasIntPtA) list.add("Int A" to (intEAVal!! to intNAVal!!))
                        if (hasIntPtB) list.add("Int B" to (intEBVal!! to intNBVal!!))
                        bdRes.forEachIndexed { idx, res ->
                            list.add("Intersect BD ${idx + 1}" to res)
                        }
                    }
                }
            }
        }
        
        // Triangulation
        val triEAVal = parseDouble(triEAState)
        val triNAVal = parseDouble(triNAState)
        val triEBVal = parseDouble(triEBState)
        val triNBVal = parseDouble(triNBState)
        val hasTriA = triEAVal != null && triNAVal != null
        val hasTriB = triEBVal != null && triNBVal != null
        
        triResultState?.let { res ->
            if (hasTriA) list.add("Tri A" to (triEAVal!! to triNAVal!!))
            if (hasTriB) list.add("Tri B" to (triEBVal!! to triNBVal!!))
            list.add("Computed C" to res)
        }
        
        // Resection
        val resEAVal = parseDouble(resEAState)
        val resNAVal = parseDouble(resNAState)
        val resEBVal = parseDouble(resEBState)
        val resNBVal = parseDouble(resNBState)
        val resECVal = parseDouble(resECState)
        val resNCVal = parseDouble(resNCState)
        val hasResA = resEAVal != null && resNAVal != null
        val hasResB = resEBVal != null && resNBVal != null
        val hasResC = resECVal != null && resNCVal != null
        
        resResultState?.let { res ->
            if (hasResA) list.add("Resect A" to (resEAVal!! to resNAVal!!))
            if (hasResB) list.add("Resect B" to (resEBVal!! to resNBVal!!))
            if (hasResC) list.add("Resect C" to (resECVal!! to resNCVal!!))
            list.add("Station P" to res)
        }
        list
    }

    val calcLines = remember(
        fwdResultState, bwdResultState, intBBResultState, intDDResultState, intBDResultState, triResultState, resResultState, intersectMethodState,
        fwdEState, fwdNState, bwdEAState, bwdNAState, bwdEBState, bwdNBState,
        intEAState, intNAState, intEBState, intNBState,
        triEAState, triNAState, triEBState, triNBState,
        resEAState, resNAState, resEBState, resNBState, resECState, resNCState
    ) {
        val list = mutableListOf<Pair<Pair<Double, Double>, Pair<Double, Double>>>()
        
        fun parseDouble(s: String): Double? = s.toDoubleOrNull()
        
        val fwdE = parseDouble(fwdEState)
        val fwdN = parseDouble(fwdNState)
        fwdResultState?.let { res ->
            if (fwdE != null && fwdN != null) {
                list.add((fwdE to fwdN) to res)
            }
        }
        
        val bwdEAVal = parseDouble(bwdEAState)
        val bwdNAVal = parseDouble(bwdNAState)
        val bwdEBVal = parseDouble(bwdEBState)
        val bwdNBVal = parseDouble(bwdNBState)
        bwdResultState?.let { _ ->
            if (bwdEAVal != null && bwdNAVal != null && bwdEBVal != null && bwdNBVal != null) {
                list.add((bwdEAVal to bwdNAVal) to (bwdEBVal to bwdNBVal))
            }
        }
        
        val intEAVal = parseDouble(intEAState)
        val intNAVal = parseDouble(intNAState)
        val intEBVal = parseDouble(intEBState)
        val intNBVal = parseDouble(intNBState)
        val hasIntPtA = intEAVal != null && intNAVal != null
        val hasIntPtB = intEBVal != null && intNBVal != null
        
        if (hasIntPtA && hasIntPtB) {
            val ptA = intEAVal!! to intNAVal!!
            val ptB = intEBVal!! to intNBVal!!
            when (intersectMethodState) {
                0 -> {
                    intBBResultState?.let { res ->
                        list.add(ptA to res)
                        list.add(ptB to res)
                    }
                }
                1 -> {
                    intDDResultState?.let { res ->
                        list.add(ptA to res.first)
                        list.add(ptA to res.second)
                        list.add(ptB to res.first)
                        list.add(ptB to res.second)
                    }
                }
                2 -> {
                    val bdRes = intBDResultState
                    bdRes.forEach { res ->
                        list.add(ptA to res)
                        list.add(ptB to res)
                    }
                }
            }
        }
        
        val triEAVal = parseDouble(triEAState)
        val triNAVal = parseDouble(triNAState)
        val triEBVal = parseDouble(triEBState)
        val triNBVal = parseDouble(triNBState)
        if (triEAVal != null && triNAVal != null && triEBVal != null && triNBVal != null) {
            val ptA = triEAVal to triNAVal
            val ptB = triEBVal to triNBVal
            triResultState?.let { res ->
                list.add(ptA to ptB)
                list.add(ptA to res)
                list.add(ptB to res)
            }
        }
        
        val resEAVal = parseDouble(resEAState)
        val resNAVal = parseDouble(resNAState)
        val resEBVal = parseDouble(resEBState)
        val resNBVal = parseDouble(resNBState)
        val resECVal = parseDouble(resECState)
        val resNCVal = parseDouble(resNCState)
        if (resEAVal != null && resNAVal != null && resEBVal != null && resNBVal != null && resECVal != null && resNCVal != null) {
            val ptA = resEAVal to resNAVal
            val ptB = resEBVal to resNBVal
            val ptC = resECVal to resNCVal
            resResultState?.let { res ->
                list.add(ptA to res)
                list.add(ptB to res)
                list.add(ptC to res)
            }
        }
        list
    }

    val bounds = remember(points, calcPoints) {
        val allE = points.map { it.easting } + calcPoints.map { it.second.first }
        val allN = points.map { it.northing } + calcPoints.map { it.second.second }
        
        if (allE.isEmpty() || allN.isEmpty()) {
            null
        } else {
            val minE = allE.minOrNull() ?: 0.0
            val maxE = allE.maxOrNull() ?: 1000.0
            val minN = allN.minOrNull() ?: 0.0
            val maxN = allN.maxOrNull() ?: 1000.0
            
            var rangeE = maxE - minE
            var rangeN = maxN - minN
            if (rangeE < 1.0) rangeE = 10.0
            if (rangeN < 1.0) rangeN = 10.0
            
            val padE = rangeE * 0.15
            val padN = rangeN * 0.15
            
            Pair(
                (minE - padE) to (maxE + padE),
                (minN - padN) to (maxN + padN)
            )
        }
    }

    if (bounds == null) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(280.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceColorAtElevation(1.dp))
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(16.dp)
            ) {
                Icon(
                    Icons.Default.Map,
                    contentDescription = null,
                    modifier = Modifier.size(48.dp),
                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                )
                Text(
                    "No Spatial Data to Plot",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Save survey points or calculate coordinates to see them plotted on this interactive spatial grid.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }
        return
    }

    val (eastingBounds, northingBounds) = bounds
    val (plotMinE, plotMaxE) = eastingBounds
    val (plotMinN, plotMaxN) = northingBounds
    val plotRangeE = plotMaxE - plotMinE
    val plotRangeN = plotMaxN - plotMinN

    var canvasWidth by remember { mutableStateOf(1f) }
    var canvasHeight by remember { mutableStateOf(1f) }

    fun mapToCanvas(easting: Double, northing: Double): Offset {
        val x = ((easting - plotMinE) / plotRangeE * canvasWidth).toFloat()
        val y = (canvasHeight - ((northing - plotMinN) / plotRangeN * canvasHeight)).toFloat()
        return Offset(x, y)
    }

    fun mapToScreen(easting: Double, northing: Double): Offset {
        val base = mapToCanvas(easting, northing)
        val centerX = canvasWidth / 2f
        val centerY = canvasHeight / 2f
        val sx = (base.x - centerX) * scale + centerX + offset.x
        val sy = (base.y - centerY) * scale + centerY + offset.y
        return Offset(sx, sy)
    }

    val density = context.resources.displayMetrics.density

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(300.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceColorAtElevation(1.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
            .onSizeChanged { size ->
                canvasWidth = size.width.toFloat()
                canvasHeight = size.height.toFloat()
            }
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    scale = (scale * zoom).coerceIn(0.2f, 15f)
                    offset = Offset(offset.x + pan.x, offset.y + pan.y)
                }
            }
            .pointerInput(points, calcPoints, scale, offset) {
                detectTapGestures { tapOffset ->
                    val maxDistancePx = 24f * density
                    var closestPoint: Any? = null
                    var minDistance = Float.MAX_VALUE

                    for (pt in points) {
                        val screenPos = mapToScreen(pt.easting, pt.northing)
                        val dx = screenPos.x - tapOffset.x
                        val dy = screenPos.y - tapOffset.y
                        val dist = kotlin.math.sqrt(dx * dx + dy * dy)
                        if (dist < maxDistancePx && dist < minDistance) {
                            minDistance = dist
                            closestPoint = pt
                        }
                    }

                    for (cp in calcPoints) {
                        val screenPos = mapToScreen(cp.second.first, cp.second.second)
                        val dx = screenPos.x - tapOffset.x
                        val dy = screenPos.y - tapOffset.y
                        val dist = kotlin.math.sqrt(dx * dx + dy * dy)
                        if (dist < maxDistancePx && dist < minDistance) {
                            minDistance = dist
                            closestPoint = cp
                        }
                    }

                    selectedPointOnMap = closestPoint
                }
            }
    ) {
        val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
        val gridLabelColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
        val lineColor = MaterialTheme.colorScheme.secondary
        val dbPointColor = MaterialTheme.colorScheme.primary
        val surfaceColor = MaterialTheme.colorScheme.surface
        val primaryColor = MaterialTheme.colorScheme.primary
        val calcPointColor = MaterialTheme.colorScheme.error
        val labelStyle = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
        val calcPointLabelStyle = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Bold, color = calcPointColor)

        Canvas(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            // Vertical grid lines
            val stepE = plotRangeE / 5
            for (i in 0..5) {
                val e = plotMinE + i * stepE
                val screenX = mapToScreen(e, plotMinN).x
                if (screenX >= 0 && screenX <= canvasWidth) {
                    drawLine(
                        color = gridColor,
                        start = Offset(screenX, 0f),
                        end = Offset(screenX, canvasHeight),
                        strokeWidth = 1f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f), 0f)
                    )
                    drawText(
                        textMeasurer = textMeasurer,
                        text = String.format("%.1f", e),
                        style = TextStyle(fontSize = 9.sp, color = gridLabelColor, fontFamily = FontFamily.Monospace),
                        topLeft = Offset(screenX + 4f, canvasHeight - 16f)
                    )
                }
            }

            // Horizontal grid lines
            val stepN = plotRangeN / 5
            for (i in 0..5) {
                val n = plotMinN + i * stepN
                val screenY = mapToScreen(plotMinE, n).y
                if (screenY >= 0 && screenY <= canvasHeight) {
                    drawLine(
                        color = gridColor,
                        start = Offset(0f, screenY),
                        end = Offset(canvasWidth, screenY),
                        strokeWidth = 1f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f), 0f)
                    )
                    drawText(
                        textMeasurer = textMeasurer,
                        text = String.format("%.1f", n),
                        style = TextStyle(fontSize = 9.sp, color = gridLabelColor, fontFamily = FontFamily.Monospace),
                        topLeft = Offset(4f, screenY - 14f)
                    )
                }
            }

            // Connection Lines
            calcLines.forEach { (pt1, pt2) ->
                val screenPt1 = mapToScreen(pt1.first, pt1.second)
                val screenPt2 = mapToScreen(pt2.first, pt2.second)
                drawLine(
                    color = lineColor,
                    start = screenPt1,
                    end = screenPt2,
                    strokeWidth = 4f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(15f, 10f), 0f)
                )
            }

            // Stored DB Points
            points.forEach { pt ->
                val pos = mapToScreen(pt.easting, pt.northing)
                val isSelected = selectedPointOnMap == pt
                
                drawCircle(
                    color = dbPointColor,
                    radius = if (isSelected) 10f else 8f,
                    center = pos
                )
                drawCircle(
                    color = surfaceColor,
                    radius = if (isSelected) 5f else 4f,
                    center = pos
                )
                drawLine(dbPointColor, Offset(pos.x - 14f, pos.y), Offset(pos.x + 14f, pos.y), strokeWidth = 2f)
                drawLine(dbPointColor, Offset(pos.x, pos.y - 14f), Offset(pos.x, pos.y + 14f), strokeWidth = 2f)

                if (isSelected) {
                    drawCircle(
                        color = primaryColor.copy(alpha = 0.3f),
                        radius = 20f,
                        center = pos,
                        style = Stroke(width = 2f)
                    )
                }

                drawText(
                    textMeasurer = textMeasurer,
                    text = pt.name,
                    style = labelStyle,
                    topLeft = Offset(pos.x + 16f, pos.y - 14f)
                )
            }

            // Calculated Points
            calcPoints.forEach { (label, coord) ->
                val pos = mapToScreen(coord.first, coord.second)
                val isSelected = selectedPointOnMap == (label to coord)

                drawCircle(
                    color = calcPointColor,
                    radius = if (isSelected) 10f else 8f,
                    center = pos
                )
                drawCircle(
                    color = surfaceColor,
                    radius = if (isSelected) 4f else 3f,
                    center = pos
                )
                drawCircle(
                    color = calcPointColor,
                    radius = 2f,
                    center = pos
                )

                drawLine(calcPointColor, Offset(pos.x - 14f, pos.y), Offset(pos.x + 14f, pos.y), strokeWidth = 2f)
                drawLine(calcPointColor, Offset(pos.x, pos.y - 14f), Offset(pos.x, pos.y + 14f), strokeWidth = 2f)

                if (isSelected) {
                    drawCircle(
                        color = calcPointColor.copy(alpha = 0.3f),
                        radius = 20f,
                        center = pos,
                        style = Stroke(width = 2f)
                    )
                }

                drawText(
                    textMeasurer = textMeasurer,
                    text = label,
                    style = calcPointLabelStyle,
                    topLeft = Offset(pos.x + 16f, pos.y - 14f)
                )
            }
        }

        // Compass Rose Overlay
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp)
                .size(36.dp)
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.8f))
                .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f), RoundedCornerShape(50)),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text("N", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Icon(Icons.Default.Navigation, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
            }
        }

        // Overlay Map Controls (Bottom Right)
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(
                onClick = { scale = (scale * 1.25f).coerceAtMost(15f) },
                modifier = Modifier.size(36.dp).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.9f), RoundedCornerShape(8.dp))
            ) {
                Icon(Icons.Default.Add, contentDescription = "Zoom In")
            }
            IconButton(
                onClick = { scale = (scale / 1.25f).coerceAtLeast(0.2f) },
                modifier = Modifier.size(36.dp).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.9f), RoundedCornerShape(8.dp))
            ) {
                Icon(Icons.Default.Remove, contentDescription = "Zoom Out")
            }
            IconButton(
                onClick = {
                    scale = 1.0f
                    offset = Offset.Zero
                    selectedPointOnMap = null
                },
                modifier = Modifier.size(36.dp).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.9f), RoundedCornerShape(8.dp))
            ) {
                Icon(Icons.Default.MyLocation, contentDescription = "Recenter Map")
            }
        }

        // Details floating popup
        selectedPointOnMap?.let { selection ->
            Card(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(12.dp)
                    .fillMaxWidth(0.9f)
                    .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                    .testTag("map_point_detail_card"),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val name = when (selection) {
                            is SurveyPoint -> selection.name
                            is Pair<*, *> -> selection.first.toString()
                            else -> "Point"
                        }
                        val isCalculated = selection is Pair<*, *>

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (isCalculated) Icons.Default.Analytics else Icons.Default.PinDrop,
                                contentDescription = null,
                                tint = if (isCalculated) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = name,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(if (isCalculated) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer)
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = if (isCalculated) "CALCULATED" else "SAVED",
                                    fontSize = 8.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isCalculated) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        IconButton(
                            onClick = { selectedPointOnMap = null },
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "Close",
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    val isMetricVal = isMetric
                    val factor = if (isMetricVal) 1.0 else CoordinateUtils.METERS_TO_FEET
                    val suffix = if (isMetricVal) "m" else "sft"

                    val (easting, northing) = when (selection) {
                        is SurveyPoint -> Pair(selection.easting * factor, selection.northing * factor)
                        is Pair<*, *> -> {
                            val coord = selection.second as Pair<Double, Double>
                            Pair(coord.first, coord.second)
                        }
                        else -> Pair(0.0, 0.0)
                    }

                    Text(
                        text = "Easting (E): ${String.format("%.3f %s", easting, suffix)}",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace
                    )
                    Text(
                        text = "Northing (N): ${String.format("%.3f %s", northing, suffix)}",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace
                    )

                    if (selection is SurveyPoint) {
                        if (selection.elevation != 0.0) {
                            Text(
                                text = "Elevation: ${String.format("%.3f %s", selection.elevation * factor, suffix)}",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        if (selection.description.isNotEmpty()) {
                            Text(
                                text = selection.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(
                                onClick = {
                                    viewModel.deletePoint(selection)
                                    selectedPointOnMap = null
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp)
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.error)
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Delete", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AreaTrackPlotter(
    latLons: List<Pair<Double, Double>>,
    modifier: Modifier = Modifier
) {
    val plotBgColor = MaterialTheme.colorScheme.surfaceColorAtElevation(1.dp)
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    val pointColor = MaterialTheme.colorScheme.primary
    val lineColor = MaterialTheme.colorScheme.secondary
    val fillColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
    val labelTextColor = MaterialTheme.colorScheme.onSurface
    val labelBgColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)

    val textMeasurer = rememberTextMeasurer()

    // Gesture State for Interactive Pan & Zoom
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    // Convert lat-lons to UTM Easting & Northing pairs
    val utmPoints = remember(latLons) {
        latLons.map { (lat, lon) ->
            val utm = CoordinateUtils.latLonToUtm(lat, lon)
            utm.easting to utm.northing
        }
    }

    Box(
        modifier = modifier
            .background(plotBgColor)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant)
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    scale = (scale * zoom).coerceIn(0.5f, 5f)
                    offsetX += pan.x
                    offsetY += pan.y
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            val canvasW = size.width
            val canvasH = size.height

            if (utmPoints.isEmpty()) {
                // Draw a simple placeholder crosshair
                drawLine(gridColor, Offset(0f, canvasH / 2f), Offset(canvasW, canvasH / 2f))
                drawLine(gridColor, Offset(canvasW / 2f, 0f), Offset(canvasW / 2f, canvasH))
                return@Canvas
            }

            // Find bounds of Easting and Northing
            var minE = Double.MAX_VALUE
            var maxE = -Double.MAX_VALUE
            var minN = Double.MAX_VALUE
            var maxN = -Double.MAX_VALUE

            utmPoints.forEach { (e, n) ->
                if (e < minE) minE = e
                if (e > maxE) maxE = e
                if (n < minN) minN = n
                if (n > maxN) maxN = n
            }

            var rangeE = maxE - minE
            var rangeN = maxN - minN

            // Prevent divide by zero if only one point or all are the same
            if (rangeE < 1.0) rangeE = 100.0
            if (rangeN < 1.0) rangeN = 100.0

            // Apply a 15% margin around the bounding box
            val marginFactor = 0.15
            val padE = rangeE * marginFactor
            val padN = rangeN * marginFactor

            val plotMinE = minE - padE
            val plotMaxE = maxE + padE
            val plotMinN = minN - padN
            val plotMaxN = maxN + padN

            val plotRangeE = plotMaxE - plotMinE
            val plotRangeN = plotMaxN - plotMinN

            // Helper mapper functions with Scale & Offset transform applied
            fun mapEToX(easting: Double): Float {
                val rawX = ((easting - plotMinE) / plotRangeE * canvasW).toFloat()
                return (rawX - canvasW / 2f) * scale + canvasW / 2f + offsetX
            }

            fun mapNToY(northing: Double): Float {
                val rawY = (canvasH - ((northing - plotMinN) / plotRangeN * canvasH)).toFloat()
                return (rawY - canvasH / 2f) * scale + canvasH / 2f + offsetY
            }

            // Draw grid lines & coordinate labels
            val gridLines = 5
            for (i in 0..gridLines) {
                val frac = i.toFloat() / gridLines
                val gridX = canvasW * frac
                val gridY = canvasH * frac
                drawLine(gridColor, Offset(gridX, 0f), Offset(gridX, canvasH), strokeWidth = 1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f), 0f))
                drawLine(gridColor, Offset(0f, gridY), Offset(canvasW, gridY), strokeWidth = 1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f), 0f))

                // Easting grid tick label
                val tickE = plotMinE + plotRangeE * frac
                val tickEStr = String.format("%.0fE", tickE)
                val textLayoutE = textMeasurer.measure(tickEStr, TextStyle(fontSize = 9.sp, color = gridColor))
                drawText(textLayoutE, topLeft = Offset(gridX + 4f, canvasH - 18f))

                // Northing grid tick label
                val tickN = plotMaxN - plotRangeN * frac
                val tickNStr = String.format("%.0fN", tickN)
                val textLayoutN = textMeasurer.measure(tickNStr, TextStyle(fontSize = 9.sp, color = gridColor))
                drawText(textLayoutN, topLeft = Offset(4f, gridY + 2f))
            }

            // Draw polygon shape (filled and outlined) if we have 3 or more points
            if (utmPoints.size >= 3) {
                val polygonPath = androidx.compose.ui.graphics.Path().apply {
                    val firstX = mapEToX(utmPoints[0].first)
                    val firstY = mapNToY(utmPoints[0].second)
                    moveTo(firstX, firstY)
                    for (i in 1 until utmPoints.size) {
                        lineTo(mapEToX(utmPoints[i].first), mapNToY(utmPoints[i].second))
                    }
                    close()
                }
                // Fill polygon
                drawPath(path = polygonPath, color = fillColor)
                // Outline boundary
                drawPath(path = polygonPath, color = lineColor, style = Stroke(width = 4f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(15f, 10f), 0f)))

                // Calculate Centroid (Geometric Center)
                val avgE = utmPoints.map { it.first }.average()
                val avgN = utmPoints.map { it.second }.average()
                val centX = mapEToX(avgE)
                val centY = mapNToY(avgN)

                // Draw Centroid Crosshair Marker
                drawCircle(color = lineColor, radius = 8f, center = Offset(centX, centY), style = Stroke(2f))
                drawCircle(color = lineColor, radius = 3f, center = Offset(centX, centY))

                val centText = "Centroid"
                val centLayout = textMeasurer.measure(centText, TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Bold, color = lineColor))
                drawText(centLayout, topLeft = Offset(centX - centLayout.size.width / 2f, centY + 10f))

                // Draw Edge Side Length Annotations
                for (i in utmPoints.indices) {
                    val p1 = utmPoints[i]
                    val p2 = utmPoints[(i + 1) % utmPoints.size]

                    val x1 = mapEToX(p1.first)
                    val y1 = mapNToY(p1.second)
                    val x2 = mapEToX(p2.first)
                    val y2 = mapNToY(p2.second)

                    val midX = (x1 + x2) / 2f
                    val midY = (y1 + y2) / 2f

                    val distM = CoordinateUtils.calculateDistance(p1.first, p1.second, p2.first, p2.second)
                    val distLabel = String.format("%.1fm", distM)
                    val distLayout = textMeasurer.measure(distLabel, TextStyle(fontSize = 9.sp, fontWeight = FontWeight.Medium, color = lineColor))

                    // Draw edge length label with subtle backdrop
                    drawRect(
                        color = labelBgColor,
                        topLeft = Offset(midX - distLayout.size.width / 2f - 2f, midY - distLayout.size.height / 2f - 1f),
                        size = androidx.compose.ui.geometry.Size(distLayout.size.width + 4f, distLayout.size.height + 2f)
                    )
                    drawText(distLayout, topLeft = Offset(midX - distLayout.size.width / 2f, midY - distLayout.size.height / 2f))
                }

            } else if (utmPoints.size == 2) {
                // Just draw a line between the 2 points
                val x1 = mapEToX(utmPoints[0].first)
                val y1 = mapNToY(utmPoints[0].second)
                val x2 = mapEToX(utmPoints[1].first)
                val y2 = mapNToY(utmPoints[1].second)
                drawLine(color = lineColor, start = Offset(x1, y1), end = Offset(x2, y2), strokeWidth = 4f)

                val distM = CoordinateUtils.calculateDistance(utmPoints[0].first, utmPoints[0].second, utmPoints[1].first, utmPoints[1].second)
                val distLabel = String.format("%.2fm", distM)
                val distLayout = textMeasurer.measure(distLabel, TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Bold, color = lineColor))
                drawText(distLayout, topLeft = Offset((x1 + x2) / 2f - distLayout.size.width / 2f, (y1 + y2) / 2f - distLayout.size.height / 2f))
            }

            // Draw point markers (Numbered Pins P1, P2, P3...)
            utmPoints.forEachIndexed { index, (e, n) ->
                val x = mapEToX(e)
                val y = mapNToY(n)

                // Outer circle
                drawCircle(color = pointColor, radius = 12f, center = Offset(x, y))
                // Inner center dot
                drawCircle(color = Color.White, radius = 5f, center = Offset(x, y))

                // Point Badge Label (e.g., P1, P2...)
                val pLabel = "P${index + 1}"
                val pLayout = textMeasurer.measure(pLabel, TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Bold, color = pointColor))
                drawRect(
                    color = labelBgColor,
                    topLeft = Offset(x + 14f, y - 14f),
                    size = androidx.compose.ui.geometry.Size(pLayout.size.width + 6f, pLayout.size.height + 2f)
                )
                drawText(pLayout, topLeft = Offset(x + 17f, y - 13f))
            }
        }

        // Top Overlay Controls (Reset Pan/Zoom & Compass)
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (scale != 1f || offsetX != 0f || offsetY != 0f) {
                IconButton(
                    onClick = {
                        scale = 1f
                        offsetX = 0f
                        offsetY = 0f
                    },
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.9f))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(50))
                ) {
                    Icon(Icons.Default.FitScreen, contentDescription = "Reset Zoom", modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                }
            }

            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f))
                    .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f), RoundedCornerShape(50)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Text("N", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    Icon(Icons.Default.Navigation, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GoogleMapsAreaTracker(viewModel: SurveyViewModel, points: List<SurveyPoint>) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val isMetric by viewModel.isMetric.collectAsStateWithLifecycle()
    val trackedPoints by viewModel.trackedAreaPoints.collectAsStateWithLifecycle()

    var manualLat by remember { mutableStateOf("") }
    var manualLon by remember { mutableStateOf("") }
    var bulkText by remember { mutableStateOf("") }
    var showBulkDialog by remember { mutableStateOf(false) }
    var activeLogTab by remember { mutableStateOf(0) } // 0: Points, 1: WKT, 2: GeoJSON, 3: Google Maps Route

    // Convert lat-lons to UTM points for area & perimeter calculation
    val utmPoints = remember(trackedPoints) {
        trackedPoints.map { (lat, lon) ->
            val utm = CoordinateUtils.latLonToUtm(lat, lon)
            utm.easting to utm.northing
        }
    }

    val areaM2 = remember(utmPoints) { CoordinateUtils.calculateAreaOfUtmPolygon(utmPoints) }
    val perimeterM = remember(utmPoints) { CoordinateUtils.calculatePerimeterOfUtmPolygon(utmPoints) }

    val formattedArea = if (isMetric) {
        val ha = areaM2 / 10000.0
        val km2 = areaM2 / 1_000_000.0
        String.format("%,.2f m²\n%,.4f ha\n%,.6f km²", areaM2, ha, km2)
    } else {
        val areaSqFt = areaM2 * CoordinateUtils.METERS_TO_FEET * CoordinateUtils.METERS_TO_FEET
        val ac = areaSqFt / 43560.0
        val sqMi = areaSqFt / (5280.0 * 5280.0)
        String.format("%,.2f sq ft\n%,.4f acres\n%,.6f sq miles", areaSqFt, ac, sqMi)
    }

    val formattedPerimeter = if (isMetric) {
        if (perimeterM >= 1000.0) {
            String.format("%,.2f m (%,.3f km)", perimeterM, perimeterM / 1000.0)
        } else {
            String.format("%,.2f m", perimeterM)
        }
    } else {
        val perimeterFt = perimeterM * CoordinateUtils.METERS_TO_FEET
        if (perimeterFt >= 5280.0) {
            String.format("%,.2f ft (%,.3f mi)", perimeterFt, perimeterFt / 5280.0)
        } else {
            String.format("%,.2f ft", perimeterFt)
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Text(
                "Google Maps Point Tracking & Area",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                "Track, parse, and visualize GPS/Google Maps coordinate points to compute highly precise planar polygon area & perimeter utilizing UTM conformal mappings.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Visual Map Area
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(260.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                AreaTrackPlotter(
                    latLons = trackedPoints,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // Controls Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "Point Tracking & Input Methods",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )

                    // Manual Coordinate Entry
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = manualLat,
                            onValueChange = { manualLat = it },
                            label = { Text("Latitude (°)") },
                            placeholder = { Text("e.g. 37.7749") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f).testTag("area_manual_lat")
                        )
                        OutlinedTextField(
                            value = manualLon,
                            onValueChange = { manualLon = it },
                            label = { Text("Longitude (°)") },
                            placeholder = { Text("e.g. -122.4194") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f).testTag("area_manual_lon")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                val lat = manualLat.toDoubleOrNull()
                                val lon = manualLon.toDoubleOrNull()
                                if (lat == null || lon == null || lat !in -90.0..90.0 || lon !in -180.0..180.0) {
                                    Toast.makeText(context, "Please enter valid Latitude [-90, 90] and Longitude [-180, 180] values.", Toast.LENGTH_LONG).show()
                                } else {
                                    viewModel.addTrackedAreaPoint(lat, lon)
                                    manualLat = ""
                                    manualLon = ""
                                    Toast.makeText(context, "Added point to tracking list", Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier.weight(1f).testTag("area_add_point_btn")
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Add Point")
                        }

                        OutlinedButton(
                            onClick = { showBulkDialog = true },
                            modifier = Modifier.weight(1.1f).testTag("area_bulk_btn")
                        ) {
                            Icon(Icons.Default.Upload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Bulk Paste")
                        }
                    }

                    Divider(color = MaterialTheme.colorScheme.outlineVariant)

                    // Import from existing library points with Lat/Lon data
                    var showLibraryMenu by remember { mutableStateOf(false) }
                    val pointsWithGps = points.filter { it.latitude != 0.0 || it.longitude != 0.0 }

                    Box(modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { showLibraryMenu = true },
                            modifier = Modifier.fillMaxWidth().testTag("area_import_lib_btn")
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Import from Points Library (${pointsWithGps.size} available)")
                        }

                        DropdownMenu(
                            expanded = showLibraryMenu,
                            onDismissRequest = { showLibraryMenu = false },
                            modifier = Modifier.fillMaxWidth(0.9f)
                        ) {
                            if (pointsWithGps.isEmpty()) {
                                DropdownMenuItem(
                                    text = { Text("No library points have GPS/LatLon data yet.") },
                                    onClick = { showLibraryMenu = false }
                                )
                            } else {
                                pointsWithGps.forEach { pt ->
                                    DropdownMenuItem(
                                        text = { Text("${pt.name} (Lat: ${String.format("%.4f", pt.latitude)}, Lon: ${String.format("%.4f", pt.longitude)})") },
                                        onClick = {
                                            viewModel.addTrackedAreaPoint(pt.latitude, pt.longitude)
                                            showLibraryMenu = false
                                            Toast.makeText(context, "Imported ${pt.name}", Toast.LENGTH_SHORT).show()
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Results Card (Area & Perimeter)
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f))
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Calculated Geometry Results",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Total Enclosed Area:", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                            SelectionContainer {
                                Text(
                                    if (trackedPoints.size < 3) "Need 3+ points (Current: ${trackedPoints.size})" else formattedArea,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }

                        Column(horizontalAlignment = Alignment.End) {
                            Text("Total Perimeter:", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                            SelectionContainer {
                                Text(
                                    if (trackedPoints.size < 2) "Need 2+ points" else formattedPerimeter,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                    }

                    if (trackedPoints.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { viewModel.clearTrackedAreaPoints() },
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                modifier = Modifier.weight(1f).testTag("area_clear_all_btn")
                            ) {
                                Icon(Icons.Default.Clear, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Clear Tracked")
                            }

                            if (trackedPoints.size >= 3) {
                                Button(
                                    onClick = {
                                        // Save polygon to standard library points
                                        viewModel.savePoint(
                                            name = "POLY_${points.size + 1}",
                                            easting = utmPoints.first().first,
                                            northing = utmPoints.first().second,
                                            elev = 0.0,
                                            desc = "Polygon center/start with ${trackedPoints.size} points. Area: ${areaM2.toInt()} sqm",
                                            lat = trackedPoints.first().first,
                                            lon = trackedPoints.first().second,
                                            utmZone = ""
                                        )
                                        Toast.makeText(context, "Saved polygon start point to library!", Toast.LENGTH_SHORT).show()
                                    },
                                    modifier = Modifier.weight(1.2f).testTag("area_save_poly_btn")
                                ) {
                                    Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Save to Lib")
                                }
                            }
                        }
                    }
                }
            }
        }

        // Geometry Logging & Export Tabs
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Geometry Logging & GIS Export",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )

                    // Small custom tab row
                    TabRow(
                        selectedTabIndex = activeLogTab,
                        containerColor = Color.Transparent,
                        divider = {}
                    ) {
                        Tab(selected = activeLogTab == 0, onClick = { activeLogTab = 0 }) {
                            Text("Vertices", modifier = Modifier.padding(vertical = 8.dp), fontSize = 12.sp)
                        }
                        Tab(selected = activeLogTab == 1, onClick = { activeLogTab = 1 }) {
                            Text("WKT", modifier = Modifier.padding(vertical = 8.dp), fontSize = 12.sp)
                        }
                        Tab(selected = activeLogTab == 2, onClick = { activeLogTab = 2 }) {
                            Text("GeoJSON", modifier = Modifier.padding(vertical = 8.dp), fontSize = 12.sp)
                        }
                        Tab(selected = activeLogTab == 3, onClick = { activeLogTab = 3 }) {
                            Text("Maps URL", modifier = Modifier.padding(vertical = 8.dp), fontSize = 12.sp)
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 120.dp, max = 220.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceColorAtElevation(2.dp))
                            .padding(8.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        SelectionContainer {
                            when (activeLogTab) {
                                0 -> {
                                    // Vertices Point List
                                    if (trackedPoints.isEmpty()) {
                                        Text(
                                            "No tracked points available. Add coordinates above or click Bulk Paste.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    } else {
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            trackedPoints.forEachIndexed { idx, pt ->
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text(
                                                        "${idx + 1}. Lat: ${String.format("%.6f", pt.first)}°, Lon: ${String.format("%.6f", pt.second)}°",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        fontFamily = FontFamily.Monospace,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                    IconButton(
                                                        onClick = { viewModel.removeTrackedAreaPoint(idx) },
                                                        modifier = Modifier.size(24.dp)
                                                    ) {
                                                        Icon(Icons.Default.Delete, contentDescription = "Delete Point", modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.error)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                1 -> {
                                    // WKT Text
                                    val wkt = CoordinateUtils.generateWktPolygon(trackedPoints)
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(wkt, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                                        if (trackedPoints.isNotEmpty()) {
                                            Row {
                                                Spacer(modifier = Modifier.weight(1f))
                                                OutlinedButton(
                                                    onClick = {
                                                        clipboardManager.setText(AnnotatedString(wkt))
                                                        Toast.makeText(context, "Copied WKT to clipboard!", Toast.LENGTH_SHORT).show()
                                                    },
                                                    contentPadding = PaddingValues(horizontal = 8.dp),
                                                    modifier = Modifier.height(28.dp)
                                                ) {
                                                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(12.dp))
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text("Copy WKT", fontSize = 10.sp)
                                                }
                                            }
                                        }
                                    }
                                }
                                2 -> {
                                    // GeoJSON Text
                                    val geojson = CoordinateUtils.generateGeoJsonPolygon(trackedPoints)
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(geojson, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                                        if (trackedPoints.isNotEmpty()) {
                                            Row {
                                                Spacer(modifier = Modifier.weight(1f))
                                                OutlinedButton(
                                                    onClick = {
                                                        clipboardManager.setText(AnnotatedString(geojson))
                                                        Toast.makeText(context, "Copied GeoJSON to clipboard!", Toast.LENGTH_SHORT).show()
                                                    },
                                                    contentPadding = PaddingValues(horizontal = 8.dp),
                                                    modifier = Modifier.height(28.dp)
                                                ) {
                                                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(12.dp))
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text("Copy GeoJSON", fontSize = 10.sp)
                                                }
                                            }
                                        }
                                    }
                                }
                                3 -> {
                                    // Google Maps URL List
                                    if (trackedPoints.isEmpty()) {
                                        Text(
                                            "Add points first to generate a Google Maps path.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    } else {
                                        // Construct Google Maps Path URL
                                        val closedList = trackedPoints.toMutableList()
                                        if (closedList.isNotEmpty() && closedList.first() != closedList.last()) {
                                            closedList.add(closedList.first()) // close the loop on Google Maps
                                        }
                                        val baseUrl = "https://www.google.com/maps/dir/"
                                        val pathCoords = closedList.joinToString("/") { "${it.first},${it.second}" }
                                        val fullUrl = "$baseUrl$pathCoords"

                                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Text(
                                                "Generated Google Maps Navigation/Survey Path:",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                fullUrl,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontFamily = FontFamily.Monospace,
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.clickable {
                                                    try {
                                                        val intent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(fullUrl))
                                                        context.startActivity(intent)
                                                    } catch (e: Exception) {
                                                        Toast.makeText(context, "Could not open Google Maps", Toast.LENGTH_SHORT).show()
                                                    }
                                                }
                                            )
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Spacer(modifier = Modifier.weight(1f))
                                                OutlinedButton(
                                                    onClick = {
                                                        clipboardManager.setText(AnnotatedString(fullUrl))
                                                        Toast.makeText(context, "Copied Google Maps URL to clipboard!", Toast.LENGTH_SHORT).show()
                                                    },
                                                    contentPadding = PaddingValues(horizontal = 8.dp),
                                                    modifier = Modifier.height(28.dp)
                                                ) {
                                                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(12.dp))
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text("Copy URL", fontSize = 10.sp)
                                                }
                                                Button(
                                                    onClick = {
                                                        try {
                                                            val intent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(fullUrl))
                                                            context.startActivity(intent)
                                                        } catch (e: Exception) {
                                                            Toast.makeText(context, "Could not open Google Maps", Toast.LENGTH_SHORT).show()
                                                        }
                                                    },
                                                    contentPadding = PaddingValues(horizontal = 8.dp),
                                                    modifier = Modifier.height(28.dp)
                                                ) {
                                                    Icon(Icons.Default.Map, contentDescription = null, modifier = Modifier.size(12.dp))
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text("Open Map", fontSize = 10.sp)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Bulk Paste Dialog
    if (showBulkDialog) {
        AlertDialog(
            onDismissRequest = { showBulkDialog = false },
            title = { Text("Bulk Import GPS Coordinates") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Paste a list of coordinate pairs, one pair per line. Format can be 'lat, lon' or 'lat lon'.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = bulkText,
                        onValueChange = { bulkText = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(180.dp)
                            .testTag("area_bulk_textarea"),
                        placeholder = { Text("e.g.\n37.7749, -122.4194\n37.7752, -122.4178\n37.7738, -122.4167") },
                        maxLines = 100
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val parsed = mutableListOf<Pair<Double, Double>>()
                        val lines = bulkText.split("\n")
                        var errors = 0
                        for (line in lines) {
                            val cleanLine = line.trim()
                            if (cleanLine.isEmpty()) continue
                            // Split by comma or space
                            val parts = cleanLine.split(Regex("[,\\s]+")).map { it.trim() }.filter { it.isNotEmpty() }
                            if (parts.size >= 2) {
                                val lat = parts[0].toDoubleOrNull()
                                val lon = parts[1].toDoubleOrNull()
                                if (lat != null && lon != null && lat in -90.0..90.0 && lon in -180.0..180.0) {
                                    parsed.add(lat to lon)
                                } else {
                                    errors++
                                }
                            } else {
                                errors++
                            }
                        }
                        if (parsed.isNotEmpty()) {
                            viewModel.setTrackedAreaPoints(parsed)
                            showBulkDialog = false
                            bulkText = ""
                            if (errors > 0) {
                                Toast.makeText(context, "Loaded ${parsed.size} points. Skipped $errors invalid lines.", Toast.LENGTH_LONG).show()
                            } else {
                                Toast.makeText(context, "Successfully loaded ${parsed.size} points!", Toast.LENGTH_SHORT).show()
                            }
                        } else {
                            Toast.makeText(context, "Could not find any valid coordinate pairs. Format: 'lat, lon'.", Toast.LENGTH_LONG).show()
                        }
                    },
                    modifier = Modifier.testTag("area_bulk_confirm_btn")
                ) {
                    Text("Import")
                }
            },
            dismissButton = {
                TextButton(onClick = { showBulkDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

