package com.angulus.goniometer.model

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class MeasurementMode(
    val code: String,
    val title: String,
    val subtitle: String,
    val pointCount: Int
) {
    V(
        code = "V",
        title = "Mode V (1 Sudut)",
        subtitle = "3 titik — cocok untuk ROM sendi tunggal (lutut, siku, bahu)",
        pointCount = 3
    ),
    W(
        code = "W",
        title = "Mode W (3 Sudut)",
        subtitle = "5 titik berangkai — rantai multi-sendi & kurva tulang belakang",
        pointCount = 5
    ),
    X(
        code = "X",
        title = "Mode X (Silang)",
        subtitle = "2 garis berpotongan — sudut Cobb, fraktur & hallux valgus",
        pointCount = 4
    ),
    N(
        code = "N",
        title = "Mode N (2 Sudut)",
        subtitle = "4 titik zigzag — keselarasan postur & segmen berlawanan",
        pointCount = 4
    )
}

@Serializable
enum class MediaSourceType {
    CAMERA,
    GALLERY_IMAGE,
    VIDEO_FRAME,
    SAMPLE_CANVAS
}

@Serializable
data class NormalizedPoint(
    val x: Float,
    val y: Float
) {
    fun clamped(): NormalizedPoint = NormalizedPoint(
        x = x.coerceIn(0f, 1f),
        y = y.coerceIn(0f, 1f)
    )
}

@Serializable
data class AngleMeasurement(
    val id: String = UUID.randomUUID().toString(),
    val mode: MeasurementMode,
    val points: List<NormalizedPoint>,
    val colorArgb: Long = 0xFF38BDF8L,
    val label: String = "",
    val showSupplement: Boolean = false,
    val showReflex: Boolean = false
)

@Serializable
data class TextAnnotation(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val position: NormalizedPoint,
    val colorArgb: Long = 0xFFF59E0BL
)

@Serializable
data class MeasurementSession(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val patientName: String = "",
    val category: String = "Umum",
    val notes: String = "",
    val imageFileName: String,
    val imageWidth: Int,
    val imageHeight: Int,
    val sourceType: MediaSourceType = MediaSourceType.GALLERY_IMAGE,
    val videoTimestampMs: Long? = null,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
    val measurements: List<AngleMeasurement> = emptyList(),
    val annotations: List<TextAnnotation> = emptyList()
)

object ClinicalCategories {
    val all: List<String> = listOf(
        "Umum",
        "Lutut",
        "Bahu",
        "Siku",
        "Pergelangan",
        "Panggul",
        "Postur",
        "Podiatri",
        "Olahraga"
    )
}
