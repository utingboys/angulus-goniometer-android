package com.angulus.goniometer.ui.measure

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.angulus.goniometer.geometry.AngleGeometry
import com.angulus.goniometer.geometry.Vec2
import com.angulus.goniometer.model.AngleMeasurement
import com.angulus.goniometer.model.NormalizedPoint
import com.angulus.goniometer.model.TextAnnotation
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

enum class GridOverlayMode {
    NONE,
    GRID,
    PLUMB_LINE
}

data class PointSelection(
    val measurementId: String,
    val pointIndex: Int
)

private sealed interface ActiveDragTarget {
    data class ControlPoint(val measurementId: String, val pointIndex: Int) : ActiveDragTarget
    data class Annotation(val annotationId: String) : ActiveDragTarget
    data object PanCanvas : ActiveDragTarget
}

@Composable
fun GoniometerCanvas(
    bitmap: Bitmap,
    measurements: List<AngleMeasurement>,
    annotations: List<TextAnnotation>,
    selectedMeasurementId: String?,
    selectedPoint: PointSelection?,
    gridOverlayMode: GridOverlayMode,
    zoomScale: Float,
    panOffset: Offset,
    onZoomPanChange: (Float, Offset) -> Unit,
    onSelectPoint: (PointSelection) -> Unit,
    onDragStart: () -> Unit,
    onMovePoint: (measurementId: String, pointIndex: Int, newPoint: NormalizedPoint) -> Unit,
    onMoveAnnotation: (annotationId: String, newPosition: NormalizedPoint) -> Unit,
    onTapAnnotation: (TextAnnotation) -> Unit,
    modifier: Modifier = Modifier
) {
    val imageBitmap: ImageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
    val imgW = bitmap.width.toFloat().coerceAtLeast(1f)
    val imgH = bitmap.height.toFloat().coerceAtLeast(1f)

    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var draggingPointNorm by remember { mutableStateOf<NormalizedPoint?>(null) }
    var draggingScreenPos by remember { mutableStateOf<Offset?>(null) }
    var draggingMeasurementId by remember { mutableStateOf<String?>(null) }

    val latestMeasurements by rememberUpdatedState(measurements)
    val latestAnnotations by rememberUpdatedState(annotations)
    val latestZoom by rememberUpdatedState(zoomScale)
    val latestPan by rememberUpdatedState(panOffset)

    fun computeBaseFitRect(viewW: Float, viewH: Float): RectF {
        if (viewW <= 0f || viewH <= 0f) return RectF(0f, 0f, 1f, 1f)
        val scale = min(viewW / imgW, viewH / imgH)
        val drawnW = imgW * scale
        val drawnH = imgH * scale
        val left = (viewW - drawnW) / 2f
        val top = (viewH - drawnH) / 2f
        return RectF(left, top, left + drawnW, top + drawnH)
    }

    fun normToScreen(norm: NormalizedPoint, fit: RectF, zoom: Float, pan: Offset, viewW: Float, viewH: Float): Offset {
        val baseX = fit.left + norm.x * fit.width()
        val baseY = fit.top + norm.y * fit.height()
        val cx = viewW / 2f
        val cy = viewH / 2f
        return Offset(
            x = cx + (baseX - cx) * zoom + pan.x,
            y = cy + (baseY - cy) * zoom + pan.y
        )
    }

    fun screenToNorm(screen: Offset, fit: RectF, zoom: Float, pan: Offset, viewW: Float, viewH: Float): NormalizedPoint {
        val cx = viewW / 2f
        val cy = viewH / 2f
        val baseX = cx + (screen.x - cx - pan.x) / zoom
        val baseY = cy + (screen.y - cy - pan.y) / zoom
        val nx = ((baseX - fit.left) / fit.width()).coerceIn(0f, 1f)
        val ny = ((baseY - fit.top) / fit.height()).coerceIn(0f, 1f)
        return NormalizedPoint(nx, ny)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF060A12))
            .onSizeChanged { canvasSize = it }
            .pointerInput(bitmap) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val viewW = canvasSize.width.toFloat().coerceAtLeast(1f)
                    val viewH = canvasSize.height.toFloat().coerceAtLeast(1f)
                    val fit = computeBaseFitRect(viewW, viewH)
                    val hitRadiusPx = 34.dp.toPx()

                    // Hit test control points first (prioritizing selected measurement)
                    var target: ActiveDragTarget? = null
                    var bestDist = hitRadiusPx
                    val orderedMeasurements = latestMeasurements.sortedByDescending {
                        it.id == selectedMeasurementId
                    }
                    for (m in orderedMeasurements) {
                        m.points.forEachIndexed { idx, pt ->
                            val screenPt = normToScreen(pt, fit, latestZoom, latestPan, viewW, viewH)
                            val d = hypot(
                                (down.position.x - screenPt.x).toDouble(),
                                (down.position.y - screenPt.y).toDouble()
                            ).toFloat()
                            if (d < bestDist) {
                                bestDist = d
                                target = ActiveDragTarget.ControlPoint(m.id, idx)
                            }
                        }
                    }

                    // Hit test annotations if no control point hit
                    if (target == null) {
                        var bestAnnoDist = 42.dp.toPx()
                        for (anno in latestAnnotations) {
                            val screenPt = normToScreen(anno.position, fit, latestZoom, latestPan, viewW, viewH)
                            val d = hypot(
                                (down.position.x - screenPt.x).toDouble(),
                                (down.position.y - screenPt.y).toDouble()
                            ).toFloat()
                            if (d < bestAnnoDist) {
                                bestAnnoDist = d
                                target = ActiveDragTarget.Annotation(anno.id)
                            }
                        }
                    }

                    if (target == null) {
                        target = ActiveDragTarget.PanCanvas
                    }

                    var dragStarted = false
                    var totalMovePx = 0f

                    when (val active = target) {
                        is ActiveDragTarget.ControlPoint -> {
                            onSelectPoint(PointSelection(active.measurementId, active.pointIndex))
                            draggingMeasurementId = active.measurementId
                            draggingScreenPos = down.position
                            draggingPointNorm = screenToNorm(down.position, fit, latestZoom, latestPan, viewW, viewH)
                        }
                        else -> Unit
                    }

                    do {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }

                        if (pressedCount >= 2) {
                            // Switch immediately to pinch-to-zoom & pan
                            draggingPointNorm = null
                            draggingScreenPos = null
                            draggingMeasurementId = null
                            target = ActiveDragTarget.PanCanvas

                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            val centroid = event.calculateCentroid(useCurrent = true)
                            if (zoomChange != 1f || panChange != Offset.Zero) {
                                val oldZoom = latestZoom
                                val newZoom = (oldZoom * zoomChange).coerceIn(1f, 8f)
                                val actualZoomFactor = newZoom / oldZoom
                                val center = Offset(viewW / 2f, viewH / 2f)
                                val focusDelta = centroid - center
                                val newPan = if (newZoom <= 1.01f) {
                                    Offset.Zero
                                } else {
                                    val maxPanX = (viewW * (newZoom - 1f) * 0.65f)
                                    val maxPanY = (viewH * (newZoom - 1f) * 0.65f)
                                    Offset(
                                        x = ((latestPan.x - focusDelta.x) * actualZoomFactor + focusDelta.x + panChange.x)
                                            .coerceIn(-maxPanX, maxPanX),
                                        y = ((latestPan.y - focusDelta.y) * actualZoomFactor + focusDelta.y + panChange.y)
                                            .coerceIn(-maxPanY, maxPanY)
                                    )
                                }
                                onZoomPanChange(newZoom, newPan)
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        } else if (pressedCount == 1) {
                            val change = event.changes.firstOrNull { it.pressed }
                            if (change != null && change.positionChanged()) {
                                val delta = change.position - change.previousPosition
                                totalMovePx += hypot(delta.x.toDouble(), delta.y.toDouble()).toFloat()

                                when (val active = target) {
                                    is ActiveDragTarget.ControlPoint -> {
                                        if (!dragStarted) {
                                            dragStarted = true
                                            onDragStart()
                                        }
                                        val norm = screenToNorm(change.position, fit, latestZoom, latestPan, viewW, viewH)
                                        draggingPointNorm = norm
                                        draggingScreenPos = change.position
                                        onMovePoint(active.measurementId, active.pointIndex, norm)
                                        change.consume()
                                    }
                                    is ActiveDragTarget.Annotation -> {
                                        if (totalMovePx > 6f) {
                                            if (!dragStarted) {
                                                dragStarted = true
                                                onDragStart()
                                            }
                                            val norm = screenToNorm(change.position, fit, latestZoom, latestPan, viewW, viewH)
                                            onMoveAnnotation(active.annotationId, norm)
                                            change.consume()
                                        }
                                    }
                                    ActiveDragTarget.PanCanvas -> {
                                        if (latestZoom > 1.02f) {
                                            val maxPanX = viewW * (latestZoom - 1f) * 0.65f
                                            val maxPanY = viewH * (latestZoom - 1f) * 0.65f
                                            val newPan = Offset(
                                                x = (latestPan.x + delta.x).coerceIn(-maxPanX, maxPanX),
                                                y = (latestPan.y + delta.y).coerceIn(-maxPanY, maxPanY)
                                            )
                                            onZoomPanChange(latestZoom, newPan)
                                            change.consume()
                                        }
                                    }
                                    null -> Unit
                                }
                            }
                        }
                    } while (event.changes.any { it.pressed })

                    // Handle tap on annotation (no significant drag)
                    val active = target
                    if (active is ActiveDragTarget.Annotation && totalMovePx < 10f) {
                        latestAnnotations.find { it.id == active.annotationId }?.let { onTapAnnotation(it) }
                    }

                    draggingPointNorm = null
                    draggingScreenPos = null
                    draggingMeasurementId = null
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val viewW = size.width
            val viewH = size.height
            val fit = computeBaseFitRect(viewW, viewH)

            fun pxToScreen(px: Vec2): Offset {
                val norm = AngleGeometry.toNormalized(px, imgW, imgH)
                return normToScreen(norm, fit, zoomScale, panOffset, viewW, viewH)
            }

            // Compute screen rect of transformed image
            val topLeft = normToScreen(NormalizedPoint(0f, 0f), fit, zoomScale, panOffset, viewW, viewH)
            val bottomRight = normToScreen(NormalizedPoint(1f, 1f), fit, zoomScale, panOffset, viewW, viewH)
            val dstW = (bottomRight.x - topLeft.x).roundToInt().coerceAtLeast(1)
            val dstH = (bottomRight.y - topLeft.y).roundToInt().coerceAtLeast(1)

            // 1. Draw photo
            drawImage(
                image = imageBitmap,
                dstOffset = IntOffset(topLeft.x.roundToInt(), topLeft.y.roundToInt()),
                dstSize = IntSize(dstW, dstH)
            )

            // 2. Optional alignment grid / clinical plumb line overlay
            when (gridOverlayMode) {
                GridOverlayMode.GRID -> drawAlignmentGrid(topLeft, Size(dstW.toFloat(), dstH.toFloat()))
                GridOverlayMode.PLUMB_LINE -> drawPlumbLineOverlay(topLeft, Size(dstW.toFloat(), dstH.toFloat()))
                GridOverlayMode.NONE -> Unit
            }

            // 3. Draw measurements (lines, dashed extensions, sectors, arcs, badges, handles)
            val lineStrokePx = 2.6.dp.toPx()
            val shadowStrokePx = 5.dp.toPx()
            val arcRadiusPx = 38.dp.toPx()
            val handleRadiusPx = 10.dp.toPx()
            val selectedHandleRadiusPx = 13.5.dp.toPx()

            val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                textSize = 12.5.dp.toPx()
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            }
            val pointTagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                textSize = 9.5.dp.toPx()
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }

            measurements.forEach { m ->
                val isSelectedMeasurement = m.id == selectedMeasurementId
                val geom = AngleGeometry.compute(m, imgW, imgH)
                val accent = Color(m.colorArgb.toInt())
                val sectorColor = accent.copy(alpha = if (isSelectedMeasurement) 0.28f else 0.16f)

                // Dashed extension rays for Mode X
                val dashEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f), 0f)
                geom.angles.forEach { angle ->
                    angle.extensionSegments.forEach { (p1, p2) ->
                        drawLine(
                            color = accent.copy(alpha = 0.72f),
                            start = pxToScreen(p1),
                            end = pxToScreen(p2),
                            strokeWidth = lineStrokePx * 0.75f,
                            pathEffect = dashEffect
                        )
                    }
                }

                // Shaded angle sectors & stroked arcs
                geom.angles.forEach { angle ->
                    if (!angle.isParallelFallback) {
                        val vScreen = pxToScreen(angle.vertexPx)
                        val r = arcRadiusPx
                        val arcTopLeft = Offset(vScreen.x - r, vScreen.y - r)
                        val arcSize = Size(r * 2f, r * 2f)
                        drawArc(
                            color = sectorColor,
                            startAngle = angle.startAngleDeg,
                            sweepAngle = angle.sweepAngleDeg,
                            useCenter = true,
                            topLeft = arcTopLeft,
                            size = arcSize
                        )
                        drawArc(
                            color = accent,
                            startAngle = angle.startAngleDeg,
                            sweepAngle = angle.sweepAngleDeg,
                            useCenter = false,
                            topLeft = arcTopLeft,
                            size = arcSize,
                            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }
                }

                // Vector segments with contrast shadow
                geom.segments.forEach { seg ->
                    val s1 = pxToScreen(seg.start)
                    val s2 = pxToScreen(seg.end)
                    drawLine(
                        color = Color.Black.copy(alpha = 0.58f),
                        start = s1,
                        end = s2,
                        strokeWidth = shadowStrokePx,
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = accent,
                        start = s1,
                        end = s2,
                        strokeWidth = if (isSelectedMeasurement) lineStrokePx * 1.15f else lineStrokePx,
                        cap = StrokeCap.Round
                    )
                }

                // Draggable control point handles
                geom.pointsPx.forEachIndexed { idx, ptPx ->
                    val center = pxToScreen(ptPx)
                    val isSelectedHandle =
                        selectedPoint?.measurementId == m.id && selectedPoint.pointIndex == idx
                    val r = if (isSelectedHandle) selectedHandleRadiusPx else handleRadiusPx

                    // Outer touch halo
                    if (isSelectedHandle) {
                        drawCircle(
                            color = accent.copy(alpha = 0.30f),
                            radius = r + 7.dp.toPx(),
                            center = center
                        )
                    }
                    drawCircle(
                        color = Color(0xCC0F172A),
                        radius = r + 1.5.dp.toPx(),
                        center = center
                    )
                    drawCircle(
                        color = accent,
                        radius = r,
                        center = center
                    )
                    drawCircle(
                        color = Color.White,
                        radius = r,
                        center = center,
                        style = Stroke(width = 2.dp.toPx())
                    )
                    val tag = geom.pointLabels.getOrElse(idx) { "${idx + 1}" }
                    drawIntoCanvas { canvas ->
                        val fm = pointTagPaint.fontMetrics
                        val textY = center.y - (fm.ascent + fm.descent) / 2f
                        canvas.nativeCanvas.drawText(tag, center.x, textY, pointTagPaint)
                    }
                }

                // Compact degree badges along bisector (drawn after handles & offset cleanly from vertex)
                geom.angles.forEach { angle ->
                    val vScreen = pxToScreen(angle.vertexPx)
                    val midAngleRad = Math.toRadians((angle.startAngleDeg + angle.sweepAngleDeg * 0.5f).toDouble())
                    val degText = AngleGeometry.formatDegrees(angle.displayDegrees)
                    val halfPillW = badgeTextPaint.measureText(degText) * 0.5f + 12.dp.toPx()
                    val dist = if (angle.isParallelFallback) 0f else arcRadiusPx + halfPillW * 0.68f + 10.dp.toPx()
                    val badgeX = (vScreen.x + cos(midAngleRad).toFloat() * dist)
                        .coerceIn(halfPillW + 8.dp.toPx(), viewW - halfPillW - 8.dp.toPx())
                    val badgeY = (vScreen.y + sin(midAngleRad).toFloat() * dist)
                        .coerceIn(28.dp.toPx(), viewH - 28.dp.toPx())

                    drawPillBadge(
                        center = Offset(badgeX, badgeY),
                        text = degText,
                        borderColor = m.colorArgb.toInt(),
                        textPaint = badgeTextPaint,
                        highlighted = isSelectedMeasurement
                    )
                }
            }

            // 4. Draw text annotations
            val annoTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                textSize = 12.dp.toPx()
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            annotations.forEach { anno ->
                val center = normToScreen(anno.position, fit, zoomScale, panOffset, viewW, viewH)
                drawPillBadge(
                    center = center,
                    text = anno.text,
                    borderColor = anno.colorArgb.toInt(),
                    textPaint = annoTextPaint,
                    highlighted = false
                )
            }

            // 5. Floating Precision Magnifier Loupe while dragging any control point!
            val activeNorm = draggingPointNorm
            val activeScreen = draggingScreenPos
            if (activeNorm != null && activeScreen != null) {
                val activeDegreesText = draggingMeasurementId?.let { id ->
                    measurements.find { it.id == id }?.let { m ->
                        val g = AngleGeometry.compute(m, imgW, imgH)
                        g.angles.joinToString(" | ") { AngleGeometry.formatDegrees(it.displayDegrees) }
                    }
                }
                drawMagnifierLoupe(
                    imageBitmap = imageBitmap,
                    imgW = imgW,
                    imgH = imgH,
                    focusNorm = activeNorm,
                    fingerScreenPos = activeScreen,
                    liveReadout = activeDegreesText
                )
            }
        }
    }
}

