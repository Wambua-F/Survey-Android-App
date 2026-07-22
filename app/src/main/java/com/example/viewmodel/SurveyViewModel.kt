package com.example.viewmodel

import android.annotation.SuppressLint
import android.app.Application
import android.location.Location
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppDatabase
import com.example.data.PointUndoManager
import com.example.data.SurveyPoint
import com.example.data.SurveyRepository
import com.example.util.CoordinateUtils
import com.example.util.CoordinateUtils.FEET_TO_METERS
import com.example.util.CoordinateUtils.METERS_TO_FEET
import com.example.util.CircularCurveResult
import com.example.util.CircularCurveUtils
import com.example.util.KnownCurveParamType
import com.example.util.ScaleFactorResult
import com.example.util.ScaleFactorUtils
import com.example.util.DistanceCorrectionResult
import com.example.util.ScaledPointResult
import com.example.util.TraverseLegInput
import com.example.util.TraverseLegResult
import com.example.util.TraverseResult
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

class SurveyViewModel(application: Application) : AndroidViewModel(application) {

    private val repository: SurveyRepository
    val pointUndoManager: PointUndoManager
    val allPoints: StateFlow<List<SurveyPoint>>

    val canUndoPoints: StateFlow<Boolean>
    val canRedoPoints: StateFlow<Boolean>
    val lastUndoDescription: StateFlow<String?>
    val lastRedoDescription: StateFlow<String?>
    val pointUndoStatusMessage: StateFlow<String?>

    val isMetric = MutableStateFlow(true)
    val isDarkMode = MutableStateFlow(true)

    fun toggleTheme() {
        isDarkMode.value = !isDarkMode.value
    }

    fun toggleUnits() {
        val newIsMetric = !isMetric.value
        isMetric.value = newIsMetric

        val conversionFactor = if (newIsMetric) FEET_TO_METERS else METERS_TO_FEET

        fun convertField(field: MutableStateFlow<String>) {
            val d = field.value.toDoubleOrNull()
            if (d != null) {
                field.value = String.format("%.4f", d * conversionFactor)
            }
        }

        // Convert all input text fields
        convertField(convEasting)
        convertField(convNorthing)

        convertField(fwdEasting)
        convertField(fwdNorthing)
        convertField(fwdDistance)

        convertField(bwdEA)
        convertField(bwdNA)
        convertField(bwdEB)
        convertField(bwdNB)

        convertField(intEA)
        convertField(intNA)
        convertField(intEB)
        convertField(intNB)
        convertField(intDistA)
        convertField(intDistB)
        convertField(intDistB_BD)

        convertField(triEA)
        convertField(triNA)
        convertField(triEB)
        convertField(triNB)

        convertField(resEA)
        convertField(resNA)
        convertField(resEB)
        convertField(resNB)
        convertField(resEC)
        convertField(resNC)

        convertField(traverseStartEasting)
        convertField(traverseStartNorthing)
        convertField(traverseStartElevation)
        convertField(traverseTargetEasting)
        convertField(traverseTargetNorthing)
        convertField(traverseTargetElevation)

        // Convert curve inputs if linear
        if (curveParam1Type.value.isLinear) {
            convertField(curveParam1Value)
        }
        if (curveParam2Type.value.isLinear) {
            convertField(curveParam2Value)
        }
        convertField(curvePiEasting)
        convertField(curvePiNorthing)
        convertField(curveStakeoutInterval)

        // Convert existing leg distances
        traverseLegs.value = traverseLegs.value.map {
            it.copy(
                distance = it.distance * conversionFactor,
                deltaElevation = it.deltaElevation * conversionFactor
            )
        }

        // Re-run calculations so they update to the new units
        calculateLatLonToUtm()
        calculateUtmToLatLon()
        calculateForward()
        calculateBackward()
        calculateIntersection()
        calculateTriangulation()
        calculateResection()
        calculateTraverse()
        calculateCurve()
    }

    private val fusedLocationClient: FusedLocationProviderClient =
        LocationServices.getFusedLocationProviderClient(application)

    // Current GPS Status
    val gpsLatitude = MutableStateFlow<Double?>(null)
    val gpsLongitude = MutableStateFlow<Double?>(null)
    val gpsUtmResult = MutableStateFlow<CoordinateUtils.UtmResult?>(null)
    val locationError = MutableStateFlow<String?>(null)
    val isFetchingLocation = MutableStateFlow(false)

    // Conversions Tab State
    val convLat = MutableStateFlow("37.7749")
    val convLon = MutableStateFlow("-122.4194")
    val convUtmResult = MutableStateFlow<CoordinateUtils.UtmResult?>(null)

    val convEasting = MutableStateFlow("551145.0")
    val convNorthing = MutableStateFlow("4180915.0")
    val convZone = MutableStateFlow("10")
    val convIsNorth = MutableStateFlow(true)
    val convLatLonResult = MutableStateFlow<CoordinateUtils.LatLonResult?>(null)

    // Forward State
    val fwdStartPointId = MutableStateFlow<Int?>(null) // or custom
    val fwdEasting = MutableStateFlow("")
    val fwdNorthing = MutableStateFlow("")
    val fwdAzimuthDMS = MutableStateFlow("45° 00' 00\"")
    val fwdDistance = MutableStateFlow("100.0")
    val fwdResult = MutableStateFlow<Pair<Double, Double>?>(null)

    // Backward State
    val bwdPointAId = MutableStateFlow<Int?>(null)
    val bwdPointBId = MutableStateFlow<Int?>(null)
    val bwdEA = MutableStateFlow("")
    val bwdNA = MutableStateFlow("")
    val bwdEB = MutableStateFlow("")
    val bwdNB = MutableStateFlow("")
    val bwdResult = MutableStateFlow<Pair<Double, Double>?>(null) // Pair(Distance, AzimuthDeg)

    // Intersection State
    val intersectMethod = MutableStateFlow(0) // 0: Bearing-Bearing, 1: Distance-Distance, 2: Bearing-Distance
    val intPointAId = MutableStateFlow<Int?>(null)
    val intPointBId = MutableStateFlow<Int?>(null)
    val intEA = MutableStateFlow("")
    val intNA = MutableStateFlow("")
    val intEB = MutableStateFlow("")
    val intNB = MutableStateFlow("")
    
