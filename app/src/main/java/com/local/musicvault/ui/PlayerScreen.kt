package com.local.musicvault.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.local.musicvault.data.AudioScanner
import com.local.musicvault.data.CoverArtLoader
import com.local.musicvault.model.AppThemeMode
import com.local.musicvault.model.AudioTrack
import com.local.musicvault.model.DuplicateGroup
import com.local.musicvault.model.LibraryTab
import com.local.musicvault.model.StructureMode
import com.local.musicvault.player.PlayerController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    tracks: List<AudioTrack>,
    duplicates: List<DuplicateGroup>,
    pickedFolders: List<Pair<String, String>>,
    isScanning: Boolean,
    isCheckingDuplicates: Boolean,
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
    var structureMode by remember { mutableStateOf(StructureMode.ARTISTS) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedArtist by remember { mutableStateOf<String?>(null) }
    var selectedAlbum by remember { mutableStateOf<String?>(null) }
    var selectedFolder by remember { mutableStateOf<String?>(null) }

    var currentTrack by remember { mutableStateOf<AudioTrack?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var shuffleEnabled by remember { mutableStateOf(false) }
    var repeatMode by remember { mutableIntStateOf(Player.REPEAT_MODE_OFF) }
    var showShuffleBadge by remember { mutableStateOf(false) }
    var showFullPlayer by remember { mutableStateOf(false) }
    var showLyrics by remember { mutableStateOf(false) }
    var lyricsText by remember { mutableStateOf("") }
    var isLoadingLyrics by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var settingsInitialSection by remember { mutableIntStateOf(0) }
    var activeFolderFilter by remember { mutableStateOf<String?>(null) }
    val markedForDelete = remember { mutableStateMapOf<Long, Boolean>() }

    val latestTracks by rememberUpdatedState(tracks)

    fun syncTrackFromMediaItem(mediaItem: MediaItem?) {
        if (mediaItem == null) return
        val id = mediaItem.mediaId.toLongOrNull()
        if (id != null) {
            latestTracks.firstOrNull { it.id == id }?.let {
                currentTrack = it
                return
            }
        }
        val uri = mediaItem.localConfiguration?.uri ?: return
        latestTracks.firstOrNull { it.uri == uri }?.let { currentTrack = it }
    }

    fun syncStateFromController() {
        isPlaying = controller.isPlaying()
        shuffleEnabled = controller.isShuffleEnabled()
        repeatMode = controller.repeatMode()
        syncTrackFromMediaItem(controller.currentMediaItem())
    }

    LaunchedEffect(tracks) {
        syncStateFromController()
    }

    LaunchedEffect(duplicates) {
        markedForDelete.clear()
        duplicates.forEach { group ->
            group.tracks.forEachIndexed { idx, track ->
                if (idx > 0) {
                    markedForDelete[track.id] = true
                }
            }
        }
    }

    LaunchedEffect(showShuffleBadge) {
        if (showShuffleBadge) {
            delay(500L)
            showShuffleBadge = false
        }
    }

    LaunchedEffect(showLyrics, currentTrack?.id) {
        val t = currentTrack
        if (showLyrics && t != null) {
            isLoadingLyrics = true
            lyricsText = withContext(Dispatchers.IO) {
                AudioScanner.loadLyrics(context, t)
            }
            isLoadingLyrics = false
        }
    }

    DisposableEffect(controller) {
        val onConnected = { syncStateFromController() }
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onShuffleModeEnabledChanged(enabled: Boolean) {
                shuffleEnabled = enabled
            }

            override fun onRepeatModeChanged(mode: Int) {
                repeatMode = mode
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                syncTrackFromMediaItem(mediaItem)
            }
        }
        controller.addOnConnectedListener(onConnected)
        controller.addListener(listener)
        onDispose {
            controller.removeListener(listener)
            controller.removeOnConnectedListener(onConnected)
        }
    }

    val visibleTracks = remember(tracks, activeFolderFilter, searchQuery) {
        val byFolder = if (activeFolderFilter.isNullOrBlank()) {
            tracks
        } else {
            tracks.filter { it.relativePath.contains(activeFolderFilter!!, ignoreCase = true) }
        }
        val q = searchQuery.trim()
        if (q.isEmpty()) {
            byFolder
        } else {
            byFolder.filter {
                it.title.contains(q, ignoreCase = true) ||
                    it.artist.contains(q, ignoreCase = true) ||
                    it.album.contains(q, ignoreCase = true)
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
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
                                        },
                                        maxLines = 1
                                    )
                                    if (!activeFolderFilter.isNullOrBlank()) {
                                        Text(
                                            text = if (isNothing) {
                                                "DIR // $activeFolderFilter"
                                            } else {
                                                "Папка: $activeFolderFilter"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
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
                            IconButton(onClick = {
                                settingsInitialSection = 0
                                showSettings = true
                            }) {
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
                            controller = controller,
                            onExpand = { showFullPlayer = true },
                            onToggle = { controller.togglePlayPause() },
                            onPrev = { controller.previous() },
                            onNext = { controller.next() }
                        )
                    }
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                        LibraryTab.entries.forEach { item ->
                            val labelText = when (item) {
                                LibraryTab.LIBRARY -> if (isNothing) item.title.uppercase() else item.title
                                LibraryTab.DUPLICATES -> {
                                    val base = if (isNothing) item.title.uppercase() else item.title
                                    if (duplicates.isNotEmpty()) "$base (${duplicates.size})" else base
                                }
                            }
                            NavigationBarItem(
                                selected = tab == item,
                                onClick = {
                                    tab = item
                                    selectedArtist = null
                                    selectedAlbum = null
                                    selectedFolder = null
                                },
                                label = { Text(labelText) },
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
                        if (tracks.isEmpty() && !isScanning) {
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
                                tracks = visibleTracks,
                                mode = structureMode,
                                searchQuery = searchQuery,
                                selectedArtist = selectedArtist,
                                selectedAlbum = selectedAlbum,
                                selectedFolder = selectedFolder,
                                isNothing = isNothing,
                                onModeChange = {
                                    structureMode = it
                                    selectedArtist = null
                                    selectedAlbum = null
                                    selectedFolder = null
                                },
                                onSearchChange = { searchQuery = it },
                                onSelectArtist = { selectedArtist = it; selectedAlbum = null },
                                onSelectAlbum = { selectedAlbum = it },
                                onSelectFolder = { selectedFolder = it },
                                onBack = {
                                    when {
                                        selectedAlbum != null -> selectedAlbum = null
                                        selectedArtist != null -> selectedArtist = null
                                        selectedFolder != null -> selectedFolder = null
                                    }
                                },
                                onPlayTracks = { list, idx, forceShuffle ->
                                    if (list.isNotEmpty()) {
                                        val finalList = if (forceShuffle) list.shuffled() else list
                                        val finalIdx = if (forceShuffle) 0 else idx
                                        if (forceShuffle) shuffleEnabled = true
                                        currentTrack = finalList[finalIdx]
                                        controller.playQueue(finalList, finalIdx, shuffleEnabled)
                                    }
                                }
                            )
                        }
                    }

                    LibraryTab.DUPLICATES -> DuplicatesView(
                        groups = duplicates,
                        isChecking = isCheckingDuplicates,
                        isNothing = isNothing,
                        markedForDelete = markedForDelete,
                        onPreviewTrack = { track ->
                            currentTrack = track
                            controller.playQueue(listOf(track), 0, false)
                        },
                        onRescan = onRescan,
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

        AnimatedVisibility(
            visible = showFullPlayer && currentTrack != null,
            enter = slideInVertically(initialOffsetY = { it }),
            exit = slideOutVertically(targetOffsetY = { it })
        ) {
            currentTrack?.let { track ->
                BackHandler(enabled = showFullPlayer) {
                    showFullPlayer = false
                }
                FullPlayerOverlay(
                    track = track,
                    isPlaying = isPlaying,
                    shuffleEnabled = shuffleEnabled,
                    repeatMode = repeatMode,
                    isNothing = isNothing,
                    controller = controller,
                    onCollapse = { showFullPlayer = false },
                    onTogglePlay = { controller.togglePlayPause() },
                    onPrev = { controller.previous() },
                    onNext = { controller.next() },
                    onToggleShuffle = {
                        shuffleEnabled = controller.toggleShuffle()
                        showShuffleBadge = true
                    },
                    onCycleRepeat = {
                        repeatMode = controller.cycleRepeatMode()
                    },
                    onOpenLyrics = { showLyrics = true },
                    onOpenEqualizer = {
                        settingsInitialSection = 2
                        showSettings = true
                    }
                )
            }
        }
    }

    if (showSettings) {
        SettingsSheet(
            tracks = tracks,
            pickedFolders = pickedFolders,
            controller = controller,
            themeMode = themeMode,
            initialSection = settingsInitialSection,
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
                if (isLoadingLyrics) {
                    Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else {
                    Text(
                        lyricsText,
                        modifier = Modifier.verticalScroll(rememberScrollState())
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showLyrics = false }) { Text("Закрыть") }
            }
        )
    }
}

@Composable
private fun FullPlayerOverlay(
    track: AudioTrack,
    isPlaying: Boolean,
    shuffleEnabled: Boolean,
    repeatMode: Int,
    isNothing: Boolean,
    controller: PlayerController,
    onCollapse: () -> Unit,
    onTogglePlay: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onOpenLyrics: () -> Unit,
    onOpenEqualizer: () -> Unit
) {
    val context = LocalContext.current
    val currentOnCollapse by rememberUpdatedState(onCollapse)
    val currentOnPrev by rememberUpdatedState(onPrev)
    val currentOnNext by rememberUpdatedState(onNext)

    var rawDismissY by remember { mutableFloatStateOf(0f) }
    var rawCoverOffsetX by remember { mutableFloatStateOf(0f) }
    val dismissY by animateFloatAsState(targetValue = rawDismissY, label = "dismissY")
    val coverOffsetX by animateFloatAsState(targetValue = rawCoverOffsetX, label = "coverOffsetX")

    LaunchedEffect(Unit) {
        rawDismissY = 0f
        rawCoverOffsetX = 0f
    }

    var coverBitmap by remember(track.id) {
        mutableStateOf(CoverArtLoader.getCached(track, 600))
    }
    LaunchedEffect(track.id) {
        coverBitmap = withContext(Dispatchers.IO) {
            CoverArtLoader.loadCover(context, track, 600)
        }
    }

    var positionMs by remember(track.id) { mutableLongStateOf(controller.currentPositionMs()) }
    var durationMs by remember(track.id) {
        mutableLongStateOf(maxOf(track.durationMs, controller.durationMs()))
    }
    var isDraggingSlider by remember { mutableStateOf(false) }
    var dragPosMs by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(track.id, isPlaying) {
        while (true) {
            if (!isDraggingSlider) {
                positionMs = controller.currentPositionMs()
                val pDur = controller.durationMs()
                if (pDur > 0L) durationMs = pDur
            }
            delay(400L)
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { translationY = dismissY }
            .pointerInput(Unit) {
                var totalY = 0f
                detectVerticalDragGestures(
                    onDragStart = { totalY = 0f },
                    onDragEnd = {
                        if (totalY > 140f) {
                            currentOnCollapse()
                        }
                        rawDismissY = 0f
                    },
                    onDragCancel = {
                        rawDismissY = 0f
                    },
                    onVerticalDrag = { change, dragAmount ->
                        totalY = (totalY + dragAmount).coerceAtLeast(0f)
                        if (totalY > 0f) {
                            change.consume()
                            rawDismissY = totalY
                        }
                    }
                )
            },
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(onClick = onCollapse) {
                    Icon(
                        Icons.Default.KeyboardArrowDown,
                        contentDescription = "Свернуть",
                        modifier = Modifier.size(32.dp)
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isNothing && isPlaying) {
                        Box(
                            Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFD71921))
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(
                        text = if (isNothing) "NOW PLAYING" else "Сейчас играет",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
                IconButton(onClick = onOpenLyrics) {
                    Icon(Icons.Default.Lyrics, contentDescription = "Текст")
                }
            }

            Spacer(Modifier.height(16.dp))

            Surface(
                modifier = Modifier
                    .fillMaxWidth(0.86f)
                    .aspectRatio(1f)
                    .graphicsLayer { translationX = coverOffsetX }
                    .pointerInput(Unit) {
                        var totalX = 0f
                        var totalY = 0f
                        var lockedAxis = 0
                        detectDragGestures(
                            onDragStart = {
                                totalX = 0f
                                totalY = 0f
                                lockedAxis = 0
                            },
                            onDragEnd = {
                                when (lockedAxis) {
                                    1 -> {
                                        if (totalX < -100f) {
                                            currentOnNext()
                                        } else if (totalX > 100f) {
                                            currentOnPrev()
                                        }
                                    }
                                    2 -> {
                                        if (totalY > 140f) {
                                            currentOnCollapse()
                                        }
                                    }
                                }
                                rawCoverOffsetX = 0f
                                rawDismissY = 0f
                            },
                            onDragCancel = {
                                rawCoverOffsetX = 0f
                                rawDismissY = 0f
                            },
                            onDrag = { change, dragAmount ->
                                totalX += dragAmount.x
                                totalY += dragAmount.y
                                if (lockedAxis == 0 && (abs(totalX) > 18f || abs(totalY) > 18f)) {
                                    lockedAxis = if (abs(totalX) >= abs(totalY)) 1 else 2
                                }
                                when (lockedAxis) {
                                    1 -> {
                                        change.consume()
                                        rawCoverOffsetX = (totalX * 0.65f).coerceIn(-220f, 220f)
                                    }
                                    2 -> {
                                        if (totalY > 0f) {
                                            change.consume()
                                            rawDismissY = totalY
                                        }
                                    }
                                }
                            }
                        )
                    },
                shape = RoundedCornerShape(if (isNothing) 16.dp else 24.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = if (isNothing) BorderStroke(1.dp, MaterialTheme.colorScheme.outline) else null,
                tonalElevation = if (isNothing) 0.dp else 6.dp
            ) {
                val bmp = coverBitmap
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = track.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Default.MusicNote,
                            contentDescription = null,
                            modifier = Modifier.size(88.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            Spacer(Modifier.height(24.dp))

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.Start
            ) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "${track.artist} • ${track.album}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "${formatMimeBadge(track.mimeType)} • ${formatFileSize(track.sizeBytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Spacer(Modifier.height(16.dp))

            val maxDuration = durationMs.coerceAtLeast(1L).toFloat()
            val sliderValue = (if (isDraggingSlider) dragPosMs else positionMs.toFloat()).coerceIn(0f, maxDuration)

            Slider(
                value = sliderValue,
                onValueChange = {
                    isDraggingSlider = true
                    dragPosMs = it
                },
                onValueChangeFinished = {
                    controller.seekTo(dragPosMs.toLong())
                    positionMs = dragPosMs.toLong()
                    isDraggingSlider = false
                },
                valueRange = 0f..maxDuration,
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = formatTime(sliderValue.toLong()),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = formatTime(durationMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onToggleShuffle) {
                    Icon(
                        Icons.Default.Shuffle,
                        contentDescription = "Случайно",
                        tint = if (shuffleEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                IconButton(onClick = onPrev, modifier = Modifier.size(56.dp)) {
                    Icon(
                        Icons.Default.SkipPrevious,
                        contentDescription = "Предыдущий",
                        modifier = Modifier.size(38.dp)
                    )
                }

                FilledIconButton(
                    onClick = onTogglePlay,
                    modifier = Modifier.size(72.dp),
                    shape = CircleShape,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Icon(
                        if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (isPlaying) "Пауза" else "Играть",
                        modifier = Modifier.size(40.dp)
                    )
                }

                IconButton(onClick = onNext, modifier = Modifier.size(56.dp)) {
                    Icon(
                        Icons.Default.SkipNext,
                        contentDescription = "Следующий",
                        modifier = Modifier.size(38.dp)
                    )
                }

                IconButton(onClick = onCycleRepeat) {
                    val icon = if (repeatMode == Player.REPEAT_MODE_ONE) {
                        Icons.Default.RepeatOne
                    } else {
                        Icons.Default.Repeat
                    }
                    val active = repeatMode != Player.REPEAT_MODE_OFF
                    Icon(
                        icon,
                        contentDescription = "Повтор",
                        tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.weight(1f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                TextButton(onClick = onOpenLyrics) {
                    Icon(Icons.Default.Lyrics, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Текст")
                }
                TextButton(onClick = onOpenEqualizer) {
                    Icon(Icons.Default.Equalizer, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Эквалайзер")
                }
            }
        }
    }
}

@Composable
private fun StructureView(
    tracks: List<AudioTrack>,
    mode: StructureMode,
    searchQuery: String,
    selectedArtist: String?,
    selectedAlbum: String?,
    selectedFolder: String?,
    isNothing: Boolean,
    onModeChange: (StructureMode) -> Unit,
    onSearchChange: (String) -> Unit,
    onSelectArtist: (String) -> Unit,
    onSelectAlbum: (String) -> Unit,
    onSelectFolder: (String) -> Unit,
    onBack: () -> Unit,
    onPlayTracks: (List<AudioTrack>, Int, Boolean) -> Unit
) {
    val groupedByArtist = remember(tracks) { tracks.groupBy { it.artist }.toSortedMap() }
    val groupedByAlbum = remember(tracks) { tracks.groupBy { it.album }.toSortedMap() }
    val groupedByFolder = remember(tracks) { tracks.groupBy { it.relativePath }.toSortedMap() }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchChange,
            placeholder = { Text("Поиск по трекам, авторам, альбомам...") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchChange("") }) {
                        Icon(Icons.Default.Close, contentDescription = "Очистить")
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(if (isNothing) 10.dp else 20.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp)
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            StructureMode.entries.forEach { m ->
                FilterChip(
                    selected = mode == m,
                    onClick = { onModeChange(m) },
                    label = { Text(m.title, maxLines = 1) }
                )
            }
        }

        val currentBreadcrumb = when {
            selectedArtist != null && selectedAlbum != null -> "$selectedArtist / $selectedAlbum"
            selectedArtist != null -> selectedArtist
            selectedAlbum != null -> selectedAlbum
            selectedFolder != null -> selectedFolder
            else -> null
        }

        if (currentBreadcrumb != null) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
                }
                Text(
                    text = currentBreadcrumb,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        when (mode) {
            StructureMode.ALL -> {
                TrackListWithQuickPlay(
                    list = tracks,
                    isNothing = isNothing,
                    onPlayTracks = onPlayTracks
                )
            }

            StructureMode.FOLDERS -> {
                if (selectedFolder == null) {
                    LazyColumn(contentPadding = PaddingValues(horizontal = if (isNothing) 10.dp else 0.dp, vertical = 4.dp)) {
                        items(groupedByFolder.keys.toList()) { folder ->
                            val count = groupedByFolder[folder]?.size ?: 0
                            NothingAwareRowContainer(isNothing) {
                                ListItem(
                                    headlineContent = { Text(folder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    supportingContent = { Text(if (isNothing) "TRACKS // $count" else "Треков: $count") },
                                    leadingContent = {
                                        Icon(
                                            Icons.Default.Folder,
                                            contentDescription = null,
                                            tint = if (isNothing) MaterialTheme.colorScheme.primary else LocalContentColor.current
                                        )
                                    },
                                    modifier = Modifier.clickable { onSelectFolder(folder) }
                                )
                            }
                        }
                    }
                } else {
                    val list = groupedByFolder[selectedFolder].orEmpty()
                    TrackListWithQuickPlay(list, isNothing, onPlayTracks)
                }
            }

            StructureMode.ALBUMS -> {
                if (selectedAlbum == null) {
                    LazyColumn(contentPadding = PaddingValues(horizontal = if (isNothing) 10.dp else 0.dp, vertical = 4.dp)) {
                        items(groupedByAlbum.keys.toList()) { album ->
                            val list = groupedByAlbum[album].orEmpty()
                            NothingAwareRowContainer(isNothing) {
                                ListItem(
                                    headlineContent = {
                                        Text(
                                            if (isNothing) album.uppercase() else album,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    supportingContent = { Text("${list.firstOrNull()?.artist ?: ""} • ${list.size} трек.") },
                                    leadingContent = {
                                        list.firstOrNull()?.let { TrackCoverThumb(it, isNothing) }
                                            ?: Icon(Icons.Default.Album, contentDescription = null)
                                    },
                                    modifier = Modifier.clickable { onSelectAlbum(album) }
                                )
                            }
                        }
                    }
                } else {
                    val list = groupedByAlbum[selectedAlbum].orEmpty()
                    TrackListWithQuickPlay(list, isNothing, onPlayTracks)
                }
            }

            StructureMode.ARTISTS -> {
                when {
                    selectedArtist == null -> {
                        LazyColumn(contentPadding = PaddingValues(horizontal = if (isNothing) 10.dp else 0.dp, vertical = 4.dp)) {
                            items(groupedByArtist.keys.toList()) { artist ->
                                val count = groupedByArtist[artist]?.size ?: 0
                                NothingAwareRowContainer(isNothing) {
                                    ListItem(
                                        headlineContent = {
                                            Text(
                                                if (isNothing) artist.uppercase() else artist,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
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
                        val artistTracks = groupedByArtist[selectedArtist].orEmpty()
                        val albums = artistTracks.groupBy { it.album }.toSortedMap()
                        if (albums.size <= 1) {
                            TrackListWithQuickPlay(artistTracks, isNothing, onPlayTracks)
                        } else {
                            LazyColumn(contentPadding = PaddingValues(horizontal = if (isNothing) 10.dp else 0.dp, vertical = 4.dp)) {
                                item {
                                    Row(
                                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Button(
                                            onClick = { onPlayTracks(artistTracks, 0, false) },
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                                            Spacer(Modifier.width(4.dp))
                                            Text("Все (${artistTracks.size})")
                                        }
                                        OutlinedButton(
                                            onClick = { onPlayTracks(artistTracks, 0, true) },
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(Icons.Default.Shuffle, contentDescription = null)
                                            Spacer(Modifier.width(4.dp))
                                            Text("Случайно")
                                        }
                                    }
                                }
                                items(albums.keys.toList()) { album ->
                                    val list = albums[album].orEmpty()
                                    NothingAwareRowContainer(isNothing) {
                                        ListItem(
                                            headlineContent = { Text(if (isNothing) album.uppercase() else album) },
                                            supportingContent = {
                                                Text(if (isNothing) "TRACKS // ${list.size}" else "Треков: ${list.size}")
                                            },
                                            leadingContent = {
                                                list.firstOrNull()?.let { TrackCoverThumb(it, isNothing) }
                                                    ?: Icon(Icons.Default.Album, contentDescription = null)
                                            },
                                            modifier = Modifier.clickable { onSelectAlbum(album) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    else -> {
                        val list = groupedByArtist[selectedArtist].orEmpty().filter { it.album == selectedAlbum }
                        TrackListWithQuickPlay(list, isNothing, onPlayTracks)
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackListWithQuickPlay(
    list: List<AudioTrack>,
    isNothing: Boolean,
    onPlayTracks: (List<AudioTrack>, Int, Boolean) -> Unit
) {
    LazyColumn(contentPadding = PaddingValues(horizontal = if (isNothing) 10.dp else 0.dp, vertical = 4.dp)) {
        if (list.size > 1) {
            item {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { onPlayTracks(list, 0, false) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(if (isNothing) 8.dp else 20.dp)
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Играть")
                    }
                    OutlinedButton(
                        onClick = { onPlayTracks(list, 0, true) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(if (isNothing) 8.dp else 20.dp)
                    ) {
                        Icon(Icons.Default.Shuffle, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Случайно")
                    }
                }
            }
        }
        itemsIndexed(list, key = { idx, track -> "${track.id}_$idx" }) { idx, track ->
            NothingAwareRowContainer(isNothing) {
                TrackRow(track, isNothing) { onPlayTracks(list, idx, false) }
            }
        }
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
            text = "Укажи папку с музыкой на телефоне или нажми обновление, чтобы подтянуть системную библиотеку.",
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
    initialSection: Int,
    activeFolderFilter: String?,
    onSelectFolder: (String?) -> Unit,
    onPickFolder: () -> Unit,
    onPickFiles: () -> Unit,
    onRemovePickedFolder: (String) -> Unit,
    onThemeChange: (AppThemeMode) -> Unit,
    onDismiss: () -> Unit
) {
    val isNothing = themeMode == AppThemeMode.NOTHING_OS
    var section by remember(initialSection) { mutableIntStateOf(initialSection) }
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
                        Text("Эквалайзер станет доступен после запуска любого трека.")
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
    isChecking: Boolean,
    isNothing: Boolean,
    markedForDelete: MutableMap<Long, Boolean>,
    onPreviewTrack: (AudioTrack) -> Unit,
    onRescan: () -> Unit,
    onDeleteMarked: () -> Unit
) {
    val selectedTracks = groups
        .flatMap { it.tracks }
        .distinctBy { it.id }
        .filter { markedForDelete[it.id] == true }
    val selectedCount = selectedTracks.size
    val selectedBytes = selectedTracks.sumOf { it.sizeBytes.coerceAtLeast(0L) }

    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Button(
            onClick = onDeleteMarked,
            enabled = selectedCount > 0,
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
            shape = RoundedCornerShape(if (isNothing) 8.dp else 20.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.Delete, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(
                if (selectedCount > 0) {
                    "Удалить ($selectedCount • ${formatFileSize(selectedBytes)})"
                } else {
                    "Удалить отмеченные (0)"
                }
            )
        }

        if (groups.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        markedForDelete.clear()
                        groups.forEach { group ->
                            group.tracks.forEachIndexed { idx, track ->
                                if (idx > 0) markedForDelete[track.id] = true
                            }
                        }
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(if (isNothing) 8.dp else 20.dp)
                ) {
                    Text("Автовыбор", maxLines = 1)
                }
                OutlinedButton(
                    onClick = { markedForDelete.clear() },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(if (isNothing) 8.dp else 20.dp)
                ) {
                    Text("Снять всё", maxLines = 1)
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        if (isChecking) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            Text("Ищу дубликаты в фоне...", style = MaterialTheme.typography.bodySmall)
        } else if (groups.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Дубликаты не найдены.", fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = onRescan) {
                    Icon(Icons.Default.Refresh, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Проверить ещё раз")
                }
            }
        } else {
            Text(
                text = "Найдено групп: ${groups.size}. Первая копия (лучшая) остаётся.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            LazyColumn {
                items(groups, key = { it.key }) { group ->
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        shape = RoundedCornerShape(if (isNothing) 10.dp else 14.dp),
                        border = if (isNothing) BorderStroke(1.dp, MaterialTheme.colorScheme.outline) else null
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text(group.label, fontWeight = FontWeight.Bold)
                            Text(
                                text = group.reason,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            group.tracks.forEachIndexed { idx, track ->
                                val checked = markedForDelete[track.id] == true
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(top = 8.dp)
                                        .clickable { onPreviewTrack(track) },
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = checked,
                                        onCheckedChange = { markedForDelete[track.id] = it }
                                    )
                                    Column(Modifier.weight(1f)) {
                                        val keepBadge = if (idx == 0) " ★ Лучший" else ""
                                        Text(
                                            text = "${formatMimeBadge(track.mimeType)} • ${formatFileSize(track.sizeBytes)} • ${formatTime(track.durationMs)}$keepBadge",
                                            fontWeight = if (idx == 0) FontWeight.SemiBold else FontWeight.Normal,
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                        Text(
                                            text = track.fileName,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = track.relativePath,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(onClick = { onPreviewTrack(track) }) {
                                        Icon(Icons.Default.PlayArrow, contentDescription = "Прослушать")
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
private fun TrackCoverThumb(track: AudioTrack, isNothing: Boolean) {
    val context = LocalContext.current
    var bmp by remember(track.id) {
        mutableStateOf<Bitmap?>(CoverArtLoader.getCached(track, 128))
    }
    LaunchedEffect(track.id) {
        if (bmp == null) {
            bmp = withContext(Dispatchers.IO) {
                CoverArtLoader.loadCover(context, track, 128)
            }
        }
    }
    val image = bmp
    if (image != null) {
        Image(
            bitmap = image.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(if (isNothing) 6.dp else 8.dp))
        )
    } else {
        Surface(
            modifier = Modifier.size(44.dp),
            shape = RoundedCornerShape(if (isNothing) 6.dp else 8.dp),
            color = MaterialTheme.colorScheme.surfaceVariant
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Default.MusicNote, contentDescription = null)
            }
        }
    }
}

@Composable
private fun TrackRow(track: AudioTrack, isNothing: Boolean, onClick: () -> Unit) {
    ListItem(
        headlineContent = {
            Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        supportingContent = {
            Text(
                "${track.artist} • ${track.album}",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        trailingContent = {
            if (track.durationMs > 0L) {
                Text(formatTime(track.durationMs), style = MaterialTheme.typography.labelSmall)
            }
        },
        leadingContent = { TrackCoverThumb(track, isNothing) },
        modifier = Modifier.clickable(onClick = onClick)
    )
}

@Composable
private fun MiniPlayerBar(
    track: AudioTrack,
    isPlaying: Boolean,
    isNothing: Boolean,
    controller: PlayerController,
    onExpand: () -> Unit,
    onToggle: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit
) {
    val currentOnExpand by rememberUpdatedState(onExpand)
    val currentOnPrev by rememberUpdatedState(onPrev)
    val currentOnNext by rememberUpdatedState(onNext)

    var rawDragX by remember { mutableFloatStateOf(0f) }
    val dragX by animateFloatAsState(targetValue = rawDragX, label = "miniDragX")
    var progress by remember(track.id) { mutableFloatStateOf(0f) }

    LaunchedEffect(track.id, isPlaying) {
        while (true) {
            val dur = maxOf(track.durationMs, controller.durationMs())
            progress = if (dur > 0L) {
                (controller.currentPositionMs().toFloat() / dur.toFloat()).coerceIn(0f, 1f)
            } else 0f
            delay(500L)
        }
    }

    Surface(
        tonalElevation = if (isNothing) 0.dp else 6.dp,
        color = MaterialTheme.colorScheme.surface,
        border = if (isNothing) BorderStroke(1.dp, MaterialTheme.colorScheme.outline) else null,
        modifier = Modifier
            .clickable(onClick = onExpand)
            .pointerInput(Unit) {
                var totalX = 0f
                var totalY = 0f
                detectDragGestures(
                    onDragStart = {
                        totalX = 0f
                        totalY = 0f
                    },
                    onDragEnd = {
                        if (abs(totalY) > abs(totalX) && totalY < -50f) {
                            currentOnExpand()
                        } else if (abs(totalX) > abs(totalY)) {
                            if (totalX < -80f) {
                                currentOnNext()
                            } else if (totalX > 80f) {
                                currentOnPrev()
                            }
                        }
                        rawDragX = 0f
                    },
                    onDragCancel = {
                        rawDragX = 0f
                    },
                    onDrag = { change, dragAmount ->
                        totalX += dragAmount.x
                        totalY += dragAmount.y
                        if (abs(totalX) > abs(totalY)) {
                            change.consume()
                            rawDragX = (totalX * 0.4f).coerceIn(-120f, 120f)
                        } else if (totalY < 0f) {
                            change.consume()
                        }
                    }
                )
            }
    ) {
        Column {
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().height(2.dp)
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .graphicsLayer { translationX = dragX }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TrackCoverThumb(track, isNothing)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        track.title,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        track.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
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
}

private fun formatTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return "%d:%02d".format(min, sec)
}

private fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return "—"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1.0) "%.1f МБ".format(mb) else "${bytes / 1024} КБ"
}

private fun formatMimeBadge(mime: String): String {
    return when {
        mime.contains("flac", true) -> "FLAC"
        mime.contains("mpeg", true) || mime.contains("mp3", true) -> "MP3"
        mime.contains("ogg", true) -> "OGG"
        mime.contains("opus", true) -> "OPUS"
        mime.contains("mp4", true) || mime.contains("m4a", true) || mime.contains("aac", true) -> "M4A/AAC"
        mime.contains("wav", true) -> "WAV"
        else -> mime.substringAfter('/').uppercase().ifBlank { "AUDIO" }
    }
}