private fun DrawScope.drawAlignmentGrid(origin: Offset, rectSize: Size) {
    val gridColor = Color(0x5538BDF8)
    val fineColor = Color(0x28CBD5E1)
    val cols = 6
    val rows = 8
    for (i in 1 until cols) {
        val x = origin.x + rectSize.width * (i.toFloat() / cols)
        drawLine(
            color = if (i == cols / 2) gridColor else fineColor,
            start = Offset(x, origin.y),
            end = Offset(x, origin.y + rectSize.height),
            strokeWidth = if (i == cols / 2) 1.5.dp.toPx() else 1.dp.toPx()
        )
    }
    for (j in 1 until rows) {
        val y = origin.y + rectSize.height * (j.toFloat() / rows)
        drawLine(
            color = if (j == rows / 2) gridColor else fineColor,
            start = Offset(origin.x, y),
            end = Offset(origin.x + rectSize.width, y),
            strokeWidth = if (j == rows / 2) 1.5.dp.toPx() else 1.dp.toPx()
        )
    }
}

private fun DrawScope.drawPlumbLineOverlay(origin: Offset, rectSize: Size) {
    val cx = origin.x + rectSize.width / 2f
    val cy = origin.y + rectSize.height / 2f
    val dash = PathEffect.dashPathEffect(floatArrayOf(16f, 10f), 0f)
    // Vertical plumb line (posture gravity axis)
    drawLine(
        color = Color(0xBB38BDF8),
        start = Offset(cx, origin.y),
        end = Offset(cx, origin.y + rectSize.height),
        strokeWidth = 1.6.dp.toPx(),
        pathEffect = dash
    )
    // Horizontal level axis
    drawLine(
        color = Color(0xBBF59E0B),
        start = Offset(origin.x, cy),
        end = Offset(origin.x + rectSize.width, cy),
        strokeWidth = 1.6.dp.toPx(),
        pathEffect = dash
    )
}

