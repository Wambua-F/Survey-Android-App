package com.example.util

import kotlin.math.*

object CoordinateUtils {

    const val METERS_TO_FEET = 3937.0 / 1200.0
    const val FEET_TO_METERS = 1200.0 / 3937.0

    // WGS84 constants
    private const val WGS84_A = 6378137.0 // semi-major axis
    private const val WGS84_F = 1.0 / 298.257223563 // inverse flattening
    private const val WGS84_B = WGS84_A * (1.0 - WGS84_F) // semi-minor axis
    private val WGS84_E_SQ = (WGS84_A * WGS84_A - WGS84_B * WGS84_B) / (WGS84_A * WGS84_A) // first eccentricity squared
    private val WGS84_EP_SQ = (WGS84_A * WGS84_A - WGS84_B * WGS84_B) / (WGS84_B * WGS84_B) // second eccentricity squared

    data class UtmResult(
        val easting: Double,
        val northing: Double,
        val zone: Int,
        val isNorthernHemisphere: Boolean
    ) {
        fun format(isMetric: Boolean): String {
            return if (isMetric) {
                String.format("%.4f m E, %.4f m N (Zone %d%s)", easting, northing, zone, if (isNorthernHemisphere) "N" else "S")
            } else {
                val eFt = easting * METERS_TO_FEET
                val nFt = northing * METERS_TO_FEET
                String.format("%.4f sft E, %.4f sft N (Zone %d%s)", eFt, nFt, zone, if (isNorthernHemisphere) "N" else "S")
            }
        }

        override fun toString(): String = format(true)
    }

    data class LatLonResult(
        val latitude: Double,
        val longitude: Double
    )

    data class LineIntersectionResult(
        val easting: Double,
        val northing: Double,
        val isWithinSegment1: Boolean,
        val isWithinSegment2: Boolean,
        val azimuth1Deg: Double,
        val azimuth2Deg: Double,
        val intersectionAngleDeg: Double
    )

    /**
     * Converts Decimal Degrees to Degrees, Minutes, Seconds (DMS) string
     */
    fun decimalToDMS(decimalDegrees: Double): String {
        val sign = if (decimalDegrees < 0) "-" else ""
        val absolute = abs(decimalDegrees)
        val d = floor(absolute).toInt()
        val m = floor((absolute - d) * 60.0).toInt()
        val s = ((absolute - d) * 60.0 - m) * 60.0
        return String.format("%s%d° %d' %.2f\"", sign, d, m, s)
    }

    /**
     * Converts Azimuth (0-360 deg) to Surveyor Quadrant Bearing string (e.g., N 45° 30' 15.00" E)
     */
    fun azimuthToQuadrantBearing(azimuthDeg: Double): String {
        val az = (azimuthDeg % 360.0 + 360.0) % 360.0
        val (quadStr, angle) = when {
            az <= 90.0 -> Pair("N %s E", az)
            az <= 180.0 -> Pair("S %s E", 180.0 - az)
            az <= 270.0 -> Pair("S %s W", az - 180.0)
            else -> Pair("N %s W", 360.0 - az)
        }
        return String.format(quadStr, decimalToDMS(angle))
    }

    /**
     * Parses DMS string or simple string to Decimal Degrees.
     * Supports standard formats (e.g. 45° 30' 15", 125.5, 45 30 15)
     * as well as Quadrant Bearings (e.g. N 45° 30' 15" E, S45W, N 10.5 W).
     */
    fun parseDMSToDecimal(dmsStr: String): Double? {
        val clean = dmsStr.trim()
        if (clean.isEmpty()) return null

        val upperClean = clean.uppercase()
        // Check if it's a quadrant bearing (e.g. N 45 30 15 E, S45W, N 10.5 W)
        // Match starting N/S and ending E/W, allowing optional spaces
        val quadRegex = Regex("""^([NS])\s*(.*?)\s*([EW])$""")
        val quadMatch = quadRegex.matchEntire(upperClean)

        if (quadMatch != null) {
            val startDir = quadMatch.groups[1]!!.value
            val anglePart = quadMatch.groups[2]!!.value.trim()
            val endDir = quadMatch.groups[3]!!.value

            // Recursively call parseDMSToDecimal on the inner angle part (which is just a standard positive DMS or decimal)
            val angle = parseDMSToDecimal(anglePart) ?: return null
            if (angle < 0.0 || angle > 90.0) return null

            val azimuth = when {
                startDir == "N" && endDir == "E" -> angle
                startDir == "S" && endDir == "E" -> 180.0 - angle
                startDir == "S" && endDir == "W" -> 180.0 + angle
                startDir == "N" && endDir == "W" -> 360.0 - angle
                else -> return null
            }
            // Normalize azimuth to 0..360 just in case
            return (azimuth % 360.0 + 360.0) % 360.0
        }

        // Try direct decimal parse first
        val directDecimal = clean.toDoubleOrNull()
        if (directDecimal != null) return directDecimal

        try {
            // Regex to find degrees, minutes, seconds
            // Matches formats like: 125 30 45, 125d 30m 45s, 125° 30' 45"
            val pattern = Regex("""(-)?\s*(\d+)\s*[°dD\s]\s*(\d+)?\s*['mM\s]?\s*([\d.]+)?\s*["sS']?""")
            val match = pattern.find(clean) ?: return null

            val isNegative = match.groups[1] != null
            val degrees = match.groups[2]?.value?.toDouble() ?: 0.0
            val minutes = match.groups[3]?.value?.toDouble() ?: 0.0
            val seconds = match.groups[4]?.value?.toDouble() ?: 0.0

            var decimal = degrees + (minutes / 60.0) + (seconds / 3600.0)
            if (isNegative) decimal = -decimal
            return decimal
        } catch (e: Exception) {
            return null
        }
    }