    // Bearing-Bearing params
    val intAzA_DMS = MutableStateFlow("45° 00' 00\"")
    val intAzB_DMS = MutableStateFlow("315° 00' 00\"")
    val intBBResult = MutableStateFlow<Pair<Double, Double>?>(null)

    // Distance-Distance params
    val intDistA = MutableStateFlow("100.0")
    val intDistB = MutableStateFlow("100.0")
    val intDDResult = MutableStateFlow<Pair<Pair<Double, Double>, Pair<Double, Double>>?>(null)

    // Bearing-Distance params
    val intAzA_BD_DMS = MutableStateFlow("90° 00' 00\"")
    val intDistB_BD = MutableStateFlow("120.0")
    val intBDResult = MutableStateFlow<List<Pair<Double, Double>>>(emptyList())

    // Line-Line 4-Point Intersection params
    val intLLP1Id = MutableStateFlow<Int?>(null)
    val intLLP2Id = MutableStateFlow<Int?>(null)
    val intLLP3Id = MutableStateFlow<Int?>(null)
    val intLLP4Id = MutableStateFlow<Int?>(null)

    val intLLE1 = MutableStateFlow("1000.0")
    val intLLN1 = MutableStateFlow("1000.0")
    val intLLE2 = MutableStateFlow("2000.0")
    val intLLN2 = MutableStateFlow("2000.0")

    val intLLE3 = MutableStateFlow("1000.0")
    val intLLN3 = MutableStateFlow("2000.0")
    val intLLE4 = MutableStateFlow("2000.0")
    val intLLN4 = MutableStateFlow("1000.0")

    val intLLResult = MutableStateFlow<CoordinateUtils.LineIntersectionResult?>(null)

    // Triangulation State
    val triPointAId = MutableStateFlow<Int?>(null)
    val triPointBId = MutableStateFlow<Int?>(null)
    val triEA = MutableStateFlow("")
    val triNA = MutableStateFlow("")
    val triEB = MutableStateFlow("")
    val triNB = MutableStateFlow("")
    val triAngleA_DMS = MutableStateFlow("60° 00' 00\"")
    val triAngleB_DMS = MutableStateFlow("60° 00' 00\"")
    val triIsRight = MutableStateFlow(true)
    val triResult = MutableStateFlow<Pair<Double, Double>?>(null)

    // Resection State
    val resPointAId = MutableStateFlow<Int?>(null)
    val resPointBId = MutableStateFlow<Int?>(null)
    val resPointCId = MutableStateFlow<Int?>(null)
    val resEA = MutableStateFlow("")
    val resNA = MutableStateFlow("")
    val resEB = MutableStateFlow("")
    val resNB = MutableStateFlow("")
    val resEC = MutableStateFlow("")
    val resNC = MutableStateFlow("")
    val resAlpha_DMS = MutableStateFlow("120° 00' 00\"")
    val resBeta_DMS = MutableStateFlow("120° 00' 00\"")
    val resResult = MutableStateFlow<Pair<Double, Double>?>(null)
    val multiResectionResult = MutableStateFlow<com.example.util.ResectionResult?>(null)

    // Google Maps Tracking & Area Calculation State (Pair of Latitude, Longitude)
    val trackedAreaPoints = MutableStateFlow<List<Pair<Double, Double>>>(emptyList())

    // Traverse State
    val traverseStartPointId = MutableStateFlow<Int?>(null)
    val traverseStartPointName = MutableStateFlow("STA-0")
    val traverseStartEasting = MutableStateFlow("500000.00")
    val traverseStartNorthing = MutableStateFlow("4000000.00")
    val traverseStartElevation = MutableStateFlow("100.00")
    val traverseIsClosedLoop = MutableStateFlow(true)
    val traverseTargetEasting = MutableStateFlow("500000.00")
    val traverseTargetNorthing = MutableStateFlow("4000000.00")
    val traverseTargetElevation = MutableStateFlow("100.00")

    // Circular Curve State
    val curveParam1Type = MutableStateFlow(KnownCurveParamType.RADIUS)
    val curveParam1Value = MutableStateFlow("500.0")
    val curveParam2Type = MutableStateFlow(KnownCurveParamType.DELTA)
    val curveParam2Value = MutableStateFlow("45° 00' 00\"")
    val curvePiStation = MutableStateFlow("1000.00")
    val curveIsStationPi = MutableStateFlow(true) // true: PI station, false: PC station
    val curveStakeoutInterval = MutableStateFlow("20.0")
    val curvePiEasting = MutableStateFlow("500000.0")
    val curvePiNorthing = MutableStateFlow("4000000.0")
    val curveBackAzimuth = MutableStateFlow("45° 00' 00\"")
    val curveIsTurnRight = MutableStateFlow(true)
    val curveResult = MutableStateFlow<CircularCurveResult?>(null)
    val curveError = MutableStateFlow<String?>(null)

    // Grid-to-Ground Scale Factor State
    val scaleEasting = MutableStateFlow("500000.0")
    val scaleElevation = MutableStateFlow("250.0")
    val scaleGeoidUndulation = MutableStateFlow("0.0")
    val useManualGridScaleFactor = MutableStateFlow(false)
    val manualGridScaleFactor = MutableStateFlow("0.99960000")
    val scaleDistanceInput = MutableStateFlow("1000.0")
    val scaleIsGridToGround = MutableStateFlow(true)
    val scaleBaseEasting = MutableStateFlow("500000.0")
    val scaleBaseNorthing = MutableStateFlow("4000000.0")
    val scalePointEasting = MutableStateFlow("501000.0")
    val scalePointNorthing = MutableStateFlow("4001000.0")
    val scalePointName = MutableStateFlow("STATION_1")
    val scaleResult = MutableStateFlow<ScaleFactorResult?>(null)
    val scaleDistanceResult = MutableStateFlow<DistanceCorrectionResult?>(null)
    val scalePointResult = MutableStateFlow<ScaledPointResult?>(null)

