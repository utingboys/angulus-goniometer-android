package com.angulus.goniometer.ui.measure

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.angulus.goniometer.data.SessionRepository
import com.angulus.goniometer.export.ImageExporter
import com.angulus.goniometer.geometry.AngleGeometry
import com.angulus.goniometer.model.AngleMeasurement
import com.angulus.goniometer.model.ClinicalCategories
import com.angulus.goniometer.model.MeasurementMode
import com.angulus.goniometer.model.MeasurementSession
import com.angulus.goniometer.model.NormalizedPoint
import com.angulus.goniometer.model.TextAnnotation
import com.angulus.goniometer.ui.theme.MeasurementPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

private data class CanvasSnapshot(
    val measurements: List<AngleMeasurement>,
    val annotations: List<TextAnnotation>
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MeasureScreen(
    sessionId: String,
    repository: SessionRepository,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var session by remember { mutableStateOf<MeasurementSession?>(null) }
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }

    var selectedPoint by remember { mutableStateOf<PointSelection?>(null) }
    var selectedMeasurementId by remember { mutableStateOf<String?>(null) }
    var gridOverlayMode by remember { mutableStateOf(GridOverlayMode.NONE) }
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }

    val undoStack = remember { mutableStateListOf<CanvasSnapshot>() }
    val redoStack = remember { mutableStateListOf<CanvasSnapshot>() }

    var showNotesSheet by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }
    var includeExportFooter by remember { mutableStateOf(true) }
    var isExporting by remember { mutableStateOf(false) }

    var editingAnnotation by remember { mutableStateOf<TextAnnotation?>(null) }
    var isCreatingNewAnnotation by remember { mutableStateOf(false) }
    var renamingMeasurement by remember { mutableStateOf<AngleMeasurement?>(null) }

    LaunchedEffect(sessionId) {
        isLoading = true
        loadError = null
        val loaded = repository.loadSession(sessionId)
        if (loaded == null) {
            loadError = "Sesi pengukuran tidak ditemukan."
            isLoading = false
            return@LaunchedEffect
        }
        val bmp = repository.loadImageBitmap(loaded)
        if (bmp == null) {
            loadError = "Gambar untuk sesi ini gagal dimuat."
            isLoading = false
            return@LaunchedEffect
        }
        session = loaded
        bitmap = bmp
        selectedMeasurementId = loaded.measurements.firstOrNull()?.id
        selectedPoint = loaded.measurements.firstOrNull()?.let { PointSelection(it.id, 1.coerceAtMost(it.points.lastIndex)) }
        isLoading = false
    }

    // Auto-save whenever session changes (debounced)
    LaunchedEffect(session) {
        val current = session ?: return@LaunchedEffect
        delay(350)
        repository.saveSession(current)
    }

    DisposableEffect(Unit) {
        onDispose {
            bitmap?.recycle()
        }
    }

    fun pushUndoSnapshot() {
        val current = session ?: return
        undoStack.add(CanvasSnapshot(current.measurements, current.annotations))
        if (undoStack.size > 40) undoStack.removeAt(0)
        redoStack.clear()
    }

    fun updateSession(recordUndo: Boolean = true, transform: (MeasurementSession) -> MeasurementSession) {
        val current = session ?: return
        if (recordUndo) pushUndoSnapshot()
        session = transform(current)
    }

    fun performUndo() {
        val current = session ?: return
        if (undoStack.isEmpty()) return
        redoStack.add(CanvasSnapshot(current.measurements, current.annotations))
        val prev = undoStack.removeAt(undoStack.lastIndex)
        session = current.copy(measurements = prev.measurements, annotations = prev.annotations)
    }

    fun performRedo() {
        val current = session ?: return
        if (redoStack.isEmpty()) return
        undoStack.add(CanvasSnapshot(current.measurements, current.annotations))
        val next = redoStack.removeAt(redoStack.lastIndex)
        session = current.copy(measurements = next.measurements, annotations = next.annotations)
    }

    fun addMeasurement(mode: MeasurementMode) {
        val current = session ?: return
        val nextColor = MeasurementPalette.all[current.measurements.size % MeasurementPalette.all.size]
        val created = AngleGeometry.createDefaultMeasurement(
            mode = mode,
            colorArgb = nextColor,
            existingCount = current.measurements.size
        )
        updateSession(recordUndo = true) { s ->
            s.copy(measurements = s.measurements + created)
        }
        selectedMeasurementId = created.id
        selectedPoint = PointSelection(created.id, 1.coerceAtMost(created.points.lastIndex))
    }

    fun nudgeSelectedPoint(dxPx: Float, dyPx: Float) {
        val current = session ?: return
        val sel = selectedPoint ?: return
        val w = current.imageWidth.toFloat().coerceAtLeast(1f)
        val h = current.imageHeight.toFloat().coerceAtLeast(1f)
        val dxNorm = dxPx / w
        val dyNorm = dyPx / h
        updateSession(recordUndo = true) { s ->
            s.copy(
                measurements = s.measurements.map { m ->
                    if (m.id != sel.measurementId) m
                    else m.copy(
                        points = m.points.mapIndexed { idx, pt ->
                            if (idx != sel.pointIndex) pt
                            else NormalizedPoint(pt.x + dxNorm, pt.y + dyNorm).clamped()
                        }
                    )
                }
            )
        }
    }

    fun cycleAngleDisplayMode(measurementId: String) {
        updateSession(recordUndo = true) { s ->
            s.copy(
                measurements = s.measurements.map { m ->
                    if (m.id != measurementId) m
                    else if (m.mode == MeasurementMode.X) {
                        m.copy(showSupplement = !m.showSupplement, showReflex = false)
                    } else {
                        when {
                            !m.showSupplement && !m.showReflex -> m.copy(showSupplement = true, showReflex = false)
                            m.showSupplement -> m.copy(showSupplement = false, showReflex = true)
                            else -> m.copy(showSupplement = false, showReflex = false)
                        }
                    }
                }
            )
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        when {
            isLoading -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(12.dp))
                        Text("Memuat kanvas pengukuran...", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            loadError != null || session == null || bitmap == null -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                        Text(loadError ?: "Terjadi kesalahan.", color = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.height(16.dp))
                        Button(onClick = onBack) { Text("Kembali") }
                    }
                }
            }
            else -> {
                val activeSession = session!!
                val activeBitmap = bitmap!!
                val selectedMeasurement = activeSession.measurements.find { it.id == selectedMeasurementId }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                ) {
                    // 1. Top Studio Toolbar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = {
                            scope.launch {
                                repository.saveSession(activeSession)
                                onBack()
                            }
                        }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali")
                        }

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { showNotesSheet = true }
                                .padding(horizontal = 4.dp)
                        ) {
                            Text(
                                text = activeSession.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = buildString {
                                    append(activeSession.category)
                                    if (activeSession.patientName.isNotBlank()) append(" • ${activeSession.patientName}")
                                    append(" • ${activeSession.measurements.size} sudut")
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        IconButton(onClick = ::performUndo, enabled = undoStack.isNotEmpty()) {
                            Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo")
                        }
                        IconButton(onClick = ::performRedo, enabled = redoStack.isNotEmpty()) {
                            Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Redo")
                        }
                        IconButton(onClick = {
                            gridOverlayMode = when (gridOverlayMode) {
                                GridOverlayMode.NONE -> GridOverlayMode.GRID
                                GridOverlayMode.GRID -> GridOverlayMode.PLUMB_LINE
                                GridOverlayMode.PLUMB_LINE -> GridOverlayMode.NONE
                            }
                        }) {
                            Icon(
                                imageVector = Icons.Default.GridOn,
                                contentDescription = "Grid / Plumb Line",
                                tint = if (gridOverlayMode == GridOverlayMode.NONE)
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                else MaterialTheme.colorScheme.primary
                            )
                        }
                        IconButton(onClick = { showNotesSheet = true }) {
                            Icon(
                                imageVector = Icons.Default.Description,
                                contentDescription = "Catatan Pasien",
                                tint = if (activeSession.notes.isNotBlank() || activeSession.patientName.isNotBlank())
                                    MaterialTheme.colorScheme.secondary
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { showExportDialog = true }) {
                            Icon(
                                imageVector = Icons.Default.Share,
                                contentDescription = "Ekspor & Bagikan",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    // 2. Live 0.01° Angle Readout HUD Strip
                    if (activeSession.measurements.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(0xFF0C1322))
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            activeSession.measurements.forEach { m ->
                                val geom = AngleGeometry.compute(
                                    m,
                                    activeBitmap.width.toFloat(),
                                    activeBitmap.height.toFloat()
                                )
                                val isSel = m.id == selectedMeasurementId
                                val accent = Color(m.colorArgb.toInt())
                                val angleText = geom.angles.joinToString(" | ") {
                                    AngleGeometry.formatDegrees(it.displayDegrees)
                                }
                                Surface(
                                    onClick = {
                                        selectedMeasurementId = m.id
                                        selectedPoint = PointSelection(m.id, 1.coerceAtMost(m.points.lastIndex))
                                    },
                                    shape = RoundedCornerShape(20.dp),
                                    color = if (isSel) accent.copy(alpha = 0.22f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                    border = BorderStroke(
                                        width = if (isSel) 1.5.dp else 1.dp,
                                        color = if (isSel) accent else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                                    )
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(9.dp)
                                                .clip(CircleShape)
                                                .background(accent)
                                        )
                                        Text(
                                            text = "${m.label.ifBlank { m.mode.code }}:",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = angleText,
                                            style = MaterialTheme.typography.labelLarge.copy(
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = FontWeight.Bold
                                            ),
                                            color = Color.White
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 3. Main Interactive Goniometer Canvas
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        GoniometerCanvas(
                            bitmap = activeBitmap,
                            measurements = activeSession.measurements,
                            annotations = activeSession.annotations,
                            selectedMeasurementId = selectedMeasurementId,
                            selectedPoint = selectedPoint,
                            gridOverlayMode = gridOverlayMode,
                            zoomScale = zoomScale,
                            panOffset = panOffset,
                            onZoomPanChange = { z, p ->
                                zoomScale = z
                                panOffset = p
                            },
                            onSelectPoint = { sel ->
                                selectedPoint = sel
                                selectedMeasurementId = sel.measurementId
                            },
                            onDragStart = {
                                pushUndoSnapshot()
                            },
                            onMovePoint = { mId, ptIdx, norm ->
                                session = session?.let { s ->
                                    s.copy(
                                        measurements = s.measurements.map { m ->
                                            if (m.id != mId) m
                                            else m.copy(
                                                points = m.points.mapIndexed { i, old ->
                                                    if (i == ptIdx) norm.clamped() else old
                                                }
                                            )
                                        }
                                    )
                                }
                            },
                            onMoveAnnotation = { annoId, norm ->
                                session = session?.let { s ->
                                    s.copy(
                                        annotations = s.annotations.map { a ->
                                            if (a.id == annoId) a.copy(position = norm.clamped()) else a
                                        }
                                    )
                                }
                            },
                            onTapAnnotation = { anno ->
                                isCreatingNewAnnotation = false
                                editingAnnotation = anno
                            }
                        )

                        // Floating zoom reset chip when zoomed in
                        if (zoomScale > 1.05f) {
                            Surface(
                                onClick = {
                                    zoomScale = 1f
                                    panOffset = Offset.Zero
                                },
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(12.dp),
                                shape = RoundedCornerShape(18.dp),
                                color = Color(0xDD0F172A),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        Icons.Default.CenterFocusStrong,
                                        contentDescription = "Reset Zoom",
                                        modifier = Modifier.size(16.dp),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = "${String.format(Locale.US, "%.1f", zoomScale)}x • Reset",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White
                                    )
                                }
                            }
                        }

                        // Subtle grid mode badge
                        if (gridOverlayMode != GridOverlayMode.NONE) {
                            Surface(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(10.dp),
                                shape = RoundedCornerShape(12.dp),
                                color = Color(0xB80F172A)
                            ) {
                                Text(
                                    text = if (gridOverlayMode == GridOverlayMode.GRID) "Grid Bantu Aktif" else "Garis Plumb Postur Aktif",
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

                    // 4. Contextual Precision Inspector Bar (for active measurement)
                    if (selectedMeasurement != null) {
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            tonalElevation = 2.dp
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                // Fine 1-pixel Nudge D-Pad
                                Text(
                                    text = "Geser 1px:",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                NudgeButton(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Kiri") { nudgeSelectedPoint(-1f, 0f) }
                                NudgeButton(Icons.Default.KeyboardArrowUp, "Atas") { nudgeSelectedPoint(0f, -1f) }
                                NudgeButton(Icons.Default.KeyboardArrowDown, "Bawah") { nudgeSelectedPoint(0f, 1f) }
                                NudgeButton(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Kanan") { nudgeSelectedPoint(1f, 0f) }

                                Spacer(Modifier.width(4.dp))

                                // Angle mode toggle (Interior / Supplement / Reflex)
                                val angleTypeLabel = when {
                                    selectedMeasurement.mode == MeasurementMode.X && selectedMeasurement.showSupplement -> "Tumpul"
                                    selectedMeasurement.mode == MeasurementMode.X -> "Lancip"
                                    selectedMeasurement.showReflex -> "360°-θ"
                                    selectedMeasurement.showSupplement -> "180°-θ"
                                    else -> "Dalam θ"
                                }
                                OutlinedButton(
                                    onClick = { cycleAngleDisplayMode(selectedMeasurement.id) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                    modifier = Modifier.height(32.dp)
                                ) {
                                    Icon(Icons.Default.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(angleTypeLabel, fontSize = 11.sp)
                                }

                                // Color swatches
                                MeasurementPalette.all.forEach { colorArgb ->
                                    val isCur = selectedMeasurement.colorArgb == colorArgb
                                    Box(
                                        modifier = Modifier
                                            .size(24.dp)
                                            .clip(CircleShape)
                                            .background(Color(colorArgb.toInt()))
                                            .border(
                                                width = if (isCur) 2.5.dp else 1.dp,
                                                color = if (isCur) Color.White else Color.Transparent,
                                                shape = CircleShape
                                            )
                                            .clickable {
                                                updateSession(recordUndo = true) { s ->
                                                    s.copy(
                                                        measurements = s.measurements.map { m ->
                                                            if (m.id == selectedMeasurement.id) m.copy(colorArgb = colorArgb) else m
                                                        }
                                                    )
                                                }
                                            }
                                    )
                                }

                                // Rename label
                                IconButton(
                                    onClick = { renamingMeasurement = selectedMeasurement },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(Icons.Default.Edit, contentDescription = "Ubah Label", modifier = Modifier.size(18.dp))
                                }

                                // Delete measurement
                                IconButton(
                                    onClick = {
                                        val deleteId = selectedMeasurement.id
                                        updateSession(recordUndo = true) { s ->
                                            s.copy(measurements = s.measurements.filterNot { it.id == deleteId })
                                        }
                                        val remaining = activeSession.measurements.filterNot { it.id == deleteId }
                                        selectedMeasurementId = remaining.lastOrNull()?.id
                                        selectedPoint = remaining.lastOrNull()?.let { PointSelection(it.id, 1.coerceAtMost(it.points.lastIndex)) }
                                    },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = "Hapus Sudut",
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

                    // 5. Bottom Mode & Annotation Dock (+V, +W, +X, +N, +Teks)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MeasurementMode.entries.forEach { mode ->
                            ModeActionPill(
                                code = "+${mode.code}",
                                label = when (mode) {
                                    MeasurementMode.V -> "1 Sudut"
                                    MeasurementMode.W -> "3 Sudut"
                                    MeasurementMode.X -> "Silang"
                                    MeasurementMode.N -> "2 Sudut"
                                },
                                isHighlighted = selectedMeasurement?.mode == mode,
                                onClick = { addMeasurement(mode) },
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(6.dp))
                        }

                        // Add text annotation callout
                        Surface(
                            onClick = {
                                isCreatingNewAnnotation = true
                                editingAnnotation = TextAnnotation(
                                    id = UUID.randomUUID().toString(),
                                    text = "",
                                    position = NormalizedPoint(0.5f, 0.2f),
                                    colorArgb = MeasurementPalette.Amber
                                )
                            },
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.weight(1.1f)
                        ) {
                            Column(
                                modifier = Modifier.padding(vertical = 7.dp, horizontal = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    Icons.Default.AddComment,
                                    contentDescription = "Tambah Anotasi",
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Teks",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                // Dialog: Add / Edit Text Annotation
                editingAnnotation?.let { targetAnno ->
                    var textVal by remember(targetAnno.id) { mutableStateOf(targetAnno.text) }
                    var colorVal by remember(targetAnno.id) { mutableStateOf(targetAnno.colorArgb) }

                    AlertDialog(
                        onDismissRequest = { editingAnnotation = null },
                        title = { Text(if (isCreatingNewAnnotation) "Tambah Anotasi Teks" else "Edit Anotasi") },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                OutlinedTextField(
                                    value = textVal,
                                    onValueChange = { textVal = it },
                                    label = { Text("Teks catatan di gambar") },
                                    placeholder = { Text("Contoh: Lutut Kanan — Minggu 4") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    MeasurementPalette.all.forEach { c ->
                                        Box(
                                            modifier = Modifier
                                                .size(28.dp)
                                                .clip(CircleShape)
                                                .background(Color(c.toInt()))
                                                .border(
                                                    width = if (colorVal == c) 3.dp else 1.dp,
                                                    color = if (colorVal == c) Color.White else Color.Transparent,
                                                    shape = CircleShape
                                                )
                                                .clickable { colorVal = c }
                                        )
                                    }
                                }
                            }
                        },
                        confirmButton = {
                            Button(
                                onClick = {
                                    val trimmed = textVal.trim()
                                    if (trimmed.isNotEmpty()) {
                                        val finalAnno = targetAnno.copy(text = trimmed, colorArgb = colorVal)
                                        updateSession(recordUndo = true) { s ->
                                            if (isCreatingNewAnnotation) {
                                                s.copy(annotations = s.annotations + finalAnno)
                                            } else {
                                                s.copy(annotations = s.annotations.map { if (it.id == finalAnno.id) finalAnno else it })
                                            }
                                        }
                                    }
                                    editingAnnotation = null
                                }
                            ) { Text("Simpan") }
                        },
                        dismissButton = {
                            Row {
                                if (!isCreatingNewAnnotation) {
                                    TextButton(onClick = {
                                        updateSession(recordUndo = true) { s ->
                                            s.copy(annotations = s.annotations.filterNot { it.id == targetAnno.id })
                                        }
                                        editingAnnotation = null
                                    }) {
                                        Text("Hapus", color = MaterialTheme.colorScheme.error)
                                    }
                                }
                                TextButton(onClick = { editingAnnotation = null }) { Text("Batal") }
                            }
                        }
                    )
                }

                // Dialog: Rename Measurement Label
                renamingMeasurement?.let { targetM ->
                    var labelVal by remember(targetM.id) { mutableStateOf(targetM.label) }
                    val quickPresets = listOf("Fleksi Lutut", "Ekstensi Siku", "Abduksi Bahu", "Sudut Cobb", "Postur Leher", "Hallux Valgus")
                    AlertDialog(
                        onDismissRequest = { renamingMeasurement = null },
                        title = { Text("Label Pengukuran (${targetM.mode.title})") },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedTextField(
                                    value = labelVal,
                                    onValueChange = { labelVal = it },
                                    label = { Text("Nama sudut") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    quickPresets.forEach { preset ->
                                        FilterChip(
                                            selected = labelVal == preset,
                                            onClick = { labelVal = preset },
                                            label = { Text(preset, fontSize = 11.sp) }
                                        )
                                    }
                                }
                            }
                        },
                        confirmButton = {
                            Button(onClick = {
                                updateSession(recordUndo = true) { s ->
                                    s.copy(
                                        measurements = s.measurements.map {
                                            if (it.id == targetM.id) it.copy(label = labelVal.trim()) else it
                                        }
                                    )
                                }
                                renamingMeasurement = null
                            }) { Text("Simpan") }
                        },
                        dismissButton = {
                            TextButton(onClick = { renamingMeasurement = null }) { Text("Batal") }
                        }
                    )
                }

                // Bottom Sheet: Clinical Metadata & Notes
                if (showNotesSheet) {
                    var titleInput by remember(activeSession.id) { mutableStateOf(activeSession.title) }
                    var patientInput by remember(activeSession.id) { mutableStateOf(activeSession.patientName) }
                    var categoryInput by remember(activeSession.id) { mutableStateOf(activeSession.category) }
                    var notesInput by remember(activeSession.id) { mutableStateOf(activeSession.notes) }

                    ModalBottomSheet(onDismissRequest = { showNotesSheet = false }) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 20.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "Detail & Catatan Klinis",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            OutlinedTextField(
                                value = titleInput,
                                onValueChange = { titleInput = it },
                                label = { Text("Judul Pengukuran") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = patientInput,
                                onValueChange = { patientInput = it },
                                label = { Text("Nama Pasien / Subjek (opsional)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text("Kategori Sendi / Area", style = MaterialTheme.typography.labelLarge)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                ClinicalCategories.all.forEach { cat ->
                                    FilterChip(
                                        selected = categoryInput == cat,
                                        onClick = { categoryInput = cat },
                                        label = { Text(cat) }
                                    )
                                }
                            }
                            OutlinedTextField(
                                value = notesInput,
                                onValueChange = { notesInput = it },
                                label = { Text("Catatan Klinis / Evaluasi ROM") },
                                minLines = 3,
                                maxLines = 6,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = {
                                    session = activeSession.copy(
                                        title = titleInput.trim().ifBlank { activeSession.title },
                                        patientName = patientInput.trim(),
                                        category = categoryInput,
                                        notes = notesInput.trim()
                                    )
                                    showNotesSheet = false
                                    Toast.makeText(context, "Detail sesi disimpan", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Simpan Detail")
                            }
                            Spacer(Modifier.height(16.dp))
                        }
                    }
                }

                // Dialog: Export & Share
                if (showExportDialog) {
                    val summaries = AngleGeometry.summarizeAngles(
                        activeSession.measurements,
                        activeBitmap.width,
                        activeBitmap.height
                    )
                    AlertDialog(
                        onDismissRequest = { if (!isExporting) showExportDialog = false },
                        title = { Text("Ekspor & Bagikan Hasil") },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (summaries.isNotEmpty()) {
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant
                                    ) {
                                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(
                                                "Ringkasan Sudut:",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            summaries.forEach { line ->
                                                Text(
                                                    line,
                                                    style = MaterialTheme.typography.bodyMedium.copy(
                                                        fontFamily = FontFamily.Monospace,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                )
                                            }
                                        }
                                    }
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { includeExportFooter = !includeExportFooter }
                                ) {
                                    Checkbox(
                                        checked = includeExportFooter,
                                        onCheckedChange = { includeExportFooter = it }
                                    )
                                    Text(
                                        "Sertakan footer laporan (judul, pasien, tanggal, nilai sudut & catatan)",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }

                                if (isExporting) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                        Spacer(Modifier.width(10.dp))
                                        Text("Merender gambar resolusi penuh...")
                                    }
                                }
                            }
                        },
                        confirmButton = {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    enabled = !isExporting,
                                    onClick = {
                                        scope.launch {
                                            isExporting = true
                                            val savedUri = ImageExporter.saveToGallery(
                                                context = context,
                                                session = activeSession,
                                                sourceBitmap = activeBitmap,
                                                includeFooter = includeExportFooter
                                            )
                                            isExporting = false
                                            showExportDialog = false
                                            Toast.makeText(
                                                context,
                                                if (savedUri != null) "Tersimpan di Galeri (Pictures/Angulus)"
                                                else "Gagal menyimpan gambar ke galeri",
                                                Toast.LENGTH_LONG
                                            ).show()
                                        }
                                    }
                                ) {
                                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Galeri")
                                }
                                Button(
                                    enabled = !isExporting,
                                    onClick = {
                                        scope.launch {
                                            isExporting = true
                                            val intent = ImageExporter.createShareIntent(
                                                context = context,
                                                session = activeSession,
                                                sourceBitmap = activeBitmap,
                                                includeFooter = includeExportFooter
                                            )
                                            isExporting = false
                                            showExportDialog = false
                                            if (intent != null) {
                                                context.startActivity(
                                                    android.content.Intent.createChooser(intent, "Bagikan hasil Angulus")
                                                )
                                            } else {
                                                Toast.makeText(context, "Gagal menyiapkan file untuk dibagikan", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    }
                                ) {
                                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Bagikan")
                                }
                            }
                        },
                        dismissButton = {
                            TextButton(enabled = !isExporting, onClick = { showExportDialog = false }) {
                                Text("Tutup")
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun NudgeButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.size(30.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = description, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun ModeActionPill(
    code: String,
    label: String,
    isHighlighted: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (isHighlighted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        border = if (isHighlighted) BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(vertical = 6.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = code,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.ExtraBold,
                color = if (isHighlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}
