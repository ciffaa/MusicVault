package com.local.musicvault.data

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.local.musicvault.model.AudioTrack
import com.local.musicvault.model.DuplicateGroup
import java.security.MessageDigest

object AudioScanner {

    private val audioExtensions = setOf(
        "mp3", "flac", "wav", "ogg", "oga", "opus", "m4a", "aac", "wma", "alac", "aiff", "m4b"
    )

    fun scanAll(
        context: Context,
        folderUris: Set<Uri>,
        fileUris: Set<Uri>
    ): List<AudioTrack> {
        val result = mutableListOf<AudioTrack>()
        val seenUris = mutableSetOf<String>()
        val seenSignatures = mutableSetOf<String>()

        // 1. Системная медиабаза Android
        val mediaTracks = scanMediaStore(context)
        for (track in mediaTracks) {
            if (seenUris.add(track.uri.toString())) {
                seenSignatures.add(buildSelfSignature(track))
                result += track
            }
        }

        // 2. Папки, добавленные пользователем вручную (SAF)
        for (folderUri in folderUris) {
            scanFolderTree(context, folderUri, result, seenUris, seenSignatures)
        }

        // 3. Отдельные файлы, добавленные пользователем вручную (SAF)
        for (fileUri in fileUris) {
            if (seenUris.contains(fileUri.toString())) continue
            val track = scanSingleDocument(
                context = context,
                uri = fileUri,
                folderPath = "Выбранные файлы/",
                fallbackName = queryDisplayName(context, fileUri),
                fallbackMime = context.contentResolver.getType(fileUri),
                fallbackSize = queryFileSize(context, fileUri)
            )
            if (track != null && seenUris.add(track.uri.toString())) {
                val sig = buildSelfSignature(track)
                if (seenSignatures.add(sig)) {
                    result += track
                }
            }
        }

        return result.sortedWith(
            compareBy<AudioTrack>({ it.artist.lowercase() }, { it.album.lowercase() }, { it.title.lowercase() })
        )
    }

    fun scanTracks(context: Context): List<AudioTrack> = scanMediaStore(context)

    private fun scanMediaStore(context: Context): List<AudioTrack> {
        val result = mutableListOf<AudioTrack>()
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }

