package com.singgih.quranreciter

import com.singgih.quranreciter.data.Progress
import com.singgih.quranreciter.data.Quran
import com.singgih.quranreciter.data.Stories
import com.singgih.quranreciter.platform.KeyValueStore
import com.singgih.quranreciter.recite.ArabicNormalizer
import com.singgih.quranreciter.recite.QariAudioUrls
import com.singgih.quranreciter.recite.RecitationMatcher
import com.singgih.quranreciter.recite.WordStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ArabicNormalizerTest {

    @Test
    fun stripsHarakatSoUndiacritisedSpeechCanMatchUthmaniText() {
        val uthmani = "قُلْ هُوَ ٱللَّهُ أَحَدٌ"
        val spoken = "قل هو الله احد"
        assertEquals(ArabicNormalizer.normalize(spoken), ArabicNormalizer.normalize(uthmani))
    }

    @Test
    fun foldsTheAlifVariantsOntoOneLetter() {
        val forms = listOf("أحد", "إحد", "آحد", "ٱحد", "احد")
        val normalized = forms.map { ArabicNormalizer.normalize(it) }.toSet()
        assertEquals(1, normalized.size, "alif variants should fold together: $normalized")
    }

    @Test
    fun foldsTaMarbutaAndAlifMaqsura() {
        assertEquals(ArabicNormalizer.normalize("صلاه"), ArabicNormalizer.normalize("صلاة"))
        assertEquals(ArabicNormalizer.normalize("هدي"), ArabicNormalizer.normalize("هدى"))
    }

    @Test
    fun dropsTatweelAndLatinPunctuation() {
        assertEquals("قل", ArabicNormalizer.normalize("قـــل."))
    }

    @Test
    fun collapsesWhitespaceAndYieldsWords() {
        assertEquals(listOf("قل", "هو", "الله"), ArabicNormalizer.words("  قل   هو \n الله  "))
    }

    @Test
    fun emptyInputIsHandled() {
        assertEquals(emptyList(), ArabicNormalizer.words("   "))
    }

    @Test
    fun standalonePauseMarkStaysOnWordBeforeIt() {
        val shown = ArabicNormalizer.displayWords("قل ۖ هو الله")
        assertEquals(listOf("قل ۖ", "هو", "الله"), shown)
        assertEquals(ArabicNormalizer.words("قل ۖ هو الله").size, shown.size)
        assertEquals(listOf("۞ قل", "هو"), ArabicNormalizer.displayWords("۞ قل هو"))
    }

    @Test
    fun everyBundledVerseDrawsExactlyAsManyWordsAsItMatches() {
        val surahs = Quran.parse(readBundledAsset("quran.json"))
        assertEquals(38, surahs.size)
        val verses = surahs.flatMap { it.verses }
        assertEquals(571, verses.size)
        verses.forEach { verse ->
            val words = ArabicNormalizer.words(verse.arabic)
            assertEquals(words.size, ArabicNormalizer.displayWords(verse.arabic).size, verse.arabic)
            assertEquals(words.size, ArabicNormalizer.words(verse.arabic, daggerAlif = "").size, verse.arabic)
            assertEquals(words.size, verse.audio.size, "audio count for ${verse.arabic}")
        }
    }
}

class RecitationMatcherTest {

    private val ikhlas1 = "قُلْ هُوَ ٱللَّهُ أَحَدٌ"

    @Test
    fun correctRecitationScoresEveryWord() {
        val r = RecitationMatcher.match(ikhlas1, "قل هو الله احد")
        assertEquals(4, r.total)
        assertEquals(4, r.correctCount)
        assertEquals(1f, r.accuracy)
        assertEquals(3, r.stars)
        assertTrue(r.extraHeard.isEmpty())
    }

