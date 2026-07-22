package com.example

import com.example.util.CoordinateUtils
import org.junit.Assert.*
import org.junit.Test

class ExampleUnitTest {
  @Test
  fun addition_isCorrect() {
    assertEquals(4, 2 + 2)
  }

  @Test
  fun testDmsParsingWithQuadrantBearings() {
    // Standard DMS
    assertEquals(45.50416666666667, CoordinateUtils.parseDMSToDecimal("45° 30' 15\"")!!, 0.0001)
    assertEquals(125.5, CoordinateUtils.parseDMSToDecimal("125.5")!!, 0.0001)

    // Quadrant Bearings
    // N 45 E = 45 Azimuth
    assertEquals(45.5, CoordinateUtils.parseDMSToDecimal("N 45.5 E")!!, 0.0001)
    assertEquals(45.50416666666667, CoordinateUtils.parseDMSToDecimal("N 45° 30' 15\" E")!!, 0.0001)

    // S 45 E = 180 - 45 = 135 Azimuth
    assertEquals(134.5, CoordinateUtils.parseDMSToDecimal("S 45.5 E")!!, 0.0001)

    // S 45 W = 180 + 45 = 225 Azimuth
    assertEquals(225.5, CoordinateUtils.parseDMSToDecimal("S 45.5 W")!!, 0.0001)

    // N 45 W = 360 - 45 = 315 Azimuth
    assertEquals(314.5, CoordinateUtils.parseDMSToDecimal("N 45.5 W")!!, 0.0001)
  }

  @Test
  fun testAreaAndPerimeterCalculations() {
    // 3x3 square starting at (0,0), (3,0), (3,3), (0,3)
    val points = listOf(
      0.0 to 0.0,
      3.0 to 0.0,
      3.0 to 3.0,
      0.0 to 3.0
    )
    val area = CoordinateUtils.calculateAreaOfUtmPolygon(points)
    val perimeter = CoordinateUtils.calculatePerimeterOfUtmPolygon(points)

    assertEquals(9.0, area, 0.0001)
    assertEquals(12.0, perimeter, 0.0001)
  }

  @Test
  fun testWktAndGeoJsonGeneration() {
    val latLons = listOf(
      37.7749 to -122.4194,
      37.7752 to -122.4178,
      37.7738 to -122.4167
    )
    val wkt = CoordinateUtils.generateWktPolygon(latLons)
    val geojson = CoordinateUtils.generateGeoJsonPolygon(latLons)

    assertTrue(wkt.startsWith("POLYGON (("))
    assertTrue(geojson.contains("\"type\": \"Feature\""))
  }

  @Test
  fun testResectionFromThreeControlPointsWithAngles() {
    // Known control points A(1000, 1000), B(1500, 2000), C(2000, 1000)
    // Observer station P is inside triangle at (1500, 1333.333333)
    // Angle APB = 123.6900675 deg, Angle BPC = 123.6900675 deg
    val alpha = 123.69006752597979
    val beta = 123.69006752597979

    val obsA = com.example.util.ControlPointObservation(
      name = "A", easting = 1000.0, northing = 1000.0, observedAngleDeg = alpha
    )
    val obsB = com.example.util.ControlPointObservation(
      name = "B", easting = 1500.0, northing = 2000.0, observedAngleDeg = beta
    )
    val obsC = com.example.util.ControlPointObservation(
      name = "C", easting = 2000.0, northing = 1000.0
    )

    val res = CoordinateUtils.resectionFromControlPoints(listOf(obsA, obsB, obsC))
    assertNotNull(res)
    assertEquals(1500.0, res!!.stationEasting, 0.01)
    assertEquals(1333.333, res.stationNorthing, 0.01)
  }

  @Test
  fun testMultiPointDistanceResectionFromFourControlPoints() {
    // Observer station P is at (500, 500)
    // Control points: A(0,0), B(1000,0), C(1000,1000), D(0,1000)
    // Distance to each: sqrt(500^2 + 500^2) = 707.106781
    val dist = Math.hypot(500.0, 500.0)
    val obsA = com.example.util.ControlPointObservation("A", 0.0, 0.0, observedDistance = dist)
    val obsB = com.example.util.ControlPointObservation("B", 1000.0, 0.0, observedDistance = dist)
    val obsC = com.example.util.ControlPointObservation("C", 1000.0, 1000.0, observedDistance = dist)
    val obsD = com.example.util.ControlPointObservation("D", 0.0, 1000.0, observedDistance = dist)

    val res = CoordinateUtils.resectionFromControlPoints(listOf(obsA, obsB, obsC, obsD))
    assertNotNull(res)
    assertEquals(500.0, res!!.stationEasting, 0.001)
    assertEquals(500.0, res.stationNorthing, 0.001)
    assertTrue(res.methodUsed.contains("Free Station"))
  }