    /**
     * Calculates the area of a polygon using the Shoelace formula on UTM coordinates.
     * UTM points are in meters, so the resulting area is in square meters.
     * Points are defined as a list of Pair<Double, Double> where first is Easting and second is Northing.
     */
    fun calculateAreaOfUtmPolygon(utmPoints: List<Pair<Double, Double>>): Double {
        if (utmPoints.size < 3) return 0.0
        var sum = 0.0
        val n = utmPoints.size
        for (i in 0 until n) {
            val current = utmPoints[i]
            val next = utmPoints[(i + 1) % n]
            sum += current.first * next.second - next.first * current.second
        }
        return abs(sum) / 2.0
    }

    /**
     * Calculates the perimeter of a polygon on UTM coordinates.
     * Result is in meters.
     */
    fun calculatePerimeterOfUtmPolygon(utmPoints: List<Pair<Double, Double>>): Double {
        if (utmPoints.size < 2) return 0.0
        var totalDist = 0.0
        val n = utmPoints.size
        for (i in 0 until n) {
            val current = utmPoints[i]
            val next = utmPoints[(i + 1) % n]
            val dx = next.first - current.first
            val dy = next.second - current.second
            totalDist += sqrt(dx * dx + dy * dy)
        }
        return totalDist
    }

    /**
     * Generates a Well-Known Text (WKT) string representation of the polygon.
     * Note: WKT uses Longitude first, then Latitude (X, Y)
     */
    fun generateWktPolygon(latLons: List<Pair<Double, Double>>): String {
        if (latLons.isEmpty()) return "POLYGON EMPTY"
        val closedList = latLons.toMutableList()
        if (closedList.isNotEmpty() && closedList.first() != closedList.last()) {
            closedList.add(closedList.first())
        }
        val coords = closedList.joinToString(", ") { "${it.second} ${it.first}" }
        return "POLYGON (($coords))"
    }

    /**
     * Generates a GeoJSON representation of the polygon.
     */
    fun generateGeoJsonPolygon(latLons: List<Pair<Double, Double>>): String {
        if (latLons.isEmpty()) return "{}"
        val closedList = latLons.toMutableList()
        if (closedList.isNotEmpty() && closedList.first() != closedList.last()) {
            closedList.add(closedList.first())
        }
        val coordsJson = closedList.joinToString(",\n      ") { "[${it.second}, ${it.first}]" }
        return """
        {
          "type": "Feature",
          "properties": {
            "name": "Tracked Area Polygon"
          },
          "geometry": {
            "type": "Polygon",
            "coordinates": [
              [
                $coordsJson
              ]
            ]
          }
        }
        """.trimIndent()
    }

    /**
     * Converts WGS84 Latitude/Longitude to UTM Coordinates
     */
    fun latLonToUtm(lat: Double, lon: Double): UtmResult {
        val latRad = Math.toRadians(lat)
        val lonRad = Math.toRadians(lon)

        // Determine zone
        var zone = ((lon + 180.0) / 6.0).toInt() + 1
        if (zone > 60) zone = 60
        if (zone < 1) zone = 1

        // Handle special UTM zones (Norway/Svalbard)
        if (lat in 56.0..63.9 && lon in 3.0..11.9) {
            zone = 32
        } else if (lat in 72.0..84.0) {
            if (lon in 0.0..8.9) zone = 31
            else if (lon in 9.0..20.9) zone = 33
            else if (lon in 21.0..32.9) zone = 35
            else if (lon in 33.0..41.9) zone = 37
        }

        val lonOrigin = (zone - 1) * 6 - 180 + 3 // central meridian of zone
        val lonOriginRad = Math.toRadians(lonOrigin.toDouble())

        val isNorthernHemisphere = lat >= 0.0

        val k0 = 0.9996
        val eSq = WGS84_E_SQ

        val n = WGS84_F / (2.0 - WGS84_F)
        val n2 = n * n
        val n3 = n * n2
        val n4 = n * n3

        // Krueger series coefficients
        val alpha1 = 1.0/2.0*n - 2.0/3.0*n2 + 5.0/16.0*n3 + 41.0/180.0*n4
        val alpha2 = 13.0/48.0*n2 - 3.0/5.0*n3 + 557.0/1440.0*n4
        val alpha3 = 61.0/240.0*n3 - 103.0/140.0*n4
        val alpha4 = 49561.0/161280.0*n4

        val deltaLon = lonRad - lonOriginRad

        val e = 2.0 * sqrt(n) / (1.0 + n)
        val tau = tan(latRad)
        val sigma = sinh(e * atanh(e * tau / sqrt(1.0 + tau * tau)))
        val tauPrime = tau * sqrt(1.0 + sigma * sigma) - sigma * sqrt(1.0 + tau * tau)
        val xiPrime = atan2(tauPrime, cos(deltaLon))
        val etaPrime = atanh(sin(deltaLon) / sqrt(1.0 + tauPrime * tauPrime))

        var xi = xiPrime
        xi += alpha1 * sin(2.0 * xiPrime) * cosh(2.0 * etaPrime)
        xi += alpha2 * sin(4.0 * xiPrime) * cosh(4.0 * etaPrime)
        xi += alpha3 * sin(6.0 * xiPrime) * cosh(6.0 * etaPrime)
        xi += alpha4 * sin(8.0 * xiPrime) * cosh(8.0 * etaPrime)

        var eta = etaPrime
        eta += alpha1 * cos(2.0 * xiPrime) * sinh(2.0 * etaPrime)
        eta += alpha2 * cos(4.0 * xiPrime) * sinh(4.0 * etaPrime)
        eta += alpha3 * cos(6.0 * xiPrime) * sinh(6.0 * etaPrime)
        eta += alpha4 * cos(8.0 * xiPrime) * sinh(8.0 * etaPrime)

        val aPrime = WGS84_A / (1.0 + n) * (1.0 + 1.0/4.0*n2 + 1.0/64.0*n4)

        var easting = k0 * aPrime * eta + 500000.0
        var northing = k0 * aPrime * xi

        if (!isNorthernHemisphere) {
            northing += 10000000.0
        }

        return UtmResult(easting, northing, zone, isNorthernHemisphere)
    }