    val traverseLegs = MutableStateFlow<List<TraverseLegInput>>(emptyList())
    val traverseResult = MutableStateFlow<TraverseResult?>(null)

    fun selectTraverseStartPoint(point: SurveyPoint?) {
        if (point != null) {
            val factor = if (isMetric.value) 1.0 else METERS_TO_FEET
            traverseStartPointId.value = point.id
            traverseStartPointName.value = point.name
            traverseStartEasting.value = String.format("%.4f", point.easting * factor)
            traverseStartNorthing.value = String.format("%.4f", point.northing * factor)
            traverseStartElevation.value = String.format("%.4f", point.elevation * factor)
        } else {
            traverseStartPointId.value = null
        }
    }

    fun addTraverseLeg(stationName: String, bearingOrAzimuth: String, distanceStr: String, deltaElevStr: String = "0.0") {
        val dist = distanceStr.toDoubleOrNull() ?: return
        val dElev = deltaElevStr.toDoubleOrNull() ?: 0.0
        val current = traverseLegs.value.toMutableList()
        val stName = if (stationName.isNotBlank()) stationName else "STA-${current.size + 1}"
        current.add(
            TraverseLegInput(
                stationName = stName,
                bearingOrAzimuth = bearingOrAzimuth,
                distance = dist,
                deltaElevation = dElev
            )
        )
        traverseLegs.value = current
        calculateTraverse()
    }

    fun removeTraverseLeg(index: Int) {
        val current = traverseLegs.value.toMutableList()
        if (index in current.indices) {
            current.removeAt(index)
            traverseLegs.value = current
            calculateTraverse()
        }
    }

    fun clearTraverseLegs() {
        traverseLegs.value = emptyList()
        traverseResult.value = null
    }

    fun loadSampleTraverse() {
        traverseStartPointName.value = "STA-0"
        traverseStartEasting.value = if (isMetric.value) "500000.00" else "1640419.95"
        traverseStartNorthing.value = if (isMetric.value) "4000000.00" else "13123359.58"
        traverseStartElevation.value = if (isMetric.value) "100.00" else "328.08"
        traverseIsClosedLoop.value = true

        val factor = if (isMetric.value) 1.0 else 3.280839895
        traverseLegs.value = listOf(
            TraverseLegInput(stationName = "STA-1", bearingOrAzimuth = "N 45°00'00\" E", distance = 100.0 * factor),
            TraverseLegInput(stationName = "STA-2", bearingOrAzimuth = "S 45°00'00\" E", distance = 100.0 * factor),
            TraverseLegInput(stationName = "STA-3", bearingOrAzimuth = "S 45°00'00\" W", distance = 100.0 * factor),
            TraverseLegInput(stationName = "STA-0", bearingOrAzimuth = "N 45°00'00\" W", distance = 100.25 * factor)
        )
        calculateTraverse()
    }

    fun calculateTraverse() {
        val legs = traverseLegs.value
        if (legs.isEmpty()) {
            traverseResult.value = null
            return
        }

        val eStart = traverseStartEasting.value.toDoubleOrNull() ?: return
        val nStart = traverseStartNorthing.value.toDoubleOrNull() ?: return
        val elStart = traverseStartElevation.value.toDoubleOrNull() ?: 0.0

        val convToMeters = if (isMetric.value) 1.0 else FEET_TO_METERS

        val eStartMeters = eStart * convToMeters
        val nStartMeters = nStart * convToMeters
        val elStartMeters = elStart * convToMeters

        val legsMeters = legs.map {
            it.copy(
                distance = it.distance * convToMeters,
                deltaElevation = it.deltaElevation * convToMeters
            )
        }

        val eTargetMeters = (traverseTargetEasting.value.toDoubleOrNull() ?: eStart) * convToMeters
        val nTargetMeters = (traverseTargetNorthing.value.toDoubleOrNull() ?: nStart) * convToMeters
        val elTargetMeters = (traverseTargetElevation.value.toDoubleOrNull() ?: elStart) * convToMeters

        traverseResult.value = CoordinateUtils.calculateTraverse(
            startEasting = eStartMeters,
            startNorthing = nStartMeters,
            startElevation = elStartMeters,
            legs = legsMeters,
            isClosedLoop = traverseIsClosedLoop.value,
            targetEasting = eTargetMeters,
            targetNorthing = nTargetMeters,
            targetElevation = elTargetMeters,
            startPointName = traverseStartPointName.value
        )
    }

    fun saveTraverseStationsToDatabase(saveAdjusted: Boolean = true): Int {
        val res = traverseResult.value ?: return 0
        val pointsToInsert = mutableListOf<SurveyPoint>()

        pointsToInsert.add(
            SurveyPoint(
                name = res.startPointName,
                easting = res.startEasting,
                northing = res.startNorthing,
                elevation = res.startElevation,
                description = "Traverse Start Station"
            )
        )

        for (legRes in res.legResults) {
            val e = if (saveAdjusted) legRes.adjustedEasting else legRes.unadjustedEasting
            val n = if (saveAdjusted) legRes.adjustedNorthing else legRes.unadjustedNorthing
            val el = if (saveAdjusted) legRes.adjustedElevation else legRes.unadjustedElevation
            pointsToInsert.add(
                SurveyPoint(
                    name = legRes.stationName,
                    easting = e,
                    northing = n,
                    elevation = el,
                    description = "Traverse Station (Leg ${legRes.legIndex}, ${if (saveAdjusted) "Adjusted" else "Unadjusted"})"
                )
            )
        }

        viewModelScope.launch {
            pointUndoManager.insertAllPoints(pointsToInsert, "Traverse Stations")
        }
        return pointsToInsert.size
    }

    fun addTrackedAreaPoint(lat: Double, lon: Double) {
        val current = trackedAreaPoints.value.toMutableList()
        current.add(lat to lon)
        trackedAreaPoints.value = current
    }

    fun removeTrackedAreaPoint(index: Int) {
        val current = trackedAreaPoints.value.toMutableList()
        if (index in current.indices) {
            current.removeAt(index)
            trackedAreaPoints.value = current
        }
    }

    fun clearTrackedAreaPoints() {
        trackedAreaPoints.value = emptyList()
    }

