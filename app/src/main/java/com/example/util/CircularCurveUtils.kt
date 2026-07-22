package com.example.util

import kotlin.math.*

enum class KnownCurveParamType(val label: String, val isLinear: Boolean) {
    RADIUS("Radius (R)", true),
    DELTA("Delta / Central Angle (Δ)", false),
    ARC_LENGTH("Arc Length (L)", true),
    CHORD_LENGTH("Long Chord Length (C)", true),
    TANGENT_DISTANCE("Tangent Distance (T)", true)
}

data class CircularCurveResult(
    val radius: Double,                  // R
    val deltaDeg: Double,                // Δ in decimal degrees
    val deltaRad: Double,                // Δ in radians
    val arcLength: Double,               // L
    val chordLength: Double,             // C
    val tangentDistance: Double,         // T
    val externalDistance: Double,        // E
    val middleOrdinate: Double,          // M
    val degreeOfCurveArc: Double,        // Da (Arc definition)
    val degreeOfCurveChord: Double,      // Dc (Chord definition)
    val sectorArea: Double,              // Sector area (r^2 * delta_rad / 2)
    val segmentArea: Double,             // Segment area (r^2 * (delta_rad - sin(delta)) / 2)
    val isMetric: Boolean
) {
    val deltaDms: String get() = CoordinateUtils.decimalToDMS(deltaDeg)
}

data class CurveStakeoutStation(
    val stationName: String,
    val distanceAlongArc: Double,
    val deflectionAngleDeg: Double,
    val chordFromPc: Double
) {
    val deflectionDms: String get() = CoordinateUtils.decimalToDMS(deflectionAngleDeg)
}

data class CurvePointCoordinates(
    val pcEasting: Double,
    val pcNorthing: Double,
    val piEasting: Double,
    val piNorthing: Double,
    val ptEasting: Double,
    val ptNorthing: Double,
    val centerEasting: Double,
    val centerNorthing: Double,
    val backAzimuthDeg: Double,
    val forwardAzimuthDeg: Double
)

object CircularCurveUtils {