    private fun atanh(x: Double): Double = 0.5 * ln((1.0 + x) / (1.0 - x))
    private fun argSinh(x: Double): Double = ln(x + sqrt(x * x + 1.0))

    /**
     * Converts UTM Coordinates back to WGS84 Latitude/Longitude
     */
    fun utmToLatLon(easting: Double, northing: Double, zone: Int, isNorthernHemisphere: Boolean): LatLonResult {
        val k0 = 0.9996
        val x = easting - 500000.0
        val y = if (isNorthernHemisphere) northing else northing - 10000000.0

        val n = WGS84_F / (2.0 - WGS84_F)
        val n2 = n * n
        val n3 = n * n2
        val n4 = n * n3

        val aPrime = WGS84_A / (1.0 + n) * (1.0 + 1.0/4.0*n2 + 1.0/64.0*n4)
        val xi = y / (k0 * aPrime)
        val eta = x / (k0 * aPrime)

        // Inverse Krueger coefficients
        val beta1 = 1.0/2.0*n - 2.0/3.0*n2 + 37.0/96.0*n3 - 1.0/360.0*n4
        val beta2 = 1.0/48.0*n2 + 1.0/15.0*n3 - 437.0/1440.0*n4
        val beta3 = 17.0/480.0*n3 - 37.0/840.0*n4
        val beta4 = 4397.0/161280.0*n4

        var xiPrime = xi
        xiPrime -= beta1 * sin(2.0 * xi) * cosh(2.0 * eta)
        xiPrime -= beta2 * sin(4.0 * xi) * cosh(4.0 * eta)
        xiPrime -= beta3 * sin(6.0 * xi) * cosh(6.0 * eta)
        xiPrime -= beta4 * sin(8.0 * xi) * cosh(8.0 * eta)

        var etaPrime = eta
        etaPrime -= beta1 * cos(2.0 * xi) * sinh(2.0 * eta)
        etaPrime -= beta2 * cos(4.0 * xi) * sinh(4.0 * eta)
        etaPrime -= beta3 * cos(6.0 * xi) * sinh(6.0 * eta)
        etaPrime -= beta4 * cos(8.0 * xi) * sinh(8.0 * eta)

        val chi = asin(sin(xiPrime) / cosh(etaPrime))

        // Solve for latitude
        val e = 2.0 * sqrt(n) / (1.0 + n)
        val tauPrime = tan(chi)
        var latRad = chi
        for (i in 0..5) {
            val tau = tan(latRad)
            val sigma = sinh(e * atanh(e * tau / sqrt(1.0 + tau * tau)))
            val tauNew = tauPrime * sqrt(1.0 + sigma * sigma) + sigma * sqrt(1.0 + tauPrime * tauPrime)
            latRad = atan(tauNew)
        }

        val lonOrigin = (zone - 1) * 6 - 180 + 3
        val lonOriginRad = Math.toRadians(lonOrigin.toDouble())
        val lonRad = lonOriginRad + atan2(sinh(etaPrime), cos(xiPrime))

        return LatLonResult(Math.toDegrees(latRad), Math.toDegrees(lonRad))
    }

    /**
     * Determines which UTM Zone and Hemisphere a location is in.
     */
    fun getUtmZoneString(lat: Double, lon: Double): String {
        var zone = ((lon + 180.0) / 6.0).toInt() + 1
        if (zone > 60) zone = 60
        if (zone < 1) zone = 1

        // Handle Norway / Svalbard exceptions
        if (lat in 56.0..63.9 && lon in 3.0..11.9) {
            zone = 32
        } else if (lat in 72.0..84.0) {
            if (lon in 0.0..8.9) zone = 31
            else if (lon in 9.0..20.9) zone = 33
            else if (lon in 21.0..32.9) zone = 35
            else if (lon in 33.0..41.9) zone = 37
        }

        val hemisphere = if (lat >= 0.0) "N" else "S"
        return "$zone$hemisphere"
    }

    /**
     * Plane/Grid Forward Computation (COGO Direct)
     * Starting from (E1, N1), with an Azimuth (bearing in decimal degrees) and distance.
     * Computes (E2, N2).
     */
    fun gridForward(e1: Double, n1: Double, azimuthDeg: Double, distance: Double): Pair<Double, Double> {
        val azRad = Math.toRadians(azimuthDeg)
        val e2 = e1 + distance * sin(azRad)
        val n2 = n1 + distance * cos(azRad)
        return Pair(e2, n2)
    }

    /**
     * Plane/Grid Backward Computation (COGO Inverse)
     * Given (E1, N1) and (E2, N2), computes the distance and azimuth (decimal degrees).
     */
    fun gridBackward(e1: Double, n1: Double, e2: Double, n2: Double): Pair<Double, Double> {
        val dE = e2 - e1
        val dN = n2 - n1
        val distance = sqrt(dE * dE + dN * dN)
        var azimuthRad = atan2(dE, dN)
        var azimuthDeg = Math.toDegrees(azimuthRad)
        if (azimuthDeg < 0) {
            azimuthDeg += 360.0
        }
        return Pair(distance, azimuthDeg)
    }

    /**
     * Computes 2D Euclidean distance between two grid points (E1, N1) and (E2, N2)
     */
    fun calculateDistance(e1: Double, n1: Double, e2: Double, n2: Double): Double {
        return hypot(e2 - e1, n2 - n1)
    }