    fun setTrackedAreaPoints(points: List<Pair<Double, Double>>) {
        trackedAreaPoints.value = points
    }

    init {
        val database = AppDatabase.getDatabase(application)
        repository = SurveyRepository(database.surveyPointDao())
        pointUndoManager = PointUndoManager(repository)
        canUndoPoints = pointUndoManager.canUndo
        canRedoPoints = pointUndoManager.canRedo
        lastUndoDescription = pointUndoManager.lastUndoDescription
        lastRedoDescription = pointUndoManager.lastRedoDescription
        pointUndoStatusMessage = pointUndoManager.statusMessage

        allPoints = repository.allPoints.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

        // Perform initial mock/default conversions
        calculateLatLonToUtm()
        calculateUtmToLatLon()
    }

    // --- Points Management & Undo/Redo Wrapper ---
    fun savePoint(name: String, easting: Double, northing: Double, elev: Double = 0.0, desc: String = "", lat: Double = 0.0, lon: Double = 0.0, utmZone: String = "") {
        viewModelScope.launch {
            pointUndoManager.insertPoint(
                SurveyPoint(
                    name = name,
                    easting = easting,
                    northing = northing,
                    elevation = elev,
                    description = desc,
                    latitude = lat,
                    longitude = lon,
                    utmZone = utmZone
                )
            )
        }
    }

    fun importPointsFromCsv(csvText: String): Int {
        val parsedPoints = CoordinateUtils.parseCsvToPoints(csvText, isMetric.value)
        if (parsedPoints.isNotEmpty()) {
            viewModelScope.launch {
                pointUndoManager.insertAllPoints(parsedPoints, "CSV Import")
            }
        }
        return parsedPoints.size
    }

    fun deletePoint(point: SurveyPoint) {
        viewModelScope.launch {
            pointUndoManager.deletePoint(point)
        }
    }

    fun deleteAllPoints(points: List<SurveyPoint>) {
        if (points.isEmpty()) return
        viewModelScope.launch {
            pointUndoManager.deleteAllPoints(points, "Batch Delete Points")
        }
    }

    fun undoPointOperation() {
        viewModelScope.launch {
            pointUndoManager.undo()
        }
    }

    fun redoPointOperation() {
        viewModelScope.launch {
            pointUndoManager.redo()
        }
    }

    fun clearPointUndoStatusMessage() {
        pointUndoManager.clearStatusMessage()
    }

    // --- Geolocation ---
    @SuppressLint("MissingPermission")
    fun fetchCurrentLocation() {
        isFetchingLocation.value = true
        locationError.value = null
        try {
            val cts = CancellationTokenSource()
            fusedLocationClient.getCurrentLocation(
                Priority.PRIORITY_HIGH_ACCURACY,
                cts.token
            ).addOnSuccessListener { location: Location? ->
                isFetchingLocation.value = false
                if (location != null) {
                    gpsLatitude.value = location.latitude
                    gpsLongitude.value = location.longitude
                    
                    // Convert to UTM
                    val utm = CoordinateUtils.latLonToUtm(location.latitude, location.longitude)
                    gpsUtmResult.value = utm

                    // Set conversion defaults
                    convLat.value = location.latitude.toString()
                    convLon.value = location.longitude.toString()
                    calculateLatLonToUtm()
                } else {
                    locationError.value = "Failed to obtain GPS signal. Check your device settings."
                }
            }.addOnFailureListener { e ->
                isFetchingLocation.value = false
                locationError.value = "GPS Error: ${e.localizedMessage}"
            }
        } catch (e: Exception) {
            isFetchingLocation.value = false
            locationError.value = "Permission or hardware error: ${e.localizedMessage}"
        }
    }

    // --- Computation triggers ---

    fun calculateLatLonToUtm() {
        val lat = convLat.value.toDoubleOrNull() ?: return
        val lon = convLon.value.toDoubleOrNull() ?: return
        convUtmResult.value = CoordinateUtils.latLonToUtm(lat, lon)
    }

    fun calculateUtmToLatLon() {
        var easting = convEasting.value.toDoubleOrNull() ?: return
        var northing = convNorthing.value.toDoubleOrNull() ?: return
        if (!isMetric.value) {
            easting *= FEET_TO_METERS
            northing *= FEET_TO_METERS
        }
        val zone = convZone.value.toIntOrNull() ?: return
        val isNorth = convIsNorth.value
        convLatLonResult.value = CoordinateUtils.utmToLatLon(easting, northing, zone, isNorth)
    }

    fun calculateForward() {
        val e1 = fwdEasting.value.toDoubleOrNull() ?: return
        val n1 = fwdNorthing.value.toDoubleOrNull() ?: return
        val azimuth = CoordinateUtils.parseDMSToDecimal(fwdAzimuthDMS.value) ?: return
        val dist = fwdDistance.value.toDoubleOrNull() ?: return
        fwdResult.value = CoordinateUtils.gridForward(e1, n1, azimuth, dist)
    }

    fun calculateBackward() {
        val ea = bwdEA.value.toDoubleOrNull() ?: return
        val na = bwdNA.value.toDoubleOrNull() ?: return
        val eb = bwdEB.value.toDoubleOrNull() ?: return
        val nb = bwdNB.value.toDoubleOrNull() ?: return
        bwdResult.value = CoordinateUtils.gridBackward(ea, na, eb, nb)
    }