  @Test
  fun testLineLineIntersection() {
    // Line 1 from (1000, 1000) to (2000, 2000) -> 45 deg line
    // Line 2 from (1000, 2000) to (2000, 1000) -> 135 deg line
    // Intersection should be at (1500, 1500)
    val res = CoordinateUtils.lineLineIntersection(
      1000.0, 1000.0,
      2000.0, 2000.0,
      1000.0, 2000.0,
      2000.0, 1000.0
    )
    assertNotNull(res)
    assertEquals(1500.0, res!!.easting, 0.001)
    assertEquals(1500.0, res.northing, 0.001)
    assertTrue(res.isWithinSegment1)
    assertTrue(res.isWithinSegment2)
    assertEquals(90.0, res.intersectionAngleDeg, 0.001)
  }

  @Test
  fun testCogoInverseBackward() {
    // Point A (1000, 1000), Point B (2000, 2000)
    // Distance = sqrt(1000^2 + 1000^2) = 1414.21356...
    // Azimuth = 45 degrees
    val (dist, az) = CoordinateUtils.gridBackward(1000.0, 1000.0, 2000.0, 2000.0)
    assertEquals(1414.21356, dist, 0.001)
    assertEquals(45.0, az, 0.001)

    val quad = CoordinateUtils.azimuthToQuadrantBearing(az)
    assertTrue(quad.contains("N"))
    assertTrue(quad.contains("E"))
    assertTrue(quad.contains("45°"))
  }

  @Test
  fun testCogoForwardProject() {
    // Start at (1000, 1000), project with Azimuth 135 deg, Distance 1000
    // dE = 1000 * sin(135 deg) = 707.10678
    // dN = 1000 * cos(135 deg) = -707.10678
    // Expected P2: Easting = 1707.10678, Northing = 292.89322
    val (e2, n2) = CoordinateUtils.gridForward(1000.0, 1000.0, 135.0, 1000.0)
    assertEquals(1707.10678, e2, 0.001)
    assertEquals(292.89322, n2, 0.001)
  }

  @Test
  fun testUtmToLatLonHighPrecision() {
    // San Francisco UTM Zone 10N
    // Easting = 551145.0, Northing = 4180915.0
    // Should convert back to approximately Lat 37.7749°, Lon -122.4194°
    val res = CoordinateUtils.utmToLatLon(551145.0, 4180915.0, 10, true)
    assertEquals(37.7749, res.latitude, 0.01)
    assertEquals(-122.4194, res.longitude, 0.01)

    // Test reverse roundtrip: Lat/Lon -> UTM -> Lat/Lon
    val utm = CoordinateUtils.latLonToUtm(37.7749, -122.4194)
    val roundtrip = CoordinateUtils.utmToLatLon(utm.easting, utm.northing, utm.zone, utm.isNorthernHemisphere)
    assertEquals(37.7749, roundtrip.latitude, 0.000001)
    assertEquals(-122.4194, roundtrip.longitude, 0.000001)
  }

  @Test
  fun testThreePointTienstraResection() {
    // Control Points:
    // A (1000, 2000), B (2000, 2000), C (1500, 1000)
    // Station P at (1500, 1500)
    // Subtended angle APB = 90 deg, BPC = 135 deg
    val result = CoordinateUtils.threePointResection(
      1000.0, 2000.0,
      2000.0, 2000.0,
      1500.0, 1000.0,
      90.0, 135.0
    )
    assertNotNull(result)
    result?.let { (eP, nP) ->
      assertEquals(1500.0, eP, 0.001)
      assertEquals(1500.0, nP, 0.001)
    }
  }

  @Test
  fun testShoelacePolygonAreaAndDistance() {
    // Test 100m x 100m square polygon
    val polygon = listOf(
      Pair(0.0, 0.0),
      Pair(100.0, 0.0),
      Pair(100.0, 100.0),
      Pair(0.0, 100.0)
    )
    val area = CoordinateUtils.calculateAreaOfUtmPolygon(polygon)
    val perimeter = CoordinateUtils.calculatePerimeterOfUtmPolygon(polygon)
    val dist = CoordinateUtils.calculateDistance(0.0, 0.0, 100.0, 0.0)

    assertEquals(10000.0, area, 0.001)
    assertEquals(400.0, perimeter, 0.001)
    assertEquals(100.0, dist, 0.001)
  }

