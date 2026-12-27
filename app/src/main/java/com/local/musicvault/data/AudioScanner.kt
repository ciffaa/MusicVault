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
import android.util.LruCache
import android.util.Size
import com.local.musicvault.model.AudioTrack
import com.local.musicvault.model.DuplicateGroup
import java.nio.charset.Charset
import java.security.MessageDigest

object CoverArtLoader {
    private val cache = object : LruCache<String, Bitmap>(16 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            (value.allocationByteCount / 1024).coerceAtLeast(1)
    }

    fun getCached(track: AudioTrack, reqSize: Int): Bitmap? {
        return cache.get(cacheKey(track, reqSize))
    }

    fun loadCover(context: Context, track: AudioTrack, reqSize: Int = 256): Bitmap? {
        val key = cacheKey(track, reqSize)
        cache.get(key)?.let { return it }

        val loaded = loadFromThumbnail(context, track, reqSize)
            ?: loadFromAlbumArt(context, track, reqSize)
            ?: loadFromRetriever(context, track.uri, reqSize)

        if (loaded != null) {
            cache.put(key, loaded)
        }
        return loaded
    }

    private fun cacheKey(track: AudioTrack, reqSize: Int): String {
        return if (track.albumId > 0L) {
            "alb_${track.albumId}_$reqSize"
        } else {
            "uri_${track.uri}_$reqSize"
        }
    }

    private fun loadFromThumbnail(context: Context, track: AudioTrack, reqSize: Int): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return runCatching {
            context.contentResolver.loadThumbnail(track.uri, Size(reqSize, reqSize), null)
        }.getOrNull()
    }

    private fun loadFromAlbumArt(context: Context, track: AudioTrack, reqSize: Int): Bitmap? {
        if (track.albumId <= 0L) return null
        return runCatching {
            val artUri = ContentUris.withAppendedId(
                Uri.parse("content://media/external/audio/albumart"),
                track.albumId
            )
            context.contentResolver.openInputStream(artUri)?.use { input ->
                val bytes = input.readBytes()
                decodeScaledBitmap(bytes, reqSize)
            }
        }.getOrNull()
    }

    private fun loadFromRetriever(context: Context, uri: Uri, reqSize: Int): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            retriever.embeddedPicture?.let { decodeScaledBitmap(it, reqSize) }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun decodeScaledBitmap(bytes: ByteArray, reqSize: Int): Bitmap? {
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
}

object AudioScanner {

    private val audioExtensions = setOf(
        "mp3", "flac", "wav", "ogg", "oga", "opus", "m4a", "aac", "wma", "alac", "aiff", "m4b"
    )

    fun scanAllFast(
        context: Context,
        folderUris: Set<Uri>,
        fileUris: Set<Uri>
    ): List<AudioTrack> {
        val result = mutableListOf<AudioTrack>()
        val seenUris = mutableSetOf<String>()
        val seenNameAndSize = mutableSetOf<String>()

        // 1. Мгновенное чтение из системной медиабазы Android (без открытия каждого файла)
        val mediaTracks = scanMediaStoreFast(context, seenNameAndSize)
        for (track in mediaTracks) {
            if (seenUris.add(track.uri.toString())) {
                result += track
            }
        }

        // 2. Папки, добавленные пользователем вручную (только отсутствующие в MediaStore)
        for (folderUri in folderUris) {
            scanFolderTreeFast(context, folderUri, result, seenUris, seenNameAndSize)
        }

        // 3. Отдельные файлы, добавленные вручную
        for (fileUri in fileUris) {
            if (seenUris.contains(fileUri.toString())) continue
            val name = queryDisplayName(context, fileUri)
            val size = queryFileSize(context, fileUri)
            val mime = context.contentResolver.getType(fileUri) ?: "audio/*"
            val track = buildSafTrack(
                uri = fileUri,
                folderPath = "Выбранные файлы/",
                fileName = name,
                mime = mime,
                size = size
            )
            if (track != null && seenUris.add(track.uri.toString())) {
                val sig = "${normalizeKey(name.substringBeforeLast('.'))}::$size"
                if (seenNameAndSize.add(sig)) {
                    result += track
                }
            }
        }

        return result.sortedWith(
            compareBy<AudioTrack>(
                { it.artist.lowercase() },
                { it.album.lowercase() },
                { it.title.lowercase() }
            )
        )
    }