        val projection = mutableListOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.DISPLAY_NAME
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            projection += MediaStore.Audio.Media.RELATIVE_PATH
        }

        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 OR ${MediaStore.Audio.Media.DURATION} > 15000"

        runCatching {
            context.contentResolver.query(
                collection,
                projection.toTypedArray(),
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
                val nameIdx = cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
                val relIdx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
                } else -1

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idIdx)
                    val uri = ContentUris.withAppendedId(collection, id)
                    val fileName = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                    val rawTitle = cursor.getString(titleIdx)?.trim().orEmpty()
                    val rawArtist = cursor.getString(artistIdx)?.trim().orEmpty()
                    val rawAlbum = cursor.getString(albumIdx)?.trim().orEmpty()
                    val duration = cursor.getLong(durIdx)
                    val size = cursor.getLong(sizeIdx)
                    val mime = cursor.getString(mimeIdx) ?: "audio/*"
                    val relPath = if (relIdx >= 0) cursor.getString(relIdx).orEmpty() else "Музыка/"

                    if (size <= 0L) continue

                    val meta = readMetadata(context, uri)
                    val parsedFromName = parseFileName(fileName)

                    val artist = normalizeArtist(
                        meta.artist?.takeIf { it.isNotBlank() }
                            ?: rawArtist.takeIf { it.isNotBlank() && !it.equals("<unknown>", true) }
                            ?: parsedFromName.first
                    )
                    val title = meta.title?.takeIf { it.isNotBlank() }
                        ?: rawTitle.takeIf { it.isNotBlank() }
                        ?: parsedFromName.second.ifBlank { "Неизвестный трек" }
                    val album = meta.album?.takeIf { it.isNotBlank() }
                        ?: rawAlbum.takeIf { it.isNotBlank() && !it.equals("<unknown>", true) }
                        ?: "Без альбома"
                    val genre = meta.genre?.ifBlank { "Без жанра" } ?: "Без жанра"
                    val finalDuration = if (duration > 0L) duration else meta.durationMs

                    val shaPrefix = computeHeaderHash(context, uri, size)
                    val dupKey = "${normalizeKey(artist)}::${normalizeKey(title)}::${finalDuration / 2000L}"

                    result += AudioTrack(
                        id = id,
                        uri = uri,
                        title = title,
                        artist = artist,
                        album = album,
                        genre = genre,
                        durationMs = finalDuration,
                        sizeBytes = size,
                        mimeType = mime,
                        relativePath = relPath.ifBlank { "Музыка/" },
                        sha256Prefix = shaPrefix,
                        duplicateGroupKey = dupKey,
                        embeddedLyrics = meta.lyrics,
                        coverBitmap = meta.cover
                    )
                }
            }
        }
        return result
    }

    private fun scanFolderTree(
        context: Context,
        treeUri: Uri,
        result: MutableList<AudioTrack>,
        seenUris: MutableSet<String>,
        seenSignatures: MutableSet<String>
    ) {
        runCatching {
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val rootFolderName = extractFolderLabel(treeUri)
            traverseTree(
                context = context,
                treeUri = treeUri,
                parentDocId = rootDocId,
                currentPath = "$rootFolderName/",
                depth = 0,
                result = result,
                seenUris = seenUris,
                seenSignatures = seenSignatures
            )
        }
    }

    private fun traverseTree(
        context: Context,
        treeUri: Uri,
        parentDocId: String,
        currentPath: String,
        depth: Int,
        result: MutableList<AudioTrack>,
        seenUris: MutableSet<String>,
        seenSignatures: MutableSet<String>
    ) {
        if (depth > 8) return
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE
        )

        runCatching {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)

                while (cursor.moveToNext()) {
                    val docId = if (idIdx >= 0) cursor.getString(idIdx) else continue
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx).orEmpty() else ""
                    val size = if (sizeIdx >= 0) cursor.getLong(sizeIdx) else 0L

                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        val subPath = if (name.isNotBlank()) "$currentPath$name/" else currentPath
                        traverseTree(
                            context = context,
                            treeUri = treeUri,
                            parentDocId = docId,
                            currentPath = subPath,
                            depth = depth + 1,
                            result = result,
                            seenUris = seenUris,
                            seenSignatures = seenSignatures
                        )
                    } else if (isAudioFile(mime, name)) {
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                        if (seenUris.contains(docUri.toString())) continue

                        val track = scanSingleDocument(
                            context = context,
                            uri = docUri,
                            folderPath = currentPath,
                            fallbackName = name,
                            fallbackMime = mime,
                            fallbackSize = size
                        )
                        if (track != null && seenUris.add(track.uri.toString())) {
                            val sig = buildSelfSignature(track)
                            if (seenSignatures.add(sig)) {
                                result += track
                            }
                        }
                    }
                }
            }
        }
    }

    private fun scanSingleDocument(
        context: Context,
        uri: Uri,
        folderPath: String,
        fallbackName: String?,
        fallbackMime: String?,
        fallbackSize: Long
    ): AudioTrack? {
        val name = fallbackName.orEmpty()
        val mime = fallbackMime?.ifBlank { "audio/*" } ?: "audio/*"
        if (!isAudioFile(mime, name)) return null

        val size = if (fallbackSize > 0L) fallbackSize else queryFileSize(context, uri)
        val meta = readMetadata(context, uri)
        val parsed = parseFileName(name)

        val artist = normalizeArtist(meta.artist?.takeIf { it.isNotBlank() } ?: parsed.first)
        val title = meta.title?.takeIf { it.isNotBlank() }
            ?: parsed.second.ifBlank { name.substringBeforeLast('.').ifBlank { "Неизвестный трек" } }
        val album = meta.album?.takeIf { it.isNotBlank() } ?: "Без альбома"
        val genre = meta.genre?.ifBlank { "Без жанра" } ?: "Без жанра"
        val duration = meta.durationMs

        val shaPrefix = computeHeaderHash(context, uri, size)
        val dupKey = "${normalizeKey(artist)}::${normalizeKey(title)}::${duration / 2000L}"
        val stableId = -((uri.toString().hashCode().toLong() and 0x7FFFFFFFL) + 1L)

        return AudioTrack(
            id = stableId,
            uri = uri,
            title = title,
            artist = artist,
            album = album,
            genre = genre,
            durationMs = duration,
            sizeBytes = size,
            mimeType = mime,
            relativePath = folderPath,
            sha256Prefix = shaPrefix,
            duplicateGroupKey = dupKey,
            embeddedLyrics = meta.lyrics,
            coverBitmap = meta.cover
        )
    }

    fun extractFolderLabel(uri: Uri): String {
        return runCatching {
            val docId = DocumentsContract.getTreeDocumentId(uri)
            docId.substringAfter(':', docId).trim('/').ifBlank { "Папка" }
        }.getOrElse {
            uri.lastPathSegment?.substringAfter(':', "Папка") ?: "Папка"
        }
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

    private fun buildSelfSignature(track: AudioTrack): String {
        val lastFolder = track.relativePath.trim('/').substringAfterLast('/').lowercase()
        return "${track.sizeBytes}::${track.durationMs / 1000L}::${normalizeKey(track.title)}::$lastFolder"
    }

    private fun isAudioFile(mime: String?, name: String): Boolean {
        if (!mime.isNullOrBlank() && mime.startsWith("audio/", ignoreCase = true)) return true
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in audioExtensions
    }

    private fun parseFileName(fileName: String): Pair<String, String> {
        val base = fileName.substringBeforeLast('.').trim()
        val parts = base.split(Regex("\\s+[-–—]\\s+"), limit = 2)
        return if (parts.size == 2) {
            parts[0].trim() to parts[1].trim()
        } else {
            "" to base
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0).orEmpty() else ""
            }.orEmpty()
        }.getOrDefault("")
    }

    private fun queryFileSize(context: Context, uri: Uri): Long {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getLong(0) else 0L
            } ?: 0L
        }.getOrDefault(0L)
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

    private fun decodeScaledBitmap(bytes: ByteArray, reqSize: Int = 160): Bitmap? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (bounds.outWidth / sample > reqSize * 2 || bounds.outHeight / sample > reqSize * 2) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        }.getOrNull()
    }

    private data class Meta(
        val title: String?,
        val artist: String?,
        val album: String?,
        val genre: String?,
        val durationMs: Long,
        val lyrics: String?,
        val cover: Bitmap?
    )

    private fun readMetadata(context: Context, uri: Uri): Meta {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
            val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
            val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
            val genre = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)
            val dur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val lyrics = retriever.extractMetadata(1000)
            val pic = retriever.embeddedPicture?.let { decodeScaledBitmap(it) }
            Meta(title, artist, album, genre, dur, lyrics, pic)
        } catch (_: Exception) {
            Meta(null, null, null, null, 0L, null, null)
        } finally {
            runCatching { retriever.release() }
        }
    }
}