    fun calculateIntersection() {
        if (intersectMethod.value == 3) { // Line-Line (4-Point Crossing)
            val e1 = intLLE1.value.toDoubleOrNull() ?: return
            val n1 = intLLN1.value.toDoubleOrNull() ?: return
            val e2 = intLLE2.value.toDoubleOrNull() ?: return
            val n2 = intLLN2.value.toDoubleOrNull() ?: return
            val e3 = intLLE3.value.toDoubleOrNull() ?: return
            val n3 = intLLN3.value.toDoubleOrNull() ?: return
            val e4 = intLLE4.value.toDoubleOrNull() ?: return
            val n4 = intLLN4.value.toDoubleOrNull() ?: return

            intLLResult.value = CoordinateUtils.lineLineIntersection(e1, n1, e2, n2, e3, n3, e4, n4)
            return
        }

        val ea = intEA.value.toDoubleOrNull() ?: return
        val na = intNA.value.toDoubleOrNull() ?: return
        val eb = intEB.value.toDoubleOrNull() ?: return
        val nb = intNB.value.toDoubleOrNull() ?: return

        when (intersectMethod.value) {
            0 -> { // Bearing-Bearing
                val azA = CoordinateUtils.parseDMSToDecimal(intAzA_DMS.value) ?: return
                val azB = CoordinateUtils.parseDMSToDecimal(intAzB_DMS.value) ?: return
                intBBResult.value = CoordinateUtils.bearingBearingIntersection(ea, na, azA, eb, nb, azB)
            }
            1 -> { // Distance-Distance
                val dA = intDistA.value.toDoubleOrNull() ?: return
                val dB = intDistB.value.toDoubleOrNull() ?: return
                intDDResult.value = CoordinateUtils.distanceDistanceIntersection(ea, na, dA, eb, nb, dB)
            }
            2 -> { // Bearing-Distance
                val azA = CoordinateUtils.parseDMSToDecimal(intAzA_BD_DMS.value) ?: return
                val dB = intDistB_BD.value.toDoubleOrNull() ?: return
                intBDResult.value = CoordinateUtils.bearingDistanceIntersection(ea, na, azA, eb, nb, dB)
            }
        }
    }

    fun calculateTriangulation() {
        val ea = triEA.value.toDoubleOrNull() ?: return
        val na = triNA.value.toDoubleOrNull() ?: return
        val eb = triEB.value.toDoubleOrNull() ?: return
        val nb = triNB.value.toDoubleOrNull() ?: return
        val angA = CoordinateUtils.parseDMSToDecimal(triAngleA_DMS.value) ?: return
        val angB = CoordinateUtils.parseDMSToDecimal(triAngleB_DMS.value) ?: return

        // Compute azimuth of baseline AB
        val (_, azAB) = CoordinateUtils.gridBackward(ea, na, eb, nb)
        val (_, azBA) = CoordinateUtils.gridBackward(eb, nb, ea, na)

        // Turn right or left from A/B baseline
        val azAC = if (triIsRight.value) {
            (azAB + angA) % 360.0
        } else {
            (azAB - angA + 360.0) % 360.0
        }

        val azBC = if (triIsRight.value) {
            (azBA - angB + 360.0) % 360.0
        } else {
            (azBA + angB) % 360.0
        }

        triResult.value = CoordinateUtils.bearingBearingIntersection(ea, na, azAC, eb, nb, azBC)
    }

    fun calculateResection() {
        val ea = resEA.value.toDoubleOrNull() ?: return
        val na = resNA.value.toDoubleOrNull() ?: return
        val eb = resEB.value.toDoubleOrNull() ?: return
        val nb = resNB.value.toDoubleOrNull() ?: return
        val ec = resEC.value.toDoubleOrNull() ?: return
        val nc = resNC.value.toDoubleOrNull() ?: return
        val alpha = CoordinateUtils.parseDMSToDecimal(resAlpha_DMS.value) ?: return
        val beta = CoordinateUtils.parseDMSToDecimal(resBeta_DMS.value) ?: return

        resResult.value = CoordinateUtils.threePointResection(ea, na, eb, nb, ec, nc, alpha, beta)
    }

    fun calculateCurve() {
        val type1 = curveParam1Type.value
        val type2 = curveParam2Type.value
        val val1 = curveParam1Value.value
        val val2 = curveParam2Value.value

        val res = CircularCurveUtils.solveCurve(
            paramType1 = type1,
            val1Str = val1,
            paramType2 = type2,
            val2Str = val2,
            isMetric = isMetric.value
        )

        if (res.isSuccess) {
            curveResult.value = res.getOrNull()
            curveError.value = null
        } else {
            curveResult.value = null
            curveError.value = res.exceptionOrNull()?.message ?: "Calculation error."
        }
    }

    fun saveCurvePointsToLibrary(): Int {
        val cur = curveResult.value ?: return 0
        val refE = curvePiEasting.value.toDoubleOrNull() ?: 500000.0
        val refN = curvePiNorthing.value.toDoubleOrNull() ?: 4000000.0
        val backAz = CoordinateUtils.parseDMSToDecimal(curveBackAzimuth.value) ?: 45.0
        val turnRight = curveIsTurnRight.value
        val isPiRef = curveIsStationPi.value

        val coords = CircularCurveUtils.calculateCoordinates(
            curve = cur,
            refEasting = refE,
            refNorthing = refN,
            backAzimuthDeg = backAz,
            isTurnRight = turnRight,
            isRefPi = isPiRef
        )

        val timestamp = System.currentTimeMillis() % 10000
        val unitLabel = if (cur.isMetric) "m" else "ft"
        val pointsToSave = listOf(
            SurveyPoint(
                name = "CURVE_PC_$timestamp",
                easting = coords.pcEasting,
                northing = coords.pcNorthing,
                elevation = 0.0,
                description = "Circular Curve PC Point (R=${String.format("%.2f", cur.radius)}$unitLabel, Delta=${cur.deltaDms})"
            ),
            SurveyPoint(
                name = "CURVE_PI_$timestamp",
                easting = coords.piEasting,
                northing = coords.piNorthing,
                elevation = 0.0,
                description = "Circular Curve PI Point (R=${String.format("%.2f", cur.radius)}$unitLabel, Delta=${cur.deltaDms})"
            ),
            SurveyPoint(
                name = "CURVE_PT_$timestamp",
                easting = coords.ptEasting,
                northing = coords.ptNorthing,
                elevation = 0.0,
                description = "Circular Curve PT Point (R=${String.format("%.2f", cur.radius)}$unitLabel, Delta=${cur.deltaDms})"
            ),
            SurveyPoint(
                name = "CURVE_CENTER_$timestamp",
                easting = coords.centerEasting,
                northing = coords.centerNorthing,
                elevation = 0.0,
                description = "Circular Curve Center Point (R=${String.format("%.2f", cur.radius)}$unitLabel, Delta=${cur.deltaDms})"
            )
        )

        viewModelScope.launch {
            pointUndoManager.insertAllPoints(pointsToSave, "Curve Points Batch")
        }
        return pointsToSave.size
    }

