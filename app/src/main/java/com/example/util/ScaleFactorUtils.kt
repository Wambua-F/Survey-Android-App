package com.example.util

import kotlin.math.abs

data class ScaleFactorResult(
    val gridScaleFactor: Double,       // k (projection scale factor at point)
    val elevationFactor: Double,       // kh (elevation scale factor)
    val combinedScaleFactor: Double,   // CSF = k * kh
    val ppmCorrection: Double,         // PPM = (CSF - 1) * 1,000,000
    val elevationMeters: Double,       // H (Elevation in meters)
    val geoidUndulationMeters: Double, // N (Geoid undulation in meters)
    val pointEasting: Double,          // E (Easting in meters)
    val isMetric: Boolean
) {
    val scaleRatioString: String
        get() {
            return if (combinedScaleFactor >= 1.0) {
                String.format("1 : %.6f", combinedScaleFactor)
            } else {
                String.format("1 : %.6f", combinedScaleFactor)
            }
        }

    val distDiffPerKm: Double get() = (1.0 / combinedScaleFactor - 1.0) * 1000.0 // meters per km
    val distDiffPerMile: Double get() = (1.0 / combinedScaleFactor - 1.0) * 5280.0 // feet per mile
}

data class DistanceCorrectionResult(
    val inputDistance: Double,
    val outputDistance: Double,
    val difference: Double,
    val isGridToGround: Boolean,
    val combinedScaleFactor: Double,
    val isMetric: Boolean
)

data class ScaledPointResult(
    val pointName: String,
    val inputEasting: Double,
    val inputNorthing: Double,
    val outputEasting: Double,
    val outputNorthing: Double,
    val deltaEasting: Double,
    val deltaNorthing: Double,
    val totalShift: Double,
    val isGridToGround: Boolean
)

object ScaleFactorUtils {
    const val MEAN_EARTH_RADIUS_METERS = 6371008.8 // Mean Earth Radius (IUGG)
    const val WGS84_SEMI_MAJOR_AXIS = 6378137.0    // WGS84 a
    const val UTM_CENTRAL_SCALE_FACTOR = 0.9996     // k0

    /**
     * Calculates the UTM Point Grid Scale Factor (k) based on Easting offset from Central Meridian.
     * k = k0 * [1 + (E - 500000)^2 / (2 * Ra^2)]
     */
    fun calculateGridScaleFactor(eastingMeters: Double): Double {
        val deltaE = eastingMeters - 500000.0
        val term = (deltaE * deltaE) / (2.0 * WGS84_SEMI_MAJOR_AXIS * WGS84_SEMI_MAJOR_AXIS)
        return UTM_CENTRAL_SCALE_FACTOR * (1.0 + term)
    }

    /**
     * Calculates Elevation Scale Factor (kh) = R / (R + H + N)
     * where H is orthometric height, N is geoid undulation, R is mean Earth radius.
     */
    fun calculateElevationFactor(elevationMeters: Double, geoidUndulationMeters: Double = 0.0): Double {
        val hEllipsoid = elevationMeters + geoidUndulationMeters
        return MEAN_EARTH_RADIUS_METERS / (MEAN_EARTH_RADIUS_METERS + hEllipsoid)
    }

    /**
     * Calculates Combined Scale Factor (CSF) = k * kh
     */
    fun calculateCombinedScaleFactor(
        eastingMeters: Double,
        elevationMeters: Double,
        geoidUndulationMeters: Double = 0.0,
        manualGridScaleFactor: Double? = null,
        isMetric: Boolean = true
    ): ScaleFactorResult {
        val k = manualGridScaleFactor ?: calculateGridScaleFactor(eastingMeters)
        val kh = calculateElevationFactor(elevationMeters, geoidUndulationMeters)
        val csf = k * kh
        val ppm = (csf - 1.0) * 1000000.0

        return ScaleFactorResult(
            gridScaleFactor = k,
            elevationFactor = kh,
            combinedScaleFactor = csf,
            ppmCorrection = ppm,
            elevationMeters = elevationMeters,
            geoidUndulationMeters = geoidUndulationMeters,
            pointEasting = eastingMeters,
            isMetric = isMetric
        )
    }

    /**
     * Converts between Grid Distance and Ground Distance.
     * If isGridToGround = true: Ground Dist = Grid Dist / CSF
     * If isGridToGround = false: Grid Dist = Ground Dist * CSF
     */
    fun convertDistance(
        distance: Double,
        csf: Double,
        isGridToGround: Boolean,
        isMetric: Boolean
    ): DistanceCorrectionResult {
        val outDist = if (isGridToGround) {
            distance / csf
        } else {
            distance * csf
        }
        val diff = outDist - distance

        return DistanceCorrectionResult(
            inputDistance = distance,
            outputDistance = outDist,
            difference = diff,
            isGridToGround = isGridToGround,
            combinedScaleFactor = csf,
            isMetric = isMetric
        )
    }

    /**
     * Adjusts a single Coordinate pair relative to a Project Base Origin (E0, N0).
     * Grid to Ground: E_ground = E0 + (E_grid - E0) / CSF
     * Ground to Grid: E_grid = E0 + (E_ground - E0) * CSF
     */
    fun scalePoint(
        pointName: String,
        easting: Double,
        northing: Double,
        baseEasting: Double,
        baseNorthing: Double,
        csf: Double,
        isGridToGround: Boolean
    ): ScaledPointResult {
        val dE = easting - baseEasting
        val dN = northing - baseNorthing

        val scaledDE = if (isGridToGround) dE / csf else dE * csf
        val scaledDN = if (isGridToGround) dN / csf else dN * csf

        val outE = baseEasting + scaledDE
        val outN = baseNorthing + scaledDN

        val shiftE = outE - easting
        val shiftN = outN - northing
        val totalShift = Math.hypot(shiftE, shiftN)

        return ScaledPointResult(
            pointName = pointName,
            inputEasting = easting,
            inputNorthing = northing,
            outputEasting = outE,
            outputNorthing = outN,
            deltaEasting = shiftE,
            deltaNorthing = shiftN,
            totalShift = totalShift,
            isGridToGround = isGridToGround
        )
    }
}
