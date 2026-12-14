package com.singgih.quranreciter.platform

import androidx.compose.runtime.Composable
import com.singgih.quranreciter.recite.ListenState

/** Lightweight key-value persistence backed by SharedPreferences (Android) or NSUserDefaults (iOS). */
interface KeyValueStore {
    fun getInt(key: String, default: Int = 0): Int
    fun putInt(key: String, value: Int)
    fun getBoolean(key: String, default: Boolean = false): Boolean
    fun putBoolean(key: String, value: Boolean)
    fun allInts(): Map<String, Int>
}

expect fun createKeyValueStore(name: String): KeyValueStore

expect fun currentEpochDay(): Long

expect fun isDefaultLocaleIndonesian(): Boolean

/** Streams reference verse and word audio from the network. */
interface QariPlayer {
    val playing: String?
    val failed: Boolean
    fun play(url: String)
    fun stop()
}

expect fun createQariPlayer(): QariPlayer

/** Reads a bedtime story aloud with the device's text-to-speech engine. */
interface Narrator {
    val ready: Boolean?
    val reading: Int?
    val finished: Int
    fun speaks(languageTag: String): Boolean
    fun read(parts: List<String>, languageTag: String, from: Int = 0)
    fun stop()
    fun shutdown()
}

expect fun createNarrator(): Narrator

/** Listens for Arabic recitation using the platform speech recogniser. */
interface SpeechController {
    val available: Boolean
    fun start(
        expectedHints: List<String> = emptyList(),
        onPartial: (String) -> Unit = {},
        onState: (ListenState) -> Unit,
    )
    fun stop()
}

expect fun createSpeechController(): SpeechController

data class MicPermissionState(
    val granted: Boolean,
    val request: () -> Unit,
)

@Composable
expect fun rememberMicPermissionState(): MicPermissionState

@Composable
expect fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit)