    private fun scanMediaStoreFast(
        context: Context,
        seenNameAndSize: MutableSet<String>
    ): List<AudioTrack> {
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
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.DISPLAY_NAME
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            projection += MediaStore.Audio.Media.RELATIVE_PATH
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            projection += MediaStore.Audio.Media.GENRE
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
                val albumIdIdx = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM_ID)
                val durIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val sizeIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                val mimeIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
                val nameIdx = cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
                val relIdx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
                } else -1
                val genreIdx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.GENRE)
                } else -1

                while (cursor.moveToNext()) {
                    val size = cursor.getLong(sizeIdx)
                    if (size <= 0L) continue

                    val id = cursor.getLong(idIdx)
                    val uri = ContentUris.withAppendedId(collection, id)
                    val fileName = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                    val rawTitle = cursor.getString(titleIdx)?.trim().orEmpty()
                    val rawArtist = cursor.getString(artistIdx)?.trim().orEmpty()
                    val rawAlbum = cursor.getString(albumIdx)?.trim().orEmpty()
                    val albumId = if (albumIdIdx >= 0) cursor.getLong(albumIdIdx) else -1L
                    val duration = cursor.getLong(durIdx)
                    val mime = cursor.getString(mimeIdx) ?: "audio/*"
                    val relPath = if (relIdx >= 0) cursor.getString(relIdx).orEmpty() else "Музыка/"
                    val rawGenre = if (genreIdx >= 0) cursor.getString(genreIdx).orEmpty().trim() else ""

                    val parsedFromName = parseFileName(fileName)
                    val hasValidArtist = rawArtist.isNotBlank() && !rawArtist.equals("<unknown>", true)
                    val artist = normalizeArtist(if (hasValidArtist) rawArtist else parsedFromName.first)
                    val title = rawTitle.takeIf { it.isNotBlank() }
                        ?: parsedFromName.second.ifBlank {
                            fileName.substringBeforeLast('.').ifBlank { "Неизвестный трек" }
                        }
                    val album = rawAlbum.takeIf { it.isNotBlank() && !it.equals("<unknown>", true) }
                        ?: "Без альбома"
                    val genre = rawGenre.ifBlank { "Без жанра" }
                    val dupKey = "${normalizeKey(artist)}::${normalizeKey(title)}::${duration / 2000L}"

                    if (fileName.isNotBlank()) {
                        seenNameAndSize.add("${normalizeKey(fileName.substringBeforeLast('.'))}::$size")
                    }

                    result += AudioTrack(
                        id = id,
                        uri = uri,
                        albumId = albumId,
                        title = title,
                        artist = artist,
                        album = album,
                        genre = genre,
                        durationMs = duration,
                        sizeBytes = size,
                        mimeType = mime,
                        relativePath = relPath.ifBlank { "Музыка/" },
                        duplicateGroupKey = dupKey
                    )
                }
            }
        }
        return result
    }

    private fun scanFolderTreeFast(
        context: Context,
        treeUri: Uri,
        result: MutableList<AudioTrack>,
        seenUris: MutableSet<String>,
        seenNameAndSize: MutableSet<String>
    ) {
        runCatching {
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val rootFolderName = extractFolderLabel(treeUri)
            traverseTreeFast(
                context = context,
                treeUri = treeUri,
                parentDocId = rootDocId,
                currentPath = "$rootFolderName/",
                depth = 0,
                result = result,
                seenUris = seenUris,
                seenNameAndSize = seenNameAndSize
            )
        }
    }

    private fun traverseTreeFast(
        context: Context,
        treeUri: Uri,
        parentDocId: String,
        currentPath: String,
        depth: Int,
        result: MutableList<AudioTrack>,
        seenUris: MutableSet<String>,
        seenNameAndSize: MutableSet<String>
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
                        traverseTreeFast(
                            context = context,
                            treeUri = treeUri,
                            parentDocId = docId,
                            currentPath = subPath,
                            depth = depth + 1,
                            result = result,
                            seenUris = seenUris,
                            seenNameAndSize = seenNameAndSize
                        )
                    } else if (isAudioFile(mime, name)) {
                        val sig = "${normalizeKey(name.substringBeforeLast('.'))}::$size"
                        if (size > 0L && seenNameAndSize.contains(sig)) continue

                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                        if (seenUris.contains(docUri.toString())) continue

                        val track = buildSafTrack(
                            uri = docUri,
                            folderPath = currentPath,
                            fileName = name,
                            mime = mime,
                            size = size
                        )
                        if (track != null && seenUris.add(track.uri.toString())) {
                            seenNameAndSize.add(sig)
                            result += track
                        }
                    }
                }
            }
        }
    }

    private fun buildSafTrack(
        uri: Uri,
        folderPath: String,
        fileName: String,
        mime: String?,
        size: Long
    ): AudioTrack? {
        if (!isAudioFile(mime, fileName)) return null
        val parsed = parseFileName(fileName)
        val artist = normalizeArtist(parsed.first)
        val title = parsed.second.ifBlank {
            fileName.substringBeforeLast('.').ifBlank { "Неизвестный трек" }
        }
        val album = folderPath.trim('/').substringAfterLast('/').ifBlank { "Без альбома" }
        val dupKey = "${normalizeKey(artist)}::${normalizeKey(title)}::0"
        val stableId = -((uri.toString().hashCode().toLong() and 0x7FFFFFFFL) + 1L)

        return AudioTrack(
            id = stableId,
            uri = uri,
            albumId = -1L,
            title = title,
            artist = artist,
            album = album,
            genre = "Без жанра",
            durationMs = 0L,
            sizeBytes = size,
            mimeType = mime?.ifBlank { "audio/*" } ?: "audio/*",
            relativePath = folderPath,
            duplicateGroupKey = dupKey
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

    /**
     * Быстрый поиск дублей:
     * 1) по названию + автору + длительности (в памяти);
     * 2) по SHA-256 первых 64КБ, но ТОЛЬКО для файлов с совпадающим размером.
     */
    fun findDuplicatesFast(context: Context, tracks: List<AudioTrack>): List<DuplicateGroup> {
        val byTag = tracks
            .filter { normalizeKey(it.title).length >= 2 }
            .groupBy { it.duplicateGroupKey }
            .filterValues { it.size > 1 }
            .map { (key, list) ->
                DuplicateGroup(
                    key = "tag:$key",
                    label = "${list.first().artist} — ${list.first().title}",
                    tracks = list.sortedByDescending { it.sizeBytes }
                )
            }

        val sameSizeCandidates = tracks
            .filter { it.sizeBytes > 10_000L }
            .groupBy { it.sizeBytes }
            .filterValues { it.size > 1 }
            .values
            .flatten()

        val byHash = sameSizeCandidates
            .mapNotNull { track ->
                val hash = computeHeaderHash(context, track.uri, track.sizeBytes)
                if (hash.isNotBlank()) hash to track else null
            }
            .groupBy({ it.first }, { it.second })
            .filterValues { it.size > 1 }
            .map { (hash, list) ->
                DuplicateGroup(
                    key = "hash:$hash",
                    label = "Идентичный файл (${list.first().title})",
                    tracks = list.sortedByDescending { it.sizeBytes }
                )
            }

        return (byHash + byTag).distinctBy { group ->
            group.tracks.map { it.id }.sorted().joinToString(",")
        }
    }

    fun loadLyrics(context: Context, track: AudioTrack): String {
        // 1. Встроенный текст через MediaMetadataRetriever
        val fromRetriever = runCatching {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(context, track.uri)
                r.extractMetadata(1000)
            } finally {
                runCatching { r.release() }
            }
        }.getOrNull()
        if (!fromRetriever.isNullOrBlank()) return fromRetriever.trim()

        // 2. Прямое чтение ID3v2 USLT (MP3) или Vorbis LYRICS (FLAC/OGG) из заголовка файла
        val fromTags = extractLyricsFromHeader(context, track.uri)
        if (!fromTags.isNullOrBlank()) return fromTags.trim()

        // 3. Файлы .lrc / .txt рядом (если URI поддерживает)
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
                    if (text.isNotBlank()) return text.trim()
                }
            }
        }
        return "Текст песни не найден в тегах файла и рядом в .lrc / .txt."
    }

    private fun extractLyricsFromHeader(context: Context, uri: Uri): String? {
        return runCatching {
            val header = context.contentResolver.openInputStream(uri)?.use { input ->
                val buf = ByteArray(262_144)
                var total = 0
                while (total < buf.size) {
                    val read = input.read(buf, total, buf.size - total)
                    if (read <= 0) break
                    total += read
                }
                if (total > 0) buf.copyOf(total) else null
            } ?: return null

            parseId3Uslt(header) ?: parseVorbisLyrics(header)
        }.getOrNull()
    }

    private fun parseId3Uslt(bytes: ByteArray): String? {
        if (bytes.size < 10) return null
        if (bytes[0].toInt() != 'I'.code || bytes[1].toInt() != 'D'.code || bytes[2].toInt() != '3'.code) {
            return null
        }
        val major = bytes[3].toInt() and 0xFF
        val tagSize = ((bytes[6].toInt() and 0x7F) shl 21) or
            ((bytes[7].toInt() and 0x7F) shl 14) or
            ((bytes[8].toInt() and 0x7F) shl 7) or
            (bytes[9].toInt() and 0x7F)
        val limit = minOf(bytes.size, 10 + tagSize)
        var pos = 10

        while (pos + 10 <= limit) {
            val frameId = String(bytes, pos, 4, Charsets.ISO_8859_1)
            if (frameId.all { it == '\u0000' }) break

            val frameSize = if (major >= 4) {
                ((bytes[pos + 4].toInt() and 0x7F) shl 21) or
                    ((bytes[pos + 5].toInt() and 0x7F) shl 14) or
                    ((bytes[pos + 6].toInt() and 0x7F) shl 7) or
                    (bytes[pos + 7].toInt() and 0x7F)
            } else {
                ((bytes[pos + 4].toInt() and 0xFF) shl 24) or
                    ((bytes[pos + 5].toInt() and 0xFF) shl 16) or
                    ((bytes[pos + 6].toInt() and 0xFF) shl 8) or
                    (bytes[pos + 7].toInt() and 0xFF)
            }

            if (frameSize <= 0 || pos + 10 + frameSize > limit) break

            if (frameId == "USLT" && frameSize > 5) {
                val dataStart = pos + 10
                val dataEnd = dataStart + frameSize
                val encoding = bytes[dataStart].toInt() and 0xFF
                var idx = dataStart + 4 // пропуск encoding (1) + language (3)
                val charset: Charset = when (encoding) {
                    1 -> Charsets.UTF_16
                    2 -> Charsets.UTF_16BE
                    3 -> Charsets.UTF_8
                    else -> Charsets.ISO_8859_1
                }
                if (encoding == 1 || encoding == 2) {
                    while (idx + 1 < dataEnd) {
                        if (bytes[idx].toInt() == 0 && bytes[idx + 1].toInt() == 0) {
                            idx += 2
                            break
                        }
                        idx += 2
                    }
                } else {
                    while (idx < dataEnd) {
                        if (bytes[idx].toInt() == 0) {
                            idx += 1
                            break
                        }
                        idx++
                    }
                }
                if (idx < dataEnd) {
                    val text = String(bytes, idx, dataEnd - idx, charset).trim('\u0000', ' ', '\n', '\r')
                    if (text.isNotBlank()) return text
                }
            }
            pos += 10 + frameSize
        }
        return null
    }

    private fun parseVorbisLyrics(bytes: ByteArray): String? {
        val text = String(bytes, Charsets.UTF_8)
        val markers = listOf("LYRICS=", "UNSYNCEDLYRICS=", "lyrics=", "unsyncedlyrics=")
        for (marker in markers) {
            val idx = text.indexOf(marker)
            if (idx >= 4) {
                val start = idx + marker.length
                val end = text.indexOf('\u0000', start).takeIf { it > start } ?: minOf(text.length, start + 6000)
                val candidate = text.substring(start, end)
                    .substringBefore("VENDOR")
                    .trim()
                if (candidate.length > 10) return candidate
            }
        }
        return null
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
}
