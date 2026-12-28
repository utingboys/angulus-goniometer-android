package com.angulus.goniometer.geometry

import com.angulus.goniometer.model.AngleMeasurement
import com.angulus.goniometer.model.MeasurementMode
import com.angulus.goniometer.model.NormalizedPoint
import java.util.Locale
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.hypot

data class Vec2(val x: Float, val y: Float) {
    operator fun plus(other: Vec2) = Vec2(x + other.x, y + other.y)
    operator fun minus(other: Vec2) = Vec2(x - other.x, y - other.y)
    operator fun times(scalar: Float) = Vec2(x * scalar, y * scalar)

    fun length(): Double = hypot(x.toDouble(), y.toDouble())
    fun dot(other: Vec2): Double = x.toDouble() * other.x.toDouble() + y.toDouble() * other.y.toDouble()
    fun cross(other: Vec2): Double = x.toDouble() * other.y.toDouble() - y.toDouble() * other.x.toDouble()
}

data class ComputedAngle(
    val idSuffix: String,
    val vertexPx: Vec2,
    val startAngleDeg: Float,
    val sweepAngleDeg: Float,
    val interiorDegrees: Double,
    val displayDegrees: Double,
    val isParallelFallback: Boolean = false,
    val extensionSegments: List<Pair<Vec2, Vec2>> = emptyList()
)

data class LineSegmentPx(
    val start: Vec2,
    val end: Vec2
)

data class MeasurementGeometry(
    val measurement: AngleMeasurement,
    val pointsPx: List<Vec2>,
    val segments: List<LineSegmentPx>,
    val angles: List<ComputedAngle>,
    val pointLabels: List<String>
)

object AngleGeometry {

    fun toPixel(point: NormalizedPoint, imageWidth: Float, imageHeight: Float): Vec2 =
        Vec2(point.x * imageWidth, point.y * imageHeight)

    fun toNormalized(px: Vec2, imageWidth: Float, imageHeight: Float): NormalizedPoint {
        if (imageWidth <= 0f || imageHeight <= 0f) return NormalizedPoint(0.5f, 0.5f)
        return NormalizedPoint(
            x = (px.x / imageWidth).coerceIn(0f, 1f),
            y = (px.y / imageHeight).coerceIn(0f, 1f)
        )
    }

    fun formatDegrees(degrees: Double, decimals: Int = 2): String =
        String.format(Locale.US, "%.${decimals}f°", degrees)

    fun compute(
        measurement: AngleMeasurement,
        imageWidth: Float,
        imageHeight: Float
    ): MeasurementGeometry {
        val w = imageWidth.coerceAtLeast(1f)
        val h = imageHeight.coerceAtLeast(1f)
        val pts = measurement.points.map { toPixel(it, w, h) }

        return when (measurement.mode) {
            MeasurementMode.V -> computeV(measurement, pts)
            MeasurementMode.W -> computeW(measurement, pts)
            MeasurementMode.X -> computeX(measurement, pts)
            MeasurementMode.N -> computeN(measurement, pts)
        }
    }

    private fun computeV(m: AngleMeasurement, pts: List<Vec2>): MeasurementGeometry {
        if (pts.size < 3) return MeasurementGeometry(m, pts, emptyList(), emptyList(), emptyList())
        val segments = listOf(
            LineSegmentPx(pts[0], pts[1]),
            LineSegmentPx(pts[1], pts[2])
        )
        val angle = computeVertexAngle(
            idSuffix = "V",
            pStart = pts[0],
            vertex = pts[1],
            pEnd = pts[2],
            showSupplement = m.showSupplement,
            showReflex = m.showReflex
        )
        return MeasurementGeometry(
            measurement = m,
            pointsPx = pts,
            segments = segments,
            angles = listOf(angle),
            pointLabels = listOf("A", "B", "C")
        )
    }

