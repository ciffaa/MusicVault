package com.local.musicvault.model

import android.graphics.Bitmap
import android.net.Uri

data class AudioTrack(
    val id: Long,
    val uri: Uri,
    val title: String,
    val artist: String,
    val album: String,
    val genre: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val mimeType: String,
    val relativePath: String,
    val sha256Prefix: String,
    val duplicateGroupKey: String,
    val embeddedLyrics: String?,
    val coverBitmap: Bitmap?
)

data class DuplicateGroup(
    val key: String,
    val label: String,
    val tracks: List<AudioTrack>
)

enum class LibraryTab(val title: String) {
    LIBRARY("Структура"),
    DUPLICATES("Дубли")
}

enum class AppThemeMode(val title: String) {
    DARK("Тёмная"),
    LIGHT("Светлая"),
    GREEN("Зелёная"),
    NOTHING_OS("Nothing OS")
}
