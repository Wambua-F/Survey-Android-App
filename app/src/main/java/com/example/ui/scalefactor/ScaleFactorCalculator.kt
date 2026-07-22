package com.example.ui.scalefactor

import android.widget.Toast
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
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
import com.example.util.DistanceCorrectionResult
import com.example.util.ScaleFactorResult
import com.example.util.ScaleFactorUtils
import com.example.util.ScaledPointResult
import com.example.viewmodel.SurveyViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScaleFactorCalculator(
    viewModel: SurveyViewModel,
    points: List<SurveyPoint>
) {
    val context = LocalContext.current
    val isMetric by viewModel.isMetric.collectAsStateWithLifecycle()
    val suffix = if (isMetric) "m" else "ft"

    val easting by viewModel.scaleEasting.collectAsStateWithLifecycle()
    val elevation by viewModel.scaleElevation.collectAsStateWithLifecycle()
    val geoid by viewModel.scaleGeoidUndulation.collectAsStateWithLifecycle()
    val useManualK by viewModel.useManualGridScaleFactor.collectAsStateWithLifecycle()
    val manualKVal by viewModel.manualGridScaleFactor.collectAsStateWithLifecycle()

    val distInput by viewModel.scaleDistanceInput.collectAsStateWithLifecycle()
    val isGToG by viewModel.scaleIsGridToGround.collectAsStateWithLifecycle()

    val baseEasting by viewModel.scaleBaseEasting.collectAsStateWithLifecycle()
    val baseNorthing by viewModel.scaleBaseNorthing.collectAsStateWithLifecycle()
    val pointEasting by viewModel.scalePointEasting.collectAsStateWithLifecycle()
    val pointNorthing by viewModel.scalePointNorthing.collectAsStateWithLifecycle()
    val pointName by viewModel.scalePointName.collectAsStateWithLifecycle()

    val sfResult by viewModel.scaleResult.collectAsStateWithLifecycle()
    val distResult by viewModel.scaleDistanceResult.collectAsStateWithLifecycle()
    val ptResult by viewModel.scalePointResult.collectAsStateWithLifecycle()

    // Trigger calculation when inputs change
    LaunchedEffect(easting, elevation, geoid, useManualK, manualKVal, isMetric) {
        viewModel.calculateScaleFactor()
    }

    LaunchedEffect(distInput, isGToG) {
        viewModel.convertScaleDistance()
    }

    LaunchedEffect(baseEasting, baseNorthing, pointEasting, pointNorthing, pointName, isGToG) {
        viewModel.scaleSinglePoint()
    }

    var activeSubTab by remember { mutableStateOf(0) } // 0: Distance, 1: Point Scaling, 2: Batch Scaling, 3: Diagram
    var selectedBatchPoints by remember { mutableStateOf<Set<Int>>(emptySet()) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // --- Card 1: Combined Scale Factor (CSF) Calculation Parameters ---
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                modifier = Modifier.fillMaxWidth().testTag("sf_input_card")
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
                                Icons.Default.AspectRatio,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                "Grid-to-Ground Scale Factor",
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
                        "Computes Grid Scale Factor (k), Elevation Factor (kh), and Combined Scale Factor (CSF = k × kh) for UTM coordinate grid adjustments.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    HorizontalDivider()

                    // Easting & Elevation Input Fields
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = easting,
                            onValueChange = {
                                viewModel.scaleEasting.value = it
                                viewModel.calculateScaleFactor()
                            },
                            label = { Text("Point Easting ($suffix)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f).testTag("sf_easting_input")
                        )

                        OutlinedTextField(
                            value = elevation,
                            onValueChange = {
                                viewModel.scaleElevation.value = it
                                viewModel.calculateScaleFactor()
                            },
                            label = { Text("Elevation H ($suffix)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f).testTag("sf_elevation_input")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = geoid,
                            onValueChange = {
                                viewModel.scaleGeoidUndulation.value = it
                                viewModel.calculateScaleFactor()
                            },
                            label = { Text("Geoid N ($suffix)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f).testTag("sf_geoid_input")
                        )

                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = useManualK,
                                onCheckedChange = {
                                    viewModel.useManualGridScaleFactor.value = it
                                    viewModel.calculateScaleFactor()
                                },
                                modifier = Modifier.testTag("sf_manual_k_checkbox")
                            )
                            Text("Custom k", style = MaterialTheme.typography.bodySmall)
                        }
                    }

                    if (useManualK) {
                        OutlinedTextField(
                            value = manualKVal,
                            onValueChange = {
                                viewModel.manualGridScaleFactor.value = it
                                viewModel.calculateScaleFactor()
                            },
                            label = { Text("Manual Grid Scale Factor (k)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth().testTag("sf_manual_k_input")
                        )
                    }

                    // Preset Location Buttons
                    Text("Sample Survey Elevation Presets:", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = false,
                            onClick = {
                                viewModel.scaleEasting.value = if (isMetric) "500000.0" else "1640419.8"
                                viewModel.scaleElevation.value = "0.0"
                                viewModel.calculateScaleFactor()
                            },
                            label = { Text("Sea Level (H=0)") },
                            modifier = Modifier.testTag("sf_preset_sealevel")
                        )
                        FilterChip(
                            selected = false,
                            onClick = {
                                viewModel.scaleEasting.value = if (isMetric) "550000.0" else "1804461.9"
                                viewModel.scaleElevation.value = if (isMetric) "500.0" else "1640.4"
                                viewModel.calculateScaleFactor()
                            },
                            label = { Text("Mid-Elevation 500m") },
                            modifier = Modifier.testTag("sf_preset_mid")
                        )
                        FilterChip(
                            selected = false,
                            onClick = {
                                viewModel.scaleEasting.value = if (isMetric) "600000.0" else "1968503.9"
                                viewModel.scaleElevation.value = if (isMetric) "1600.0" else "5249.3"
                                viewModel.calculateScaleFactor()
                            },
                            label = { Text("Denver 1600m") },
                            modifier = Modifier.testTag("sf_preset_denver")
                        )
                    }

                    // --- Combined Scale Factor Results Cards ---
                    sfResult?.let { sf ->
                        HorizontalDivider()
                        Text("Calculated Scale Factors & PPM", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            ScaleMetricTile("Grid Scale Factor (k)", String.format("%.8f", sf.gridScaleFactor), Modifier.weight(1f))
                            ScaleMetricTile("Elevation Factor (kh)", String.format("%.8f", sf.elevationFactor), Modifier.weight(1f))
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            ScaleMetricTile("Combined Scale Factor (CSF)", String.format("%.8f", sf.combinedScaleFactor), Modifier.weight(1f))
                            ScaleMetricTile("PPM Correction", String.format("%+.2f ppm", sf.ppmCorrection), Modifier.weight(1f))
                        }

                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text("Distance Adjustment Ratio", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(
                                        if (isMetric) String.format("%+.3f meters / km", sf.distDiffPerKm) else String.format("%+.3f feet / mile", sf.distDiffPerMile),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Text(
                                    sf.scaleRatioString,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                    }
                }
            }
        }

        // --- Sub-navigation Tabs (Distance / Single Point / Batch / Diagram) ---
        item {
            TabRow(
                selectedTabIndex = activeSubTab,
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).testTag("sf_sub_tab_row")
            ) {
                Tab(
                    selected = activeSubTab == 0,
                    onClick = { activeSubTab = 0 },
                    text = { Text("Distance") },
                    modifier = Modifier.testTag("sf_tab_distance")
                )
                Tab(
                    selected = activeSubTab == 1,
                    onClick = { activeSubTab = 1 },
                    text = { Text("Point Scaling") },
                    modifier = Modifier.testTag("sf_tab_single_pt")
                )
                Tab(
                    selected = activeSubTab == 2,
                    onClick = { activeSubTab = 2 },
                    text = { Text("Batch Library") },
                    modifier = Modifier.testTag("sf_tab_batch")
                )
                Tab(
                    selected = activeSubTab == 3,
                    onClick = { activeSubTab = 3 },
                    text = { Text("Diagram") },
                    modifier = Modifier.testTag("sf_tab_diagram")
                )
            }
        }

        // --- SubTab 0: Distance Conversion (Grid <-> Ground) ---
        if (activeSubTab == 0) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                    modifier = Modifier.fillMaxWidth().testTag("sf_distance_card")
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Grid ↔ Ground Distance Converter", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = distInput,
                                onValueChange = {
                                    viewModel.scaleDistanceInput.value = it
                                    viewModel.convertScaleDistance()
                                },
                                label = { Text("Distance ($suffix)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f).testTag("sf_distance_input")
                            )

                            Row(
                                modifier = Modifier.weight(1.1f),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                FilterChip(
                                    selected = isGToG,
                                    onClick = {
                                        viewModel.scaleIsGridToGround.value = true
                                        viewModel.convertScaleDistance()
                                    },
                                    label = { Text("Grid → Ground") },
                                    modifier = Modifier.testTag("sf_dir_grid_to_ground")
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                FilterChip(
                                    selected = !isGToG,
                                    onClick = {
                                        viewModel.scaleIsGridToGround.value = false
                                        viewModel.convertScaleDistance()
                                    },
                                    label = { Text("Ground → Grid") },
                                    modifier = Modifier.testTag("sf_dir_ground_to_grid")
                                )
                            }
                        }

                        distResult?.let { dr ->
                            HorizontalDivider()

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                ScaleMetricTile(
                                    label = if (isGToG) "Input Grid Distance" else "Input Ground Distance",
                                    value = String.format("%.4f %s", dr.inputDistance, suffix),
                                    modifier = Modifier.weight(1f)
                                )
                                ScaleMetricTile(
                                    label = if (isGToG) "Corrected Ground Distance" else "Corrected Grid Distance",
                                    value = String.format("%.4f %s", dr.outputDistance, suffix),
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                ScaleMetricTile(
                                    label = "Absolute Shift (ΔD)",
                                    value = String.format("%+.4f %s", dr.difference, suffix),
                                    modifier = Modifier.weight(1f)
                                )
                                ScaleMetricTile(
                                    label = "Scale Factor Applied",
                                    value = String.format("%.8f", dr.combinedScaleFactor),
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            Spacer(modifier = Modifier.height(4.dp))

                            // Reference Table for common distances
                            Text("Standard Distance Adjustment Scale:", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)

                            val csf = dr.combinedScaleFactor
                            val mult = if (isGToG) 1.0 / csf else csf

                            RefDistanceRow("10 $suffix", 10.0, 10.0 * mult, suffix)
                            RefDistanceRow("100 $suffix", 100.0, 100.0 * mult, suffix)
                            RefDistanceRow("1,000 $suffix", 1000.0, 1000.0 * mult, suffix)
                            RefDistanceRow(if (isMetric) "10,000 m (10 km)" else "5,280 ft (1 mile)", if (isMetric) 10000.0 else 5280.0, (if (isMetric) 10000.0 else 5280.0) * mult, suffix)
                        }
                    }
                }
            }
        }

        // --- SubTab 1: Single Point Coordinate Transformation ---
        if (activeSubTab == 1) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                    modifier = Modifier.fillMaxWidth().testTag("sf_point_card")
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Single Point Scale Factor Adjustment", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)

                        Text("Scales point coordinates relative to a Project Base / Control Point Origin.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = baseEasting,
                                onValueChange = {
                                    viewModel.scaleBaseEasting.value = it
                                    viewModel.scaleSinglePoint()
                                },
                                label = { Text("Base Origin Easting ($suffix)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f).testTag("sf_base_easting_input")
                            )

                            OutlinedTextField(
                                value = baseNorthing,
                                onValueChange = {
                                    viewModel.scaleBaseNorthing.value = it
                                    viewModel.scaleSinglePoint()
                                },
                                label = { Text("Base Origin Northing ($suffix)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f).testTag("sf_base_northing_input")
                            )
                        }

                        HorizontalDivider()

                        OutlinedTextField(
                            value = pointName,
                            onValueChange = {
                                viewModel.scalePointName.value = it
                                viewModel.scaleSinglePoint()
                            },
                            label = { Text("Point Name / ID") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("sf_pt_name_input")
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = pointEasting,
                                onValueChange = {
                                    viewModel.scalePointEasting.value = it
                                    viewModel.scaleSinglePoint()
                                },
                                label = { Text("Point Easting ($suffix)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f).testTag("sf_pt_easting_input")
                            )

                            OutlinedTextField(
                                value = pointNorthing,
                                onValueChange = {
                                    viewModel.scalePointNorthing.value = it
                                    viewModel.scaleSinglePoint()
                                },
                                label = { Text("Point Northing ($suffix)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f).testTag("sf_pt_northing_input")
                            )
                        }

                        ptResult?.let { pr ->
                            HorizontalDivider()
                            Text("Scaled Point Result (${if (pr.isGridToGround) "Ground Coordinates" else "Grid Coordinates"})", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                ScaleMetricTile("Scaled Easting", String.format("%.4f %s E", pr.outputEasting, suffix), Modifier.weight(1f))
                                ScaleMetricTile("Scaled Northing", String.format("%.4f %s N", pr.outputNorthing, suffix), Modifier.weight(1f))
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                ScaleMetricTile("Shift ΔE", String.format("%+.4f %s", pr.deltaEasting, suffix), Modifier.weight(1f))
                                ScaleMetricTile("Shift ΔN", String.format("%+.4f %s", pr.deltaNorthing, suffix), Modifier.weight(1f))
                            }

                            ScaleMetricTile("Total Vector Shift (S)", String.format("%.4f %s", pr.totalShift, suffix), Modifier.fillMaxWidth())

                            Spacer(modifier = Modifier.height(4.dp))

                            Button(
                                onClick = {
                                    if (viewModel.saveScaledPointToLibrary()) {
                                        Toast.makeText(context, "Saved scaled point to Points Library!", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().testTag("sf_save_pt_btn")
                            ) {
                                Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Save Scaled Point to Library")
                            }
                        }
                    }
                }
            }
        }

        // --- SubTab 2: Batch Points Scaling from Points Library ---
        if (activeSubTab == 2) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                    modifier = Modifier.fillMaxWidth().testTag("sf_batch_card")
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Batch Scale Library Points", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)

                        Text("Select points from your survey database to apply Combined Scale Factor correction (${if (isGToG) "Grid to Ground" else "Ground to Grid"}).", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                        if (points.isEmpty()) {
                            Text("No points stored in Library. Add points in Points Library first.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(
                                    onClick = {
                                        selectedBatchPoints = points.map { it.id }.toSet()
                                    },
                                    modifier = Modifier.testTag("sf_select_all_btn")
                                ) {
                                    Text("Select All (${points.size})")
                                }

                                TextButton(
                                    onClick = {
                                        selectedBatchPoints = emptySet()
                                    },
                                    modifier = Modifier.testTag("sf_clear_sel_btn")
                                ) {
                                    Text("Clear Selection")
                                }
                            }

                            Button(
                                onClick = {
                                    val selPts = points.filter { it.id in selectedBatchPoints }
                                    if (selPts.isNotEmpty()) {
                                        val savedCount = viewModel.saveBatchScaledPointsToLibrary(selPts)
                                        Toast.makeText(context, "Batch saved $savedCount scaled points to Library!", Toast.LENGTH_LONG).show()
                                    } else {
                                        Toast.makeText(context, "Please select at least one point.", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                enabled = selectedBatchPoints.isNotEmpty(),
                                modifier = Modifier.fillMaxWidth().testTag("sf_batch_scale_btn")
                            ) {
                                Icon(Icons.Default.LibraryAddCheck, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Apply Scale Factor to Selected Points (${selectedBatchPoints.size})")
                            }
                        }
                    }
                }
            }

            if (points.isNotEmpty()) {
                items(points) { pt ->
                    val isSelected = pt.id in selectedBatchPoints
                    val factor = if (isMetric) 1.0 else 3.28084

                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f) else MaterialTheme.colorScheme.surface
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp)
                            .border(
                                width = if (isSelected) 1.5.dp else 0.5.dp,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                shape = RoundedCornerShape(8.dp)
                            )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Checkbox(
                                checked = isSelected,
                                onCheckedChange = { checked ->
                                    selectedBatchPoints = if (checked) {
                                        selectedBatchPoints + pt.id
                                    } else {
                                        selectedBatchPoints - pt.id
                                    }
                                },
                                modifier = Modifier.testTag("sf_pt_check_${pt.id}")
                            )

                            Column(modifier = Modifier.weight(1f).padding(horizontal = 8.dp)) {
                                Text(pt.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                                Text(
                                    String.format("%.3f %s E, %.3f %s N", pt.easting * factor, suffix, pt.northing * factor, suffix),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        // --- SubTab 3: Scale Factor Geometry Concept Diagram ---
        if (activeSubTab == 3) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                    modifier = Modifier.fillMaxWidth().testTag("sf_diagram_card")
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Scale Factor Vector Geometry Concept", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)

                        sfResult?.let { sf ->
                            ScaleFactorCanvasDiagram(
                                sfResult = sf,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(260.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
                                    .testTag("sf_canvas_diagram")
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            DiagramLegendItem("Ground Surface (H)", MaterialTheme.colorScheme.primary)
                            DiagramLegendItem("Ellipsoid / Sea Level", Color(0xFF4CAF50))
                            DiagramLegendItem("UTM Projection Grid", Color(0xFFE91E63))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScaleMetricTile(label: String, value: String, modifier: Modifier = Modifier) {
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
private fun RefDistanceRow(label: String, input: Double, output: Double, suffix: String) {
    val diff = output - input
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1.2f))
        Text(String.format("%.4f %s", output, suffix), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
        Text(
            String.format("%+.4f %s", diff, suffix),
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            color = if (diff < 0) Color(0xFFE53935) else Color(0xFF43A047),
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun DiagramLegendItem(label: String, color: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(modifier = Modifier.size(10.dp).background(color, CircleShape))
        Text(label, style = MaterialTheme.typography.labelSmall, fontSize = 10.sp)
    }
}

@Composable
fun ScaleFactorCanvasDiagram(
    sfResult: ScaleFactorResult,
    modifier: Modifier = Modifier
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val seaLevelColor = Color(0xFF4CAF50)
    val gridColor = Color(0xFFE91E63)
    val textColor = MaterialTheme.colorScheme.onSurface

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0 || h <= 0) return@Canvas

        val margin = 40f

        // Draw 3 curved parallel arcs representing:
        // 1. Top: Ground Surface (Elevation H)
        // 2. Middle: Mean Sea Level / Ellipsoid (H = 0)
        // 3. Bottom/Middle: UTM Grid Cylinder Projection Surface (k0 = 0.9996)

        val yGround = h * 0.25f
        val yEllipsoid = h * 0.55f
        val yGrid = h * 0.80f

        // Draw Ground Surface Arc
        drawLine(primaryColor, Offset(margin, yGround), Offset(w - margin, yGround), strokeWidth = 5f)

        // Draw Ellipsoid Arc (dashed green)
        drawLine(
            color = seaLevelColor,
            start = Offset(margin, yEllipsoid),
            end = Offset(w - margin, yEllipsoid),
            strokeWidth = 4f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
        )

        // Draw UTM Projection Grid Line (dotted pink)
        drawLine(
            color = gridColor,
            start = Offset(margin, yGrid),
            end = Offset(w - margin, yGrid),
            strokeWidth = 4f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
        )

        // Draw vertical projection rays showing scale expansion / compression
        val x1 = w * 0.35f
        val x2 = w * 0.65f

        drawLine(Color.Gray.copy(alpha = 0.7f), Offset(x1, yGround), Offset(x1, yGrid), strokeWidth = 2f)
        drawLine(Color.Gray.copy(alpha = 0.7f), Offset(x2, yGround), Offset(x2, yGrid), strokeWidth = 2f)

        // Draw node points
        drawCircle(primaryColor, radius = 7f, center = Offset(x1, yGround))
        drawCircle(primaryColor, radius = 7f, center = Offset(x2, yGround))

        drawCircle(seaLevelColor, radius = 7f, center = Offset(x1, yEllipsoid))
        drawCircle(seaLevelColor, radius = 7f, center = Offset(x2, yEllipsoid))

        drawCircle(gridColor, radius = 7f, center = Offset(x1, yGrid))
        drawCircle(gridColor, radius = 7f, center = Offset(x2, yGrid))

        // Text annotations
        val paint = android.graphics.Paint().apply {
            this.color = textColor.toArgb()
            this.textSize = 28f
            this.isFakeBoldText = true
        }

        drawContext.canvas.nativeCanvas.drawText("Ground Distance (H = ${String.format("%.1f", sfResult.elevationMeters)}m)", margin, yGround - 12f, paint)
        drawContext.canvas.nativeCanvas.drawText("Ellipsoid Distance (Sea Level)", margin, yEllipsoid - 12f, paint)
        drawContext.canvas.nativeCanvas.drawText("UTM Grid Distance (k = ${String.format("%.6f", sfResult.gridScaleFactor)})", margin, yGrid - 12f, paint)

        // Formula label at bottom right
        paint.textSize = 26f
        paint.color = primaryColor.toArgb()
        drawContext.canvas.nativeCanvas.drawText(
            "CSF = k × kh = ${String.format("%.8f", sfResult.combinedScaleFactor)} (${String.format("%+.1f", sfResult.ppmCorrection)} ppm)",
            w * 0.10f,
            h - 15f,
            paint
        )
    }
}