    @Test
    fun skippedWordIsReportedMissedNotAsWreckingTheRest() {
        val r = RecitationMatcher.match(ikhlas1, "قل الله احد")
        assertEquals(3, r.correctCount)
        assertEquals(2, r.stars, "3 of 4 is 75%")
        assertEquals(WordStatus.MISSED, r.words[1].status)
        assertEquals(WordStatus.CORRECT, r.words[2].status)
        assertEquals(WordStatus.CORRECT, r.words[3].status)
    }

    @Test
    fun wrongWordIsMisreadAndWhatWasHeardIsKept() {
        val r = RecitationMatcher.match(ikhlas1, "قل هو الله واحد")
        assertEquals(3, r.correctCount)
        assertEquals(WordStatus.MISREAD, r.words[3].status)
        assertEquals("واحد", r.words[3].heard)
    }

    @Test
    fun insertedWordDoesNotShiftEverythingAfterIt() {
        val r = RecitationMatcher.match(ikhlas1, "قل يا هو الله احد")
        assertEquals(4, r.correctCount, "all four verse words were still said")
        assertEquals(listOf("يا"), r.extraHeard)
    }

    @Test
    fun silenceScoresZeroAndMissesEverything() {
        val r = RecitationMatcher.match(ikhlas1, "")
        assertEquals(0, r.correctCount)
        assertEquals(0f, r.accuracy)
        assertEquals(0, r.stars)
        assertTrue(r.words.all { it.status == WordStatus.MISSED })
    }

    @Test
    fun wrongOrderIsNotSilentlyAccepted() {
        val r = RecitationMatcher.match(ikhlas1, "احد الله هو قل")
        assertTrue(r.correctCount < 4, "reversed recitation must not score full marks")
    }

    @Test
    fun emptyVerseCannotDivideByZero() {
        val r = RecitationMatcher.match("", "قل")
        assertEquals(0, r.total)
        assertEquals(0f, r.accuracy)
    }

    @Test
    fun uthmaniLongVowelsMatchHowRecogniserSpellsThem() {
        listOf(
            "ٱلرَّحْمَـٰنِ" to "الرحمن",
            "ٱلْعَـٰلَمِينَ" to "العالمين",
            "ٱلْحَيَوٰةَ" to "الحياة",
            "ٱلسَّمَـٰوَٰتِ" to "السماوات",
            "أَتَىٰكَ" to "أتاك",
            "إِلَىٰ" to "إلى",
            "ءَامَنُوا۟" to "آمنوا",
            "وَٱلَّيْلِ" to "والليل",
        ).forEach { (uthmani, spoken) ->
            assertEquals(1, RecitationMatcher.match(uthmani, spoken).correctCount, "$uthmani vs $spoken")
        }
    }

    @Test
    fun realDifferenceStillFailsAfterFolding() {
        assertEquals(0, RecitationMatcher.match("ٱلسَّمَـٰوَٰتِ", "السمات").correctCount)
    }

    @Test
    fun wholeSurahResultSplitsBackIntoVerses() {
        val verses = listOf("قُلْ هُوَ ٱللَّهُ أَحَدٌ", "ٱللَّهُ ٱلصَّمَدُ")
        val r = RecitationMatcher.match(verses.joinToString(" "), "قل هو الله احد الصمد")
        val first = r.slice(0, 4)
        val second = r.slice(4, 6)
        assertEquals(3, first.stars)
        assertEquals(1, second.correctCount)
        assertEquals(WordStatus.MISSED, second.words[0].status)
    }

    @Test
    fun worksOnLongerVerseWithMiddleOmission() {
        val fatihah2 = "ٱلْحَمْدُ لِلَّهِ رَبِّ ٱلْعَـٰلَمِينَ"
        val r = RecitationMatcher.match(fatihah2, "الحمد لله العالمين")
        assertEquals(4, r.total)
        assertEquals(WordStatus.MISSED, r.words[2].status)
        assertEquals(3, r.correctCount)
    }

    @Test
    fun matchBestPicksHighestScoringRecognitionAlternative() {
        val (bestText, result) = RecitationMatcher.matchBest(
            ikhlas1,
            listOf("كل هو الله واحد", "قل هو الله احد", "قل هو"),
        )
        assertEquals("قل هو الله احد", bestText)
        assertEquals(4, result.correctCount)
        assertEquals(3, result.stars)
    }

