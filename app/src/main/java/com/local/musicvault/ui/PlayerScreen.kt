package com.local.musicvault.ui

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.local.musicvault.data.AudioScanner
import com.local.musicvault.model.AudioTrack
import com.local.musicvault.model.DuplicateGroup
import com.local.musicvault.model.LibraryTab
import com.local.musicvault.player.PlayerController

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    tracks: List<AudioTrack>,
    duplicates: List<DuplicateGroup>,
    controller: PlayerController,
    onRescan: () -> Unit,
    onDeleteSelected: (Set<Long>) -> Unit
) {
    val context = LocalContext.current
    var tab by remember { mutableStateOf(LibraryTab.LIBRARY) }
    var selectedArtist by remember { mutableStateOf<String?>(null) }
    var selectedAlbum by remember { mutableStateOf<String?>(null) }
    var currentTrack by remember { mutableStateOf<AudioTrack?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var shuffleEnabled by remember { mutableStateOf(false) }
    var showLyrics by remember { mutableStateOf(false) }
    var lyricsText by remember { mutableStateOf("") }
    val markedForDelete = remember { mutableStateMapOf<Long, Boolean>() }

    DisposableEffect(controller) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val idx = controller.player.currentMediaItemIndex
                if (idx in tracks.indices) currentTrack = tracks[idx]
            }
        }
        controller.addListener(listener)
        onDispose { controller.player.removeListener(listener) }
    }

    val groupedByArtist = remember(tracks) {
        tracks.groupBy { it.artist }.toSortedMap()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("MusicVault (${tracks.size})") },
                actions = {
                    IconButton(onClick = {
                        shuffleEnabled = controller.toggleShuffle()
                        Toast.makeText(
                            context,
                            if (shuffleEnabled) "Режим: вразброс" else "Режим: по порядку",
                            Toast.LENGTH_SHORT
                        ).show()
                    }) {
                        Icon(Icons.Default.Shuffle, contentDescription = "Вразброс")
                    }
                    IconButton(onClick = onRescan) {
                        Icon(Icons.Default.Refresh, contentDescription = "Обновить")
                    }
                }
            )
        },
        bottomBar = {
            Column {
                currentTrack?.let { track ->
                    MiniPlayerBar(
                        track = track,
                        isPlaying = isPlaying,
                        onToggle = { controller.togglePlayPause() },
                        onPrev = { controller.previous() },
                        onNext = { controller.next() },
                        onOpenLyrics = {
                            lyricsText = AudioScanner.loadLyrics(context, track)
                            showLyrics = true
                        }
                    )
                }
                NavigationBar {
                    LibraryTab.entries.forEach { item ->
                        NavigationBarItem(
                            selected = tab == item,
                            onClick = {
                                tab = item
                                selectedArtist = null
                                selectedAlbum = null
                            },
                            label = { Text(item.title) },
                            icon = {
                                Icon(
                                    when (item) {
                                        LibraryTab.LIBRARY -> Icons.Default.FolderCopy
                                        LibraryTab.ALL_SHUFFLE -> Icons.Default.Casino
                                        LibraryTab.DUPLICATES -> Icons.Default.DeleteSweep
                                    },
                                    contentDescription = item.title
                                )
                            }
                        )
                    }
                }
            }
        }
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (tab) {
                LibraryTab.LIBRARY -> StructureView(
                    groupedByArtist = groupedByArtist,
                    selectedArtist = selectedArtist,
                    selectedAlbum = selectedAlbum,
                    onSelectArtist = { selectedArtist = it; selectedAlbum = null },
                    onSelectAlbum = { selectedAlbum = it },
                    onBack = {
                        if (selectedAlbum != null) selectedAlbum = null else selectedArtist = null
                    },
                    onPlayTracks = { list, idx ->
                        currentTrack = list[idx]
                        controller.playQueue(list, idx, shuffleEnabled)
                    }
                )

                LibraryTab.ALL_SHUFFLE -> {
                    Column(Modifier.fillMaxSize().padding(16.dp)) {
                        Button(
                            onClick = {
                                if (tracks.isNotEmpty()) {
                                    val shuffled = tracks.shuffled()
                                    currentTrack = shuffled.first()
                                    controller.playQueue(shuffled, 0, true)
                                    shuffleEnabled = true
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Shuffle, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Запустить всё вразброс")
                        }
                        Spacer(Modifier.height(12.dp))
                        LazyColumn {
                            items(tracks, key = { it.id }) { track ->
                                TrackRow(track) {
                                    val idx = tracks.indexOf(track)
                                    currentTrack = track
                                    controller.playQueue(tracks, idx, shuffleEnabled)
                                }
                            }
                        }
                    }
                }

                LibraryTab.DUPLICATES -> DuplicatesView(
                    groups = duplicates,
                    markedForDelete = markedForDelete,
                    onDeleteMarked = {
                        val ids = markedForDelete.filterValues { it }.keys
                        if (ids.isEmpty()) {
                            Toast.makeText(context, "Отметьте дубли под удаление", Toast.LENGTH_SHORT).show()
                        } else {
                            onDeleteSelected(ids)
                            markedForDelete.clear()
                        }
                    }
                )
            }
        }
    }

    if (showLyrics && currentTrack != null) {
        AlertDialog(
            onDismissRequest = { showLyrics = false },
            title = { Text("Текст: ${currentTrack!!.title}") },
            text = {
                Text(
                    lyricsText,
                    modifier = Modifier.verticalScroll(rememberScrollState())
                )
            },
            confirmButton = {
                TextButton(onClick = { showLyrics = false }) { Text("Закрыть") }
            }
        )
    }
}

