package com.angulus.goniometer.geometry

import com.angulus.goniometer.model.AngleMeasurement
import com.angulus.goniometer.model.MeasurementMode
import com.angulus.goniometer.model.NormalizedPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AngleGeometryTest {

    @Test
    fun vModeRightAngleOnNonSquareImage() {
        // Image is 2000 x 1000 (2:1 aspect ratio)
        // Vertex at (1000, 500), ray1 -> (1500, 500), ray2 -> (1000, 0) => exact 90.00 deg
        val m = AngleMeasurement(
            mode = MeasurementMode.V,
            points = listOf(
                NormalizedPoint(0.75f, 0.5f),
                NormalizedPoint(0.50f, 0.5f),
                NormalizedPoint(0.50f, 0.0f)
            )
        )
        val geom = AngleGeometry.compute(m, imageWidth = 2000f, imageHeight = 1000f)
        assertEquals(1, geom.angles.size)
        assertEquals(90.0, geom.angles[0].displayDegrees, 0.01)
        assertEquals("90.00°", AngleGeometry.formatDegrees(geom.angles[0].displayDegrees))
    }

    @Test
    fun vMode45DegreeIsotropicCalculation() {
        // Image is 1000 x 2000 (1:2 aspect ratio)
        // Vertex at (200, 1000), ray1 -> (700, 1000) [dx=500, dy=0]
        // ray2 -> (700, 500) [dx=500, dy=-500] => exact 45.00 deg
        val m = AngleMeasurement(
            mode = MeasurementMode.V,
            points = listOf(
                NormalizedPoint(0.7f, 0.5f),
                NormalizedPoint(0.2f, 0.5f),
                NormalizedPoint(0.7f, 0.25f)
            )
        )
        val geom = AngleGeometry.compute(m, imageWidth = 1000f, imageHeight = 2000f)
        assertEquals(45.0, geom.angles[0].displayDegrees, 0.01)
    }

    @Test
    fun vModeReflexAndSupplementModes() {
        val base = AngleMeasurement(
            mode = MeasurementMode.V,
            points = listOf(
                NormalizedPoint(0.8f, 0.5f),
                NormalizedPoint(0.5f, 0.5f),
                NormalizedPoint(0.8f, 0.2f)
            )
        )
        val reflex = AngleGeometry.compute(base.copy(showReflex = true), 1000f, 1000f)
        val supplement = AngleGeometry.compute(base.copy(showSupplement = true), 1000f, 1000f)

        assertEquals(315.0, reflex.angles[0].displayDegrees, 0.01)
        assertEquals(135.0, supplement.angles[0].displayDegrees, 0.01)
    }

    @Test
    fun wModeProducesThreeChainedAngles() {
        val m = AngleGeometry.createDefaultMeasurement(MeasurementMode.W, 0xFF38BDF8L, 0)
        val geom = AngleGeometry.compute(m, 1000f, 1000f)
        assertEquals(3, geom.angles.size)
        assertEquals(4, geom.segments.size)
        assertTrue(geom.angles.all { it.displayDegrees in 10.0..170.0 })
    }

    @Test
    fun xModeExtendedIntersectionComputesCobbAngle() {
        // Horizontal line at y=200 (x: 100..400), and 45-deg line (x: 600..800, y: 400..600)
        // They do NOT physically cross on their segments, intersection is at (400, 200) -> Wait:
        // line2 passes through (600, 400) with slope +1 => y - 400 = x - 600 => at y=200, x=400!
        val m = AngleMeasurement(
            mode = MeasurementMode.X,
            points = listOf(
                NormalizedPoint(0.1f, 0.2f),
                NormalizedPoint(0.3f, 0.2f),
                NormalizedPoint(0.6f, 0.4f),
                NormalizedPoint(0.8f, 0.6f)
            )
        )
        val geom = AngleGeometry.compute(m, 1000f, 1000f)
        assertEquals(1, geom.angles.size)
        assertEquals(45.0, geom.angles[0].displayDegrees, 0.01)
        assertEquals(400f, geom.angles[0].vertexPx.x, 0.5f)
        assertEquals(200f, geom.angles[0].vertexPx.y, 0.5f)
        assertEquals(2, geom.angles[0].extensionSegments.size)
    }

    @Test
    fun nModeProducesTwoAlternatingAngles() {
        val m = AngleMeasurement(
            mode = MeasurementMode.N,
            points = listOf(
                NormalizedPoint(0.2f, 0.8f),
                NormalizedPoint(0.2f, 0.2f),
                NormalizedPoint(0.8f, 0.8f),
                NormalizedPoint(0.8f, 0.2f)
            )
        )
        val geom = AngleGeometry.compute(m, 1000f, 1000f)
        assertEquals(2, geom.angles.size)
        assertEquals(45.0, geom.angles[0].displayDegrees, 0.01)
        assertEquals(45.0, geom.angles[1].displayDegrees, 0.01)
    }
}
