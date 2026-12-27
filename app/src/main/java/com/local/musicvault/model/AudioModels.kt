package com.local.musicvault.model

import android.net.Uri

data class AudioTrack(
    val id: Long,
    val uri: Uri,
    val albumId: Long,
    val fileName: String,
    val title: String,
    val artist: String,
    val album: String,
    val genre: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val mimeType: String,
    val relativePath: String,
    val duplicateGroupKey: String
)

data class DuplicateGroup(
    val key: String,
    val label: String,
    val reason: String,
    val tracks: List<AudioTrack>
)

enum class LibraryTab(val title: String) {
    LIBRARY("Структура"),
    DUPLICATES("Дубли")
}

enum class StructureMode(val title: String) {
    ARTISTS("Авторы"),
    ALBUMS("Альбомы"),
    FOLDERS("Папки"),
    ALL("Все треки")
}

enum class AppThemeMode(val title: String) {
    DARK("Тёмная"),
    LIGHT("Светлая"),
    GREEN("Зелёная"),
    NOTHING_OS("Nothing OS")
}