@Composable
private fun StructureView(
    groupedByArtist: Map<String, List<AudioTrack>>,
    selectedArtist: String?,
    selectedAlbum: String?,
    onSelectArtist: (String) -> Unit,
    onSelectAlbum: (String) -> Unit,
    onBack: () -> Unit,
    onPlayTracks: (List<AudioTrack>, Int) -> Unit
) {
    Column(Modifier.fillMaxSize()) {
        if (selectedArtist != null) {
            Row(
                Modifier.fillMaxWidth().padding(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
                }
                Text(
                    text = if (selectedAlbum != null) "$selectedArtist / $selectedAlbum" else selectedArtist,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        when {
            selectedArtist == null -> {
                LazyColumn {
                    items(groupedByArtist.keys.toList()) { artist ->
                        val count = groupedByArtist[artist]?.size ?: 0
                        ListItem(
                            headlineContent = { Text(artist) },
                            supportingContent = { Text("Треков: $count") },
                            leadingContent = { Icon(Icons.Default.Folder, contentDescription = null) },
                            modifier = Modifier.clickable { onSelectArtist(artist) }
                        )
                    }
                }
            }

            selectedAlbum == null -> {
                val albums = groupedByArtist[selectedArtist].orEmpty().groupBy { it.album }.toSortedMap()
                LazyColumn {
                    items(albums.keys.toList()) { album ->
                        val count = albums[album]?.size ?: 0
                        ListItem(
                            headlineContent = { Text(album) },
                            supportingContent = { Text("Треков: $count") },
                            leadingContent = { Icon(Icons.Default.Album, contentDescription = null) },
                            modifier = Modifier.clickable { onSelectAlbum(album) }
                        )
                    }
                }
            }

            else -> {
                val list = groupedByArtist[selectedArtist].orEmpty().filter { it.album == selectedAlbum }
                LazyColumn {
                    items(list.size) { idx ->
                        val track = list[idx]
                        TrackRow(track) { onPlayTracks(list, idx) }
                    }
                }
            }
        }
    }
}

@Composable
private fun DuplicatesView(
    groups: List<DuplicateGroup>,
    markedForDelete: MutableMap<Long, Boolean>,
    onDeleteMarked: () -> Unit
) {
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Button(
            onClick = onDeleteMarked,
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.Delete, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Удалить отмеченные (${markedForDelete.count { it.value }})")
        }
        Spacer(Modifier.height(8.dp))
        if (groups.isEmpty()) {
            Text("Дубликаты не найдены.")
        } else {
            LazyColumn {
                items(groups, key = { it.key }) { group ->
                    Card(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Column(Modifier.padding(12.dp)) {
                            Text(group.label, fontWeight = FontWeight.Bold)
                            group.tracks.forEachIndexed { idx, track ->
                                val checked = markedForDelete[track.id] ?: (idx > 0)
                                LaunchedEffect(track.id) {
                                    if (!markedForDelete.containsKey(track.id) && idx > 0) {
                                        markedForDelete[track.id] = true
                                    }
                                }
                                Row(
                                    Modifier.fillMaxWidth().padding(top = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = checked,
                                        onCheckedChange = { markedForDelete[track.id] = it }
                                    )
                                    Column(Modifier.weight(1f)) {
                                        Text("${track.sizeBytes / 1024} KB • ${track.mimeType}")
                                        Text(track.relativePath, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackRow(track: AudioTrack, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(track.title) },
        supportingContent = { Text("${track.artist} • ${track.album} • ${track.genre}") },
        leadingContent = {
            val bmp = track.coverBitmap
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = null,
                    modifier = Modifier.size(44.dp)
                )
            } else {
                Icon(Icons.Default.MusicNote, contentDescription = null)
            }
        },
        modifier = Modifier.clickable(onClick = onClick)
    )
}

@Composable
private fun MiniPlayerBar(
    track: AudioTrack,
    isPlaying: Boolean,
    onToggle: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onOpenLyrics: () -> Unit
) {
    Surface(tonalElevation = 6.dp) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(track.title, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(track.artist, style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
            IconButton(onClick = onOpenLyrics) {
                Icon(Icons.Default.Lyrics, contentDescription = "Текст")
            }
            IconButton(onClick = onPrev) {
                Icon(Icons.Default.SkipPrevious, contentDescription = "Назад")
            }
            IconButton(onClick = onToggle) {
                Icon(
                    if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = "Пауза"
                )
            }
            IconButton(onClick = onNext) {
                Icon(Icons.Default.SkipNext, contentDescription = "Далее")
            }
        }
    }
}