    private fun computeW(m: AngleMeasurement, pts: List<Vec2>): MeasurementGeometry {
        if (pts.size < 5) return MeasurementGeometry(m, pts, emptyList(), emptyList(), emptyList())
        val segments = listOf(
            LineSegmentPx(pts[0], pts[1]),
            LineSegmentPx(pts[1], pts[2]),
            LineSegmentPx(pts[2], pts[3]),
            LineSegmentPx(pts[3], pts[4])
        )
        val angles = listOf(
            computeVertexAngle("1", pts[0], pts[1], pts[2], m.showSupplement, m.showReflex),
            computeVertexAngle("2", pts[1], pts[2], pts[3], m.showSupplement, m.showReflex),
            computeVertexAngle("3", pts[2], pts[3], pts[4], m.showSupplement, m.showReflex)
        )
        return MeasurementGeometry(
            measurement = m,
            pointsPx = pts,
            segments = segments,
            angles = angles,
            pointLabels = listOf("A", "B", "C", "D", "E")
        )
    }

    private fun computeN(m: AngleMeasurement, pts: List<Vec2>): MeasurementGeometry {
        if (pts.size < 4) return MeasurementGeometry(m, pts, emptyList(), emptyList(), emptyList())
        val segments = listOf(
            LineSegmentPx(pts[0], pts[1]),
            LineSegmentPx(pts[1], pts[2]),
            LineSegmentPx(pts[2], pts[3])
        )
        val angles = listOf(
            computeVertexAngle("1", pts[0], pts[1], pts[2], m.showSupplement, m.showReflex),
            computeVertexAngle("2", pts[1], pts[2], pts[3], m.showSupplement, m.showReflex)
        )
        return MeasurementGeometry(
            measurement = m,
            pointsPx = pts,
            segments = segments,
            angles = angles,
            pointLabels = listOf("A", "B", "C", "D")
        )
    }

