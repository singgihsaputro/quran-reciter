package com.singgih.quranreciter.data

import androidx.compose.runtime.Immutable
import com.singgih.quranreciter.generated.resources.Res
import com.singgih.quranreciter.platform.currentEpochDay
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.jetbrains.compose.resources.ExperimentalResourceApi

/** One language's telling of a story. */
@Immutable
@Serializable
data class Telling(val title: String, val paragraphs: List<String>, val lesson: String)

/**
 * A bedtime story: a retelling for children, written for this app in English
 * and Indonesian — prose, not scripture. [refs] names the verses it retells. It
 * ends on one real verse, [verseKey], whose [arabic] and translations are
 * fetched from Quran.com by `tools/fetch_quran.py`, never typed.
 */
@Immutable
data class Story(
    val emoji: String,
    val refs: String,
    val english: Telling,
    val indonesian: Telling,
    val verseKey: String,
    val arabic: String,
    val translation: String,
    val translationIndonesian: String,
) {
    val surah get() = verseKey.substringBefore(':').toInt()
    val verse get() = verseKey.substringAfter(':').toInt()
}

@Serializable
private data class StoriesFile(val stories: List<RawStory>)

@Serializable
private data class RawStory(
    val emoji: String,
    val refs: String,
    val verse: String,
    val title: String,
    val paragraphs: List<String>,
    val lesson: String,
    val indonesian: Telling,
)

@Serializable
private data class RawStoryVerse(
    val arabic: String,
    val translation: String,
    @SerialName("indonesian") val translationIndonesian: String,
)

object Stories {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(storiesJson: String, versesJson: String): List<Story> {
        val verses = json.decodeFromString<Map<String, RawStoryVerse>>(versesJson)
        val stories = json.decodeFromString<StoriesFile>(storiesJson).stories
        return stories.map { s ->
            val v = verses.getValue(s.verse)
            Story(
                emoji = s.emoji,
                refs = s.refs,
                english = Telling(s.title, s.paragraphs, s.lesson),
                indonesian = s.indonesian,
                verseKey = s.verse,
                arabic = v.arabic,
                translation = v.translation,
                translationIndonesian = v.translationIndonesian,
            )
        }
    }

    @OptIn(ExperimentalResourceApi::class)
    suspend fun load(): List<Story> = parse(
        storiesJson = Res.readBytes("files/stories.json").decodeToString(),
        versesJson = Res.readBytes("files/story_verses.json").decodeToString(),
    )

    /** One story per night, walking through them in order, the same all day. */
    fun tonight(count: Int, epochDay: Long = currentEpochDay()): Int =
        (((epochDay % count) + count) % count).toInt()
}
