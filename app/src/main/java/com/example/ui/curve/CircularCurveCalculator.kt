package com.example.ui.curve

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.SurveyPoint
import com.example.util.CircularCurveResult
import com.example.util.CircularCurveUtils
import com.example.util.CoordinateUtils
import com.example.util.KnownCurveParamType
import com.example.viewmodel.SurveyViewModel
import kotlin.math.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CircularCurveCalculator(
    viewModel: SurveyViewModel,
    points: List<SurveyPoint>
) {
    val context = LocalContext.current
    val isMetric by viewModel.isMetric.collectAsStateWithLifecycle()
    val suffix = if (isMetric) "m" else "ft"

    val param1Type by viewModel.curveParam1Type.collectAsStateWithLifecycle()
    val param1Val by viewModel.curveParam1Value.collectAsStateWithLifecycle()
    val param2Type by viewModel.curveParam2Type.collectAsStateWithLifecycle()
    val param2Val by viewModel.curveParam2Value.collectAsStateWithLifecycle()

    val piStation by viewModel.curvePiStation.collectAsStateWithLifecycle()
    val isStationPi by viewModel.curveIsStationPi.collectAsStateWithLifecycle()
    val stakeoutInterval by viewModel.curveStakeoutInterval.collectAsStateWithLifecycle()

    val refEasting by viewModel.curvePiEasting.collectAsStateWithLifecycle()
    val refNorthing by viewModel.curvePiNorthing.collectAsStateWithLifecycle()
    val backAzimuth by viewModel.curveBackAzimuth.collectAsStateWithLifecycle()
    val isTurnRight by viewModel.curveIsTurnRight.collectAsStateWithLifecycle()

    val curveResult by viewModel.curveResult.collectAsStateWithLifecycle()
    val curveError by viewModel.curveError.collectAsStateWithLifecycle()

    // Trigger initial calculation
    LaunchedEffect(param1Type, param1Val, param2Type, param2Val, isMetric) {
        viewModel.calculateCurve()
    }

    var showParam1Menu by remember { mutableStateOf(false) }
    var showParam2Menu by remember { mutableStateOf(false) }
    var activeSubTab by remember { mutableStateOf(0) } // 0: Results & Visualizer, 1: Stakeout Table, 2: Coordinates

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // --- Card 1: Input Known Parameters ---
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                modifier = Modifier.fillMaxWidth().testTag("curve_input_card")
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.Default.Timeline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                "Horizontal Circular Curve Solver",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                if (isMetric) "METRIC (m)" else "IMPERIAL (ft)",
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Text(
                        "Select any two known parameters (e.g. Radius and Delta Angle) to compute all horizontal curve elements.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    HorizontalDivider()

                    // --- Known Parameter 1 Selection ---
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ExposedDropdownMenuBox(
                            expanded = showParam1Menu,
                            onExpandedChange = { showParam1Menu = !showParam1Menu },
                            modifier = Modifier.weight(1.1f)
                        ) {
                            OutlinedTextField(
                                value = param1Type.label,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Parameter 1") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = showParam1Menu) },
                                modifier = Modifier
                                    .menuAnchor()
                                    .fillMaxWidth()
                                    .testTag("curve_param1_dropdown")
                            )
                            ExposedDropdownMenu(
                                expanded = showParam1Menu,
                                onDismissRequest = { showParam1Menu = false }
                            ) {
                                KnownCurveParamType.values().forEach { type ->
                                    DropdownMenuItem(
                                        text = { Text(type.label) },
                                        onClick = {
                                            viewModel.curveParam1Type.value = type
                                            showParam1Menu = false
                                        }
                                    )
                                }
                            }
                        }

                        OutlinedTextField(
                            value = param1Val,
                            onValueChange = {
                                viewModel.curveParam1Value.value = it
                                viewModel.calculateCurve()
                            },
                            label = { Text(if (param1Type == KnownCurveParamType.DELTA) "Value (Deg/DMS)" else "Value ($suffix)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = if (param1Type == KnownCurveParamType.DELTA) KeyboardType.Text else KeyboardType.Number),
                            modifier = Modifier
                                .weight(0.9f)
                                .testTag("curve_param1_input")
                        )
                    }

                    // --- Known Parameter 2 Selection ---
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ExposedDropdownMenuBox(
                            expanded = showParam2Menu,
                            onExpandedChange = { showParam2Menu = !showParam2Menu },
                            modifier = Modifier.weight(1.1f)
                        ) {
                            OutlinedTextField(
                                value = param2Type.label,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Parameter 2") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = showParam2Menu) },
                                modifier = Modifier
                                    .menuAnchor()
                                    .fillMaxWidth()
                                    .testTag("curve_param2_dropdown")
                            )
                            ExposedDropdownMenu(
                                expanded = showParam2Menu,
                                onDismissRequest = { showParam2Menu = false }
                            ) {
                                KnownCurveParamType.values().forEach { type ->
                                    DropdownMenuItem(
                                        text = { Text(type.label) },
                                        onClick = {
                                            viewModel.curveParam2Type.value = type
                                            showParam2Menu = false
                                        }
                                    )
                                }
                            }
                        }

                        OutlinedTextField(
                            value = param2Val,
                            onValueChange = {
                                viewModel.curveParam2Value.value = it
                                viewModel.calculateCurve()
                            },
                            label = { Text(if (param2Type == KnownCurveParamType.DELTA) "Value (Deg/DMS)" else "Value ($suffix)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = if (param2Type == KnownCurveParamType.DELTA) KeyboardType.Text else KeyboardType.Number),
                            modifier = Modifier
                                .weight(0.9f)
                                .testTag("curve_param2_input")
                        )
                    }

                    // Preset Quick Action Buttons
                    Text("Sample Curve Presets:", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = false,
                            onClick = {
                                viewModel.curveParam1Type.value = KnownCurveParamType.RADIUS
                                viewModel.curveParam1Value.value = if (isMetric) "500.0" else "1500.0"
                                viewModel.curveParam2Type.value = KnownCurveParamType.DELTA
                                viewModel.curveParam2Value.value = "45° 00' 00\""
                                viewModel.calculateCurve()
                            },
                            label = { Text("Highway R=500, Δ=45°") },
                            modifier = Modifier.testTag("curve_preset_1")
                        )
                        FilterChip(
                            selected = false,
                            onClick = {
                                viewModel.curveParam1Type.value = KnownCurveParamType.TANGENT_DISTANCE
                                viewModel.curveParam1Value.value = if (isMetric) "150.0" else "450.0"
                                viewModel.curveParam2Type.value = KnownCurveParamType.ARC_LENGTH
                                viewModel.curveParam2Value.value = if (isMetric) "280.0" else "840.0"
                                viewModel.calculateCurve()
                            },
                            label = { Text("T & L Pair") },
                            modifier = Modifier.testTag("curve_preset_2")
                        )
                        FilterChip(
                            selected = false,
                            onClick = {
                                viewModel.curveParam1Type.value = KnownCurveParamType.ARC_LENGTH
                                viewModel.curveParam1Value.value = if (isMetric) "300.0" else "900.0"
                                viewModel.curveParam2Type.value = KnownCurveParamType.CHORD_LENGTH
                                viewModel.curveParam2Value.value = if (isMetric) "290.0" else "870.0"
                                viewModel.calculateCurve()
                            },
                            label = { Text("L & C Pair") },
                            modifier = Modifier.testTag("curve_preset_3")
                        )
                    }

                    // Error indicator if invalid pair
                    curveError?.let { err ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
                                Text(err, color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }

        // --- Sub-navigation Tabs (Results / Canvas / Stakeout / Coordinates) ---
        if (curveResult != null) {
            item {
                TabRow(
                    selectedTabIndex = activeSubTab,
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).testTag("curve_sub_tab_row")
                ) {
                    Tab(
                        selected = activeSubTab == 0,
                        onClick = { activeSubTab = 0 },
                        text = { Text("Curve Elements") },
                        modifier = Modifier.testTag("curve_tab_elements")
                    )
                    Tab(
                        selected = activeSubTab == 1,
                        onClick = { activeSubTab = 1 },
                        text = { Text("Stakeout Table") },
                        modifier = Modifier.testTag("curve_tab_stakeout")
                    )
                    Tab(
                        selected = activeSubTab == 2,
                        onClick = { activeSubTab = 2 },
                        text = { Text("COGO Coordinates") },
                        modifier = Modifier.testTag("curve_tab_coordinates")
                    )
                }
            }

            // --- SubTab 0: Computed Curve Elements & Interactive Vector Canvas ---
            if (activeSubTab == 0) {
                val res = curveResult!!

                // Card: Core Primary Parameters Grid
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                        modifier = Modifier.fillMaxWidth().testTag("curve_results_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("Primary Circular Curve Elements", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                CurveMetricTile("Radius (R)", String.format("%.4f %s", res.radius, suffix), Modifier.weight(1f))
                                CurveMetricTile("Delta Angle (Δ)", res.deltaDms, Modifier.weight(1f))
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                CurveMetricTile("Arc Length (L)", String.format("%.4f %s", res.arcLength, suffix), Modifier.weight(1f))
                                CurveMetricTile("Long Chord (C)", String.format("%.4f %s", res.chordLength, suffix), Modifier.weight(1f))
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                CurveMetricTile("Tangent Dist (T)", String.format("%.4f %s", res.tangentDistance, suffix), Modifier.weight(1f))
                                CurveMetricTile("External Dist (E)", String.format("%.4f %s", res.externalDistance, suffix), Modifier.weight(1f))
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                CurveMetricTile("Middle Ordinate (M)", String.format("%.4f %s", res.middleOrdinate, suffix), Modifier.weight(1f))
                                CurveMetricTile("Degree of Curve (Da)", String.format("%.4f° / 100%s", res.degreeOfCurveArc, suffix), Modifier.weight(1f))
                            }

                            HorizontalDivider()

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Curve Sector Area", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(String.format("%.2f %s²", res.sectorArea, suffix), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Curve Segment Area", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(String.format("%.2f %s²", res.segmentArea, suffix), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }

                // Card: Canvas Visualizer of Circular Curve Geometry
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                        modifier = Modifier.fillMaxWidth().testTag("curve_canvas_card")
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
                                Text("Vector Geometry Diagram", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text("PC • PI • PT • Center O", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            }

                            CircularCurveCanvasPlotter(
                                curve = res,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(280.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
                                    .testTag("curve_canvas")
                            )

                            // Diagram Legend
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                LegendItem("Curve Arc (L)", MaterialTheme.colorScheme.primary)
                                LegendItem("Tangents (T)", Color(0xFFE91E63))
                                LegendItem("Long Chord (C)", Color(0xFF4CAF50))
                                LegendItem("Radial Lines", Color.Gray)
                            }
                        }
                    }
                }
            }

            // --- SubTab 1: Stakeout Table Generation ---
            if (activeSubTab == 1 && curveResult != null) {
                val res = curveResult!!
                val startStationVal = piStation.toDoubleOrNull() ?: 1000.0
                val intervalVal = stakeoutInterval.toDoubleOrNull() ?: 20.0

                val stakeoutList = CircularCurveUtils.calculateStakeoutTable(res, startStationVal, intervalVal, isStationPi)

                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                        modifier = Modifier.fillMaxWidth().testTag("curve_stakeout_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("Curve Field Stakeout Table", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = piStation,
                                    onValueChange = { viewModel.curvePiStation.value = it },
                                    label = { Text(if (isStationPi) "PI Station" else "PC Station") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.weight(1f).testTag("curve_station_input")
                                )

                                FilterChip(
                                    selected = isStationPi,
                                    onClick = { viewModel.curveIsStationPi.value = !isStationPi },
                                    label = { Text(if (isStationPi) "From PI" else "From PC") },
                                    modifier = Modifier.align(Alignment.CenterVertically).testTag("curve_station_toggle")
                                )

                                OutlinedTextField(
                                    value = stakeoutInterval,
                                    onValueChange = { viewModel.curveStakeoutInterval.value = it },
                                    label = { Text("Interval ($suffix)") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.weight(0.8f).testTag("curve_interval_input")
                                )
                            }

                            HorizontalDivider()

                            // Stakeout Table Header
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .padding(8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Station", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1.2f))
                                Text("Arc Dist ($suffix)", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                Text("Deflection (DMS)", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1.3f))
                                Text("Chord ($suffix)", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            }

                            // Table Rows
                            stakeoutList.forEach { item ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        item.stationName,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = if (item.stationName.startsWith("PC") || item.stationName.startsWith("PT")) FontWeight.Bold else FontWeight.Normal,
                                        color = if (item.stationName.startsWith("PC") || item.stationName.startsWith("PT")) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1.2f)
                                    )
                                    Text(String.format("%.2f", item.distanceAlongArc), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                    Text(item.deflectionDms, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1.3f))
                                    Text(String.format("%.2f", item.chordFromPc), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                }
                                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                            }
                        }
                    }
                }
            }

            // --- SubTab 2: COGO Point Coordinates & Database Export ---
            if (activeSubTab == 2 && curveResult != null) {
                val res = curveResult!!
                val refE = refEasting.toDoubleOrNull() ?: 500000.0
                val refN = refNorthing.toDoubleOrNull() ?: 4000000.0
                val backAz = CoordinateUtils.parseDMSToDecimal(backAzimuth) ?: 45.0

                val coords = CircularCurveUtils.calculateCoordinates(res, refE, refN, backAz, isTurnRight, isStationPi)

                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                        modifier = Modifier.fillMaxWidth().testTag("curve_cogo_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("Curve Point Coordinate Geometry (COGO)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = refEasting,
                                    onValueChange = { viewModel.curvePiEasting.value = it },
                                    label = { Text(if (isStationPi) "PI Easting ($suffix)" else "PC Easting ($suffix)") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.weight(1f).testTag("curve_pieasting_input")
                                )

                                OutlinedTextField(
                                    value = refNorthing,
                                    onValueChange = { viewModel.curvePiNorthing.value = it },
                                    label = { Text(if (isStationPi) "PI Northing ($suffix)" else "PC Northing ($suffix)") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.weight(1f).testTag("curve_pinorthing_input")
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = backAzimuth,
                                    onValueChange = { viewModel.curveBackAzimuth.value = it },
                                    label = { Text("Back Tangent Azimuth") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1.2f).testTag("curve_backazimuth_input")
                                )

                                Row(
                                    modifier = Modifier.weight(0.8f),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    FilterChip(
                                        selected = isTurnRight,
                                        onClick = { viewModel.curveIsTurnRight.value = true },
                                        label = { Text("Right") },
                                        modifier = Modifier.testTag("curve_turn_right")
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    FilterChip(
                                        selected = !isTurnRight,
                                        onClick = { viewModel.curveIsTurnRight.value = false },
                                        label = { Text("Left") },
                                        modifier = Modifier.testTag("curve_turn_left")
                                    )
                                }
                            }

                            HorizontalDivider()

                            Text("Calculated Nodes:", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)

                            CogoNodeRow("PC (Point of Curve)", coords.pcEasting, coords.pcNorthing, suffix)
                            CogoNodeRow("PI (Point of Intersection)", coords.piEasting, coords.piNorthing, suffix)
                            CogoNodeRow("PT (Point of Tangency)", coords.ptEasting, coords.ptNorthing, suffix)
                            CogoNodeRow("Center Node O", coords.centerEasting, coords.centerNorthing, suffix)

                            Spacer(modifier = Modifier.height(4.dp))

                            Button(
                                onClick = {
                                    val count = viewModel.saveCurvePointsToLibrary()
                                    Toast.makeText(context, "Saved $count curve points (PC, PI, PT, Center) to Points Library!", Toast.LENGTH_LONG).show()
                                },
                                modifier = Modifier.fillMaxWidth().testTag("curve_save_points_btn")
                            ) {
                                Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Save Curve Points (PC, PI, PT, Center) to Library")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CurveMetricTile(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier.padding(vertical = 2.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.primary
        )
    }
}

@Composable
private fun CogoNodeRow(label: String, easting: Double, northing: Double, suffix: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1.2f))
        Text(String.format("%.4f %s E", easting, suffix), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
        Text(String.format("%.4f %s N", northing, suffix), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun LegendItem(label: String, color: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(modifier = Modifier.size(10.dp).background(color, CircleShape))
        Text(label, style = MaterialTheme.typography.labelSmall, fontSize = 10.sp)
    }
}

@Composable
fun CircularCurveCanvasPlotter(
    curve: CircularCurveResult,
    modifier: Modifier = Modifier
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val tangentColor = Color(0xFFE91E63)
    val chordColor = Color(0xFF4CAF50)
    val textColor = MaterialTheme.colorScheme.onSurface

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0 || h <= 0) return@Canvas

        val padding = 40.0
        val drawW = w - 2 * padding
        val drawH = h - 2 * padding

        // We construct geometry in normalized coordinates where:
        // PC is at (0, 0), back tangent goes along positive X axis.
        // PI is at (T, 0)
        // PT is at (T + T*cos(Delta), T*sin(Delta))
        // Center O is at (0, R) (above PC)
        val deltaRad = curve.deltaRad
        val r = curve.radius
        val t = curve.tangentDistance

        val pcX = 0.0
        val pcY = 0.0
        val piX = t
        val piY = 0.0
        val ptX = t + t * cos(deltaRad)
        val ptY = t * sin(deltaRad)
        val oX = 0.0
        val oY = r

        // Bounding box of geometry
        val minX = minOf(pcX, piX, ptX, oX)
        val maxX = maxOf(pcX, piX, ptX, oX)
        val minY = minOf(pcY, piY, ptY, oY)
        val maxY = maxOf(pcY, piY, ptY, oY)

        val rangeX = max(maxX - minX, 1e-4)
        val rangeY = max(maxY - minY, 1e-4)

        val scale = min(drawW / rangeX, drawH / rangeY)

        fun toScreen(x: Double, y: Double): Offset {
            val sx = padding + (x - minX) * scale
            // Flip Y so Y goes upward on screen
            val sy = h - (padding + (y - minY) * scale)
            return Offset(sx.toFloat(), sy.toFloat())
        }

        val pcSc = toScreen(pcX, pcY)
        val piSc = toScreen(piX, piY)
        val ptSc = toScreen(ptX, ptY)
        val oSc = toScreen(oX, oY)

        // 1. Draw Tangents (PC to PI and PI to PT)
        drawLine(tangentColor, pcSc, piSc, strokeWidth = 4f)
        drawLine(tangentColor, piSc, ptSc, strokeWidth = 4f)

        // 2. Draw Long Chord (PC to PT) - dashed green line
        drawLine(
            color = chordColor,
            start = pcSc,
            end = ptSc,
            strokeWidth = 3f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
        )

        // 3. Draw Radial Lines (Center O to PC, O to PT)
        drawLine(Color.Gray.copy(alpha = 0.6f), oSc, pcSc, strokeWidth = 2f)
        drawLine(Color.Gray.copy(alpha = 0.6f), oSc, ptSc, strokeWidth = 2f)

        // 4. Draw Circular Arc (PC to PT around Center O)
        val curvePath = Path().apply {
            moveTo(pcSc.x, pcSc.y)
            // Divide arc into 40 segments for smooth rendering
            val numSteps = 40
            val startAngle = -PI / 2.0 // Angle from O to PC is -90 deg in normalized coord
            for (i in 1..numSteps) {
                val stepAngle = startAngle + (i.toDouble() / numSteps) * deltaRad
                val ax = oX + r * cos(stepAngle)
                val ay = oY + r * sin(stepAngle)
                val aSc = toScreen(ax, ay)
                lineTo(aSc.x, aSc.y)
            }
        }
        drawPath(curvePath, color = primaryColor, style = Stroke(width = 6f))

        // 5. Draw Node Dots and Labels
        fun drawNode(offset: Offset, label: String, color: Color) {
            drawCircle(color, radius = 8f, center = offset)
            drawCircle(Color.White, radius = 4f, center = offset)

            drawContext.canvas.nativeCanvas.drawText(
                label,
                offset.x + 12f,
                offset.y - 12f,
                android.graphics.Paint().apply {
                    this.color = textColor.toArgb()
                    this.textSize = 28f
                    this.isFakeBoldText = true
                }
            )
        }

        drawNode(pcSc, "PC", primaryColor)
        drawNode(piSc, "PI", tangentColor)
        drawNode(ptSc, "PT", primaryColor)
        drawNode(oSc, "O (Center)", Color.Gray)
    }
}
