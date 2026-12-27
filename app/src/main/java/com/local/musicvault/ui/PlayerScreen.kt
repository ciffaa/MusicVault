package com.local.musicvault.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.local.musicvault.data.AudioScanner
import com.local.musicvault.model.AppThemeMode
import com.local.musicvault.model.AudioTrack
import com.local.musicvault.model.DuplicateGroup
import com.local.musicvault.model.LibraryTab
import com.local.musicvault.player.PlayerController
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    tracks: List<AudioTrack>,
    duplicates: List<DuplicateGroup>,
    pickedFolders: List<Pair<String, String>>,
    isScanning: Boolean,
    controller: PlayerController,
    themeMode: AppThemeMode,
    onThemeChange: (AppThemeMode) -> Unit,
    onPickFolder: () -> Unit,
    onPickFiles: () -> Unit,
    onRemovePickedFolder: (String) -> Unit,
    onRescan: () -> Unit,
    onDeleteSelected: (Set<Long>) -> Unit
) {
    val context = LocalContext.current
    val isNothing = themeMode == AppThemeMode.NOTHING_OS
    var tab by remember { mutableStateOf(LibraryTab.LIBRARY) }
    var selectedArtist by remember { mutableStateOf<String?>(null) }
    var selectedAlbum by remember { mutableStateOf<String?>(null) }
    var currentTrack by remember { mutableStateOf<AudioTrack?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var shuffleEnabled by remember { mutableStateOf(false) }
    var showShuffleBadge by remember { mutableStateOf(false) }
    var showLyrics by remember { mutableStateOf(false) }
    var lyricsText by remember { mutableStateOf("") }
    var showSettings by remember { mutableStateOf(false) }
    var activeFolderFilter by remember { mutableStateOf<String?>(null) }
    val markedForDelete = remember { mutableStateMapOf<Long, Boolean>() }

    val latestTracks by rememberUpdatedState(tracks)

    LaunchedEffect(showShuffleBadge) {
        if (showShuffleBadge) {
            delay(500L)
            showShuffleBadge = false
        }
    }

    DisposableEffect(controller) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val uri = mediaItem?.localConfiguration?.uri ?: return
                latestTracks.firstOrNull { it.uri == uri }?.let { currentTrack = it }
            }
        }
        controller.addListener(listener)
        onDispose { controller.player.removeListener(listener) }
    }

    val visibleTracks = remember(tracks, activeFolderFilter) {
        if (activeFolderFilter.isNullOrBlank()) {
            tracks
        } else {
            tracks.filter { it.relativePath.contains(activeFolderFilter!!, ignoreCase = true) }
        }
    }

    val groupedByArtist = remember(visibleTracks) {
        visibleTracks.groupBy { it.artist }.toSortedMap()
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (isNothing) {
                                Box(
                                    Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFFD71921))
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Column {
                                Text(
                                    text = if (isNothing) {
                                        "MUSICVAULT [${visibleTracks.size}]"
                                    } else {
                                        "MusicVault (${visibleTracks.size})"
                                    }
                                )
                                if (!activeFolderFilter.isNullOrBlank()) {
                                    Text(
                                        text = if (isNothing) {
                                            "DIR // $activeFolderFilter"
                                        } else {
                                            "Папка: $activeFolderFilter"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    },
                    actions = {
                        IconButton(onClick = {
                            shuffleEnabled = controller.toggleShuffle()
                            showShuffleBadge = true
                            if (visibleTracks.isNotEmpty() && shuffleEnabled) {
                                val shuffled = visibleTracks.shuffled()
                                currentTrack = shuffled.first()
                                controller.playQueue(shuffled, 0, true)
                            }
                        }) {
                            Icon(
                                Icons.Default.Shuffle,
                                contentDescription = "Случайно",
                                tint = if (shuffleEnabled) MaterialTheme.colorScheme.primary else LocalContentColor.current
                            )
                        }
                        IconButton(onClick = onRescan) {
                            Icon(Icons.Default.Refresh, contentDescription = "Обновить")
                        }
                        IconButton(onClick = { showSettings = true }) {
                            Icon(Icons.Default.Settings, contentDescription = "Настройки")
                        }
                    }
                )
                if (isScanning) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        },
        bottomBar = {
            Column {
                currentTrack?.let { track ->
                    MiniPlayerBar(
                        track = track,
                        isPlaying = isPlaying,
                        isNothing = isNothing,
                        onToggle = { controller.togglePlayPause() },
                        onPrev = { controller.previous() },
                        onNext = { controller.next() },
                        onOpenLyrics = {
                            lyricsText = AudioScanner.loadLyrics(context, track)
                            showLyrics = true
                        }
                    )
                }
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface
                ) {
                    LibraryTab.entries.forEach { item ->
                        NavigationBarItem(
                            selected = tab == item,
                            onClick = {
                                tab = item
                                selectedArtist = null
                                selectedAlbum = null
                            },
                            label = {
                                Text(if (isNothing) item.title.uppercase() else item.title)
                            },
                            icon = {
                                Icon(
                                    when (item) {
                                        LibraryTab.LIBRARY -> Icons.Default.FolderCopy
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
                LibraryTab.LIBRARY -> {
                    if (visibleTracks.isEmpty() && !isScanning) {
                        EmptyLibraryView(
                            isNothing = isNothing,
                            hasFolderFilter = !activeFolderFilter.isNullOrBlank(),
                            onClearFilter = { activeFolderFilter = null },
                            onPickFolder = onPickFolder,
                            onPickFiles = onPickFiles,
                            onRescan = onRescan
                        )
                    } else {
                        StructureView(
                            groupedByArtist = groupedByArtist,
                            selectedArtist = selectedArtist,
                            selectedAlbum = selectedAlbum,
                            isNothing = isNothing,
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
                    }
                }

                LibraryTab.DUPLICATES -> DuplicatesView(
                    groups = duplicates,
                    isNothing = isNothing,
                    markedForDelete = markedForDelete,
                    onDeleteMarked = {
                        val ids = markedForDelete.filterValues { it }.keys
                        if (ids.isNotEmpty()) {
                            onDeleteSelected(ids)
                            markedForDelete.clear()
                        }
                    }
                )
            }

            AnimatedVisibility(
                visible = showShuffleBadge,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                ) {
                    Text(
                        text = if (shuffleEnabled) {
                            if (isNothing) "СЛУЧАЙНО ●" else "Случайно"
                        } else {
                            if (isNothing) "ПО ПОРЯДКУ" else "По порядку"
                        },
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }

    if (showSettings) {
        SettingsSheet(
            tracks = tracks,
            pickedFolders = pickedFolders,
            controller = controller,
            themeMode = themeMode,
            activeFolderFilter = activeFolderFilter,
            onSelectFolder = { activeFolderFilter = it },
            onPickFolder = onPickFolder,
            onPickFiles = onPickFiles,
            onRemovePickedFolder = onRemovePickedFolder,
            onThemeChange = onThemeChange,
            onDismiss = { showSettings = false }
        )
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
private fun EmptyLibraryView(
    isNothing: Boolean,
    hasFolderFilter: Boolean,
    onClearFilter: () -> Unit,
    onPickFolder: () -> Unit,
    onPickFiles: () -> Unit,
    onRescan: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Default.CreateNewFolder,
            contentDescription = null,
            modifier = Modifier.size(56.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = if (hasFolderFilter) {
                "В выбранной папке треков нет"
            } else if (isNothing) {
                "БИБЛИОТЕКА ПУСТА"
            } else {
                "Музыка пока не найдена"
            },
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Укажи папку с музыкой на телефоне или выбери аудиофайлы вручную.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(20.dp))

        if (hasFolderFilter) {
            Button(onClick = onClearFilter, modifier = Modifier.fillMaxWidth()) {
                Text("Сбросить фильтр папки")
            }
            Spacer(Modifier.height(10.dp))
        }

        Button(
            onClick = onPickFolder,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(if (isNothing) 8.dp else 20.dp)
        ) {
            Icon(Icons.Default.CreateNewFolder, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(if (isNothing) "ДОБАВИТЬ ПАПКУ С МУЗЫКОЙ" else "Добавить папку с музыкой")
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(
            onClick = onPickFiles,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(if (isNothing) 8.dp else 20.dp)
        ) {
            Icon(Icons.Default.AudioFile, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(if (isNothing) "ДОБАВИТЬ ФАЙЛЫ" else "Добавить файлы вручную")
        }
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = onRescan) {
            Text("Просканировать телефон ещё раз")
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsSheet(
    tracks: List<AudioTrack>,
    pickedFolders: List<Pair<String, String>>,
    controller: PlayerController,
    themeMode: AppThemeMode,
    activeFolderFilter: String?,
    onSelectFolder: (String?) -> Unit,
    onPickFolder: () -> Unit,
    onPickFiles: () -> Unit,
    onRemovePickedFolder: (String) -> Unit,
    onThemeChange: (AppThemeMode) -> Unit,
    onDismiss: () -> Unit
) {
    val isNothing = themeMode == AppThemeMode.NOTHING_OS
    var section by remember { mutableStateOf(0) } // 0: Темы, 1: Папки, 2: Эквалайзер
    var folderQuery by remember { mutableStateOf("") }
    val folders = remember(tracks, folderQuery) {
        tracks.map { it.relativePath.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .sorted()
            .filter { it.contains(folderQuery, ignoreCase = true) }
    }
    var eqBands by remember { mutableStateOf(controller.getEqualizerBands()) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Text(
                text = if (isNothing) "НАСТРОЙКИ // CONFIG" else "Настройки",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(10.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = section == 0, onClick = { section = 0 }, label = { Text("Темы") })
                FilterChip(selected = section == 1, onClick = { section = 1 }, label = { Text("Папки") })
                FilterChip(
                    selected = section == 2,
                    onClick = {
                        section = 2
                        eqBands = controller.getEqualizerBands()
                    },
                    label = { Text("Эквалайзер") }
                )
            }
            Spacer(Modifier.height(12.dp))

            when (section) {
                0 -> {
                    AppThemeMode.entries.forEach { mode ->
                        ListItem(
                            headlineContent = { Text(mode.title) },
                            trailingContent = {
                                RadioButton(selected = themeMode == mode, onClick = { onThemeChange(mode) })
                            },
                            modifier = Modifier.clickable { onThemeChange(mode) }
                        )
                    }
                }

                1 -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                onDismiss()
                                onPickFolder()
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(if (isNothing) 8.dp else 20.dp)
                        ) {
                            Icon(Icons.Default.CreateNewFolder, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Папка")
                        }
                        OutlinedButton(
                            onClick = {
                                onDismiss()
                                onPickFiles()
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(if (isNothing) 8.dp else 20.dp)
                        ) {
                            Icon(Icons.Default.AudioFile, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Файлы")
                        }
                    }

                    if (pickedFolders.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "Подключённые папки",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        pickedFolders.forEach { (uriStr, label) ->
                            ListItem(
                                headlineContent = { Text(label) },
                                leadingContent = { Icon(Icons.Default.FolderCopy, contentDescription = null) },
                                trailingContent = {
                                    IconButton(onClick = { onRemovePickedFolder(uriStr) }) {
                                        Icon(Icons.Default.Close, contentDescription = "Убрать")
                                    }
                                }
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = folderQuery,
                        onValueChange = { folderQuery = it },
                        label = { Text("Фильтр по найденным папкам") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    if (activeFolderFilter != null) {
                        TextButton(onClick = { onSelectFolder(null) }) {
                            Text("Сбросить фильтр ($activeFolderFilter)")
                        }
                    }
                    folders.take(40).forEach { folder ->
                        ListItem(
                            headlineContent = { Text(folder) },
                            leadingContent = { Icon(Icons.Default.Folder, contentDescription = null) },
                            trailingContent = {
                                if (activeFolderFilter == folder) {
                                    Icon(Icons.Default.Check, contentDescription = null)
                                }
                            },
                            modifier = Modifier.clickable {
                                onSelectFolder(folder)
                                onDismiss()
                            }
                        )
                    }
                }

                2 -> {
                    if (eqBands.isEmpty()) {
                        Text("Эквалайзер станет доступен после запуска воспроизведения трека.")
                    } else {
                        eqBands.forEachIndexed { i, band ->
                            Text("${band.centerFreqHz} Гц: ${band.levelMb / 100} dB")
                            Slider(
                                value = band.levelMb.toFloat(),
                                onValueChange = { newVal ->
                                    val level = newVal.toInt().toShort()
                                    controller.setBandLevel(band.index, level)
                                    eqBands = eqBands.toMutableList().also { list ->
                                        list[i] = band.copy(levelMb = level)
                                    }
                                },
                                valueRange = band.minMb.toFloat()..band.maxMb.toFloat()
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun StructureView(
    groupedByArtist: Map<String, List<AudioTrack>>,
    selectedArtist: String?,
    selectedAlbum: String?,
    isNothing: Boolean,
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
                LazyColumn(contentPadding = PaddingValues(horizontal = if (isNothing) 10.dp else 0.dp, vertical = 6.dp)) {
                    items(groupedByArtist.keys.toList()) { artist ->
                        val count = groupedByArtist[artist]?.size ?: 0
                        NothingAwareRowContainer(isNothing = isNothing) {
                            ListItem(
                                headlineContent = { Text(if (isNothing) artist.uppercase() else artist) },
                                supportingContent = {
                                    Text(if (isNothing) "TRACKS // $count" else "Треков: $count")
                                },
                                leadingContent = {
                                    Icon(
                                        if (isNothing) Icons.Default.GridView else Icons.Default.Folder,
                                        contentDescription = null,
                                        tint = if (isNothing) MaterialTheme.colorScheme.primary else LocalContentColor.current
                                    )
                                },
                                modifier = Modifier.clickable { onSelectArtist(artist) }
                            )
                        }
                    }
                }
            }

            selectedAlbum == null -> {
                val albums = groupedByArtist[selectedArtist].orEmpty().groupBy { it.album }.toSortedMap()
                LazyColumn(contentPadding = PaddingValues(horizontal = if (isNothing) 10.dp else 0.dp, vertical = 6.dp)) {
                    items(albums.keys.toList()) { album ->
                        val count = albums[album]?.size ?: 0
                        NothingAwareRowContainer(isNothing = isNothing) {
                            ListItem(
                                headlineContent = { Text(if (isNothing) album.uppercase() else album) },
                                supportingContent = {
                                    Text(if (isNothing) "TRACKS // $count" else "Треков: $count")
                                },
                                leadingContent = { Icon(Icons.Default.Album, contentDescription = null) },
                                modifier = Modifier.clickable { onSelectAlbum(album) }
                            )
                        }
                    }
                }
            }

            else -> {
                val list = groupedByArtist[selectedArtist].orEmpty().filter { it.album == selectedAlbum }
                LazyColumn(contentPadding = PaddingValues(horizontal = if (isNothing) 10.dp else 0.dp, vertical = 6.dp)) {
                    items(list.size) { idx ->
                        val track = list[idx]
                        NothingAwareRowContainer(isNothing = isNothing) {
                            TrackRow(track, isNothing) { onPlayTracks(list, idx) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NothingAwareRowContainer(
    isNothing: Boolean,
    content: @Composable () -> Unit
) {
    if (isNothing) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            content()
        }
    } else {
        content()
    }
}

@Composable
private fun DuplicatesView(
    groups: List<DuplicateGroup>,
    isNothing: Boolean,
    markedForDelete: MutableMap<Long, Boolean>,
    onDeleteMarked: () -> Unit
) {
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Button(
            onClick = onDeleteMarked,
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
            shape = RoundedCornerShape(if (isNothing) 8.dp else 20.dp),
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
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        shape = RoundedCornerShape(if (isNothing) 10.dp else 14.dp),
                        border = if (isNothing) BorderStroke(1.dp, MaterialTheme.colorScheme.outline) else null
                    ) {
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
private fun TrackRow(track: AudioTrack, isNothing: Boolean, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(track.title) },
        supportingContent = { Text("${track.artist} • ${track.album} • ${track.genre}") },
        leadingContent = {
            val bmp = track.coverBitmap
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = null,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(if (isNothing) 6.dp else 8.dp))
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
    isNothing: Boolean,
    onToggle: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onOpenLyrics: () -> Unit
) {
    Surface(
        tonalElevation = if (isNothing) 0.dp else 6.dp,
        color = MaterialTheme.colorScheme.surface,
        border = if (isNothing) BorderStroke(1.dp, MaterialTheme.colorScheme.outline) else null
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isNothing && isPlaying) {
                Box(
                    Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFD71921))
                )
                Spacer(Modifier.width(8.dp))
            }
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
                    contentDescription = "Пауза",
                    tint = if (isNothing) MaterialTheme.colorScheme.primary else LocalContentColor.current
                )
            }
            IconButton(onClick = onNext) {
                Icon(Icons.Default.SkipNext, contentDescription = "Далее")
            }
        }
    }
}