  @Test
  fun testPointsCsvExport() {
    val samplePoints = listOf(
      com.example.data.SurveyPoint(
        id = 1,
        name = "P1",
        easting = 500000.0,
        northing = 4000000.0,
        elevation = 100.0,
        description = "Control Point 1",
        latitude = 36.1,
        longitude = -115.1,
        utmZone = "11N"
      )
    )
    val csv = CoordinateUtils.exportPointsToCsv(samplePoints, isMetric = true)
    assertTrue(csv.contains("Point Name,Northing (m),Easting (m)"))
    assertTrue(csv.contains("P1"))
    assertTrue(csv.contains("500000.0000"))
    assertTrue(csv.contains("4000000.0000"))
    assertTrue(csv.contains("Control Point 1"))
  }

  @Test
  fun testPointsCsvImport() {
    val sampleCsv = """
      # Unit System: Metric
      Point Name, Northing (m), Easting (m), Elevation (m), Latitude, Longitude, UTM Zone, Description
      CP-1, 4000000.0000, 500000.0000, 150.0000, 36.1, -115.1, 11N, Benchmark 1
      CP-2, 4000100.0000, 500100.0000, 152.5000, 36.101, -115.099, 11N, Benchmark 2
    """.trimIndent()

    val imported = CoordinateUtils.parseCsvToPoints(sampleCsv, defaultIsMetric = true)
    assertEquals(2, imported.size)

    val p1 = imported[0]
    assertEquals("CP-1", p1.name)
    assertEquals(500000.0, p1.easting, 0.01)
    assertEquals(4000000.0, p1.northing, 0.01)
    assertEquals(150.0, p1.elevation, 0.01)
    assertEquals("Benchmark 1", p1.description)

    val p2 = imported[1]
    assertEquals("CP-2", p2.name)
    assertEquals(500100.0, p2.easting, 0.01)
    assertEquals(4000100.0, p2.northing, 0.01)
    assertEquals(152.5, p2.elevation, 0.01)
    assertEquals("Benchmark 2", p2.description)
  }

  @Test
  fun testGridToGroundScaleFactorCalculations() {
    // 1. Grid scale factor k at central meridian (E = 500,000m) should be k0 = 0.9996
    val kCentral = com.example.util.ScaleFactorUtils.calculateGridScaleFactor(500000.0)
    assertEquals(0.9996, kCentral, 0.0000001)

    // 2. Grid scale factor k away from central meridian (E = 600,000m)
    val kAway = com.example.util.ScaleFactorUtils.calculateGridScaleFactor(600000.0)
    assertTrue(kAway > 0.9996)

    // 3. Elevation factor kh at sea level (H = 0) should be 1.0
    val khSea = com.example.util.ScaleFactorUtils.calculateElevationFactor(0.0)
    assertEquals(1.0, khSea, 0.000001)

    // 4. Elevation factor kh at H = 1000m should be < 1.0
    val kh1000 = com.example.util.ScaleFactorUtils.calculateElevationFactor(1000.0)
    assertTrue(kh1000 < 1.0)

    // 5. Combined Scale Factor (CSF)
    val sfRes = com.example.util.ScaleFactorUtils.calculateCombinedScaleFactor(
      eastingMeters = 500000.0,
      elevationMeters = 1000.0
    )
    val expectedCsf = kCentral * kh1000
    assertEquals(expectedCsf, sfRes.combinedScaleFactor, 0.0000001)

    // 6. Distance Grid to Ground conversion
    val distRes = com.example.util.ScaleFactorUtils.convertDistance(
      distance = 1000.0,
      csf = sfRes.combinedScaleFactor,
      isGridToGround = true,
      isMetric = true
    )
    assertEquals(1000.0 / expectedCsf, distRes.outputDistance, 0.0001)

    // 7. Point coordinate scaling
    val ptRes = com.example.util.ScaleFactorUtils.scalePoint(
      pointName = "P1",
      easting = 501000.0,
      northing = 4001000.0,
      baseEasting = 500000.0,
      baseNorthing = 4000000.0,
      csf = expectedCsf,
      isGridToGround = true
    )
    assertEquals("P1", ptRes.pointName)
    assertEquals(500000.0 + 1000.0 / expectedCsf, ptRes.outputEasting, 0.0001)
    assertEquals(4000000.0 + 1000.0 / expectedCsf, ptRes.outputNorthing, 0.0001)
  }
}
