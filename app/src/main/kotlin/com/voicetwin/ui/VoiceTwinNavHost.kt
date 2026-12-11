package com.voicetwin.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.navigation.compose.rememberNavController
import com.voicetwin.bench.BenchRoute
import com.voicetwin.createvoice.CreateVoiceRoute
import com.voicetwin.detector.DetectorRoute
import com.voicetwin.speak.SpeakRoute
import com.voicetwin.ui.home.HomeActions
import com.voicetwin.ui.home.HomeScreen
import com.voicetwin.ui.licenses.LicensesRoute
import com.voicetwin.voices.VoicesRoute
import com.voicetwin.ui.models.ModelsRoute

object Routes {
    const val ONBOARDING = "onboarding"
    const val MODELS = "models"
    const val LICENSES = "licenses"
    const val VOICES = "voices"
    const val CREATE_VOICE = "create_voice"
    const val RETAKE = "create_voice/{voiceId}/{lang}"
    fun retake(voiceId: String, lang: com.voicetwin.engine.api.Lang) = "create_voice/$voiceId/${lang.name}"
    const val SPEAK = "speak/{voiceId}"
    const val DETECTOR = "detector"
    const val BENCH = "bench"
    fun speak(voiceId: String) = "speak/$voiceId"
}

@Composable
fun VoiceTwinNavHost() {
    val nav = rememberNavController()
    // Forward: the new screen slides in a little from the right while fading; back reverses it.
    val ease = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    NavHost(
        navController = nav,
        startDestination = Routes.ONBOARDING,
        enterTransition = { fadeIn(tween(320, easing = ease)) + slideInHorizontally(tween(380, easing = ease)) { it / 8 } },
        exitTransition = { fadeOut(tween(200)) + slideOutHorizontally(tween(380, easing = ease)) { -it / 12 } },
        popEnterTransition = { fadeIn(tween(320, easing = ease)) + slideInHorizontally(tween(380, easing = ease)) { -it / 12 } },
        popExitTransition = { fadeOut(tween(200)) + slideOutHorizontally(tween(380, easing = ease)) { it / 8 } },
    ) {
        composable(Routes.ONBOARDING) {
            val home: com.voicetwin.ui.home.HomeViewModel = androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel()
            val setup by home.setup.collectAsStateWithLifecycle()
            HomeScreen(
                HomeActions(
                    voices = { nav.navigate(Routes.VOICES) },
                    detector = { nav.navigate(Routes.DETECTOR) },
                    models = { nav.navigate(Routes.MODELS) },
                    bench = { nav.navigate(Routes.BENCH) },
                    licenses = { nav.navigate(Routes.LICENSES) },
                ),
                setup,
            )
        }
        composable(Routes.MODELS) {
            ModelsRoute(onBack = { nav.popBackStack() }, onLicenses = { nav.navigate(Routes.LICENSES) })
        }
        composable(Routes.LICENSES) { LicensesRoute(onBack = { nav.popBackStack() }) }
        composable(Routes.VOICES) {
            VoicesRoute(
                onBack = { nav.popBackStack() },
                onCreate = { nav.navigate(Routes.CREATE_VOICE) },
                onSpeak = { id -> nav.navigate(Routes.speak(id)) },
                onRetake = { id, lang -> nav.navigate(Routes.retake(id, lang)) },
            )
        }
        // A new voice, or one language of a saved voice again (the route's voiceId/lang reach the view model).
        for (route in listOf(Routes.CREATE_VOICE, Routes.RETAKE)) composable(route) {
            CreateVoiceRoute(
                onBack = { nav.popBackStack() },
                onSaved = { nav.popBackStack(Routes.VOICES, inclusive = false) },
                onOpenModels = { nav.navigate(Routes.MODELS) },
            )
        }
        composable(Routes.DETECTOR) {
            DetectorRoute(onBack = { nav.popBackStack() }, onOpenModels = { nav.navigate(Routes.MODELS) })
        }
        composable(Routes.BENCH) {
            BenchRoute(onBack = { nav.popBackStack() }, onCreateVoice = { nav.navigate(Routes.VOICES) })
        }
        composable(Routes.SPEAK) {
            SpeakRoute(onBack = { nav.popBackStack() }, onOpenModels = { nav.navigate(Routes.MODELS) })
        }
    }
}
