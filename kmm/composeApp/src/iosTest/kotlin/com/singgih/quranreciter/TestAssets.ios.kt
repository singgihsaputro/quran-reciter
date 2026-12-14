@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.singgih.quranreciter

import platform.Foundation.NSFileManager
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.stringWithContentsOfFile

actual fun readBundledAsset(name: String): String {
    val envDir = NSProcessInfo.processInfo.environment["QURAN_ASSETS_DIR"] as? String
    val cwd = NSFileManager.defaultManager.currentDirectoryPath
    val candidates = buildList {
        if (envDir != null) add("$envDir/$name")
        add("$cwd/src/commonMain/composeResources/files/$name")
        add("$cwd/composeApp/src/commonMain/composeResources/files/$name")
    }
    for (path in candidates) {
        if (NSFileManager.defaultManager.fileExistsAtPath(path)) {
            return NSString.stringWithContentsOfFile(path, NSUTF8StringEncoding, null)
                ?: error("Failed to read $path")
        }
    }
    error("Asset $name not found in $candidates")
}
