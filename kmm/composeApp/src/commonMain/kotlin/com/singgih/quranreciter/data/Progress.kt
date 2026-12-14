package com.singgih.quranreciter.data

import androidx.compose.runtime.mutableStateMapOf
import com.singgih.quranreciter.platform.KeyValueStore

/** Best stars earned per verse, kept on the device. Reads are Compose state. */
class Progress(private val store: KeyValueStore) {

    private val best = mutableStateMapOf<String, Int>().apply {
        putAll(store.allInts())
    }

    fun stars(surah: Int, verse: Int) = best["$surah:$verse"] ?: 0

    fun stars(surah: Surah) = surah.verses.sumOf { stars(surah.number, it.number) }

    /** Keeps the best attempt; a worse one never takes stars away. */
    fun record(surah: Int, verse: Int, stars: Int) {
        val key = "$surah:$verse"
        if (stars <= (best[key] ?: 0)) return
        best[key] = stars
        store.putInt(key, stars)
    }
}
