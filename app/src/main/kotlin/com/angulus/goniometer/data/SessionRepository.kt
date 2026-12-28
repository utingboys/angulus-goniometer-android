package com.angulus.goniometer.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import com.angulus.goniometer.geometry.AngleGeometry
import com.angulus.goniometer.model.MeasurementMode
import com.angulus.goniometer.model.MeasurementSession
import com.angulus.goniometer.model.MediaSourceType
import com.angulus.goniometer.ui.theme.MeasurementPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.max
import kotlin.math.min

class SessionRepository(private val context: Context) {

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val sessionsRoot: File
        get() = File(context.filesDir, "sessions").apply { mkdirs() }

    private fun sessionDir(sessionId: String): File =
        File(sessionsRoot, sessionId).apply { mkdirs() }

    suspend fun loadAllSessions(): List<MeasurementSession> = withContext(Dispatchers.IO) {
        val dirs = sessionsRoot.listFiles { f -> f.isDirectory } ?: return@withContext emptyList()
        dirs.mapNotNull { dir ->
            val metaFile = File(dir, META_FILE_NAME)
            if (!metaFile.exists()) return@mapNotNull null
            runCatching {
                json.decodeFromString<MeasurementSession>(metaFile.readText())
            }.getOrNull()
        }.sortedByDescending { it.updatedAtEpochMs }
    }

    suspend fun loadSession(sessionId: String): MeasurementSession? = withContext(Dispatchers.IO) {
        val metaFile = File(File(sessionsRoot, sessionId), META_FILE_NAME)
        if (!metaFile.exists()) return@withContext null
        runCatching {
            json.decodeFromString<MeasurementSession>(metaFile.readText())
        }.getOrNull()
    }

    suspend fun saveSession(session: MeasurementSession): MeasurementSession = withContext(Dispatchers.IO) {
        val updated = session.copy(updatedAtEpochMs = System.currentTimeMillis())
        val dir = sessionDir(updated.id)
        val metaFile = File(dir, META_FILE_NAME)
        metaFile.writeText(json.encodeToString(updated))
        updated
    }

    suspend fun deleteSession(sessionId: String) = withContext(Dispatchers.IO) {
        File(sessionsRoot, sessionId).deleteRecursively()
    }

    suspend fun duplicateSession(original: MeasurementSession): MeasurementSession = withContext(Dispatchers.IO) {
        val newId = UUID.randomUUID().toString()
        val srcDir = File(sessionsRoot, original.id)
        val dstDir = sessionDir(newId)
        val srcImg = File(srcDir, original.imageFileName)
        val srcThumb = File(srcDir, THUMB_FILE_NAME)
        if (srcImg.exists()) srcImg.copyTo(File(dstDir, original.imageFileName), overwrite = true)
        if (srcThumb.exists()) srcThumb.copyTo(File(dstDir, THUMB_FILE_NAME), overwrite = true)

        val now = System.currentTimeMillis()
        val copy = original.copy(
            id = newId,
            title = "${original.title} (Salinan)",
            createdAtEpochMs = now,
            updatedAtEpochMs = now
        )
        saveSession(copy)
    }

    suspend fun createSessionFromUri(
        uri: Uri,
        sourceType: MediaSourceType
    ): MeasurementSession = withContext(Dispatchers.IO) {
        val bitmap = decodeNormalizedBitmap(uri)
            ?: throw IllegalStateException("Gagal membaca gambar dari perangkat.")
        try {
            val timestamp = SimpleDateFormat("dd MMM HH:mm", Locale.getDefault()).format(Date())
            val prefix = when (sourceType) {
                MediaSourceType.CAMERA -> "Foto Kamera"
                MediaSourceType.GALLERY_IMAGE -> "Pengukuran"
                MediaSourceType.VIDEO_FRAME -> "Frame Video"
                MediaSourceType.SAMPLE_CANVAS -> "Kanvas Kalibrasi"
            }
            createSessionFromBitmapInternal(
                bitmap = bitmap,
                sourceType = sourceType,
                videoTimestampMs = null,
                defaultTitle = "$prefix $timestamp"
            )
        } finally {
            bitmap.recycle()
        }
    }

