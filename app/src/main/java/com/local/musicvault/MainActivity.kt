package com.local.musicvault

import android.Manifest
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.local.musicvault.data.AudioScanner
import com.local.musicvault.model.AppThemeMode
import com.local.musicvault.model.AudioTrack
import com.local.musicvault.model.DuplicateGroup
import com.local.musicvault.player.PlayerController
import com.local.musicvault.ui.MusicVaultTheme
import com.local.musicvault.ui.PlayerScreen
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : ComponentActivity() {

    private lateinit var controller: PlayerController
    private val scanExecutor = Executors.newSingleThreadExecutor()
    private val scanRunning = AtomicBoolean(false)
    private val pendingRescan = AtomicBoolean(false)

    private var tracksState by mutableStateOf<List<AudioTrack>>(emptyList())
    private var duplicatesState by mutableStateOf<List<DuplicateGroup>>(emptyList())
    private var pickedFoldersState by mutableStateOf<List<Pair<String, String>>>(emptyList())
    private var isScanningState by mutableStateOf(false)
    private var isCheckingDuplicatesState by mutableStateOf(false)
    private var themeState by mutableStateOf(AppThemeMode.DARK)

    private val prefs by lazy { getSharedPreferences("musicvault_prefs", MODE_PRIVATE) }

    private val permissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val audioPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        if (results[audioPerm] == true ||
            ContextCompat.checkSelfPermission(this, audioPerm) == PackageManager.PERMISSION_GRANTED
        ) {
            rescan()
        }
    }

    private val deleteLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) {
        rescan()
    }

    private val openFolderLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            persistUriPermission(uri)
            val updated = loadSavedUriStrings(KEY_FOLDERS).toMutableSet()
            updated.add(uri.toString())
            saveUriStrings(KEY_FOLDERS, updated)
            refreshPickedFoldersUi()
            Toast.makeText(
                this,
                "Папка добавлена: ${AudioScanner.extractFolderLabel(uri)}",
                Toast.LENGTH_SHORT
            ).show()
            rescan()
        }
    }

    private val openFilesLauncher = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            val updated = loadSavedUriStrings(KEY_FILES).toMutableSet()
            uris.forEach { uri ->
                persistUriPermission(uri)
                updated.add(uri.toString())
            }
            saveUriStrings(KEY_FILES, updated)
            rescan()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        controller = PlayerController(this)

        val savedTheme = prefs.getString(KEY_THEME, AppThemeMode.DARK.name)
        themeState = AppThemeMode.entries.firstOrNull { it.name == savedTheme } ?: AppThemeMode.DARK
        syncPersistedFolders()
        refreshPickedFoldersUi()

        setContent {
            MusicVaultTheme(mode = themeState) {
                PlayerScreen(
                    tracks = tracksState,
                    duplicates = duplicatesState,
                    pickedFolders = pickedFoldersState,
                    isScanning = isScanningState,
                    isCheckingDuplicates = isCheckingDuplicatesState,
                    controller = controller,
                    themeMode = themeState,
                    onThemeChange = { mode ->
                        themeState = mode
                        prefs.edit().putString(KEY_THEME, mode.name).apply()
                    },
                    onPickFolder = { openFolderLauncher.launch(null) },
                    onPickFiles = { openFilesLauncher.launch(arrayOf("audio/*")) },
                    onRemovePickedFolder = { uriStr ->
                        val updated = loadSavedUriStrings(KEY_FOLDERS).toMutableSet()
                        updated.remove(uriStr)
                        saveUriStrings(KEY_FOLDERS, updated)
                        refreshPickedFoldersUi()
                        rescan()
                    },
                    onRescan = { requestPermissionsAndScan() },
                    onDeleteSelected = { ids -> deleteTracks(ids) }
                )
            }
        }

        requestPermissionsAndScan()
    }

    private fun syncPersistedFolders() {
        val persisted = contentResolver.persistedUriPermissions
            .filter { it.isReadPermission }
            .map { it.uri.toString() }
            .toSet()
        val saved = loadSavedUriStrings(KEY_FOLDERS)
        val valid = saved.filter { it in persisted }.toSet()
        if (valid.size != saved.size) {
            saveUriStrings(KEY_FOLDERS, valid)
        }
    }

    private fun persistUriPermission(uri: Uri) {
        runCatching {
            contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }.onFailure {
            runCatching {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
        }
    }

    private fun loadSavedUriStrings(key: String): Set<String> =
        prefs.getStringSet(key, emptySet())?.toSet() ?: emptySet()

    private fun saveUriStrings(key: String, values: Set<String>) {
        prefs.edit().putStringSet(key, values.toSet()).apply()
    }

    private fun refreshPickedFoldersUi() {
        pickedFoldersState = loadSavedUriStrings(KEY_FOLDERS).map { raw ->
            raw to AudioScanner.extractFolderLabel(Uri.parse(raw))
        }
    }

    private fun requestPermissionsAndScan() {
        val audioPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

        val toRequest = mutableListOf<String>()
        val hasAudio = ContextCompat.checkSelfPermission(this, audioPerm) == PackageManager.PERMISSION_GRANTED
        if (!hasAudio) {
            toRequest += audioPerm
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val hasNotif = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasNotif) {
                toRequest += Manifest.permission.POST_NOTIFICATIONS
            }
        }

        if (hasAudio) {
            rescan()
        }
        if (toRequest.isNotEmpty()) {
            permissionsLauncher.launch(toRequest.toTypedArray())
        }
    }

    private fun rescan() {
        if (!scanRunning.compareAndSet(false, true)) {
            pendingRescan.set(true)
            return
        }
        isScanningState = true

        val folderUris = loadSavedUriStrings(KEY_FOLDERS).map { Uri.parse(it) }.toSet()
        val fileUris = loadSavedUriStrings(KEY_FILES).map { Uri.parse(it) }.toSet()

        scanExecutor.execute {
            try {
                val scanned = AudioScanner.scanAllFast(this, folderUris, fileUris)
                runOnUiThread {
                    tracksState = scanned
                    isScanningState = false
                    isCheckingDuplicatesState = true
                }

                val dups = AudioScanner.findDuplicatesFast(this, scanned)
                runOnUiThread {
                    duplicatesState = dups
                    isCheckingDuplicatesState = false
                }
            } finally {
                scanRunning.set(false)
                if (pendingRescan.getAndSet(false)) {
                    runOnUiThread { rescan() }
                }
            }
        }
    }

    private fun deleteTracks(ids: Set<Long>) {
        val selected = tracksState.filter { it.id in ids }
        val mediaStoreUris = mutableListOf<Uri>()
        val safUris = mutableListOf<Uri>()

        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }

        selected.forEach { track ->
            if (track.id >= 0L) {
                mediaStoreUris += ContentUris.withAppendedId(collection, track.id)
            } else {
                safUris += track.uri
            }
        }

        if (safUris.isNotEmpty()) {
            val savedFiles = loadSavedUriStrings(KEY_FILES).toMutableSet()
            safUris.forEach { uri ->
                runCatching { DocumentsContract.deleteDocument(contentResolver, uri) }
                savedFiles.remove(uri.toString())
            }
            saveUriStrings(KEY_FILES, savedFiles)
        }

        if (mediaStoreUris.isNotEmpty()) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val pending = MediaStore.createDeleteRequest(contentResolver, mediaStoreUris)
                deleteLauncher.launch(IntentSenderRequest.Builder(pending.intentSender).build())
            } else {
                mediaStoreUris.forEach { runCatching { contentResolver.delete(it, null, null) } }
                rescan()
            }
        } else {
            rescan()
        }
    }

    override fun onDestroy() {
        scanExecutor.shutdownNow()
        controller.release()
        super.onDestroy()
    }

    companion object {
        private const val KEY_FOLDERS = "picked_folders"
        private const val KEY_FILES = "picked_files"
        private const val KEY_THEME = "theme_mode"
    }
}
