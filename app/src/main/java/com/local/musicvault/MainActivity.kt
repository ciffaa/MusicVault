package com.local.musicvault

import android.Manifest
import android.content.ContentUris
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.local.musicvault.data.AudioScanner
import com.local.musicvault.model.AppThemeMode
import com.local.musicvault.model.AudioTrack
import com.local.musicvault.model.DuplicateGroup
import com.local.musicvault.player.PlayerController
import com.local.musicvault.ui.MusicVaultTheme
import com.local.musicvault.ui.PlayerScreen

class MainActivity : ComponentActivity() {

    private lateinit var controller: PlayerController
    private var tracksState by mutableStateOf<List<AudioTrack>>(emptyList())
    private var duplicatesState by mutableStateOf<List<DuplicateGroup>>(emptyList())
    private var themeState by mutableStateOf(AppThemeMode.DARK)

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) rescan()
    }

    private val deleteLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) {
        rescan()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        controller = PlayerController(this)

        setContent {
            MusicVaultTheme(mode = themeState) {
                PlayerScreen(
                    tracks = tracksState,
                    duplicates = duplicatesState,
                    controller = controller,
                    themeMode = themeState,
                    onThemeChange = { themeState = it },
                    onRescan = { requestPermissionAndScan() },
                    onDeleteSelected = { ids -> deleteTracks(ids) }
                )
            }
        }

        requestPermissionAndScan()
    }

    private fun requestPermissionAndScan() {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        permissionLauncher.launch(perm)
        rescan()
    }

    private fun rescan() {
        val scanned = AudioScanner.scanTracks(this)
        tracksState = scanned
        duplicatesState = AudioScanner.findDuplicates(scanned)
    }

    private fun deleteTracks(ids: Set<Long>) {
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }
        val uris = ids.map { ContentUris.withAppendedId(collection, it) }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val pending = MediaStore.createDeleteRequest(contentResolver, uris)
            deleteLauncher.launch(IntentSenderRequest.Builder(pending.intentSender).build())
        } else {
            uris.forEach { runCatching { contentResolver.delete(it, null, null) } }
            rescan()
        }
    }

    override fun onDestroy() {
        controller.release()
        super.onDestroy()
    }
}