    /**
     * Mode X: Two independent line segments (A-B) and (C-D).
     * Computes exact intersection angle (classic Cobb / fracture / podiatry axis angle).
     * If segments do not physically cross, projects dashed extension lines to the intersection point
     * when it falls within reasonable range of the image, otherwise displays the exact angle at the midpoint.
     */
    private fun computeX(m: AngleMeasurement, pts: List<Vec2>): MeasurementGeometry {
        if (pts.size < 4) return MeasurementGeometry(m, pts, emptyList(), emptyList(), emptyList())
        val a = pts[0]
        val b = pts[1]
        val c = pts[2]
        val d = pts[3]
        val segments = listOf(LineSegmentPx(a, b), LineSegmentPx(c, d))

        val r = b - a
        val s = d - c
        val rLen = r.length()
        val sLen = s.length()
        val midpoint = Vec2((a.x + b.x + c.x + d.x) / 4f, (a.y + b.y + c.y + d.y) / 4f)

        if (rLen < 1e-4 || sLen < 1e-4) {
            return MeasurementGeometry(
                measurement = m,
                pointsPx = pts,
                segments = segments,
                angles = listOf(
                    ComputedAngle("X", midpoint, 0f, 0f, 0.0, 0.0, isParallelFallback = true)
                ),
                pointLabels = listOf("A1", "A2", "B1", "B2")
            )
        }

        val cosTheta = (r.dot(s) / (rLen * sLen)).coerceIn(-1.0, 1.0)
        val rawAngleDeg = Math.toDegrees(acos(cosTheta))
        val acuteDeg = if (rawAngleDeg > 90.0) 180.0 - rawAngleDeg else rawAngleDeg
        val obtuseDeg = 180.0 - acuteDeg
        val displayDeg = when {
            m.showSupplement -> obtuseDeg
            else -> acuteDeg
        }

        val denom = r.cross(s)
        if (abs(denom) < 1e-4) {
            return MeasurementGeometry(
                measurement = m,
                pointsPx = pts,
                segments = segments,
                angles = listOf(
                    ComputedAngle(
                        idSuffix = "X",
                        vertexPx = midpoint,
                        startAngleDeg = 0f,
                        sweepAngleDeg = 0f,
                        interiorDegrees = 0.0,
                        displayDegrees = if (m.showSupplement) 180.0 else 0.0,
                        isParallelFallback = true
                    )
                ),
                pointLabels = listOf("A1", "A2", "B1", "B2")
            )
        }

        val t = (c - a).cross(s) / denom
        val u = (c - a).cross(r) / denom
        val intersection = Vec2(
            x = (a.x + t * r.x).toFloat(),
            y = (a.y + t * r.y).toFloat()
        )

        // Check whether intersection is close enough to render smoothly on canvas
        val maxReasonableDist = maxOf(rLen, sLen) * 3.5 + 400.0
        val distToMid = (intersection - midpoint).length()

        if (distToMid > maxReasonableDist) {
            return MeasurementGeometry(
                measurement = m,
                pointsPx = pts,
                segments = segments,
                angles = listOf(
                    ComputedAngle(
                        idSuffix = "X",
                        vertexPx = midpoint,
                        startAngleDeg = 0f,
                        sweepAngleDeg = 0f,
                        interiorDegrees = acuteDeg,
                        displayDegrees = displayDeg,
                        isParallelFallback = true
                    )
                ),
                pointLabels = listOf("A1", "A2", "B1", "B2")
            )
        }

        val extensions = mutableListOf<Pair<Vec2, Vec2>>()
        if (t < 0.0) extensions += (a to intersection)
        else if (t > 1.0) extensions += (b to intersection)

        if (u < 0.0) extensions += (c to intersection)
        else if (u > 1.0) extensions += (d to intersection)

        // Choose ray directions pointing from intersection toward segment midpoints
        val mid1 = Vec2((a.x + b.x) * 0.5f, (a.y + b.y) * 0.5f)
        val mid2 = Vec2((c.x + d.x) * 0.5f, (c.y + d.y) * 0.5f)
        var dir1 = mid1 - intersection
        var dir2 = mid2 - intersection
        if (dir1.length() < 1e-3) dir1 = b - a
        if (dir2.length() < 1e-3) dir2 = d - c

        // Align ray directions so arc reflects acute (or obtuse if showSupplement)
        val cosRays = (dir1.dot(dir2) / (dir1.length() * dir2.length())).coerceIn(-1.0, 1.0)
        val raysDeg = Math.toDegrees(acos(cosRays))
        val wantObtuse = m.showSupplement
        if ((!wantObtuse && raysDeg > 90.0) || (wantObtuse && raysDeg < 90.0)) {
            dir2 = Vec2(-dir2.x, -dir2.y)
        }

        val angle1 = Math.toDegrees(atan2(dir1.y.toDouble(), dir1.x.toDouble()))
        val angle2 = Math.toDegrees(atan2(dir2.y.toDouble(), dir2.x.toDouble()))
        val sweep = shortestSignedSweep(angle1, angle2)

        return MeasurementGeometry(
            measurement = m,
            pointsPx = pts,
            segments = segments,
            angles = listOf(
                ComputedAngle(
                    idSuffix = "X",
                    vertexPx = intersection,
                    startAngleDeg = angle1.toFloat(),
                    sweepAngleDeg = sweep.toFloat(),
                    interiorDegrees = acuteDeg,
                    displayDegrees = displayDeg,
                    isParallelFallback = false,
                    extensionSegments = extensions
                )
            ),
            pointLabels = listOf("A1", "A2", "B1", "B2")
        )
    }