    /**
     * Intersection: Bearing-Bearing (Azimuth-Azimuth)
     * Lines originating at A (eA, nA) with azimuth azA, and B (eB, nB) with azimuth azB.
     * Returns the coordinates of the intersection point, or null if parallel.
     */
    fun bearingBearingIntersection(
        eA: Double, nA: Double, azA_deg: Double,
        eB: Double, nB: Double, azB_deg: Double
    ): Pair<Double, Double>? {
        val azA = Math.toRadians(azA_deg)
        val azB = Math.toRadians(azB_deg)

        val sinA = sin(azA)
        val cosA = cos(azA)
        val sinB = sin(azB)
        val cosB = cos(azB)

        val denom = cosA * sinB - sinA * cosB // sin(azB - azA)
        if (abs(denom) < 1e-9) {
            return null // Parallel lines or collinear
        }

        val dE = eB - eA
        val dN = nB - nA

        // Using Cramer's rule on:
        // tA * sinA - tB * sinB = dE
        // tA * cosA - tB * cosB = dN
        // Determinant = sin(azB - azA)
        val tA = (dN * sinB - dE * cosB) / denom
        val eC = eA + tA * sinA
        val nC = nA + tA * cosA

        return Pair(eC, nC)
    }

    /**
     * Intersection: Distance-Distance
     * Circles centered at A (eA, nA) with radius dA, and B (eB, nB) with radius dB.
     * Returns a pair of possible intersection points (sol1, sol2), or null if they don't intersect.
     */
    fun distanceDistanceIntersection(
        eA: Double, nA: Double, dA: Double,
        eB: Double, nB: Double, dB: Double
    ): Pair<Pair<Double, Double>, Pair<Double, Double>>? {
        val dE_AB = eB - eA
        val dN_AB = nB - nA
        val dAB = sqrt(dE_AB * dE_AB + dN_AB * dN_AB)

        if (dAB > dA + dB || dAB < abs(dA - dB) || dAB < 1e-9) {
            return null // No intersection, or concentric circles
        }

        val a = (dA * dA - dB * dB + dAB * dAB) / (2.0 * dAB)
        val hSq = dA * dA - a * a
        val h = sqrt(max(0.0, hSq))

        val eMid = eA + (a / dAB) * dE_AB
        val nMid = nA + (a / dAB) * dN_AB

        val uE = -dN_AB / dAB
        val uN = dE_AB / dAB

        val sol1 = Pair(eMid + h * uE, nMid + h * uN)
        val sol2 = Pair(eMid - h * uE, nMid - h * uN)

        return Pair(sol1, sol2)
    }

    /**
     * Intersection: Bearing-Distance
     * Line originating at A (eA, nA) with azimuth azA, and circle at B (eB, nB) with radius dB.
     * Returns a list of possible intersection points (0, 1, or 2).
     */
    fun bearingDistanceIntersection(
        eA: Double, nA: Double, azA_deg: Double,
        eB: Double, nB: Double, dB: Double
    ): List<Pair<Double, Double>> {
        val azA = Math.toRadians(azA_deg)
        val uE = sin(azA)
        val uN = cos(azA)

        val vE = eA - eB
        val vN = nA - nB

        // Quadratic: t^2 - 2 t (u . v) + |v|^2 - dB^2 = 0
        // where v is the vector B to A (A - B)
        val uDotV = uE * vE + uN * vN
        val vLenSq = vE * vE + vN * vN

        val b = 2.0 * uDotV
        val c = vLenSq - dB * dB
        val discriminant = b * b - 4.0 * c

        if (discriminant < 0) {
            return emptyList()
        }

        val solutions = mutableListOf<Pair<Double, Double>>()
        val t1 = (-b + sqrt(discriminant)) / 2.0
        val t2 = (-b - sqrt(discriminant)) / 2.0

        solutions.add(Pair(eA + t1 * uE, nA + t1 * uN))
        if (abs(t1 - t2) > 1e-6) {
            solutions.add(Pair(eA + t2 * uE, nA + t2 * uN))
        }
        return solutions
    }

    /**
     * Intersection: Line-Line (4 Known Coordinates)
     * Line 1 defined by Point 1 (e1, n1) and Point 2 (e2, n2)
     * Line 2 defined by Point 3 (e3, n3) and Point 4 (e4, n4)
     * Returns the crossing point coordinates, segment status, line bearings, or null if parallel.
     */
    fun lineLineIntersection(
        e1: Double, n1: Double,
        e2: Double, n2: Double,
        e3: Double, n3: Double,
        e4: Double, n4: Double
    ): LineIntersectionResult? {
        val de1 = e2 - e1
        val dn1 = n2 - n1
        val de2 = e4 - e3
        val dn2 = n4 - n3

        // Determinant (cross product of direction vectors de1, dn1 x de2, dn2)
        val denom = de1 * dn2 - dn1 * de2
        if (abs(denom) < 1e-9) {
            return null // Parallel or collinear lines
        }

        val t1 = ((e3 - e1) * dn2 - (n3 - n1) * de2) / denom
        val t2 = ((e3 - e1) * dn1 - (n3 - n1) * de1) / denom

        val eC = e1 + t1 * de1
        val nC = n1 + t1 * dn1

        val isWithin1 = t1 in -1e-7..1.0000001
        val isWithin2 = t2 in -1e-7..1.0000001

        val (_, az1) = gridBackward(e1, n1, e2, n2)
        val (_, az2) = gridBackward(e3, n3, e4, n4)

        var diff = abs(az1 - az2) % 180.0
        if (diff > 90.0) diff = 180.0 - diff

        return LineIntersectionResult(
            easting = eC,
            northing = nC,
            isWithinSegment1 = isWithin1,
            isWithinSegment2 = isWithin2,
            azimuth1Deg = az1,
            azimuth2Deg = az2,
            intersectionAngleDeg = diff
        )
    }

    /**
     * Safe cotangent helper
     */
    private fun cot(rad: Double): Double {
        val t = tan(rad)
        return if (abs(t) < 1e-12) 1e12 else 1.0 / t
    }

