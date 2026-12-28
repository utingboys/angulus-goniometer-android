package com.angulus.goniometer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import com.angulus.goniometer.data.SessionRepository
import com.angulus.goniometer.ui.home.HomeScreen
import com.angulus.goniometer.ui.measure.MeasureScreen
import com.angulus.goniometer.ui.video.VideoExtractorScreen

@Composable
fun MainNavigation() {
    val context = LocalContext.current
    val repository = remember(context) { SessionRepository(context.applicationContext) }
    val backStack = rememberNavBackStack(HomeRoute)

    NavDisplay(
        backStack = backStack,
        onBack = { backStack.removeLastOrNull() },
        entryProvider = entryProvider {
            entry<HomeRoute> {
                HomeScreen(
                    repository = repository,
                    onOpenSession = { sessionId ->
                        backStack.add(MeasureRoute(sessionId))
                    },
                    onOpenVideoExtractor = { uriString ->
                        backStack.add(VideoExtractorRoute(uriString))
                    }
                )
            }
            entry<VideoExtractorRoute> { route ->
                VideoExtractorScreen(
                    videoUriString = route.videoUriString,
                    repository = repository,
                    onBack = { backStack.removeLastOrNull() },
                    onFrameExtracted = { sessionId ->
                        // Replace VideoExtractorRoute with MeasureRoute so back returns cleanly to Home
                        backStack.removeLastOrNull()
                        backStack.add(MeasureRoute(sessionId))
                    }
                )
            }
            entry<MeasureRoute> { route ->
                MeasureScreen(
                    sessionId = route.sessionId,
                    repository = repository,
                    onBack = { backStack.removeLastOrNull() }
                )
            }
        }
    )
}