    fun computeVertexAngle(
        idSuffix: String,
        pStart: Vec2,
        vertex: Vec2,
        pEnd: Vec2,
        showSupplement: Boolean = false,
        showReflex: Boolean = false
    ): ComputedAngle {
        val v1 = pStart - vertex
        val v2 = pEnd - vertex
        val l1 = v1.length()
        val l2 = v2.length()
        if (l1 < 1e-4 || l2 < 1e-4) {
            return ComputedAngle(idSuffix, vertex, 0f, 0f, 0.0, 0.0)
        }

        val cosTheta = (v1.dot(v2) / (l1 * l2)).coerceIn(-1.0, 1.0)
        val interiorDeg = Math.toDegrees(acos(cosTheta))

        val startDeg = Math.toDegrees(atan2(v1.y.toDouble(), v1.x.toDouble()))
        val endDeg = Math.toDegrees(atan2(v2.y.toDouble(), v2.x.toDouble()))
        val interiorSweep = shortestSignedSweep(startDeg, endDeg)

        val displayDeg: Double
        val sweepDeg: Double
        when {
            showReflex -> {
                displayDeg = 360.0 - interiorDeg
                sweepDeg = if (interiorSweep >= 0.0) interiorSweep - 360.0 else interiorSweep + 360.0
            }
            showSupplement -> {
                displayDeg = 180.0 - interiorDeg
                sweepDeg = interiorSweep
            }
            else -> {
                displayDeg = interiorDeg
                sweepDeg = interiorSweep
            }
        }

        return ComputedAngle(
            idSuffix = idSuffix,
            vertexPx = vertex,
            startAngleDeg = startDeg.toFloat(),
            sweepAngleDeg = sweepDeg.toFloat(),
            interiorDegrees = interiorDeg,
            displayDegrees = displayDeg
        )
    }

    /**
     * Returns signed sweep in [-180, +180] from startDeg to endDeg in screen coordinates (clockwise positive).
     */
    private fun shortestSignedSweep(startDeg: Double, endDeg: Double): Double {
        var diff = (endDeg - startDeg) % 360.0
        if (diff > 180.0) diff -= 360.0
        if (diff < -180.0) diff += 360.0
        return diff
    }

    /**
     * Generates clean default handles staggered slightly by measurement index.
     */
    fun createDefaultMeasurement(
        mode: MeasurementMode,
        colorArgb: Long,
        existingCount: Int
    ): AngleMeasurement {
        val offset = ((existingCount % 4) - 1.5f) * 0.04f
        fun pt(x: Float, y: Float) = NormalizedPoint(
            (x + offset).coerceIn(0.08f, 0.92f),
            (y + offset).coerceIn(0.08f, 0.92f)
        )

        val points = when (mode) {
            MeasurementMode.V -> listOf(
                pt(0.72f, 0.30f),
                pt(0.36f, 0.56f),
                pt(0.76f, 0.68f)
            )
            MeasurementMode.W -> listOf(
                pt(0.16f, 0.32f),
                pt(0.32f, 0.66f),
                pt(0.50f, 0.38f),
                pt(0.68f, 0.66f),
                pt(0.84f, 0.32f)
            )
            MeasurementMode.X -> listOf(
                pt(0.24f, 0.28f),
                pt(0.76f, 0.72f),
                pt(0.24f, 0.72f),
                pt(0.76f, 0.28f)
            )
            MeasurementMode.N -> listOf(
                pt(0.24f, 0.72f),
                pt(0.32f, 0.28f),
                pt(0.68f, 0.72f),
                pt(0.76f, 0.28f)
            )
        }

        val defaultLabel = "${mode.code}${existingCount + 1}"
        return AngleMeasurement(
            mode = mode,
            points = points,
            colorArgb = colorArgb,
            label = defaultLabel
        )
    }

    fun summarizeAngles(
        measurements: List<AngleMeasurement>,
        imageWidth: Int,
        imageHeight: Int
    ): List<String> {
        val w = imageWidth.coerceAtLeast(1).toFloat()
        val h = imageHeight.coerceAtLeast(1).toFloat()
        return measurements.map { m ->
            val geom = compute(m, w, h)
            val prefix = m.label.ifBlank { m.mode.code }
            val values = geom.angles.joinToString(" / ") { formatDegrees(it.displayDegrees) }
            "$prefix: $values"
        }
    }
}