    /**
     * Three-Point Resection (Tienstra's Formula)
     * Target Points: A (eA, nA), B (eB, nB), C (eC, nC)
     * Angles measured at P:
     * - alpha_deg: angle APB (looking from P to A and B)
     * - beta_deg: angle BPC (looking from P to B and C)
     * Returns coordinates of P, or null if on the danger circle or inputs are invalid.
     */
    fun threePointResection(
        eA: Double, nA: Double,
        eB: Double, nB: Double,
        eC: Double, nC: Double,
        alpha_deg: Double, beta_deg: Double
    ): Pair<Double, Double>? {
        val alpha = Math.toRadians(alpha_deg)
        val beta = Math.toRadians(beta_deg)
        val gamma = 2.0 * PI - alpha - beta

        // Calculate triangle side lengths
        val a = sqrt((eC - eB) * (eC - eB) + (nC - nB) * (nC - nB)) // BC
        val b = sqrt((eC - eA) * (eC - eA) + (nC - nA) * (nC - nA)) // AC
        val c = sqrt((eB - eA) * (eB - eA) + (nB - nA) * (nB - nA)) // AB

        if (a < 1e-4 || b < 1e-4 || c < 1e-4) return null

        // Triangle interior angles (law of cosines)
        val cosA = (b * b + c * c - a * a) / (2.0 * b * c)
        val cosB = (a * a + c * c - b * b) / (2.0 * a * c)
        val cosC = (a * a + b * b - c * c) / (2.0 * a * b)

        // Clip to avoid NaN in acos due to slight rounding errors
        val angleA = acos(max(-1.0, min(1.0, cosA)))
        val angleB = acos(max(-1.0, min(1.0, cosB)))
        val angleC = acos(max(-1.0, min(1.0, cosC)))

        // Tienstra's weights: w_A uses angle opposite A (beta = BPC), w_B uses angle opposite B (gamma = CPA), w_C uses angle opposite C (alpha = APB)
        val w1 = 1.0 / (cot(angleA) - cot(beta))
        val w2 = 1.0 / (cot(angleB) - cot(gamma))
        val w3 = 1.0 / (cot(angleC) - cot(alpha))

        val sumW = w1 + w2 + w3
        if (abs(sumW) < 1e-9 || sumW.isNaN() || sumW.isInfinite()) {
            return null // P lies on the danger circle or inputs are invalid
        }

        val eP = (w1 * eA + w2 * eB + w3 * eC) / sumW
        val nP = (w1 * nA + w2 * nB + w3 * nC) / sumW

        return Pair(eP, nP)
    }

    /**
     * Resection from At Least Three Known Control Points.
     * Supports:
     * 1) 3-Point Angle Resection (Tienstra's Formula) when observed subtended angles are provided.
     * 2) Multi-Point Distance Resection (Least-Squares Trilateration / Free Stationing) for N >= 3 control points with measured distances.
     */
    fun resectionFromControlPoints(
        controlPoints: List<ControlPointObservation>
    ): ResectionResult? {
        if (controlPoints.size < 3) return null

        // Case 1: Distance-based multi-point resection (Trilateration / Free Station)
        val distanceObs = controlPoints.filter { it.observedDistance != null && it.observedDistance > 0 }
        if (distanceObs.size >= 3) {
            return multiPointDistanceResection(distanceObs)
        }

        // Case 2: 3-Point Angle Resection (Tienstra's method)
        if (controlPoints.size >= 3) {
            val ptA = controlPoints[0]
            val ptB = controlPoints[1]
            val ptC = controlPoints[2]

            val alphaDeg = ptA.observedAngleDeg
            val betaDeg = ptB.observedAngleDeg

            if (alphaDeg != null && betaDeg != null) {
                val p = threePointResection(
                    ptA.easting, ptA.northing,
                    ptB.easting, ptB.northing,
                    ptC.easting, ptC.northing,
                    alphaDeg, betaDeg
                ) ?: return null

                // Calculate distances and angles from calculated station
                val distA = gridBackward(p.first, p.second, ptA.easting, ptA.northing).first
                val distB = gridBackward(p.first, p.second, ptB.easting, ptB.northing).first
                val distC = gridBackward(p.first, p.second, ptC.easting, ptC.northing).first

                val azPA = gridBackward(p.first, p.second, ptA.easting, ptA.northing).second
                val azPB = gridBackward(p.first, p.second, ptB.easting, ptB.northing).second
                val azPC = gridBackward(p.first, p.second, ptC.easting, ptC.northing).second

                val calcAlpha = (azPB - azPA + 360.0) % 360.0
                val calcBeta = (azPC - azPB + 360.0) % 360.0

                val resAlpha = alphaDeg - calcAlpha
                val resBeta = betaDeg - calcBeta

                val avgElev = (ptA.elevation + ptB.elevation + ptC.elevation) / 3.0

                return ResectionResult(
                    stationEasting = p.first,
                    stationNorthing = p.second,
                    stationElevation = avgElev,
                    stdError = sqrt((resAlpha * resAlpha + resBeta * resBeta) / 2.0),
                    residuals = mapOf(
                        "Angle APB Residual (°)" to resAlpha,
                        "Angle BPC Residual (°)" to resBeta,
                        "Distance P-A" to distA,
                        "Distance P-B" to distB,
                        "Distance P-C" to distC
                    ),
                    methodUsed = "3-Point Angle Resection (Tienstra)"
                )
            }
        }

        return null
    }

