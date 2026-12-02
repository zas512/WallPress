package com.livewalls.app

import android.app.Activity
import android.app.WallpaperManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

private val colors = darkColorScheme(
    primary = Color(0xFFB9F6DD),
    onPrimary = Color(0xFF102B22),
    secondaryContainer = Color(0xFF233632),
    onSecondaryContainer = Color(0xFFE0EEE8),
    background = Color(0xFF101517),
    surface = Color(0xFF101517),
    surfaceVariant = Color(0xFF243034),
    surfaceContainer = Color(0xFF182125),
    surfaceContainerHigh = Color(0xFF202C30),
    onSurface = Color(0xFFF0F3EC),
    onSurfaceVariant = Color(0xFFBAC9C5),
    outline = Color(0xFF81918E),
    outlineVariant = Color(0xFF344641),
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        setContent {
            MaterialTheme(colorScheme = colors) { LiveWalls() }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun LiveWalls() {
        val library = remember { ClipLibrary(applicationContext) }
        var limitLoops by remember { mutableStateOf(library.limitLoops()) }
        var clips by remember { mutableStateOf(library.all()) }
        var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
        var settingsOpen by rememberSaveable { mutableStateOf(false) }
        var libraryTab by rememberSaveable { mutableStateOf(LibraryTab.COLLECTION) }
        val collectionState = rememberLazyGridState()
        val importState = rememberLazyGridState()
        val selected = clips.find { it.id == selectedId }
        var activeId by remember { mutableStateOf(library.active().id) }
        var selectedBySystem by remember { mutableStateOf(isOurWallpaper(WallpaperManager.FLAG_LOCK)) }
        val engineAttached by WakeWallpaperService.lockEngineAttached.collectAsStateWithLifecycle()
        val appliedToLock = engineAttached
        val needsReconnect = selectedBySystem && !engineAttached
        val active = clips.find { (selectedBySystem || engineAttached) && it.id == activeId }
        var wallpaperIdBeforePicker by rememberSaveable { mutableStateOf<Int?>(null) }
        var editorUri by rememberSaveable { mutableStateOf<Uri?>(null) }
        var editorTitle by rememberSaveable { mutableStateOf("") }
        var editorDuration by rememberSaveable { mutableLongStateOf(0) }
        val editor = editorUri?.let { GalleryVideo(it, editorTitle, editorDuration) }
        var busy by remember { mutableStateOf(false) }
        val messages = remember { SnackbarHostState() }
        val scope = rememberCoroutineScope()

        fun show(message: String) { scope.launch { messages.showSnackbar(message) } }

        fun closeEditor() {
            editorUri?.let { uri ->
                runCatching {
                    contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            }
            editorUri = null
        }

        fun back() {
            if (busy) return
            when {
                editor != null -> closeEditor()
                settingsOpen -> settingsOpen = false
                else -> selectedId = null
            }
        }

        val systemPicker = rememberLauncherForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { result ->
            selectedBySystem = isOurWallpaper(WallpaperManager.FLAG_LOCK) ||
                WakeWallpaperService.lockEngineAttached.value
            // Some pickers return CANCELED after applying. Check for a system change or the
            // engine's apply callback before committing a staged clip over an existing selection.
            val previousId = wallpaperIdBeforePicker
            wallpaperIdBeforePicker = null
            val confirmed = result.resultCode == Activity.RESULT_OK || !library.hasStagedClip() ||
                (previousId != null && lockWallpaperId() != previousId)
            if (confirmed) {
                scope.launch {
                    val ready = withTimeoutOrNull(2_000) {
                        WakeWallpaperService.lockEngineAttached.first { it }
                    } == true
                    selectedBySystem = ready || isOurWallpaper(WallpaperManager.FLAG_LOCK)
                    if (ready) {
                        library.activate(library.preview())
                        activeId = library.active().id
                        show("Wallpaper set. Lock and wake your phone to try it.")
                    } else {
                        library.clearStage()
                        show(if (selectedBySystem) "The lock screen is disconnected. Tap Reconnect to try again."
                            else "Lock screen placement is unavailable. Try Save to Gallery.")
                    }
                }
            } else {
                library.clearStage()
                if (!selectedBySystem && isOurWallpaper(WallpaperManager.FLAG_SYSTEM)) {
                    show("Lock screen placement is unavailable. Try Save to Gallery.")
                }
            }
        }

        val photoPicker = rememberLauncherForActivityResult(
            ActivityResultContracts.PickVisualMedia()
        ) { uri ->
            if (uri != null) scope.launch {
                busy = true
                val persisted = runCatching {
                    contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }.isSuccess
                try {
                    val video = withContext(Dispatchers.IO) { library.inspect(uri) }
                    editorTitle = video.title
                    editorDuration = video.durationMs
                    libraryTab = LibraryTab.IMPORTS
                    editorUri = uri
                } catch (error: Exception) {
                    if (persisted) runCatching {
                        contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    if (error is CancellationException) throw error
                    reportError(error)
                    show("Couldn't read that video. Try a different one.")
                } finally {
                    busy = false
                }
            }
        }

        fun importVideo() {
            photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
        }

        fun applyWallpaper(clip: WallClip) {
            if (appliedToLock) {
                library.activate(clip)
                activeId = clip.id
                show("Wallpaper updated for the next wake.")
                return
            }
            library.stage(clip)
            wallpaperIdBeforePicker = lockWallpaperId()
            try {
                systemPicker.launch(
                    Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(
                        WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                        ComponentName(this, WakeWallpaperService::class.java),
                    )
                )
            } catch (_: ActivityNotFoundException) {
                wallpaperIdBeforePicker = null
                library.clearStage()
                show("Live wallpaper picker unavailable. Try Save to Gallery.")
            } catch (_: SecurityException) {
                wallpaperIdBeforePicker = null
                library.clearStage()
                show("Wallpaper changes are restricted on this device.")
            }
        }

        fun exportClip(clip: WallClip) {
            scope.launch {
                busy = true
                try {
                    withContext(Dispatchers.IO) { library.exportToGallery(clip) }
                    show("Saved to Gallery in Movies/Live Walls.")
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    reportError(error)
                    show("Couldn't save to Gallery.")
                } finally {
                    busy = false
                }
            }
        }

        val lifecycleOwner = LocalLifecycleOwner.current
        LaunchedEffect(engineAttached) {
            if (engineAttached) activeId = library.active().id
        }
        DisposableEffect(lifecycleOwner) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    selectedBySystem = isOurWallpaper(WallpaperManager.FLAG_LOCK)
                    activeId = library.active().id
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }

        val rootScreen = editor == null && selected == null && !settingsOpen
        BackHandler(enabled = !rootScreen) { back() }

        Scaffold(
            snackbarHost = { SnackbarHost(messages) },
            topBar = {
                TopAppBar(
                    title = {
                        if (rootScreen) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(painterResource(R.drawable.ic_live_walls), null,
                                    modifier = Modifier.size(30.dp), tint = Color.Unspecified)
                                Spacer(Modifier.width(9.dp))
                                Text("Live Walls", style = MaterialTheme.typography.headlineSmall.copy(
                                    fontFamily = FontFamily.Serif, fontWeight = FontWeight.Medium))
                            }
                        } else {
                            Text(when {
                                editor != null -> "Trim video"
                                settingsOpen -> "Settings"
                                else -> "Preview"
                            })
                        }
                    },
                    navigationIcon = {
                        if (!rootScreen) IconButton(onClick = ::back, enabled = !busy) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                        }
                    },
                    actions = {
                        if (rootScreen) {
                            if (libraryTab == LibraryTab.COLLECTION) TextButton(
                                enabled = !busy, onClick = ::importVideo,
                            ) {
                                Icon(Icons.Default.Add, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Import")
                            }
                            IconButton(onClick = { settingsOpen = true }, enabled = !busy) {
                                Icon(Icons.Default.Settings, "Settings")
                            }
                        }
                    },
                )
            },
        ) { insets ->
            Box(Modifier.fillMaxSize().padding(insets), contentAlignment = Alignment.TopCenter) {
                when {
                    editor != null -> TrimWallpaper(editor, busy) { title, from, length ->
                        scope.launch {
                            busy = true
                            var temporary: File? = null
                            try {
                                val target = File.createTempFile("wallpaper-", ".mp4", cacheDir)
                                temporary = target
                                renderClip(applicationContext, videoSegment(editor.uri, from, length), target)
                                val clip = withContext(Dispatchers.IO) { library.saveImport(target, title, length) }
                                clips = library.all()
                                libraryTab = LibraryTab.IMPORTS
                                selectedId = clip.id
                                closeEditor()
                                show("Added to My videos.")
                            } catch (error: Exception) {
                                if (error is CancellationException) throw error
                                reportError(error)
                                show("Couldn't save the clip. Try another segment or video.")
                            } finally {
                                temporary?.delete()
                                busy = false
                            }
                        }
                    }
                    settingsOpen -> PlaybackSettings(limitLoops) {
                        library.setLimitLoops(it)
                        limitLoops = it
                    }
                    selected != null -> WallpaperDetail(
                        clip = selected,
                        isApplied = appliedToLock && selected.id == active?.id,
                        needsReconnect = needsReconnect && selected.id == active?.id,
                        appAlreadyApplied = appliedToLock,
                        busy = busy,
                        onApply = { applyWallpaper(selected) },
                        onExport = { exportClip(selected) },
                        onPreviewError = { show("Couldn't play the preview.") },
                    )
                    else -> WallpaperLibrary(
                        clips = clips,
                        active = active,
                        needsReconnect = needsReconnect,
                        tab = libraryTab,
                        onTab = { libraryTab = it },
                        gridState = if (libraryTab == LibraryTab.COLLECTION) collectionState else importState,
                        busy = busy,
                        onOpen = { selectedId = it.id },
                        onImport = ::importVideo,
                    )
                }
            }
        }
    }

    private fun isOurWallpaper(which: Int): Boolean = runCatching {
        getSystemService(WallpaperManager::class.java).getWallpaperInfo(which)?.component ==
            ComponentName(this, WakeWallpaperService::class.java)
    }.getOrDefault(false)

    private fun lockWallpaperId(): Int? = runCatching {
        getSystemService(WallpaperManager::class.java).getWallpaperId(WallpaperManager.FLAG_LOCK)
    }.getOrNull()
}

internal fun reportError(error: Throwable) {
    Log.e("LiveWalls", "Video operation failed", error)
}