    // --- Grid-to-Ground Scale Factor Calculations ---
    fun calculateScaleFactor() {
        val metric = isMetric.value
        val factorToMeters = if (metric) 1.0 else FEET_TO_METERS

        val eastingVal = (scaleEasting.value.toDoubleOrNull() ?: 500000.0) * factorToMeters
        val elevationVal = (scaleElevation.value.toDoubleOrNull() ?: 0.0) * factorToMeters
        val geoidVal = (scaleGeoidUndulation.value.toDoubleOrNull() ?: 0.0) * factorToMeters
        val manualK = if (useManualGridScaleFactor.value) manualGridScaleFactor.value.toDoubleOrNull() else null

        val sfRes = ScaleFactorUtils.calculateCombinedScaleFactor(
            eastingMeters = eastingVal,
            elevationMeters = elevationVal,
            geoidUndulationMeters = geoidVal,
            manualGridScaleFactor = manualK,
            isMetric = metric
        )
        scaleResult.value = sfRes

        // Update distance and point scale results with the new CSF
        convertScaleDistance()
        scaleSinglePoint()
    }

    fun convertScaleDistance() {
        val csf = scaleResult.value?.combinedScaleFactor ?: 1.0
        val distInput = scaleDistanceInput.value.toDoubleOrNull() ?: 0.0
        val isGToG = scaleIsGridToGround.value

        scaleDistanceResult.value = ScaleFactorUtils.convertDistance(
            distance = distInput,
            csf = csf,
            isGridToGround = isGToG,
            isMetric = isMetric.value
        )
    }

    fun scaleSinglePoint() {
        val csf = scaleResult.value?.combinedScaleFactor ?: 1.0
        val pName = scalePointName.value.ifBlank { "SCALED_PT" }
        val e = scalePointEasting.value.toDoubleOrNull() ?: 501000.0
        val n = scalePointNorthing.value.toDoubleOrNull() ?: 4001000.0
        val baseE = scaleBaseEasting.value.toDoubleOrNull() ?: 500000.0
        val baseN = scaleBaseNorthing.value.toDoubleOrNull() ?: 4000000.0
        val isGToG = scaleIsGridToGround.value

        scalePointResult.value = ScaleFactorUtils.scalePoint(
            pointName = pName,
            easting = e,
            northing = n,
            baseEasting = baseE,
            baseNorthing = baseN,
            csf = csf,
            isGridToGround = isGToG
        )
    }

    fun saveScaledPointToLibrary(): Boolean {
        val ptRes = scalePointResult.value ?: return false
        val sfRes = scaleResult.value
        val isGToG = scaleIsGridToGround.value
        val csfStr = String.format("%.8f", sfRes?.combinedScaleFactor ?: 1.0)
        val modeStr = if (isGToG) "Ground" else "Grid"
        val unitLabel = if (isMetric.value) "m" else "ft"

        val factorToMeters = if (isMetric.value) 1.0 else FEET_TO_METERS

        viewModelScope.launch {
            pointUndoManager.insertPoint(
                SurveyPoint(
                    name = ptRes.pointName + "_$modeStr",
                    easting = ptRes.outputEasting * factorToMeters,
                    northing = ptRes.outputNorthing * factorToMeters,
                    elevation = 0.0,
                    description = "Scale Factor Correction ($modeStr, CSF=$csfStr, Shift=${String.format("%.3f", ptRes.totalShift)}$unitLabel)"
                )
            )
        }
        return true
    }

    fun saveBatchScaledPointsToLibrary(selectedPoints: List<SurveyPoint>): Int {
        val sfRes = scaleResult.value ?: return 0
        val csf = sfRes.combinedScaleFactor
        val isGToG = scaleIsGridToGround.value
        val baseE = scaleBaseEasting.value.toDoubleOrNull() ?: 500000.0
        val baseN = scaleBaseNorthing.value.toDoubleOrNull() ?: 4000000.0
        val factor = if (isMetric.value) 1.0 else METERS_TO_FEET
        val factorToMeters = if (isMetric.value) 1.0 else FEET_TO_METERS

        val modeStr = if (isGToG) "Ground" else "Grid"
        val csfStr = String.format("%.8f", csf)

        val scaledList = selectedPoints.map { pt ->
            val ptEInCurrentUnit = pt.easting * factor
            val ptNInCurrentUnit = pt.northing * factor

            val scaled = ScaleFactorUtils.scalePoint(
                pointName = pt.name + "_$modeStr",
                easting = ptEInCurrentUnit,
                northing = ptNInCurrentUnit,
                baseEasting = baseE,
                baseNorthing = baseN,
                csf = csf,
                isGridToGround = isGToG
            )

            SurveyPoint(
                name = scaled.pointName,
                easting = scaled.outputEasting * factorToMeters,
                northing = scaled.outputNorthing * factorToMeters,
                elevation = pt.elevation,
                description = "Scaled $modeStr (CSF=$csfStr)"
            )
        }

        viewModelScope.launch {
            pointUndoManager.insertAllPoints(scaledList, "Scaled Points Batch")
        }
        return scaledList.size
    }

    // Helper functions to auto-populate fields based on selected points from database
    fun setFwdStartPoint(point: SurveyPoint?) {
        if (point != null) {
            fwdStartPointId.value = point.id
            val factor = if (isMetric.value) 1.0 else METERS_TO_FEET
            fwdEasting.value = String.format("%.4f", point.easting * factor)
            fwdNorthing.value = String.format("%.4f", point.northing * factor)
        } else {
            fwdStartPointId.value = null
        }
        calculateForward()
    }

    fun setBwdPointA(point: SurveyPoint?) {
        if (point != null) {
            bwdPointAId.value = point.id
            val factor = if (isMetric.value) 1.0 else METERS_TO_FEET
            bwdEA.value = String.format("%.4f", point.easting * factor)
            bwdNA.value = String.format("%.4f", point.northing * factor)
        } else {
            bwdPointAId.value = null
        }
        calculateBackward()
    }