    /**
     * Multi-Point Distance Resection (Iterative Gauss-Newton Least Squares Trilateration)
     */
    fun multiPointDistanceResection(
        points: List<ControlPointObservation>
    ): ResectionResult? {
        if (points.size < 3) return null

        // Initial station position estimate (centroid of control points)
        var stationE = points.sumOf { it.easting } / points.size
        var stationN = points.sumOf { it.northing } / points.size

        var converged = false
        val maxIterations = 30
        var stdErr = 0.0
        val finalResiduals = mutableMapOf<String, Double>()

        for (iter in 0 until maxIterations) {
            var n11 = 0.0
            var n12 = 0.0
            var n22 = 0.0
            var r1 = 0.0
            var r2 = 0.0

            var sumSquareV = 0.0

            for (pt in points) {
                val dObs = pt.observedDistance ?: continue
                val dx = pt.easting - stationE
                val dy = pt.northing - stationN
                val dCalc = sqrt(dx * dx + dy * dy)
                if (dCalc < 1e-6) continue

                val v = dObs - dCalc
                sumSquareV += v * v

                // A matrix row: [-dx/dCalc, -dy/dCalc]
                val a1 = -dx / dCalc
                val a2 = -dy / dCalc

                n11 += a1 * a1
                n12 += a1 * a2
                n22 += a2 * a2

                r1 += a1 * v
                r2 += a2 * v
            }

            val det = n11 * n22 - n12 * n12
            if (abs(det) < 1e-12) return null

            val dE = (n22 * r1 - n12 * r2) / det
            val dN = (n11 * r2 - n12 * r1) / det

            stationE += dE
            stationN += dN

            if (sqrt(dE * dE + dN * dN) < 1e-6) {
                converged = true
                val dof = max(1, points.size - 2)
                val s0 = sqrt(sumSquareV / dof)
                stdErr = s0 * sqrt((n11 + n22) / det)

                // Populate point distance residuals
                points.forEach { pt ->
                    val dObs = pt.observedDistance ?: 0.0
                    val dCalc = gridBackward(stationE, stationN, pt.easting, pt.northing).first
                    finalResiduals["Residual ${pt.name}"] = dObs - dCalc
                }
                break
            }
        }

        if (!converged) return null

        val avgElev = points.sumOf { it.elevation } / points.size

        return ResectionResult(
            stationEasting = stationE,
            stationNorthing = stationN,
            stationElevation = avgElev,
            stdError = stdErr,
            residuals = finalResiduals,
            methodUsed = "Multi-Point Distance Resection (Free Station - ${points.size} Points)"
        )
    }

