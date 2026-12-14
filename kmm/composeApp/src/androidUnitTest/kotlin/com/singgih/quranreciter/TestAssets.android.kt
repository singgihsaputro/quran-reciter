package com.singgih.quranreciter

import java.io.File

actual fun readBundledAsset(name: String): String {
    val candidates = listOf(
        File("src/commonMain/composeResources/files/$name"),
        File("composeApp/src/commonMain/composeResources/files/$name"),
    )
    val file = candidates.firstOrNull { it.exists() }
        ?: error("Asset $name not found in ${candidates.map { it.absolutePath }}")
    return file.readText()
}