private fun DrawScope.drawPillBadge(
    center: Offset,
    text: String,
    borderColor: Int,
    textPaint: Paint,
    highlighted: Boolean
) {
    drawIntoCanvas { canvas ->
        val tw = textPaint.measureText(text)
        val fm = textPaint.fontMetrics
        val th = fm.descent - fm.ascent
        val padX = 9.dp.toPx()
        val padY = 4.5.dp.toPx()
        val rect = RectF(
            center.x - tw / 2f - padX,
            center.y - th / 2f - padY,
            center.x + tw / 2f + padX,
            center.y + th / 2f + padY
        )
        val radius = rect.height() / 2f
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (highlighted) android.graphics.Color.argb(240, 11, 18, 32)
            else android.graphics.Color.argb(215, 15, 23, 42)
            style = Paint.Style.FILL
        }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = borderColor
            strokeWidth = if (highlighted) 2.2.dp.toPx() else 1.4.dp.toPx()
            style = Paint.Style.STROKE
        }
        canvas.nativeCanvas.drawRoundRect(rect, radius, radius, bgPaint)
        canvas.nativeCanvas.drawRoundRect(rect, radius, radius, strokePaint)
        canvas.nativeCanvas.drawText(
            text,
            center.x - tw / 2f,
            center.y - (fm.ascent + fm.descent) / 2f,
            textPaint
        )
    }
}