    /**
     * Formats a list of SurveyPoint objects into a CSV string for export.
     */
    fun exportPointsToCsv(
        points: List<com.example.data.SurveyPoint>,
        isMetric: Boolean = true
    ): String {
        val conversionFactor = if (isMetric) 1.0 else METERS_TO_FEET
        val unitLabel = if (isMetric) "m" else "sft"

        val sb = StringBuilder()
        sb.append("# Survey Data CSV Export\n")
        sb.append("# Generated on: ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())}\n")
        sb.append("# Unit System: ${if (isMetric) "Metric (meters)" else "Imperial (survey feet)"}\n\n")

        sb.append("Point Name,Northing ($unitLabel),Easting ($unitLabel),Elevation ($unitLabel),Latitude (deg),Longitude (deg),UTM Zone,Description,Timestamp\n")

        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault())
        for (p in points) {
            val formattedDate = sdf.format(java.util.Date(p.timestamp))
            val eVal = p.easting * conversionFactor
            val nVal = p.northing * conversionFactor
            val elVal = p.elevation * conversionFactor
            val descEscaped = if (p.description.contains(",") || p.description.contains("\"")) {
                "\"${p.description.replace("\"", "\"\"")}\""
            } else {
                p.description
            }
            sb.append("${p.name},${String.format("%.4f", nVal)},${String.format("%.4f", eVal)},${String.format("%.4f", elVal)},${p.latitude},${p.longitude},${p.utmZone},${descEscaped},${formattedDate}\n")
        }
        return sb.toString()
    }

    /**
     * Parses CSV formatted text into a list of SurveyPoint objects.
     * Supports exported survey CSVs, standard GIS CSV headers, and raw coordinate rows.
     */
    fun parseCsvToPoints(csvText: String, defaultIsMetric: Boolean = true): List<com.example.data.SurveyPoint> {
        val points = mutableListOf<com.example.data.SurveyPoint>()
        if (csvText.isBlank()) return points

        val lines = csvText.lines()
        var isMetricUnit = defaultIsMetric

        // Check header/comment metadata for unit indicators
        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.startsWith("#") || trimmed.startsWith("===")) {
                if (trimmed.contains("Unit System: Imperial", ignoreCase = true) || trimmed.contains("feet", ignoreCase = true) || trimmed.contains("sft", ignoreCase = true)) {
                    isMetricUnit = false
                } else if (trimmed.contains("Unit System: Metric", ignoreCase = true) || trimmed.contains("meters", ignoreCase = true)) {
                    isMetricUnit = true
                }
            }
        }

        val conversionFactor = if (isMetricUnit) 1.0 else FEET_TO_METERS

        var nameCol = -1
        var northingCol = -1
        var eastingCol = -1
        var elevationCol = -1
        var latCol = -1
        var lonCol = -1
        var zoneCol = -1
        var descCol = -1
        var headerFound = false

        var pointIndex = 1

        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.isBlank() || trimmed.startsWith("#") || trimmed.startsWith("===")) {
                continue
            }

            val tokens = parseCsvRow(trimmed)
            if (tokens.isEmpty()) continue

            // Check if this row is a header row
            if (!headerFound) {
                val lowerTokens = tokens.map { it.lowercase().trim() }
                val containsHeaderKeywords = lowerTokens.any { 
                    it.contains("point") || it.contains("name") || it.contains("east") || 
                    it.contains("north") || it.contains("lat") || it.contains("lon") || 
                    it.contains("lng") || it.contains("elev") || it.contains("alt") || 
                    it.contains("desc") || it.contains("zone")
                }
                if (containsHeaderKeywords) {
                    headerFound = true
                    lowerTokens.forEachIndexed { idx, h ->
                        when {
                            h.contains("east") || h == "e" || h == "x" -> eastingCol = idx
                            h.contains("north") || h == "n" || h == "y" -> northingCol = idx
                            h.contains("lat") -> latCol = idx
                            h.contains("lon") || h.contains("lng") -> lonCol = idx
                            h.contains("elev") || h.contains("alt") || h == "z" || h == "el" -> elevationCol = idx
                            h.contains("name") || h.contains("point") || h.contains("id") || h == "pt" -> nameCol = idx
                            h.contains("desc") || h.contains("code") || h.contains("comment") || h.contains("note") -> descCol = idx
                            h.contains("zone") -> zoneCol = idx
                        }
                    }
                    continue
                }
            }

            try {
                var name = "P-$pointIndex"
                var easting = 0.0
                var northing = 0.0
                var elevation = 0.0
                var lat = 0.0
                var lon = 0.0
                var zone = ""
                var desc = ""

                if (headerFound && (eastingCol != -1 || northingCol != -1 || latCol != -1 || lonCol != -1)) {
                    if (nameCol != -1 && nameCol < tokens.size && tokens[nameCol].isNotBlank()) {
                        name = tokens[nameCol]
                    }
                    if (descCol != -1 && descCol < tokens.size) {
                        desc = tokens[descCol]
                    }
                    if (zoneCol != -1 && zoneCol < tokens.size) {
                        zone = tokens[zoneCol]
                    }
                    if (elevationCol != -1 && elevationCol < tokens.size) {
                        elevation = tokens[elevationCol].toDoubleOrNull()?.times(conversionFactor) ?: 0.0
                    }

                    val parsedE = if (eastingCol != -1 && eastingCol < tokens.size) tokens[eastingCol].toDoubleOrNull() else null
                    val parsedN = if (northingCol != -1 && northingCol < tokens.size) tokens[northingCol].toDoubleOrNull() else null
                    val parsedLat = if (latCol != -1 && latCol < tokens.size) tokens[latCol].toDoubleOrNull() else null
                    val parsedLon = if (lonCol != -1 && lonCol < tokens.size) tokens[lonCol].toDoubleOrNull() else null

                    if (parsedE != null && parsedN != null) {
                        easting = parsedE * conversionFactor
                        northing = parsedN * conversionFactor
                        if (parsedLat != null && parsedLon != null) {
                            lat = parsedLat
                            lon = parsedLon
                        } else if (zone.isNotBlank()) {
                            val isNorth = !zone.endsWith("S", ignoreCase = true)
                            val zoneNum = zone.filter { it.isDigit() }.toIntOrNull() ?: 11
                            val ll = utmToLatLon(easting, northing, zoneNum, isNorth)
                            lat = ll.latitude
                            lon = ll.longitude
                        }
                    } else if (parsedLat != null && parsedLon != null) {
                        lat = parsedLat
                        lon = parsedLon
                        val utm = latLonToUtm(lat, lon)
                        easting = utm.easting
                        northing = utm.northing
                        zone = "${utm.zone}${if (utm.isNorthernHemisphere) "N" else "S"}"
                    }
                } else {
                    // Positional/Fallback CSV row parsing
                    var tokIdx = 0
                    val firstTok = tokens[0].trim()
                    if (firstTok.toDoubleOrNull() == null || firstTok.startsWith("P") || firstTok.startsWith("CP")) {
                        name = firstTok
                        tokIdx = 1
                    }

                    val numericTokens = tokens.drop(tokIdx).mapNotNull { it.toDoubleOrNull() }
                    if (numericTokens.size >= 2) {
                        val val1 = numericTokens[0]
                        val val2 = numericTokens[1]

                        if (kotlin.math.abs(val1) <= 90.0 && kotlin.math.abs(val2) <= 180.0 && (kotlin.math.abs(val1) > 0.0 || kotlin.math.abs(val2) > 0.0)) {
                            lat = val1
                            lon = val2
                            val utm = latLonToUtm(lat, lon)
                            easting = utm.easting
                            northing = utm.northing
                            zone = "${utm.zone}${if (utm.isNorthernHemisphere) "N" else "S"}"
                            if (numericTokens.size >= 3) elevation = numericTokens[2] * conversionFactor
                        } else {
                            if (val1 > 100000.0 && val2 > 100000.0) {
                                if (val1 > val2) {
                                    northing = val1 * conversionFactor
                                    easting = val2 * conversionFactor
                                } else {
                                    easting = val1 * conversionFactor
                                    northing = val2 * conversionFactor
                                }
                            } else {
                                easting = val1 * conversionFactor
                                northing = val2 * conversionFactor
                            }
                            if (numericTokens.size >= 3) elevation = numericTokens[2] * conversionFactor
                        }
                    }

                    val textTokens = tokens.filterIndexed { idx, t -> idx >= tokIdx && t.toDoubleOrNull() == null }
                    if (textTokens.isNotEmpty()) {
                        desc = textTokens.joinToString(" ")
                    }
                }

                if (easting != 0.0 || northing != 0.0 || lat != 0.0 || lon != 0.0) {
                    points.add(
                        com.example.data.SurveyPoint(
                            name = name,
                            easting = easting,
                            northing = northing,
                            elevation = elevation,
                            description = desc,
                            latitude = lat,
                            longitude = lon,
                            utmZone = zone
                        )
                    )
                    pointIndex++
                }
            } catch (_: Exception) {
                // Ignore unparseable row
            }
        }
        return points
    }

    private fun parseCsvRow(row: String): List<String> {
        val result = mutableListOf<String>()
        val sb = StringBuilder()
        var inQuotes = false
        for (i in row.indices) {
            val c = row[i]
            if (c == '"') {
                inQuotes = !inQuotes
            } else if ((c == ',' || c == '\t' || c == ';') && !inQuotes) {
                result.add(sb.toString().trim())
                sb.clear()
            } else {
                sb.append(c)
            }
        }
        result.add(sb.toString().trim())
        return result
    }

    /**
     * Calculates a surveyor's traverse given an initial station coordinate and a series of legs (bearings and distances).
     * Calculates cumulative station coordinates, departure (Delta E), latitude (Delta N),
     * closing error in Northing & Easting, linear misclosure, relative precision ratio,
     * and Compass Rule (Bowditch) adjusted station coordinates.
     */
    fun calculateTraverse(
        startEasting: Double,
        startNorthing: Double,
        startElevation: Double,
        legs: List<TraverseLegInput>,
        isClosedLoop: Boolean = true,
        targetEasting: Double = startEasting,
        targetNorthing: Double = startNorthing,
        targetElevation: Double = startElevation,
        startPointName: String = "STA-0"
    ): TraverseResult? {
        if (legs.isEmpty()) return null

        var totalDistance = 0.0
        var currEasting = startEasting
        var currNorthing = startNorthing
        var currElevation = startElevation

        val legResults = mutableListOf<TraverseLegResult>()

        for ((index, leg) in legs.withIndex()) {
            val azDeg = parseDMSToDecimal(leg.bearingOrAzimuth) ?: return null
            val azRad = Math.toRadians(azDeg)
            val dist = leg.distance
            if (dist <= 0) return null

            totalDistance += dist

            val departure = dist * sin(azRad)  // Delta Easting
            val latitude = dist * cos(azRad)   // Delta Northing

            currEasting += departure
            currNorthing += latitude
            currElevation += leg.deltaElevation

            val quadStr = azimuthToQuadrantBearing(azDeg)
            val stName = if (leg.stationName.isNotBlank()) leg.stationName else "STA-${index + 1}"

            legResults.add(
                TraverseLegResult(
                    legIndex = index + 1,
                    stationName = stName,
                    rawAzimuthDeg = azDeg,
                    formattedBearing = "$quadStr (${decimalToDMS(azDeg)})",
                    distance = dist,
                    departure = departure,
                    latitude = latitude,
                    unadjustedEasting = currEasting,
                    unadjustedNorthing = currNorthing,
                    unadjustedElevation = currElevation,
                    adjustedEasting = currEasting,
                    adjustedNorthing = currNorthing,
                    adjustedElevation = currElevation
                )
            )
        }

        val expEastingChange = if (isClosedLoop) 0.0 else (targetEasting - startEasting)
        val expNorthingChange = if (isClosedLoop) 0.0 else (targetNorthing - startNorthing)

        val sumDeparture = currEasting - startEasting
        val sumLatitude = currNorthing - startNorthing

        val closingErrorEasting = sumDeparture - expEastingChange
        val closingErrorNorthing = sumLatitude - expNorthingChange

        val linearError = sqrt(closingErrorEasting * closingErrorEasting + closingErrorNorthing * closingErrorNorthing)
        val relativePrecision = if (linearError > 1e-7 && totalDistance > 0) totalDistance / linearError else Double.POSITIVE_INFINITY

        val closingAzRad = atan2(closingErrorEasting, closingErrorNorthing)
        val closingAzDeg = (Math.toDegrees(closingAzRad) + 360.0) % 360.0
        val closingDms = decimalToDMS(closingAzDeg)

        // Apply Bowditch / Compass Rule Adjustment
        val adjustedLegResults = mutableListOf<TraverseLegResult>()
        var cumDist = 0.0
        for (legRes in legResults) {
            cumDist += legRes.distance
            val ratio = if (totalDistance > 0) cumDist / totalDistance else 0.0

            val adjE = legRes.unadjustedEasting - (closingErrorEasting * ratio)
            val adjN = legRes.unadjustedNorthing - (closingErrorNorthing * ratio)

            adjustedLegResults.add(
                legRes.copy(
                    adjustedEasting = adjE,
                    adjustedNorthing = adjN
                )
            )
        }

        return TraverseResult(
            isClosed = isClosedLoop,
            isLinkTraverse = !isClosedLoop && (targetEasting != startEasting || targetNorthing != startNorthing),
            startPointName = startPointName,
            startEasting = startEasting,
            startNorthing = startNorthing,
            startElevation = startElevation,
            targetEasting = if (isClosedLoop) startEasting else targetEasting,
            targetNorthing = if (isClosedLoop) startNorthing else targetNorthing,
            targetElevation = if (isClosedLoop) startElevation else targetElevation,
            totalDistance = totalDistance,
            sumDeparture = sumDeparture,
            sumLatitude = sumLatitude,
            expectedDeparture = expEastingChange,
            expectedLatitude = expNorthingChange,
            closingErrorEasting = closingErrorEasting,
            closingErrorNorthing = closingErrorNorthing,
            linearClosingError = linearError,
            relativePrecisionRatio = relativePrecision,
            closingBearingDeg = closingAzDeg,
            closingBearingDms = closingDms,
            legResults = adjustedLegResults
        )
    }
}

