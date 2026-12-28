package com.angulus.goniometer.ui.video

import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.angulus.goniometer.data.SessionRepository
import com.angulus.goniometer.model.MediaSourceType
import com.angulus.goniometer.video.VideoFrameExtractor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun VideoExtractorScreen(
    videoUriString: String,
    repository: SessionRepository,
    onBack: () -> Unit,
    onFrameExtracted: (sessionId: String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val videoUri = remember(videoUriString) { Uri.parse(videoUriString) }

    var durationMs by remember { mutableLongStateOf(1000L) }
    var currentMs by remember { mutableLongStateOf(0L) }
    var isScrubbing by remember { mutableStateOf(false) }
    var isPlaying by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }
    var isInitializing by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var filmstrip by remember { mutableStateOf<List<Bitmap>>(emptyList()) }

    LaunchedEffect(videoUri) {
        isInitializing = true
        errorMsg = null
        try {
            val info = VideoFrameExtractor.inspectVideo(context, videoUri)
            durationMs = info.durationMs
            currentMs = 0L
            val initialFrame = VideoFrameExtractor.extractFrame(context, videoUri, 0L, exact = true, maxDimension = 1440)
            previewBitmap = initialFrame
            isInitializing = false
            // Load filmstrip thumbnails in background
            filmstrip = VideoFrameExtractor.extractFilmstrip(context, videoUri, durationMs, count = 8)
        } catch (t: Throwable) {
            errorMsg = "Gagal membuka video: ${t.message ?: "format tidak didukung"}"
            isInitializing = false
        }
    }

    // Update frame when scrubbing or stepping
    LaunchedEffect(currentMs, isScrubbing) {
        if (isInitializing || errorMsg != null) return@LaunchedEffect
        val bmp = VideoFrameExtractor.extractFrame(
            context = context,
            uri = videoUri,
            timeMs = currentMs,
            exact = !isScrubbing,
            maxDimension = if (isScrubbing) 960 else 1440
        )
        if (bmp != null) {
            val old = previewBitmap
            previewBitmap = bmp
            if (old != null && old !== bmp) old.recycle()
        }
    }

    // Simple step playback preview (~10 fps frame-stepped)
    LaunchedEffect(isPlaying) {
        while (isPlaying) {
            delay(100)
            val next = currentMs + 100L
            if (next >= durationMs) {
                currentMs = durationMs
                isPlaying = false
            } else {
                currentMs = next
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            previewBitmap?.recycle()
            filmstrip.forEach { it.recycle() }
        }
    }

    fun stepBy(deltaMs: Long) {
        isPlaying = false
        currentMs = (currentMs + deltaMs).coerceIn(0L, durationMs)
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali")
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Ekstrak Frame Video",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Pilih momen gerak sendi paling akurat",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = formatVideoTime(currentMs),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        ),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            // Frame Preview Area
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(Color(0xFF060A12)),
                contentAlignment = Alignment.Center
            ) {
                when {
                    isInitializing -> {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator()
                            Spacer(Modifier.height(10.dp))
                            Text("Memuat video...", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    errorMsg != null -> {
                        Text(errorMsg!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(24.dp))
                    }
                    previewBitmap != null -> {
                        Image(
                            bitmap = previewBitmap!!.asImageBitmap(),
                            contentDescription = "Frame Video",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }

            // Controls Dock
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Filmstrip Thumbnail Bar
                if (filmstrip.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
                    ) {
                        filmstrip.forEach { thumb ->
                            Image(
                                bitmap = thumb.asImageBitmap(),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                            )
                        }
                    }
                }

                // Scrubber slider + timestamps
                Column {
                    Slider(
                        value = currentMs.toFloat(),
                        onValueChange = {
                            isPlaying = false
                            isScrubbing = true
                            currentMs = it.toLong().coerceIn(0L, durationMs)
                        },
                        onValueChangeFinished = {
                            isScrubbing = false
                        },
                        valueRange = 0f..durationMs.toFloat().coerceAtLeast(1f)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = formatVideoTime(currentMs),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = formatVideoTime(durationMs),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Frame-by-frame precision step buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StepChip("-1s", Modifier.weight(1f)) { stepBy(-1000L) }
                    StepChip("-0.1s", Modifier.weight(1f)) { stepBy(-100L) }
                    StepChip("-1f", Modifier.weight(1f)) { stepBy(-33L) }

                    Button(
                        onClick = { isPlaying = !isPlaying },
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier.size(44.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) "Jeda" else "Putar"
                        )
                    }

                    StepChip("+1f", Modifier.weight(1f)) { stepBy(33L) }
                    StepChip("+0.1s", Modifier.weight(1f)) { stepBy(100L) }
                    StepChip("+1s", Modifier.weight(1f)) { stepBy(1000L) }
                }

                // Extract CTA Button
                Button(
                    enabled = !isInitializing && !isSaving && errorMsg == null,
                    onClick = {
                        isPlaying = false
                        scope.launch {
                            isSaving = true
                            val hiRes = VideoFrameExtractor.extractFrame(
                                context = context,
                                uri = videoUri,
                                timeMs = currentMs,
                                exact = true,
                                maxDimension = 2200
                            )
                            if (hiRes == null) {
                                isSaving = false
                                Toast.makeText(context, "Gagal mengekstrak frame ini", Toast.LENGTH_SHORT).show()
                                return@launch
                            }
                            try {
                                val created = repository.createSessionFromBitmap(
                                    bitmap = hiRes,
                                    sourceType = MediaSourceType.VIDEO_FRAME,
                                    videoTimestampMs = currentMs,
                                    defaultTitle = "Frame Video (${formatVideoTime(currentMs)})"
                                )
                                isSaving = false
                                onFrameExtracted(created.id)
                            } finally {
                                hiRes.recycle()
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    if (isSaving) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                        Spacer(Modifier.width(10.dp))
                        Text("Menyimpan Frame Resolusi Tinggi...")
                    } else {
                        Icon(Icons.Default.Check, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Gunakan Frame Ini untuk Ukur Sudut", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun StepChip(
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.height(40.dp),
        contentPadding = PaddingValues(horizontal = 2.dp, vertical = 0.dp),
        shape = RoundedCornerShape(10.dp)
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

private fun formatVideoTime(ms: Long): String {
    val safe = ms.coerceAtLeast(0L)
    val minutes = safe / 60_000
    val seconds = (safe % 60_000) / 1000
    val millis = safe % 1000
    return String.format(Locale.US, "%02d:%02d.%03d", minutes, seconds, millis)
}