private fun DrawScope.drawMagnifierLoupe(
    imageBitmap: ImageBitmap,
    imgW: Float,
    imgH: Float,
    focusNorm: NormalizedPoint,
    fingerScreenPos: Offset,
    liveReadout: String?
) {
    val loupeRadius = 58.dp.toPx()
    val margin = 16.dp.toPx()
    // Place loupe in top-right if finger is on left half, else top-left so thumb never covers it
    val placeRight = fingerScreenPos.x < size.width / 2f
    val loupeCenter = Offset(
        x = if (placeRight) size.width - margin - loupeRadius else margin + loupeRadius,
        y = margin + loupeRadius + 8.dp.toPx()
    )

    // Crop source pixels around focusNorm (2.5x zoom)
    val cropSpan = (min(imgW, imgH) * 0.14f).roundToInt().coerceIn(60, 320)
    val centerPxX = (focusNorm.x * imgW).roundToInt()
    val centerPxY = (focusNorm.y * imgH).roundToInt()
    val srcLeft = (centerPxX - cropSpan / 2).coerceIn(0, (imgW.toInt() - cropSpan).coerceAtLeast(0))
    val srcTop = (centerPxY - cropSpan / 2).coerceIn(0, (imgH.toInt() - cropSpan).coerceAtLeast(0))
    val srcW = min(cropSpan, imgW.toInt() - srcLeft).coerceAtLeast(1)
    val srcH = min(cropSpan, imgH.toInt() - srcTop).coerceAtLeast(1)

    // Soft shadow backdrop
    drawCircle(
        color = Color(0xAA000000),
        radius = loupeRadius + 4.dp.toPx(),
        center = loupeCenter
    )

    val clipCircle = Path().apply {
        addOval(
            androidx.compose.ui.geometry.Rect(
                left = loupeCenter.x - loupeRadius,
                top = loupeCenter.y - loupeRadius,
                right = loupeCenter.x + loupeRadius,
                bottom = loupeCenter.y + loupeRadius
            )
        )
    }

    clipPath(clipCircle) {
        drawRect(
            color = Color(0xFF0A0F1A),
            topLeft = Offset(loupeCenter.x - loupeRadius, loupeCenter.y - loupeRadius),
            size = Size(loupeRadius * 2f, loupeRadius * 2f)
        )
        drawImage(
            image = imageBitmap,
            srcOffset = IntOffset(srcLeft, srcTop),
            srcSize = IntSize(srcW, srcH),
            dstOffset = IntOffset(
                (loupeCenter.x - loupeRadius).roundToInt(),
                (loupeCenter.y - loupeRadius).roundToInt()
            ),
            dstSize = IntSize((loupeRadius * 2f).roundToInt(), (loupeRadius * 2f).roundToInt())
        )

        // Precision crosshair reticle aligned to actual focus within cropped window
        val relX = ((centerPxX - srcLeft).toFloat() / srcW.toFloat()).coerceIn(0f, 1f)
        val relY = ((centerPxY - srcTop).toFloat() / srcH.toFloat()).coerceIn(0f, 1f)
        val retX = (loupeCenter.x - loupeRadius) + relX * loupeRadius * 2f
        val retY = (loupeCenter.y - loupeRadius) + relY * loupeRadius * 2f

        val crossColor = Color(0xEE38BDF8)
        drawLine(
            color = crossColor,
            start = Offset(loupeCenter.x - loupeRadius, retY),
            end = Offset(loupeCenter.x + loupeRadius, retY),
            strokeWidth = 1.2.dp.toPx()
        )
        drawLine(
            color = crossColor,
            start = Offset(retX, loupeCenter.y - loupeRadius),
            end = Offset(retX, loupeCenter.y + loupeRadius),
            strokeWidth = 1.2.dp.toPx()
        )
        drawCircle(
            color = Color(0xFFF59E0B),
            radius = 4.dp.toPx(),
            center = Offset(retX, retY),
            style = Stroke(width = 1.8.dp.toPx())
        )
    }

    // Loupe bezel ring
    drawCircle(
        color = Color(0xFF38BDF8),
        radius = loupeRadius,
        center = loupeCenter,
        style = Stroke(width = 2.8.dp.toPx())
    )

    // Live 0.01 deg readout pill right below loupe
    if (!liveReadout.isNullOrBlank()) {
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 11.5.dp.toPx()
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        drawPillBadge(
            center = Offset(loupeCenter.x, loupeCenter.y + loupeRadius + 16.dp.toPx()),
            text = liveReadout,
            borderColor = android.graphics.Color.parseColor("#38BDF8"),
            textPaint = textPaint,
            highlighted = true
        )
    }
}
