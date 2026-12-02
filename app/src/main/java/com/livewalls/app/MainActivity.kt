package com.livewalls.app

import android.app.Activity
import android.app.WallpaperManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private val colors = darkColorScheme(
    primary = Color(0xFFB9F6DD),
    onPrimary = Color(0xFF102B22),
    secondaryContainer = Color(0xFF243432),
    onSecondaryContainer = Color(0xFFE0EEE8),
    background = Color(0xFF111416),
    surface = Color(0xFF111416),
    surfaceVariant = Color(0xFF232A2D),
    onSurface = Color(0xFFF0F1EA),
    onSurfaceVariant = Color(0xFFBAC5C0),
    outline = Color(0xFF798883),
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
        var selectedId by rememberSaveable { mutableStateOf(library.active().id) }
        val selected = clips.find { it.id == selectedId } ?: clips.first()
        var activeId by remember { mutableStateOf(library.active().id) }
        var appliedToLock by remember { mutableStateOf(isOurWallpaper(WallpaperManager.FLAG_LOCK)) }
        var editorUri by rememberSaveable { mutableStateOf<Uri?>(null) }
        var editorTitle by rememberSaveable { mutableStateOf("") }
        var editorDuration by rememberSaveable { mutableLongStateOf(0) }
        val editorVideo = editorUri?.let { GalleryVideo(it, editorTitle, editorDuration) }
        var busy by remember { mutableStateOf(false) }
        val messages = remember { SnackbarHostState() }
        val scope = rememberCoroutineScope()

        fun show(message: String) { scope.launch { messages.showSnackbar(message) } }

        fun closeEditor() {
            editorUri?.let {
                runCatching { contentResolver.releasePersistableUriPermission(
                    it, Intent.FLAG_GRANT_READ_URI_PERMISSION
                ) }
            }
            editorUri = null
        }

        val systemPicker = rememberLauncherForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { result ->
            appliedToLock = isOurWallpaper(WallpaperManager.FLAG_LOCK)
            if (appliedToLock) {
                // Some wallpaper pickers return CANCELED after applying. Verify with the system.
                library.activate(library.preview())
                activeId = library.active().id
                show("Wallpaper set. Lock and wake your phone to try it.")
            } else {
                library.clearStage()
                if (result.resultCode == Activity.RESULT_OK ||
                    isOurWallpaper(WallpaperManager.FLAG_SYSTEM)) {
                    show("Lock screen placement is unavailable. Try Save to Gallery.")
                }
            }
        }

        val photoPicker = rememberLauncherForActivityResult(
            ActivityResultContracts.PickVisualMedia()
        ) { uri ->
            if (uri != null) scope.launch {
                busy = true
                val persisted = runCatching { contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                ) }.isSuccess
                try {
                    val video = withContext(Dispatchers.IO) { library.inspect(uri) }
                    editorTitle = video.title
                    editorDuration = video.durationMs
                    editorUri = uri
                } catch (error: Exception) {
                    if (persisted) runCatching { contentResolver.releasePersistableUriPermission(
                        uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                    ) }
                    if (error is CancellationException) throw error
                    reportError(error)
                    show("Couldn't read that video. Try a different one.")
                } finally {
                    busy = false
                }
            }
        }

        val lifecycleOwner = LocalLifecycleOwner.current
        DisposableEffect(lifecycleOwner) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    appliedToLock = isOurWallpaper(WallpaperManager.FLAG_LOCK)
                    activeId = library.active().id
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }

        BackHandler(enabled = editorVideo != null) { if (!busy) closeEditor() }

        Scaffold(
            snackbarHost = { SnackbarHost(messages) },
            topBar = {
                TopAppBar(
                    title = {
                        Text(if (editorVideo == null) "Live Walls" else "Trim video",
                            fontWeight = FontWeight.SemiBold)
                    },
                    navigationIcon = {
                        if (editorVideo != null) IconButton(onClick = ::closeEditor, enabled = !busy) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                        }
                    },
                    actions = {
                        if (editorVideo == null) TextButton(
                            enabled = !busy,
                            onClick = { photoPicker.launch(PickVisualMediaRequest(
                                ActivityResultContracts.PickVisualMedia.VideoOnly
                            )) }
                        ) {
                            Icon(Icons.Default.Add, null)
                            Spacer(Modifier.width(4.dp))
                            Text("Gallery")
                        }
                    }
                )
            },
        ) { insets ->
            Box(Modifier.fillMaxSize().padding(insets), contentAlignment = Alignment.TopCenter) {
                if (editorVideo != null) {
                    TrimScreen(editorVideo, busy, onSave = { title, from, length ->
                        scope.launch {
                            busy = true
                            var temporary: File? = null
                            try {
                                val target = File.createTempFile("wallpaper-", ".mp4", cacheDir)
                                temporary = target
                                renderClip(applicationContext,
                                    videoSegment(editorVideo.uri, from, length), target)
                                val clip = withContext(Dispatchers.IO) {
                                    library.saveImport(target, title, length)
                                }
                                clips = library.all()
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
                    })
                } else {
                    LibraryScreen(
                        clips = clips,
                        selected = selected,
                        activeId = activeId.takeIf { appliedToLock },
                        limitLoops = limitLoops,
                        onLimitLoopsChange = {
                            library.setLimitLoops(it)
                            limitLoops = it
                        },
                        busy = busy,
                        onSelect = { selectedId = it.id },
                        onImport = { photoPicker.launch(PickVisualMediaRequest(
                            ActivityResultContracts.PickVisualMedia.VideoOnly
                        )) },
                        onApply = {
                            when {
                                appliedToLock -> {
                                    library.activate(selected)
                                    activeId = selected.id
                                    show("Wallpaper updated for the next wake.")
                                }
                                else -> {
                                    library.stage(selected)
                                    try {
                                        systemPicker.launch(Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
                                            .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                                                ComponentName(this@MainActivity, WakeWallpaperService::class.java)))
                                    } catch (_: ActivityNotFoundException) {
                                        library.clearStage()
                                        show("Live wallpaper picker unavailable. Try Save to Gallery.")
                                    } catch (_: SecurityException) {
                                        library.clearStage()
                                        show("Wallpaper changes are restricted on this device.")
                                    }
                                }
                            }
                        },
                        onExport = {
                            scope.launch {
                                busy = true
                                try {
                                    withContext(Dispatchers.IO) { library.exportToGallery(selected) }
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
                    )
                }
            }
        }
    }

    private fun isOurWallpaper(which: Int): Boolean = runCatching {
        getSystemService(WallpaperManager::class.java).getWallpaperInfo(which)?.component ==
            ComponentName(this, WakeWallpaperService::class.java)
    }.getOrDefault(false)
}

private fun reportError(error: Throwable) {
    Log.e("LiveWalls", "Video operation failed", error)
}

@Composable
private fun LibraryScreen(
    clips: List<WallClip>,
    selected: WallClip,
    activeId: String?,
    limitLoops: Boolean,
    onLimitLoopsChange: (Boolean) -> Unit,
    busy: Boolean,
    onSelect: (WallClip) -> Unit,
    onImport: () -> Unit,
    onApply: () -> Unit,
    onExport: () -> Unit,
) {
    val context = LocalContext.current
    var play by remember(selected.id) { mutableStateOf(false) }
    val cover = remember(context, selected.id) { selected.cover(context)?.asImageBitmap() }
    val wallpaperSet = selected.id == activeId
    Column(
        Modifier.widthIn(max = 660.dp).fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp).padding(top = 6.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        BoxWithConstraints(
            Modifier.fillMaxWidth().height(330.dp).clip(RoundedCornerShape(26.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            val previewWidth = minOf(maxWidth, 330.dp * WALLPAPER_ASPECT_RATIO)
            cover?.let {
                Image(it, null, Modifier.fillMaxSize().blur(36.dp), contentScale = ContentScale.Crop)
                Box(Modifier.fillMaxSize().background(Color(0x770C151B)))
            }
            if (play) {
                val item = remember(selected.id) { MediaItem.fromUri(selected.video(context)) }
                VideoPreview(item, Modifier.size(previewWidth, 330.dp).align(Alignment.TopCenter),
                    autoPlay = true, loop = selected.loops, onFailure = { play = false })
            } else {
                cover?.let {
                    Image(it, null, Modifier.size(previewWidth, 330.dp).align(Alignment.TopCenter),
                        contentScale = ContentScale.Crop)
                }
            }
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                0f to Color.Transparent, .55f to Color.Transparent, 1f to Color(0xF40C1013)
            )))
            Row(
                Modifier.fillMaxWidth().align(Alignment.BottomStart).padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(selected.title, color = colors.onSurface,
                        style = MaterialTheme.typography.headlineMedium.copy(fontFamily = FontFamily.Serif),
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(if (wallpaperSet) "On your lock screen" else clipLabel(selected),
                        color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
                }
                FilledTonalButton(onClick = { play = !play }, modifier = Modifier.heightIn(min = 48.dp)) {
                    if (!play) {
                        Icon(Icons.Default.PlayArrow, null)
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(if (!play) "Play" else if (selected.loops) "Stop" else "Cover")
                }
            }
        }
        Button(onClick = onApply, enabled = !busy && !wallpaperSet,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
            if (wallpaperSet) {
                Icon(Icons.Default.Check, null)
                Spacer(Modifier.width(8.dp))
            }
            Text(when {
                wallpaperSet -> "Applied to lock screen"
                activeId != null -> "Use on next wake"
                else -> "Set lock screen wallpaper"
            })
        }
        TextButton(onClick = onExport, enabled = !busy,
            modifier = Modifier.align(Alignment.CenterHorizontally).heightIn(min = 48.dp)) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
            }
            Text("Save to Gallery")
        }
        val builtIn = clips.filter { it.isBuiltIn }.sortedByDescending { it.loops }
        ClipSection("Built in", builtIn, selected, onSelect)
        Row(
            Modifier.fillMaxWidth().heightIn(min = 64.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Limit lock screen loops", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Play looping wallpapers twice per wake to save battery.",
                    color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Switch(
                checked = limitLoops,
                onCheckedChange = onLimitLoopsChange,
                modifier = Modifier.semantics { contentDescription = "Limit lock screen loops" },
            )
        }
        val imports = clips.filterNot { it.isBuiltIn }
        ClipSection("My videos", imports, selected, onSelect)
        if (imports.isEmpty()) {
            FilledTonalButton(onClick = onImport, enabled = !busy,
                modifier = Modifier.heightIn(min = 48.dp)) {
                Icon(Icons.Default.Add, null)
                Spacer(Modifier.width(7.dp))
                Text("Add from Gallery")
            }
        }
    }
}

@Composable
private fun ClipSection(
    title: String,
    clips: List<WallClip>,
    selected: WallClip,
    onSelect: (WallClip) -> Unit,
) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        clips.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { clip ->
                    val shape = RoundedCornerShape(14.dp)
                    val isSelected = selected.id == clip.id
                    val cover = remember(context, clip.id) { clip.cover(context, sampleSize = 4)?.asImageBitmap() }
                    Row(
                        Modifier.weight(1f).clip(shape)
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .border(1.dp, if (isSelected) colors.primary else Color.Transparent, shape)
                            .clickable(role = Role.Button, onClickLabel = "Select", onClick = { onSelect(clip) })
                            .padding(7.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (cover != null) Image(cover, null,
                            Modifier.size(36.dp, 52.dp).clip(RoundedCornerShape(7.dp)),
                            contentScale = ContentScale.Crop)
                        Column(Modifier.weight(1f)) {
                            Text(clip.title, style = MaterialTheme.typography.titleSmall,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(clipLabel(clip), color = colors.onSurfaceVariant,
                                style = MaterialTheme.typography.labelMedium)
                        }
                        if (isSelected) Icon(Icons.Default.Check, "Selected",
                            Modifier.size(16.dp), tint = colors.primary)
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun TrimScreen(video: GalleryVideo, busy: Boolean, onSave: (String, Long, Long) -> Unit) {
    val min = minOf(2_000L, video.durationMs)
    val max = minOf(3_000L, video.durationMs)
    var length by rememberSaveable(video.uri) { mutableLongStateOf(minOf(2_500L, max)) }
    var start by rememberSaveable(video.uri) { mutableLongStateOf(0) }
    var title by rememberSaveable(video.uri) { mutableStateOf(video.title) }
    var previewRun by remember(video.uri) { mutableLongStateOf(0) }
    var previewError by remember(video.uri) { mutableStateOf(false) }
    var previewItem by remember(video.uri) { mutableStateOf(videoSegment(video.uri, start, length)) }
    val maxStart = (video.durationMs - length).coerceAtLeast(0)

    Column(
        Modifier.widthIn(max = 540.dp).fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedTextField(
            value = title,
            onValueChange = { title = it.take(80) },
            modifier = Modifier.fillMaxWidth(),
            enabled = !busy,
            label = { Text("Clip name") },
            singleLine = true,
        )
        val videoFrame = Modifier.width(142.dp).aspectRatio(WALLPAPER_ASPECT_RATIO)
            .align(Alignment.CenterHorizontally).clip(RoundedCornerShape(20.dp))
            .background(colors.surfaceVariant)
        if (busy) {
            Box(videoFrame, contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            VideoPreview(previewItem, videoFrame,
                autoPlay = previewRun > 0, restart = previewRun, onFailure = { previewError = true })
        }
        if (previewError) Text("Preview couldn't play this video.", color = colors.error)
        Text("Start  ${timestamp(start)}", style = MaterialTheme.typography.titleMedium)
        if (maxStart > 0) Slider(value = start.toFloat(), enabled = !busy,
            modifier = Modifier.semantics {
                contentDescription = "Start time"
                stateDescription = timestamp(start)
            },
            onValueChange = { start = it.toLong().coerceIn(0, maxStart) },
            valueRange = 0f..maxStart.toFloat())
        Text("Length  ${durationLabel(length)}", style = MaterialTheme.typography.titleMedium)
        if (max > min) Slider(value = length.toFloat(), enabled = !busy,
            modifier = Modifier.semantics {
                contentDescription = "Clip length"
                stateDescription = durationLabel(length)
            }, onValueChange = {
            length = it.toLong().coerceIn(min, max)
            start = start.coerceAtMost(video.durationMs - length)
        }, valueRange = min.toFloat()..max.toFloat())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(enabled = !busy, onClick = {
                previewError = false
                previewItem = videoSegment(video.uri, start, length)
                previewRun++
            }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                Text("Preview")
            }
            Button(enabled = !busy, onClick = { onSave(title.trim().ifEmpty { video.title }, start, length) },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                Text(if (busy) "Saving…" else "Save clip")
            }
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun VideoPreview(
    item: MediaItem,
    modifier: Modifier,
    autoPlay: Boolean,
    restart: Long = 0,
    loop: Boolean = false,
    onFailure: () -> Unit,
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val shouldPlay by rememberUpdatedState(autoPlay)
    val player = remember(context) { ExoPlayer.Builder(context).build().apply {
        volume = 0f
        trackSelectionParameters = trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build()
    } }
    DisposableEffect(player, owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) player.stop()
            if (event == Lifecycle.Event.ON_START && player.playbackState == Player.STATE_IDLE &&
                player.mediaItemCount > 0) {
                player.prepare()
                player.playWhenReady = shouldPlay
            }
        }
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                reportError(error)
                onFailure()
            }
        }
        owner.lifecycle.addObserver(observer)
        player.addListener(listener)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            player.removeListener(listener)
            player.release()
        }
    }
    LaunchedEffect(item, restart, autoPlay, loop) {
        player.repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        player.setMediaItem(item)
        player.prepare()
        player.playWhenReady = autoPlay
    }
    AndroidView(modifier = modifier, factory = {
        (LayoutInflater.from(it).inflate(R.layout.video_preview, null) as PlayerView).apply {
            this.player = player
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
    }, onReset = null, onRelease = { it.player = null })
}

private fun clipLabel(clip: WallClip): String =
    durationLabel(clip.durationMs) + if (clip.loops) " loop" else ""

private fun durationLabel(ms: Long): String = String.format(Locale.getDefault(), "%.1f s", ms / 1000.0)

private fun timestamp(ms: Long): String =
    String.format(Locale.getDefault(), "%d:%04.1f", ms / 60_000, ms % 60_000 / 1000.0)
