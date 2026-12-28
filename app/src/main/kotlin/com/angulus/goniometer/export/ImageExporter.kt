package com.angulus.goniometer.export

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.angulus.goniometer.geometry.AngleGeometry
import com.angulus.goniometer.model.MeasurementSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

object ImageExporter {

    fun renderAnnotatedBitmap(
        sourceBitmap: Bitmap,
        session: MeasurementSession,
        includeFooter: Boolean = true
    ): Bitmap {
        val imgW = sourceBitmap.width
        val imgH = sourceBitmap.height
        val baseUnit = min(imgW, imgH).toFloat().coerceAtLeast(360f)

        val summaryLines = AngleGeometry.summarizeAngles(session.measurements, imgW, imgH)
        val hasNotes = session.notes.isNotBlank()
        val footerHeight = if (includeFooter) {
            val baseFooter = (baseUnit * 0.16f).toInt().coerceIn(130, 280)
            val extraForNotes = if (hasNotes) (baseUnit * 0.06f).toInt().coerceIn(48, 100) else 0
            baseFooter + extraForNotes
        } else 0

        val outBitmap = Bitmap.createBitmap(imgW, imgH + footerHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(outBitmap)
        canvas.drawBitmap(sourceBitmap, 0f, 0f, null)

        val strokeW = (baseUnit * 0.0055f).coerceIn(3f, 12f)
        val pointRadius = (baseUnit * 0.015f).coerceIn(9f, 28f)
        val arcRadius = (baseUnit * 0.085f).coerceIn(44f, 160f)
        val badgeTextSize = (baseUnit * 0.032f).coerceIn(22f, 56f)

        // Draw measurements
        session.measurements.forEach { m ->
            val geom = AngleGeometry.compute(m, imgW.toFloat(), imgH.toFloat())
            val colorInt = m.colorArgb.toInt()
            val fillSectorColor = Color.argb(
                64,
                Color.red(colorInt),
                Color.green(colorInt),
                Color.blue(colorInt)
            )

            // Shadow line for contrast on bright photos
            val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(150, 0, 0, 0)
                strokeWidth = strokeW + 4f
                strokeCap = Paint.Cap.ROUND
                style = Paint.Style.STROKE
            }
            val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = colorInt
                strokeWidth = strokeW
                strokeCap = Paint.Cap.ROUND
                style = Paint.Style.STROKE
            }
            val dashedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(200, Color.red(colorInt), Color.green(colorInt), Color.blue(colorInt))
                strokeWidth = strokeW * 0.75f
                style = Paint.Style.STROKE
                pathEffect = DashPathEffect(floatArrayOf(strokeW * 3f, strokeW * 2.2f), 0f)
            }
            val sectorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = fillSectorColor
                style = Paint.Style.FILL
            }
            val arcStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = colorInt
                strokeWidth = strokeW * 0.85f
                style = Paint.Style.STROKE
            }

            // Extension lines for X mode
            geom.angles.forEach { angle ->
                angle.extensionSegments.forEach { (p1, p2) ->
                    canvas.drawLine(p1.x, p1.y, p2.x, p2.y, dashedPaint)
                }
            }

            // Angle arcs & sectors
            geom.angles.forEach { angle ->
                if (!angle.isParallelFallback) {
                    val oval = RectF(
                        angle.vertexPx.x - arcRadius,
                        angle.vertexPx.y - arcRadius,
                        angle.vertexPx.x + arcRadius,
                        angle.vertexPx.y + arcRadius
                    )
                    canvas.drawArc(oval, angle.startAngleDeg, angle.sweepAngleDeg, true, sectorPaint)
                    canvas.drawArc(oval, angle.startAngleDeg, angle.sweepAngleDeg, false, arcStrokePaint)
                }
            }

            // Segments
            geom.segments.forEach { seg ->
                canvas.drawLine(seg.start.x, seg.start.y, seg.end.x, seg.end.y, shadowPaint)
                canvas.drawLine(seg.start.x, seg.start.y, seg.end.x, seg.end.y, linePaint)
            }

            // Control points
            val ptFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = colorInt
                style = Paint.Style.FILL
            }
            val ptStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                strokeWidth = (strokeW * 0.65f).coerceAtLeast(2.5f)
                style = Paint.Style.STROKE
            }
            geom.pointsPx.forEach { pt ->
                canvas.drawCircle(pt.x, pt.y, pointRadius, ptFill)
                canvas.drawCircle(pt.x, pt.y, pointRadius, ptStroke)
            }

            // Angle degree pill badges
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = badgeTextSize
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            }
            val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(220, 15, 23, 42)
                style = Paint.Style.FILL
            }
            val badgeBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = colorInt
                strokeWidth = max(2.5f, strokeW * 0.6f)
                style = Paint.Style.STROKE
            }

            geom.angles.forEach { angle ->
                val text = AngleGeometry.formatDegrees(angle.displayDegrees)
                val textW = textPaint.measureText(text)
                val padX = badgeTextSize * 0.55f
                val padY = badgeTextSize * 0.35f
                val halfPillW = textW / 2f + padX
                val midRad = Math.toRadians((angle.startAngleDeg + angle.sweepAngleDeg * 0.5f).toDouble())
                val offsetDist = if (angle.isParallelFallback) 0f else arcRadius + halfPillW * 0.72f + pointRadius
                val cx = (angle.vertexPx.x + cos(midRad).toFloat() * offsetDist)
                    .coerceIn(halfPillW + 12f, imgW - halfPillW - 12f)
                val cy = (angle.vertexPx.y + sin(midRad).toFloat() * offsetDist)
                    .coerceIn(badgeTextSize * 1.4f, imgH - badgeTextSize * 1.4f)

                val fm = textPaint.fontMetrics
                val textH = fm.descent - fm.ascent

                val pill = RectF(
                    cx - halfPillW,
                    cy - textH / 2f - padY,
                    cx + halfPillW,
                    cy + textH / 2f + padY
                )
                val corner = pill.height() / 2f
                canvas.drawRoundRect(pill, corner, corner, badgeBgPaint)
                canvas.drawRoundRect(pill, corner, corner, badgeBorderPaint)
                canvas.drawText(
                    text,
                    cx - textW / 2f,
                    cy - (fm.ascent + fm.descent) / 2f,
                    textPaint
                )
            }
        }

        // Draw text annotations
        val annoTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = (baseUnit * 0.028f).coerceIn(20f, 48f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val annoBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(220, 15, 23, 42)
            style = Paint.Style.FILL
        }
        session.annotations.forEach { anno ->
            val px = anno.position.x * imgW
            val py = anno.position.y * imgH
            val tw = annoTextPaint.measureText(anno.text)
            val fm = annoTextPaint.fontMetrics
            val th = fm.descent - fm.ascent
            val padX = annoTextPaint.textSize * 0.55f
            val padY = annoTextPaint.textSize * 0.35f

            val rect = RectF(
                (px - tw / 2f - padX).coerceAtLeast(8f),
                (py - th / 2f - padY).coerceAtLeast(8f),
                (px + tw / 2f + padX).coerceAtMost(imgW - 8f),
                (py + th / 2f + padY).coerceAtMost(imgH - 8f)
            )
            val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = anno.colorArgb.toInt()
                strokeWidth = max(2.5f, strokeW * 0.55f)
                style = Paint.Style.STROKE
            }
            canvas.drawRoundRect(rect, 14f, 14f, annoBgPaint)
            canvas.drawRoundRect(rect, 14f, 14f, border)
            canvas.drawText(
                anno.text,
                rect.centerX() - tw / 2f,
                rect.centerY() - (fm.ascent + fm.descent) / 2f,
                annoTextPaint
            )
        }

        // Clinical report footer
        if (includeFooter && footerHeight > 0) {
            val footerBg = Paint().apply { color = Color.parseColor("#0B1220") }
            canvas.drawRect(0f, imgH.toFloat(), imgW.toFloat(), (imgH + footerHeight).toFloat(), footerBg)

            val accentBar = Paint().apply { color = Color.parseColor("#38BDF8") }
            canvas.drawRect(0f, imgH.toFloat(), imgW.toFloat(), imgH + max(4f, strokeW * 0.7f), accentBar)

            val pad = (baseUnit * 0.032f).coerceIn(24f, 52f)
            val titleSize = (baseUnit * 0.032f).coerceIn(22f, 48f)
            val subSize = (baseUnit * 0.023f).coerceIn(16f, 34f)

            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = titleSize
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#94A3B8")
                textSize = subSize
            }
            val summaryPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#38BDF8")
                textSize = subSize * 1.05f
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            }

            val dateStr = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault())
                .format(Date(session.updatedAtEpochMs))
            val headerLine = buildString {
                append(session.title)
                if (session.patientName.isNotBlank()) append(" • ${session.patientName}")
            }

            var cursorY = imgH + pad + titleSize
            canvas.drawText(headerLine, pad, cursorY, titlePaint)

            val brandText = "ANGULUS"
            val brandW = summaryPaint.measureText(brandText)
            canvas.drawText(brandText, imgW - pad - brandW, cursorY, summaryPaint)

            cursorY += subSize * 1.45f
            canvas.drawText("${session.category} • $dateStr", pad, cursorY, metaPaint)

            if (summaryLines.isNotEmpty()) {
                cursorY += subSize * 1.5f
                canvas.drawText(summaryLines.joinToString("   |   "), pad, cursorY, summaryPaint)
            }

            if (hasNotes) {
                cursorY += subSize * 1.45f
                val oneLineNotes = session.notes.replace('\n', ' ').take(120)
                canvas.drawText("Catatan: $oneLineNotes", pad, cursorY, metaPaint)
            }
        }

        return outBitmap
    }

    suspend fun saveToGallery(
        context: Context,
        session: MeasurementSession,
        sourceBitmap: Bitmap,
        includeFooter: Boolean = true
    ): Uri? = withContext(Dispatchers.IO) {
        val rendered = renderAnnotatedBitmap(sourceBitmap, session, includeFooter)
        try {
            val safeName = session.title.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(32)
            val fileName = "Angulus_${safeName}_${System.currentTimeMillis()}.png"

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Angulus")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return@withContext null
                resolver.openOutputStream(uri)?.use { out ->
                    rendered.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                uri
            } else {
                @Suppress("DEPRECATION")
                val picturesDir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                    "Angulus"
                ).apply { mkdirs() }
                val outFile = File(picturesDir, fileName)
                FileOutputStream(outFile).use { out ->
                    rendered.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                Uri.fromFile(outFile)
            }
        } finally {
            rendered.recycle()
        }
    }

    suspend fun createShareIntent(
        context: Context,
        session: MeasurementSession,
        sourceBitmap: Bitmap,
        includeFooter: Boolean = true
    ): Intent? = withContext(Dispatchers.IO) {
        val rendered = renderAnnotatedBitmap(sourceBitmap, session, includeFooter)
        try {
            val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val outFile = File(exportsDir, "angulus_share_${System.currentTimeMillis()}.png")
            FileOutputStream(outFile).use { out ->
                rendered.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                outFile
            )
            val angleSummary = AngleGeometry.summarizeAngles(
                session.measurements,
                sourceBitmap.width,
                sourceBitmap.height
            ).joinToString("\n")
            val shareText = buildString {
                appendLine("Hasil Pengukuran Angulus — ${session.title}")
                if (session.patientName.isNotBlank()) appendLine("Pasien: ${session.patientName}")
                if (angleSummary.isNotBlank()) appendLine(angleSummary)
                if (session.notes.isNotBlank()) appendLine("Catatan: ${session.notes}")
            }.trim()

            Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TEXT, shareText)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } finally {
            rendered.recycle()
        }
    }
}