    fun setBwdPointB(point: SurveyPoint?) {
        if (point != null) {
            bwdPointBId.value = point.id
            val factor = if (isMetric.value) 1.0 else METERS_TO_FEET
            bwdEB.value = String.format("%.4f", point.easting * factor)
            bwdNB.value = String.format("%.4f", point.northing * factor)
        } else {
            bwdPointBId.value = null
        }
        calculateBackward()
    }

    fun setIntPointA(point: SurveyPoint?) {
        if (point != null) {
            intPointAId.value = point.id
            val factor = if (isMetric.value) 1.0 else METERS_TO_FEET
            intEA.value = String.format("%.4f", point.easting * factor)
            intNA.value = String.format("%.4f", point.northing * factor)
        } else {
            intPointAId.value = null
        }
        calculateIntersection()
    }

    fun setIntPointB(point: SurveyPoint?) {
        if (point != null) {
            intPointBId.value = point.id
            val factor = if (isMetric.value) 1.0 else METERS_TO_FEET
            intEB.value = String.format("%.4f", point.easting * factor)
            intNB.value = String.format("%.4f", point.northing * factor)
        } else {
            intPointBId.value = null
        }
        calculateIntersection()
    }

    fun setIntLLP1(point: SurveyPoint?) {
        if (point != null) {
            intLLP1Id.value = point.id
            val factor = if (isMetric.value) 1.0 else METERS_TO_FEET
            intLLE1.value = String.format("%.4f", point.easting * factor)
            intLLN1.value = String.format("%.4f", point.northing * factor)
        } else {
            intLLP1Id.value = null
        }
        calculateIntersection()
    }

    fun setIntLLP2(point: SurveyPoint?) {
        if (point != null) {
            intLLP2Id.value = point.id
            val factor = if (isMetric.value) 1.0 else METERS_TO_FEET
            intLLE2.value = String.format("%.4f", point.easting * factor)
            intLLN2.value = String.format("%.4f", point.northing * factor)
        } else {
            intLLP2Id.value = null
        }
        calculateIntersection()
    }

    fun setIntLLP3(point: SurveyPoint?) {
        if (point != null) {
            intLLP3Id.value = point.id
            val factor = if (isMetric.value) 1.0 else METERS_TO_FEET
            intLLE3.value = String.format("%.4f", point.easting * factor)
            intLLN3.value = String.format("%.4f", point.northing * factor)
        } else {
            intLLP3Id.value = null
        }
        calculateIntersection()
    }

    fun setIntLLP4(point: SurveyPoint?) {
        if (point != null) {
            intLLP4Id.value = point.id
            val factor = if (isMetric.value) 1.0 else METERS_TO_FEET
            intLLE4.value = String.format("%.4f", point.easting * factor)
            intLLN4.value = String.format("%.4f", point.northing * factor)
        } else {
            intLLP4Id.value = null
        }
        calculateIntersection()
    }

    fun setTriPointA(point: SurveyPoint?) {
        if (point != null) {
            triPointAId.value = point.id
            val factor = if (isMetric.value) 1.0 else METERS_TO_FEET
            triEA.value = String.format("%.4f", point.easting * factor)
            triNA.value = String.format("%.4f", point.northing * factor)
        } else {
            triPointAId.value = null
        }
        calculateTriangulation()
    }

    fun setTriPointB(point: SurveyPoint?) {
        if (point != null) {
            triPointBId.value = point.id
            val factor = if (isMetric.value) 1.0 else METERS_TO_FEET
            triEB.value = String.format("%.4f", point.easting * factor)
            triNB.value = String.format("%.4f", point.northing * factor)
        } else {
            triPointBId.value = null
        }
        calculateTriangulation()
    }

    fun setResPointA(point: SurveyPoint?) {
        if (point != null) {
            resPointAId.value = point.id
            val factor = if (isMetric.value) 1.0 else METERS_TO_FEET
            resEA.value = String.format("%.4f", point.easting * factor)
            resNA.value = String.format("%.4f", point.northing * factor)
        } else {
            resPointAId.value = null
        }
        calculateResection()
    }

    fun setResPointB(point: SurveyPoint?) {
        if (point != null) {
            resPointBId.value = point.id
            val factor = if (isMetric.value) 1.0 else METERS_TO_FEET
            resEB.value = String.format("%.4f", point.easting * factor)
            resNB.value = String.format("%.4f", point.northing * factor)
        } else {
            resPointBId.value = null
        }
        calculateResection()
    }

    fun setResPointC(point: SurveyPoint?) {
        if (point != null) {
            resPointCId.value = point.id
            val factor = if (isMetric.value) 1.0 else METERS_TO_FEET
            resEC.value = String.format("%.4f", point.easting * factor)
            resNC.value = String.format("%.4f", point.northing * factor)
        } else {
            resPointCId.value = null
        }
        calculateResection()
    }