    @Test
    fun reconcilesSplitAndMergedArabicWordBoundaries() {
        val split = RecitationMatcher.match("وَٱلَّيْلِ إِذَا يَغْشَىٰ", "و الليل اذا يغشى")
        assertEquals(3, split.correctCount)
        assertEquals(3, split.stars)

        val merged = RecitationMatcher.match("مِن شَرِّ مَا خَلَقَ", "منشر ما خلق")
        assertEquals(4, merged.correctCount)
        assertEquals(3, merged.stars)

        val strayPrefix = RecitationMatcher.match("قُلْ هُوَ ٱللَّهُ أَحَدٌ وَٱللَّهُ", "قل هو و الله احد")
        assertEquals(4, strayPrefix.correctCount)
        assertEquals(WordStatus.CORRECT, strayPrefix.words[2].status)

        val alifFused = RecitationMatcher.match("إِذَا ٱلسَّمَآءُ ٱنشَقَّتْ", "اذاالسماء انشقت")
        assertEquals(3, alifFused.correctCount)
        assertEquals(3, alifFused.stars)
    }
}

class SharedDataAndProgressTest {

    private class InMemoryStore : KeyValueStore {
        private val ints = mutableMapOf<String, Int>()
        private val bools = mutableMapOf<String, Boolean>()
        override fun getInt(key: String, default: Int) = ints[key] ?: default
        override fun putInt(key: String, value: Int) { ints[key] = value }
        override fun getBoolean(key: String, default: Boolean) = bools[key] ?: default
        override fun putBoolean(key: String, value: Boolean) { bools[key] = value }
        override fun allInts(): Map<String, Int> = ints.toMap()
    }

    @Test
    fun bundledStoriesParseWithBothLanguagesAndValidVerses() {
        val stories = Stories.parse(
            readBundledAsset("stories.json"),
            readBundledAsset("story_verses.json"),
        )
        assertEquals(30, stories.size)
        stories.forEach { story ->
            assertTrue(story.english.title.isNotBlank())
            assertTrue(story.english.paragraphs.isNotEmpty())
            assertTrue(story.indonesian.title.isNotBlank())
            assertTrue(story.indonesian.paragraphs.isNotEmpty())
            assertTrue(story.arabic.isNotBlank())
            assertTrue(story.surah in 1..114)
            assertTrue(story.verse >= 1)
        }
        assertEquals(0, Stories.tonight(30, epochDay = 30))
        assertEquals(29, Stories.tonight(30, epochDay = -1))
    }

    @Test
    fun progressKeepsOnlyBestStarsPerVerse() {
        val store = InMemoryStore()
        val progress = Progress(store)
        progress.record(112, 1, 2)
        assertEquals(2, progress.stars(112, 1))
        assertEquals(2, progress.totalStars)
        progress.record(112, 1, 1)
        assertEquals(2, progress.stars(112, 1))
        assertEquals(2, progress.totalStars)
        progress.record(112, 1, 3)
        assertEquals(3, progress.stars(112, 1))
        assertEquals(3, progress.totalStars)
        assertEquals(3, store.getInt("112:1"))

        val reloaded = Progress(store)
        assertEquals(3, reloaded.totalStars)
    }

    @Test
    fun qariAudioUrlsAreFormattedWithZeroPadding() {
        assertEquals(
            "https://everyayah.com/data/Husary_Muallim_128kbps/001007.mp3",
            QariAudioUrls.verseUrl(1, 7),
        )
        assertEquals(
            "https://everyayah.com/data/Husary_Muallim_128kbps/112004.mp3",
            QariAudioUrls.verseUrl(112, 4),
        )
        assertEquals(
            "https://audio.qurancdn.com/wbw/112_001_001.mp3",
            QariAudioUrls.wordUrl("wbw/112_001_001.mp3"),
        )
    }
}
