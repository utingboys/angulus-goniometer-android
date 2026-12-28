package com.angulus.goniometer

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable
data object HomeRoute : NavKey

@Serializable
data class VideoExtractorRoute(val videoUriString: String) : NavKey

@Serializable
data class MeasureRoute(val sessionId: String) : NavKey
