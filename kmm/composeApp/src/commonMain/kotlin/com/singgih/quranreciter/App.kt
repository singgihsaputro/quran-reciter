package com.singgih.quranreciter

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.singgih.quranreciter.data.Progress
import com.singgih.quranreciter.data.Quran
import com.singgih.quranreciter.data.Stories
import com.singgih.quranreciter.data.Story
import com.singgih.quranreciter.data.Surah
import com.singgih.quranreciter.platform.PlatformBackHandler
import com.singgih.quranreciter.platform.createKeyValueStore
import com.singgih.quranreciter.platform.createQariPlayer
import com.singgih.quranreciter.platform.createSpeechController
import com.singgih.quranreciter.platform.isDefaultLocaleIndonesian
import com.singgih.quranreciter.platform.rememberMicPermissionState
import com.singgih.quranreciter.ui.English
import com.singgih.quranreciter.ui.Indonesian
import com.singgih.quranreciter.ui.KidTheme
import com.singgih.quranreciter.ui.LocalStrings
import com.singgih.quranreciter.ui.ReciteScreen
import com.singgih.quranreciter.ui.Sky
import com.singgih.quranreciter.ui.StoryScreen
import com.singgih.quranreciter.ui.SurahList

private sealed interface Screen {
    data object Home : Screen
    data class Recite(val surah: Surah) : Screen
    data class Bedtime(val story: Int) : Screen
}

@Composable
fun App() {
    KidTheme {
        var surahs by remember { mutableStateOf<List<Surah>?>(null) }
        var stories by remember { mutableStateOf<List<Story>?>(null) }

        LaunchedEffect(Unit) {
            surahs = Quran.load()
            stories = Stories.load()
        }

        val loadedSurahs = surahs
        val loadedStories = stories
        if (loadedSurahs == null || loadedStories == null) {
            Box(Modifier.fillMaxSize().background(Sky), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color.White)
            }
            return@KidTheme
        }

        val tonight = remember(loadedStories) { Stories.tonight(loadedStories.size) }
        val speech = remember { createSpeechController() }
        val qari = remember { createQariPlayer() }
        val progress = remember { Progress(createKeyValueStore("stars")) }
        val settings = remember { createKeyValueStore("settings") }
        val micPermission = rememberMicPermissionState()
        var indonesian by remember {
            mutableStateOf(settings.getBoolean("indonesian", isDefaultLocaleIndonesian()))
        }
        var screen by remember { mutableStateOf<Screen>(Screen.Home) }

        PlatformBackHandler(enabled = screen != Screen.Home) { screen = Screen.Home }

        CompositionLocalProvider(LocalStrings provides if (indonesian) Indonesian else English) {
            Box(Modifier.fillMaxSize().background(Sky)) {
                AnimatedContent(
                    targetState = screen,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "screen",
                ) { current ->
                    val insets = Modifier.fillMaxSize().safeDrawingPadding()
                    when (current) {
                        Screen.Home -> Box(insets) {
                            val onOpen = remember { { surah: Surah -> screen = Screen.Recite(surah) } }
                            val onStory = remember(tonight) { { screen = Screen.Bedtime(tonight) } }
                            val onSwitchLanguage = remember {
                                {
                                    indonesian = !indonesian
                                    settings.putBoolean("indonesian", indonesian)
                                }
                            }
                            SurahList(
                                surahs = loadedSurahs,
                                progress = progress,
                                tonight = loadedStories[tonight],
                                onOpen = onOpen,
                                onStory = onStory,
                                onSwitchLanguage = onSwitchLanguage,
                            )
                        }
                        is Screen.Recite -> Box(insets) {
                            ReciteScreen(
                                surah = current.surah,
                                speech = speech,
                                qari = qari,
                                progress = progress,
                                hasMicPermission = micPermission.granted,
                                onRequestMic = micPermission.request,
                                onBack = { screen = Screen.Home },
                            )
                        }
                        is Screen.Bedtime -> StoryScreen(loadedStories, current.story, qari) { screen = Screen.Home }
                    }
                }
            }
        }
    }
}