    /**
     * Solves all horizontal circular curve parameters given any two known parameters.
     */
    fun solveCurve(
        paramType1: KnownCurveParamType,
        val1Str: String,
        paramType2: KnownCurveParamType,
        val2Str: String,
        isMetric: Boolean
    ): Result<CircularCurveResult> {
        if (paramType1 == paramType2) {
            return Result.failure(IllegalArgumentException("Please select two different curve parameters."))
        }

        val v1 = parseInputVal(paramType1, val1Str)
            ?: return Result.failure(IllegalArgumentException("Invalid numerical input for ${paramType1.label}."))
        val v2 = parseInputVal(paramType2, val2Str)
            ?: return Result.failure(IllegalArgumentException("Invalid numerical input for ${paramType2.label}."))

        if (v1 <= 0.0 || v2 <= 0.0) {
            return Result.failure(IllegalArgumentException("Curve parameter values must be strictly greater than 0."))
        }

        var r: Double? = null
        var deltaDeg: Double? = null
        var l: Double? = null
        var c: Double? = null
        var t: Double? = null

        fun setVal(type: KnownCurveParamType, valNum: Double) {
            when (type) {
                KnownCurveParamType.RADIUS -> r = valNum
                KnownCurveParamType.DELTA -> deltaDeg = valNum
                KnownCurveParamType.ARC_LENGTH -> l = valNum
                KnownCurveParamType.CHORD_LENGTH -> c = valNum
                KnownCurveParamType.TANGENT_DISTANCE -> t = valNum
            }
        }

        setVal(paramType1, v1)
        setVal(paramType2, v2)

        if (deltaDeg != null && (deltaDeg!! <= 0.0 || deltaDeg!! >= 180.0)) {
            return Result.failure(IllegalArgumentException("Delta / Central Angle must be between 0° and 180°."))
        }

        var deltaRad: Double? = deltaDeg?.let { it * PI / 180.0 }

        try {
            // Solve primary variables (R and Delta) for each pair
            if (r != null && deltaRad != null) {
                l = r!! * deltaRad!!
                t = r!! * tan(deltaRad!! / 2.0)
                c = 2.0 * r!! * sin(deltaRad!! / 2.0)
            } else if (r != null && l != null) {
                deltaRad = l!! / r!!
                deltaDeg = deltaRad!! * 180.0 / PI
                if (deltaDeg!! >= 180.0) {
                    return Result.failure(IllegalArgumentException("Arc length is too long for this radius (Delta >= 180°)."))
                }
                t = r!! * tan(deltaRad!! / 2.0)
                c = 2.0 * r!! * sin(deltaRad!! / 2.0)
            } else if (r != null && t != null) {
                deltaRad = 2.0 * atan(t!! / r!!)
                deltaDeg = deltaRad!! * 180.0 / PI
                l = r!! * deltaRad!!
                c = 2.0 * r!! * sin(deltaRad!! / 2.0)
            } else if (r != null && c != null) {
                if (c!! >= 2.0 * r!!) {
                    return Result.failure(IllegalArgumentException("Chord length C (${c!!}) must be strictly less than diameter 2R (${2.0 * r!!})."))
                }
                deltaRad = 2.0 * asin(c!! / (2.0 * r!!))
                deltaDeg = deltaRad!! * 180.0 / PI
                l = r!! * deltaRad!!
                t = r!! * tan(deltaRad!! / 2.0)
            } else if (deltaRad != null && l != null) {
                r = l!! / deltaRad!!
                t = r!! * tan(deltaRad!! / 2.0)
                c = 2.0 * r!! * sin(deltaRad!! / 2.0)
            } else if (deltaRad != null && t != null) {
                r = t!! / tan(deltaRad!! / 2.0)
                l = r!! * deltaRad!!
                c = 2.0 * r!! * sin(deltaRad!! / 2.0)
            } else if (deltaRad != null && c != null) {
                r = c!! / (2.0 * sin(deltaRad!! / 2.0))
                l = r!! * deltaRad!!
                t = r!! * tan(deltaRad!! / 2.0)
            } else if (l != null && t != null) {
                if (2.0 * t!! <= l!!) {
                    return Result.failure(IllegalArgumentException("Tangent distance T must be greater than half arc length (L / 2)."))
                }
                val k = 2.0 * t!! / l!!
                var x = sqrt(3.0 * (k - 1.0))
                for (iter in 0 until 30) {
                    val fx = tan(x) - k * x
                    val secX = 1.0 / cos(x)
                    val dfx = secX * secX - k
                    val xNext = x - fx / dfx
                    if (abs(xNext - x) < 1e-12) {
                        x = xNext
                        break
                    }
                    x = xNext
                }
                deltaRad = 2.0 * x
                deltaDeg = deltaRad!! * 180.0 / PI
                if (deltaDeg!! >= 180.0) {
                    return Result.failure(IllegalArgumentException("Computed Delta angle exceeds 180°."))
                }
                r = l!! / deltaRad!!
                c = 2.0 * r!! * sin(x)
            } else if (l != null && c != null) {
                if (l!! <= c!!) {
                    return Result.failure(IllegalArgumentException("Arc length L must be strictly greater than chord length C."))
                }
                val q = c!! / l!!
                var x = sqrt(6.0 * (1.0 - q))
                for (iter in 0 until 30) {
                    val fx = sin(x) - q * x
                    val dfx = cos(x) - q
                    val xNext = x - fx / dfx
                    if (abs(xNext - x) < 1e-12) {
                        x = xNext
                        break
                    }
                    x = xNext
                }
                deltaRad = 2.0 * x
                deltaDeg = deltaRad!! * 180.0 / PI
                if (deltaDeg!! >= 180.0) {
                    return Result.failure(IllegalArgumentException("Computed Delta angle exceeds 180°."))
                }
                r = l!! / deltaRad!!
                t = r!! * tan(x)
            } else if (t != null && c != null) {
                if (c!! >= 2.0 * t!!) {
                    return Result.failure(IllegalArgumentException("Chord length C must be less than 2 * T."))
                }
                val x = acos(c!! / (2.0 * t!!))
                deltaRad = 2.0 * x
                deltaDeg = deltaRad!! * 180.0 / PI
                r = c!! / (2.0 * sin(x))
                l = r!! * deltaRad!!
            } else {
                return Result.failure(IllegalArgumentException("Unsupported parameter pair combination."))
            }

            val finalR = r ?: return Result.failure(IllegalArgumentException("Failed to solve Radius."))
            val finalDeltaDeg = deltaDeg ?: return Result.failure(IllegalArgumentException("Failed to solve Delta."))
            val finalDeltaRad = deltaRad ?: return Result.failure(IllegalArgumentException("Failed to solve Delta."))
            val finalL = l ?: return Result.failure(IllegalArgumentException("Failed to solve Arc Length."))
            val finalC = c ?: return Result.failure(IllegalArgumentException("Failed to solve Chord Length."))
            val finalT = t ?: return Result.failure(IllegalArgumentException("Failed to solve Tangent Distance."))

            // Secondary calculations
            val cosHalfDelta = cos(finalDeltaRad / 2.0)
            val externalDist = finalR * ((1.0 / cosHalfDelta) - 1.0)
            val middleOrd = finalR * (1.0 - cosHalfDelta)

            // Degree of curve (100 ft or 100 m station)
            val degreeArc = (100.0 * 180.0) / (PI * finalR)
            val ratio = 50.0 / finalR
            val degreeChord = if (ratio in -1.0..1.0) 2.0 * asin(ratio) * 180.0 / PI else 0.0

            val sectorArea = 0.5 * finalR * finalR * finalDeltaRad
            val segmentArea = 0.5 * finalR * finalR * (finalDeltaRad - sin(finalDeltaRad))

            return Result.success(
                CircularCurveResult(
                    radius = finalR,
                    deltaDeg = finalDeltaDeg,
                    deltaRad = finalDeltaRad,
                    arcLength = finalL,
                    chordLength = finalC,
                    tangentDistance = finalT,
                    externalDistance = externalDist,
                    middleOrdinate = middleOrd,
                    degreeOfCurveArc = degreeArc,
                    degreeOfCurveChord = degreeChord,
                    sectorArea = sectorArea,
                    segmentArea = segmentArea,
                    isMetric = isMetric
                )
            )
        } catch (e: Exception) {
            return Result.failure(e)
        }
    }

