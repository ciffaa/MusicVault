package com.local.musicvault.data

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.local.musicvault.model.AudioTrack
import com.local.musicvault.model.DuplicateGroup
import java.security.MessageDigest

object AudioScanner {

    fun scanTracks(context: Context): List<AudioTrack> {
        val result = mutableListOf<AudioTrack>()
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }

        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.RELATIVE_PATH
        )

        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0"

        context.contentResolver.query(
            collection,
            projection,
            selection,
            null,
            "${MediaStore.Audio.Media.ARTIST} ASC, ${MediaStore.Audio.Media.ALBUM} ASC"
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val durIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val sizeIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
            val mimeIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
            val relIdx = cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idIdx)
                val uri = ContentUris.withAppendedId(collection, id)
                val rawTitle = cursor.getString(titleIdx)?.trim().orEmpty()
                val rawArtist = cursor.getString(artistIdx)?.trim().orEmpty()
                val rawAlbum = cursor.getString(albumIdx)?.trim().orEmpty()
                val duration = cursor.getLong(durIdx)
                val size = cursor.getLong(sizeIdx)
                val mime = cursor.getString(mimeIdx) ?: "audio/*"
                val relPath = if (relIdx >= 0) cursor.getString(relIdx).orEmpty() else ""

                val meta = readMetadata(context, uri)
                val artist = normalizeArtist(meta.artist ?: rawArtist)
                val album = rawAlbum.ifBlank { "Без альбома" }
                val title = rawTitle.ifBlank { "Неизвестный трек" }
                val genre = meta.genre?.ifBlank { "Без жанра" } ?: "Без жанра"

                val shaPrefix = computeHeaderHash(context, uri, size)
                val dupKey = "${normalizeKey(artist)}::${normalizeKey(title)}::${duration / 2000L}"

                result += AudioTrack(
                    id = id,
                    uri = uri,
                    title = title,
                    artist = artist,
                    album = album,
                    genre = genre,
                    durationMs = duration,
                    sizeBytes = size,
                    mimeType = mime,
                    relativePath = relPath,
                    sha256Prefix = shaPrefix,
                    duplicateGroupKey = dupKey,
                    embeddedLyrics = meta.lyrics,
                    coverBitmap = meta.cover
                )
            }
        }
        return result
    }

    fun findDuplicates(tracks: List<AudioTrack>): List<DuplicateGroup> {
        val byTag = tracks.groupBy { it.duplicateGroupKey }
            .filterValues { it.size > 1 }
            .map { (key, list) ->
                DuplicateGroup(
                    key = "tag:$key",
                    label = "${list.first().artist} — ${list.first().title}",
                    tracks = list.sortedByDescending { it.sizeBytes }
                )
            }

        val byHash = tracks.filter { it.sha256Prefix.isNotBlank() }
            .groupBy { it.sha256Prefix }
            .filterValues { it.size > 1 }
            .map { (hash, list) ->
                DuplicateGroup(
                    key = "hash:$hash",
                    label = "Идентичный файл (${list.first().title})",
                    tracks = list.sortedByDescending { it.sizeBytes }
                )
            }

        return (byTag + byHash).distinctBy { group ->
            group.tracks.map { it.id }.sorted().joinToString(",")
        }
    }

    fun loadLyrics(context: Context, track: AudioTrack): String {
        if (!track.embeddedLyrics.isNullOrBlank()) return track.embeddedLyrics

        val uriStr = track.uri.toString()
        val candidates = listOf(
            uriStr.replaceAfterLast('.', "lrc"),
            uriStr.replaceAfterLast('.', "txt")
        )
        for (candidate in candidates) {
            runCatching {
                val u = Uri.parse(candidate)
                context.contentResolver.openInputStream(u)?.bufferedReader()?.use { reader ->
                    val text = reader.readText()
                    if (text.isNotBlank()) return text
                }
            }
        }
        return "Текст песни не найден в тегах и рядом с файлом."
    }

    private fun normalizeArtist(raw: String): String {
        if (raw.isBlank() || raw.equals("<unknown>", ignoreCase = true)) {
            return "Разные исполнители"
        }
        return raw.split(Regex("\\s*(feat\\.|ft\\.|,|&|x|×)\\s*", RegexOption.IGNORE_CASE))
            .first()
            .trim()
            .ifBlank { "Разные исполнители" }
    }

    private fun normalizeKey(s: String): String =
        s.lowercase()
            .replace(Regex("\\(.*?\\)|\\[.*?\\]"), "")
            .replace(Regex("[^\\p{L}\\p{N}]+"), "")

    private fun computeHeaderHash(context: Context, uri: Uri, size: Long): String {
        return runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            context.contentResolver.openInputStream(uri)?.use { input ->
                val buf = ByteArray(65536)
                val read = input.read(buf)
                if (read > 0) digest.update(buf, 0, read)
            }
            digest.update(size.toString().toByteArray())
            digest.digest().take(8).joinToString("") { "%02x".format(it) }
        }.getOrDefault("")
    }

    private data class Meta(
        val artist: String?,
        val genre: String?,
        val lyrics: String?,
        val cover: Bitmap?
    )

    private fun readMetadata(context: Context, uri: Uri): Meta {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
            val genre = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)
            val lyrics = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LYRICS)
                ?: retriever.extractMetadata(1000)
            val pic = retriever.embeddedPicture?.let { bytes ->
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }
            Meta(artist, genre, lyrics, pic)
        } catch (_: Exception) {
            Meta(null, null, null, null)
        } finally {
            runCatching { retriever.release() }
        }
    }
}