data class TraverseLegInput(
    val id: String = java.util.UUID.randomUUID().toString(),
    val stationName: String = "",
    val bearingOrAzimuth: String = "",
    val distance: Double = 0.0,
    val deltaElevation: Double = 0.0
)

data class TraverseLegResult(
    val legIndex: Int,
    val stationName: String,
    val rawAzimuthDeg: Double,
    val formattedBearing: String,
    val distance: Double,
    val departure: Double,
    val latitude: Double,
    val unadjustedEasting: Double,
    val unadjustedNorthing: Double,
    val unadjustedElevation: Double,
    val adjustedEasting: Double,
    val adjustedNorthing: Double,
    val adjustedElevation: Double
)

data class TraverseResult(
    val isClosed: Boolean,
    val isLinkTraverse: Boolean,
    val startPointName: String,
    val startEasting: Double,
    val startNorthing: Double,
    val startElevation: Double,
    val targetEasting: Double,
    val targetNorthing: Double,
    val targetElevation: Double,
    val totalDistance: Double,
    val sumDeparture: Double,
    val sumLatitude: Double,
    val expectedDeparture: Double,
    val expectedLatitude: Double,
    val closingErrorEasting: Double,
    val closingErrorNorthing: Double,
    val linearClosingError: Double,
    val relativePrecisionRatio: Double,
    val closingBearingDeg: Double,
    val closingBearingDms: String,
    val legResults: List<TraverseLegResult>
)

data class ControlPointObservation(
    val name: String,
    val easting: Double,
    val northing: Double,
    val elevation: Double = 0.0,
    val observedAngleDeg: Double? = null,
    val observedDistance: Double? = null
)

data class ResectionResult(
    val stationEasting: Double,
    val stationNorthing: Double,
    val stationElevation: Double = 0.0,
    val stdError: Double = 0.0,
    val residuals: Map<String, Double> = emptyMap(),
    val methodUsed: String = "3-Point Resection (Tienstra)"
)