    suspend fun createSessionFromBitmap(
        bitmap: Bitmap,
        sourceType: MediaSourceType,
        videoTimestampMs: Long? = null,
        defaultTitle: String? = null
    ): MeasurementSession = withContext(Dispatchers.IO) {
        val scaled = scaleDownIfNeeded(bitmap, MAX_IMAGE_DIM)
        try {
            val timestamp = SimpleDateFormat("dd MMM HH:mm", Locale.getDefault()).format(Date())
            val title = defaultTitle ?: when (sourceType) {
                MediaSourceType.VIDEO_FRAME -> "Frame Video $timestamp"
                MediaSourceType.CAMERA -> "Foto Kamera $timestamp"
                MediaSourceType.SAMPLE_CANVAS -> "Contoh Kalibrasi ROM"
                MediaSourceType.GALLERY_IMAGE -> "Pengukuran $timestamp"
            }
            createSessionFromBitmapInternal(scaled, sourceType, videoTimestampMs, title)
        } finally {
            if (scaled !== bitmap) scaled.recycle()
        }
    }

    /**
     * Generates a clean biomechanical reference diagram (silhouette + calibration protractor grid)
     * so users can test V / W / X / N measurement precision right away without external media.
     */
    suspend fun createSampleSession(): MeasurementSession = withContext(Dispatchers.IO) {
        val w = 1200
        val h = 1600
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)