    fun generateCsvContent(): String {
        val isMetricUnit = isMetric.value
        val conversionFactor = if (isMetricUnit) 1.0 else METERS_TO_FEET
        val unitLabel = if (isMetricUnit) "m" else "sft"

        val sb = java.lang.StringBuilder()
        sb.append("# SurveyPro Precision - Land Surveying Data Export\n")
        sb.append("# Generated on: ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())}\n")
        sb.append("# Unit System: ${if (isMetricUnit) "Metric (meters)" else "Imperial (survey feet)"}\n")
        sb.append("# Format: UTF-8 CSV\n\n")

        // Section 1: Saved Survey Points
        sb.append("=== SAVED SURVEY POINTS ===\n")
        sb.append("Point ID,Easting ($unitLabel),Northing ($unitLabel),Elevation ($unitLabel),Latitude (deg),Longitude (deg),UTM Zone,Description,Timestamp\n")
        val pts = allPoints.value
        if (pts.isEmpty()) {
            sb.append("(No saved points in database)\n")
        } else {
            val sdf = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault())
            for (p in pts) {
                val formattedDate = sdf.format(java.util.Date(p.timestamp))
                val eVal = p.easting * conversionFactor
                val nVal = p.northing * conversionFactor
                val elVal = p.elevation * conversionFactor
                // Escape description if it contains commas or quotes
                val descEscaped = if (p.description.contains(",") || p.description.contains("\"")) {
                    "\"${p.description.replace("\"", "\"\"")}\""
                } else {
                    p.description
                }
                sb.append("${p.name},${String.format("%.4f", eVal)},${String.format("%.4f", nVal)},${String.format("%.4f", elVal)},${p.latitude},${p.longitude},${p.utmZone},${descEscaped},${formattedDate}\n")
            }
        }
        sb.append("\n")

        // Section 2: Calculated Results
        sb.append("=== LATEST CALCULATED RESULTS ===\n")

        // 2.1: Forward Computation
        val fwdRes = fwdResult.value
        if (fwdRes != null) {
            sb.append("[Forward Direct Computation]\n")
            sb.append("Start Easting ($unitLabel),Start Northing ($unitLabel),Azimuth (DMS),Distance ($unitLabel),Result Easting ($unitLabel),Result Northing ($unitLabel)\n")
            sb.append("${fwdEasting.value},${fwdNorthing.value},\"${fwdAzimuthDMS.value}\",${fwdDistance.value},${String.format("%.4f", fwdRes.first)},${String.format("%.4f", fwdRes.second)}\n\n")
        }

        // 2.2: Backward Computation
        val bwdRes = bwdResult.value
        if (bwdRes != null) {
            sb.append("[Backward Inverse Computation]\n")
            sb.append("Point A Easting ($unitLabel),Point A Northing ($unitLabel),Point B Easting ($unitLabel),Point B Northing ($unitLabel),Computed Distance ($unitLabel),Computed Azimuth (deg)\n")
            sb.append("${bwdEA.value},${bwdNA.value},${bwdEB.value},${bwdNB.value},${String.format("%.4f", bwdRes.first)},${String.format("%.4f", bwdRes.second)}\n\n")
        }

        // 2.3: Intersections
        sb.append("[Intersections]\n")
        val methodVal = intersectMethod.value
        sb.append("Method: ")
        when (methodVal) {
            0 -> {
                sb.append("Bearing-Bearing\n")
                val bbRes = intBBResult.value
                if (bbRes != null) {
                    sb.append("Point A Easting ($unitLabel),Point A Northing ($unitLabel),Bearing A (DMS),Point B Easting ($unitLabel),Point B Northing ($unitLabel),Bearing B (DMS),Intersect Easting ($unitLabel),Intersect Northing ($unitLabel)\n")
                    sb.append("${intEA.value},${intNA.value},\"${intAzA_DMS.value}\",${intEB.value},${intNB.value},\"${intAzB_DMS.value}\",${String.format("%.4f", bbRes.first)},${String.format("%.4f", bbRes.second)}\n")
                } else {
                    sb.append("No active Bearing-Bearing calculation\n")
                }
            }
            1 -> {
                sb.append("Distance-Distance\n")
                val ddRes = intDDResult.value
                if (ddRes != null) {
                    sb.append("Point A Easting ($unitLabel),Point A Northing ($unitLabel),Distance A ($unitLabel),Point B Easting ($unitLabel),Point B Northing ($unitLabel),Distance B ($unitLabel),Intersect 1 Easting ($unitLabel),Intersect 1 Northing ($unitLabel),Intersect 2 Easting ($unitLabel),Intersect 2 Northing ($unitLabel)\n")
                    sb.append("${intEA.value},${intNA.value},${intDistA.value},${intEB.value},${intNB.value},${intDistB.value},${String.format("%.4f", ddRes.first.first)},${String.format("%.4f", ddRes.first.second)},${String.format("%.4f", ddRes.second.first)},${String.format("%.4f", ddRes.second.second)}\n")
                } else {
                    sb.append("No active Distance-Distance calculation\n")
                }
            }
            2 -> {
                sb.append("Bearing-Distance\n")
                val bdRes = intBDResult.value
                if (bdRes.isNotEmpty()) {
                    sb.append("Point A Easting ($unitLabel),Point A Northing ($unitLabel),Bearing A (DMS),Point B Easting ($unitLabel),Point B Northing ($unitLabel),Distance B ($unitLabel),Intersect Point(s)\n")
                    for ((index, pt) in bdRes.withIndex()) {
                        sb.append("${intEA.value},${intNA.value},\"${intAzA_BD_DMS.value}\",${intEB.value},${intNB.value},${intDistB_BD.value},Intersect ${index + 1},${String.format("%.4f", pt.first)},${String.format("%.4f", pt.second)}\n")
                    }
                } else {
                    sb.append("No active Bearing-Distance calculation\n")
                }
            }
        }
        sb.append("\n")

        // 2.4: Triangulation
        val triRes = triResult.value
        if (triRes != null) {
            sb.append("[Triangulation]\n")
            sb.append("Point A Easting ($unitLabel),Point A Northing ($unitLabel),Point B Easting ($unitLabel),Point B Northing ($unitLabel),Angle A (DMS),Angle B (DMS),Side (Right/Left),Computed Point C Easting ($unitLabel),Computed Point C Northing ($unitLabel)\n")
            sb.append("${triEA.value},${triNA.value},${triEB.value},${triNB.value},\"${triAngleA_DMS.value}\",\"${triAngleB_DMS.value}\",${if (triIsRight.value) "Right" else "Left"},${String.format("%.4f", triRes.first)},${String.format("%.4f", triRes.second)}\n\n")
        }

        // 2.5: Resection
        val resRes = resResult.value
        if (resRes != null) {
            sb.append("[Resection (3-Point)]\n")
            sb.append("Point A Easting ($unitLabel),Point A Northing ($unitLabel),Point B Easting ($unitLabel),Point B Northing ($unitLabel),Point C Easting ($unitLabel),Point C Northing ($unitLabel),Observed Alpha (DMS),Observed Beta (DMS),Computed Station Easting ($unitLabel),Computed Station Northing ($unitLabel)\n")
            sb.append("${resEA.value},${resNA.value},${resEB.value},${resNB.value},${resEC.value},${resNC.value},\"${resAlpha_DMS.value}\",\"${resBeta_DMS.value}\",${String.format("%.4f", resRes.first)},${String.format("%.4f", resRes.second)}\n\n")
        }

        return sb.toString()
    }
}
