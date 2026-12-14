package com.singgih.quranreciter.recite

/** Why listening stopped without a result; the UI words it in the chosen language. */
enum class Failure { NO_RECOGNISER, MICROPHONE, NO_MATCH, NO_SPEECH, PERMISSION, NETWORK, NO_ARABIC, STUCK, OTHER }

/** What the microphone is doing, for the UI to animate against. */
sealed interface ListenState {
    data object Idle : ListenState
    data object Listening : ListenState
    /** rms is the live input level, for the pulsing rings. */
    data class Hearing(val rms: Float) : ListenState
    data class Done(val text: String, val alternatives: List<String> = emptyList()) : ListenState
    data class Failed(val reason: Failure) : ListenState
}

/** Shared URL builders for reference recitation audio. */
object QariAudioUrls {
    fun verseUrl(surah: Int, verse: Int): String =
        "https://everyayah.com/data/Husary_Muallim_128kbps/" +
            surah.toString().padStart(3, '0') +
            verse.toString().padStart(3, '0') +
            ".mp3"

    fun wordUrl(path: String): String = "https://audio.qurancdn.com/$path"
}
