package com.singgih.quranreciter.data

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.setValue
import com.singgih.quranreciter.platform.KeyValueStore

/** Best stars earned per verse, kept on the device. Reads are Compose state. */
@Stable
class Progress(private val store: KeyValueStore) {

    private val best = mutableStateMapOf<String, Int>()
    private val surahTotals = mutableStateMapOf<Int, Int>()

    var totalStars by mutableIntStateOf(0)
        private set

    init {
        var total = 0
        for ((key, value) in store.allInts()) {
            best[key] = value
            val surah = key.substringBefore(':').toIntOrNull()
            if (surah != null) {
                surahTotals[surah] = (surahTotals[surah] ?: 0) + value
                total += value
            }
        }
        totalStars = total
    }

    fun stars(surah: Int, verse: Int) = best["$surah:$verse"] ?: 0

    fun stars(surah: Surah) = surahTotals[surah.number] ?: 0

    /** Keeps the best attempt; a worse one never takes stars away. */
    fun record(surah: Int, verse: Int, stars: Int) {
        val key = "$surah:$verse"
        val previous = best[key] ?: 0
        if (stars <= previous) return
        val delta = stars - previous
        best[key] = stars
        surahTotals[surah] = (surahTotals[surah] ?: 0) + delta
        totalStars += delta
        store.putInt(key, stars)
    }
}