    /**
     * Helper to parse string input based on parameter type.
     * Delta angle allows DMS strings (e.g., "45° 30' 15\"" or "45.5") or standard numbers.
     */
    private fun parseInputVal(type: KnownCurveParamType, str: String): Double? {
        if (type == KnownCurveParamType.DELTA) {
            return CoordinateUtils.parseDMSToDecimal(str)
        }
        return str.trim().toDoubleOrNull()
    }

    /**
     * Calculates stationing table for curve layout stakeout.
     */
    fun calculateStakeoutTable(
        curve: CircularCurveResult,
        startStationVal: Double,
        intervalVal: Double,
        isStartStationPi: Boolean
    ): List<CurveStakeoutStation> {
        if (intervalVal <= 0.0) return emptyList()

        val pcStation = if (isStartStationPi) startStationVal - curve.tangentDistance else startStationVal
        val ptStation = pcStation + curve.arcLength

        val list = mutableListOf<CurveStakeoutStation>()

        // 1. Point of Curve (PC)
        list.add(
            CurveStakeoutStation(
                stationName = "PC (${formatStationName(pcStation)})",
                distanceAlongArc = 0.0,
                deflectionAngleDeg = 0.0,
                chordFromPc = 0.0
            )
        )

        // 2. Intermediate even stations
        var currentStat = (ceil(pcStation / intervalVal) * intervalVal)
        if (abs(currentStat - pcStation) < 1e-4) {
            currentStat += intervalVal
        }

        while (currentStat < ptStation - 1e-4) {
            val distArc = currentStat - pcStation
            val subDeltaRad = distArc / curve.radius
            val deflectionDeg = (subDeltaRad / 2.0) * (180.0 / PI)
            val chord = 2.0 * curve.radius * sin(subDeltaRad / 2.0)

            list.add(
                CurveStakeoutStation(
                    stationName = formatStationName(currentStat),
                    distanceAlongArc = distArc,
                    deflectionAngleDeg = deflectionDeg,
                    chordFromPc = chord
                )
            )

            currentStat += intervalVal
        }

        // 3. Point of Tangency (PT)
        list.add(
            CurveStakeoutStation(
                stationName = "PT (${formatStationName(ptStation)})",
                distanceAlongArc = curve.arcLength,
                deflectionAngleDeg = curve.deltaDeg / 2.0,
                chordFromPc = curve.chordLength
            )
        )

        return list
    }