        // Dark clinical blueprint background
        c.drawColor(Color.parseColor("#0F172A"))

        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E293B")
            strokeWidth = 2f
        }
        val majorGridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#293952")
            strokeWidth = 3f
        }
        for (x in 0..w step 50) {
            c.drawLine(x.toFloat(), 0f, x.toFloat(), h.toFloat(), if (x % 200 == 0) majorGridPaint else gridPaint)
        }
        for (y in 0..h step 50) {
            c.drawLine(0f, y.toFloat(), w.toFloat(), y.toFloat(), if (y % 200 == 0) majorGridPaint else gridPaint)
        }

        // Draw stylized clinical leg/knee flexion anatomical schematic
        val bonePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            strokeWidth = 24f
            strokeCap = Paint.Cap.ROUND
            style = Paint.Style.STROKE
        }
        val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#334155")
            strokeWidth = 74f
            strokeCap = Paint.Cap.ROUND
            style = Paint.Style.STROKE
        }
        val jointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#38BDF8")
            style = Paint.Style.FILL
        }
        val jointRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            style = Paint.Style.STROKE
            strokeWidth = 6f
        }

        val hipX = 340f; val hipY = 440f
        val kneeX = 760f; val kneeY = 760f
        val ankleX = 480f; val ankleY = 1240f
        val toeX = 650f; val toeY = 1310f

        // Soft tissue silhouette
        c.drawLine(hipX, hipY, kneeX, kneeY, outlinePaint)
        c.drawLine(kneeX, kneeY, ankleX, ankleY, outlinePaint)
        c.drawLine(ankleX, ankleY, toeX, toeY, outlinePaint)

        // Bone axes
        c.drawLine(hipX, hipY, kneeX, kneeY, bonePaint)
        c.drawLine(kneeX, kneeY, ankleX, ankleY, bonePaint)
        c.drawLine(ankleX, ankleY, toeX, toeY, bonePaint)

        // Anatomical landmark dots
        listOf(hipX to hipY, kneeX to kneeY, ankleX to ankleY, toeX to toeY).forEach { (x, y) ->
            c.drawCircle(x, y, 22f, jointPaint)
            c.drawCircle(x, y, 22f, jointRingPaint)
        }

        // Calibration arc & labels
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#94A3B8")
            textSize = 34f
        }
        c.drawText("ANGULUS — KANVAS LATIHAN ROM LUTUT", 80f, 110f, labelPaint)
        labelPaint.textSize = 26f
        c.drawText("Geser titik A, B, C ke penanda sendi (Hip • Knee • Ankle)", 80f, 158f, labelPaint)
        c.drawText("Hip (Trokanter)", hipX - 80f, hipY - 56f, labelPaint)
        c.drawText("Knee (Kondilus)", kneeX + 44f, kneeY + 10f, labelPaint)
        c.drawText("Ankle (Maleolus)", ankleX - 240f, ankleY + 14f, labelPaint)

        // Calibration target corner box
        val refBoxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#475569")
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        c.drawRect(RectF(80f, 1420f, 1120f, 1520f), refBoxPaint)
        c.drawText("Referensi Kalibrasi: Sudut siku-siku kotak = 90.00°", 110f, 1480f, labelPaint)

        try {
            val base = createSessionFromBitmapInternal(
                bitmap = bmp,
                sourceType = MediaSourceType.SAMPLE_CANVAS,
                videoTimestampMs = null,
                defaultTitle = "Latihan ROM Lutut"
            )
            val starter = AngleGeometry.createDefaultMeasurement(
                mode = MeasurementMode.V,
                colorArgb = MeasurementPalette.Cyan,
                existingCount = 0
            ).copy(
                label = "Fleksi Lutut",
                points = listOf(
                    com.angulus.goniometer.model.NormalizedPoint(hipX / w, hipY / h),
                    com.angulus.goniometer.model.NormalizedPoint(kneeX / w, kneeY / h),
                    com.angulus.goniometer.model.NormalizedPoint(ankleX / w, ankleY / h)
                )
            )
            saveSession(
                base.copy(
                    category = "Lutut",
                    patientName = "Demo Pasien",
                    notes = "Contoh pengukuran ROM lutut. Coba geser titik atau tambah mode W, X, N.",
                    measurements = listOf(starter)
                )
            )
        } finally {
            bmp.recycle()
        }
    }

    private fun createSessionFromBitmapInternal(
        bitmap: Bitmap,
        sourceType: MediaSourceType,
        videoTimestampMs: Long?,
        defaultTitle: String
    ): MeasurementSession {
        val id = UUID.randomUUID().toString()
        val dir = sessionDir(id)
        val imageFile = File(dir, IMAGE_FILE_NAME)
        FileOutputStream(imageFile).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 94, out)
        }

        val thumb = scaleDownIfNeeded(bitmap, THUMB_MAX_DIM)
        try {
            FileOutputStream(File(dir, THUMB_FILE_NAME)).use { out ->
                thumb.compress(Bitmap.CompressFormat.JPEG, 82, out)
            }
        } finally {
            if (thumb !== bitmap) thumb.recycle()
        }

        val initialMeasurement = AngleGeometry.createDefaultMeasurement(
            mode = MeasurementMode.V,
            colorArgb = MeasurementPalette.Cyan,
            existingCount = 0
        )

        val now = System.currentTimeMillis()
        val session = MeasurementSession(
            id = id,
            title = defaultTitle,
            imageFileName = IMAGE_FILE_NAME,
            imageWidth = bitmap.width,
            imageHeight = bitmap.height,
            sourceType = sourceType,
            videoTimestampMs = videoTimestampMs,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
            measurements = listOf(initialMeasurement)
        )
        File(dir, META_FILE_NAME).writeText(json.encodeToString(session))
        return session
    }

    suspend fun loadImageBitmap(session: MeasurementSession): Bitmap? = withContext(Dispatchers.IO) {
        val file = File(File(sessionsRoot, session.id), session.imageFileName)
        if (!file.exists()) return@withContext null
        BitmapFactory.decodeFile(file.absolutePath)
    }

    suspend fun loadThumbnailBitmap(session: MeasurementSession): Bitmap? = withContext(Dispatchers.IO) {
        val dir = File(sessionsRoot, session.id)
        val thumb = File(dir, THUMB_FILE_NAME)
        val target = if (thumb.exists()) thumb else File(dir, session.imageFileName)
        if (!target.exists()) return@withContext null
        BitmapFactory.decodeFile(target.absolutePath)
    }

    fun createCameraTempUri(): Pair<Uri, File> {
        val cacheDir = File(context.cacheDir, "camera").apply { mkdirs() }
        val file = File(cacheDir, "capture_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        return uri to file
    }

    private fun decodeNormalizedBitmap(uri: Uri): Bitmap? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        }
        val rawW = boundsOpts.outWidth
        val rawH = boundsOpts.outHeight
        if (rawW <= 0 || rawH <= 0) return null

        var sampleSize = 1
        while (max(rawW / sampleSize, rawH / sampleSize) > MAX_IMAGE_DIM * 2) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: return null

        val orientation = context.contentResolver.openInputStream(uri)?.use { stream ->
            runCatching {
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        } ?: ExifInterface.ORIENTATION_NORMAL

        val rotated = applyExifOrientation(decoded, orientation)
        val finalBmp = scaleDownIfNeeded(rotated, MAX_IMAGE_DIM)
        if (finalBmp !== rotated) rotated.recycle()
        return finalBmp
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.preScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.preScale(-1f, 1f)
            }
            else -> return bitmap
        }
        val transformed = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (transformed !== bitmap) bitmap.recycle()
        return transformed
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
        val largest = max(bitmap.width, bitmap.height)
        if (largest <= maxDim) return bitmap
        val ratio = maxDim.toFloat() / largest.toFloat()
        val newW = max(1, (bitmap.width * ratio).toInt())
        val newH = max(1, (bitmap.height * ratio).toInt())
        return Bitmap.createScaledBitmap(bitmap, newW, newH, true)
    }

    companion object {
        private const val IMAGE_FILE_NAME = "image.jpg"
        private const val THUMB_FILE_NAME = "thumb.jpg"
        private const val META_FILE_NAME = "session.json"
        private const val MAX_IMAGE_DIM = 2200
        private const val THUMB_MAX_DIM = 480
    }
}
