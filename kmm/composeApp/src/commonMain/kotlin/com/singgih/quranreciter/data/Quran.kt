package com.singgih.quranreciter.data

import androidx.compose.runtime.Immutable
import com.singgih.quranreciter.generated.resources.Res
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.jetbrains.compose.resources.ExperimentalResourceApi

/**
 * [translation] is Saheeh International, [translationIndonesian] the Kemenag
 * translation. [audio] holds one Quran.com word-audio path per word of
 * [arabic], in reading order.
 */
@Immutable
@Serializable
data class Verse(
    val number: Int,
    val arabic: String,
    val translation: String,
    @SerialName("indonesian") val translationIndonesian: String,
    val audio: List<String>,
)

@Immutable
@Serializable
data class Surah(
    val number: Int,
    val name: String,
    val meaning: String,
    @SerialName("meaning_indonesian") val meaningIndonesian: String,
    val verses: List<Verse>,
)

/**
 * Loads the bundled Uthmani text.
 *
 * `composeResources/files/quran.json` is fetched from the Quran.com API by
 * `tools/fetch_quran.py` and committed verbatim — no verse text is ever typed by hand.
 */
object Quran {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(rawJson: String): List<Surah> = json.decodeFromString(rawJson)

    @OptIn(ExperimentalResourceApi::class)
    suspend fun load(): List<Surah> = parse(Res.readBytes("files/quran.json").decodeToString())
}