    /**
     * Formats station number to standard surveying notation (e.g. 1250.00 -> "12+50.00" or "1+250.00")
     */
    fun formatStationName(stationNum: Double): String {
        val whole = floor(abs(stationNum)).toInt()
        val dec = abs(stationNum) - whole
        val km = whole / 1000
        val m = whole % 1000
        val sign = if (stationNum < 0) "-" else ""
        return String.format("%s%d+%03d.%02d", sign, km, m, (dec * 100).toInt())
    }

    /**
     * Calculates absolute coordinates for PC, PI, PT, and Center O given PI/PC coordinates and Back Tangent Azimuth.
     */
    fun calculateCoordinates(
        curve: CircularCurveResult,
        refEasting: Double,
        refNorthing: Double,
        backAzimuthDeg: Double,
        isTurnRight: Boolean,
        isRefPi: Boolean = true
    ): CurvePointCoordinates {
        val backAzRad = backAzimuthDeg * PI / 180.0
        val deltaRad = curve.deltaRad

        val fwdAzRad = if (isTurnRight) (backAzRad + deltaRad) else (backAzRad - deltaRad)
        val fwdAzDeg = (fwdAzRad * 180.0 / PI % 360.0 + 360.0) % 360.0

        val piE: Double
        val piN: Double
        val pcE: Double
        val pcN: Double

        if (isRefPi) {
            piE = refEasting
            piN = refNorthing
            // PC is distant T along the back tangent (opposite direction of back azimuth)
            pcE = piE - curve.tangentDistance * sin(backAzRad)
            pcN = piN - curve.tangentDistance * cos(backAzRad)
        } else {
            pcE = refEasting
            pcN = refNorthing
            piE = pcE + curve.tangentDistance * sin(backAzRad)
            piN = pcN + curve.tangentDistance * cos(backAzRad)
        }

        // PT is distant T from PI along forward tangent
        val ptE = piE + curve.tangentDistance * sin(fwdAzRad)
        val ptN = piN + curve.tangentDistance * cos(fwdAzRad)

        // Center O: Radius vector from PC perpendicular to back tangent
        val centerAzRad = if (isTurnRight) (backAzRad + PI / 2.0) else (backAzRad - PI / 2.0)
        val centerE = pcE + curve.radius * sin(centerAzRad)
        val centerN = pcN + curve.radius * cos(centerAzRad)

        return CurvePointCoordinates(
            pcEasting = pcE,
            pcNorthing = pcN,
            piEasting = piE,
            piNorthing = piN,
            ptEasting = ptE,
            ptNorthing = ptN,
            centerEasting = centerE,
            centerNorthing = centerN,
            backAzimuthDeg = (backAzimuthDeg % 360.0 + 360.0) % 360.0,
            forwardAzimuthDeg = fwdAzDeg
        )
    }
}
