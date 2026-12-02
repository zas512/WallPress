package com.livewalls.app

import android.text.format.DateFormat
import android.view.LayoutInflater
import android.view.View
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val pagePadding = 20.dp

internal enum class LibraryTab(val label: String) {
    COLLECTION("Collection"),
    IMPORTS("My videos"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WallpaperLibrary(
    clips: List<WallClip>,
    active: WallClip?,
    needsReconnect: Boolean,
    tab: LibraryTab,
    onTab: (LibraryTab) -> Unit,
    gridState: LazyGridState,
    busy: Boolean,
    onOpen: (WallClip) -> Unit,
    onImport: () -> Unit,
) {
    val items = remember(clips, tab) {
        when (tab) {
            LibraryTab.COLLECTION -> clips.filter { it.isBuiltIn }.sortedByDescending { it.loops }
            LibraryTab.IMPORTS -> clips.filterNot { it.isBuiltIn }
        }
    }
    BoxWithConstraints(Modifier.widthIn(max = 820.dp).fillMaxSize()) {
        val columns = if (maxWidth >= 620.dp) 3 else 2
        Column(Modifier.fillMaxSize()) {
            SecondaryTabRow(selectedTabIndex = tab.ordinal) {
                LibraryTab.entries.forEach { destination ->
                    Tab(
                        selected = tab == destination,
                        onClick = { onTab(destination) },
                        text = { Text(destination.label) },
                    )
                }
            }
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                state = gridState,
                contentPadding = PaddingValues(start = pagePadding, end = pagePadding, top = 16.dp, bottom = 28.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                if (tab == LibraryTab.COLLECTION && active != null) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        ActiveWallpaper(active, needsReconnect) { onOpen(active) }
                    }
                }
                if (tab == LibraryTab.IMPORTS) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        ImportEntry(isEmpty = items.isEmpty(), busy = busy, onImport = onImport)
                    }
                }
                items(items, key = { it.id }) { clip ->
                    WallpaperPoster(
                        clip, isApplied = !needsReconnect && clip.id == active?.id,
                        onOpen = { onOpen(clip) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ActiveWallpaper(clip: WallClip, needsReconnect: Boolean, onOpen: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.surfaceContainer)
            .clickable(role = Role.Button, onClickLabel = "Preview current wallpaper", onClick = onOpen)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Cover(clip, Modifier.size(38.dp, 49.dp).clip(RoundedCornerShape(7.dp)), sampleSize = 4)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(clip.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (needsReconnect) "Reconnect lock screen" else "On your lock screen",
                color = colors.primary, style = MaterialTheme.typography.labelMedium,
            )
        }
        Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.padding(end = 5.dp).size(18.dp),
            tint = colors.onSurfaceVariant)
    }
}

@Composable
private fun WallpaperPoster(clip: WallClip, isApplied: Boolean, onOpen: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val posterShape = RoundedCornerShape(17.dp)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(17.dp))
            .clickable(role = Role.Button, onClickLabel = "Preview wallpaper", onClick = onOpen),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(.72f).clip(posterShape)
                .background(colors.surfaceContainer)
                .then(if (isApplied) Modifier.border(1.dp, colors.primary, posterShape) else Modifier)
        ) {
            Cover(clip, Modifier.fillMaxSize())
            if (isApplied) {
                Surface(
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                    color = colors.primary,
                    contentColor = colors.onPrimary,
                    shape = RoundedCornerShape(7.dp),
                ) {
                    Icon(Icons.Default.Check, "Applied", Modifier.padding(4.dp).size(15.dp))
                }
            }
        }
        Text(clip.title, Modifier.padding(horizontal = 2.dp).padding(top = 5.dp),
            style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(clipDescription(clip), Modifier.padding(horizontal = 2.dp),
            style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
    }
}

@Composable
private fun ImportEntry(isEmpty: Boolean, busy: Boolean, onImport: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(top = if (isEmpty) 44.dp else 0.dp),
        horizontalAlignment = if (isEmpty) Alignment.CenterHorizontally else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (isEmpty) {
            Text("No imported videos yet", style = MaterialTheme.typography.headlineSmall)
            Text("Choose a video and trim it for your lock screen.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium)
        }
        Button(onClick = onImport, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
            Icon(Icons.Default.Add, null, Modifier.size(19.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (busy) "Opening video…" else "Import video")
        }
    }
}

@Composable
internal fun WallpaperDetail(
    clip: WallClip,
    isApplied: Boolean,
    needsReconnect: Boolean,
    appAlreadyApplied: Boolean,
    busy: Boolean,
    onApply: () -> Unit,
    onExport: () -> Unit,
    onPreviewError: () -> Unit,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val item = remember(clip.id, context) { MediaItem.fromUri(clip.video(context)) }
    var previewRun by remember(clip.id) { mutableIntStateOf(0) }
    var frameReady by remember(clip.id) { mutableStateOf(false) }
    var showClock by rememberSaveable { mutableStateOf(true) }
    val loading = previewRun > 0 && !frameReady

    BoxWithConstraints(Modifier.widthIn(max = 570.dp).fillMaxSize()) {
        val frameHeight = (maxHeight * .58f).coerceIn(240.dp, 460.dp)
        Column(Modifier.fillMaxSize()) {
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(horizontal = pagePadding).padding(top = 4.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(clip.title, style = MaterialTheme.typography.headlineMedium.copy(fontFamily = FontFamily.Serif))
                    Text(
                        if (clip.isBuiltIn) clipDescription(clip) + "  ·  1440 × 3120" else clipDescription(clip),
                        color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
                        .background(colors.surfaceContainer).padding(vertical = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    DeviceFrame(Modifier.height(frameHeight).aspectRatio(WALLPAPER_ASPECT_RATIO)) {
                        if (previewRun > 0) {
                            VideoPreview(
                                item, Modifier.fillMaxSize(), autoPlay = true, restart = previewRun,
                                onFirstFrame = { frameReady = true },
                                onFailure = {
                                    frameReady = false
                                    previewRun = 0
                                    onPreviewError()
                                },
                            )
                        }
                        if (!frameReady) {
                            Cover(clip, Modifier.fillMaxSize())
                        }
                        if (showClock) ClockOverlay(Modifier.align(Alignment.TopCenter))
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilledTonalButton(
                        onClick = {
                            frameReady = false
                            previewRun++
                        },
                        enabled = !loading,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        if (loading) CircularProgressIndicator(Modifier.size(15.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Default.PlayArrow, null, Modifier.size(19.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(if (loading) "Loading preview…" else "Play preview")
                    }
                    FilterChip(
                        selected = showClock,
                        onClick = { showClock = !showClock },
                        label = { Text("Clock") },
                        modifier = Modifier.heightIn(min = 48.dp),
                    )
                }
            }

            Surface(color = colors.surface) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = pagePadding).padding(top = 10.dp, bottom = 5.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (isApplied) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = colors.secondaryContainer,
                            contentColor = colors.onSecondaryContainer,
                            shape = RoundedCornerShape(24.dp),
                        ) {
                            Row(Modifier.heightIn(min = 52.dp).padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                                verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Check, null, Modifier.size(19.dp))
                                Text("On your lock screen", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    } else {
                        Button(onClick = onApply, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                            Text(when {
                                needsReconnect -> "Reconnect lock screen"
                                appAlreadyApplied -> "Use on next wake"
                                else -> "Set lock screen wallpaper"
                            })
                        }
                    }
                    TextButton(onClick = onExport, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
                        if (busy) {
                            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(7.dp))
                        }
                        Text(if (busy) "Saving…" else "Save to Gallery")
                    }
                }
            }
        }
    }
}

@Composable
private fun DeviceFrame(modifier: Modifier, content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    val frameShape = RoundedCornerShape(19.dp)
    Box(
        modifier.clip(frameShape).background(Color.Black).border(1.dp, colors.outlineVariant, frameShape),
        content = content,
    )
}

@Composable
private fun ClockOverlay(modifier: Modifier) {
    val context = LocalContext.current
    val clock = remember(context) {
        val now = Date()
        DateFormat.getTimeFormat(context).format(now) to SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(now)
    }
    Column(
        modifier.fillMaxWidth().clearAndSetSemantics { }
            .background(Brush.verticalGradient(listOf(Color(0x80000000), Color.Transparent)))
            .padding(horizontal = 8.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        Text(clock.first, color = Color.White, style = MaterialTheme.typography.headlineMedium)
        Text(clock.second, color = Color(0xFFE6E8E9), style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun Cover(clip: WallClip, modifier: Modifier, sampleSize: Int = 1) {
    val context = LocalContext.current
    val image = remember(context, clip.id, sampleSize) { clip.cover(context, sampleSize)?.asImageBitmap() }
    if (image != null) {
        Image(image, contentDescription = null, modifier = modifier, contentScale = ContentScale.Crop)
    } else {
        Box(modifier, contentAlignment = Alignment.Center) {
            Icon(Icons.Default.PlayArrow, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun PlaybackSettings(limitLoops: Boolean, onLimitLoopsChange: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.widthIn(max = 570.dp).fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = pagePadding).padding(top = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Playback", style = MaterialTheme.typography.headlineSmall.copy(fontFamily = FontFamily.Serif))
        Row(
            Modifier.fillMaxWidth().heightIn(min = 64.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("Limit lock screen loops", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (limitLoops) "Play twice per wake, then hold a still frame."
                    else "Loop while the lock screen is visible and awake.",
                    color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Switch(
                checked = limitLoops,
                onCheckedChange = onLimitLoopsChange,
                modifier = Modifier.semantics { contentDescription = "Limit lock screen loops" },
            )
        }
        HorizontalDivider(color = colors.outlineVariant)
        Text("Android Power saving limits animation to one play.",
            color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun TrimWallpaper(video: GalleryVideo, busy: Boolean, onSave: (String, Long, Long) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val min = minOf(2_000L, video.durationMs)
    val max = minOf(3_000L, video.durationMs)
    var length by rememberSaveable(video.uri) { mutableLongStateOf(minOf(2_500L, max)) }
    var start by rememberSaveable(video.uri) { mutableLongStateOf(0) }
    var title by rememberSaveable(video.uri) { mutableStateOf(video.title) }
    var previewRun by remember(video.uri) { mutableIntStateOf(0) }
    var previewPlaying by remember(video.uri) { mutableStateOf(false) }
    var previewFailed by remember(video.uri) { mutableStateOf(false) }
    var frameReady by remember(video.uri) { mutableStateOf(false) }
    var previewItem by remember(video.uri) { mutableStateOf(videoSegment(video.uri, start, length)) }
    val maxStart = (video.durationMs - length).coerceAtLeast(0)

    fun preview(play: Boolean) {
        previewFailed = false
        frameReady = false
        previewPlaying = play
        previewItem = videoSegment(video.uri, start, length)
        previewRun++
    }

    Column(Modifier.widthIn(max = 540.dp).fillMaxSize().imePadding()) {
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = pagePadding).padding(top = 6.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                value = title, onValueChange = { title = it.take(80) },
                modifier = Modifier.fillMaxWidth(),
                enabled = !busy, label = { Text("Clip name") }, singleLine = true,
            )
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(colors.surfaceContainer)
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                DeviceFrame(Modifier.height(264.dp).aspectRatio(WALLPAPER_ASPECT_RATIO)) {
                    if (busy) {
                        CircularProgressIndicator(Modifier.align(Alignment.Center))
                    } else {
                        VideoPreview(previewItem, Modifier.fillMaxSize(), autoPlay = previewPlaying,
                            restart = previewRun, onFirstFrame = { frameReady = true },
                            onFailure = { previewFailed = true })
                        if (!frameReady && !previewFailed) {
                            CircularProgressIndicator(Modifier.align(Alignment.Center).size(25.dp), strokeWidth = 2.dp)
                        }
                    }
                }
            }
            if (previewFailed) Text("Couldn't play this preview.", color = colors.error)
            if (maxStart > 0) {
                TrimValue("Start time", timestamp(start))
                Slider(
                    value = start.toFloat(), enabled = !busy,
                    onValueChange = { start = it.toLong().coerceIn(0, maxStart) },
                    onValueChangeFinished = { preview(false) },
                    valueRange = 0f..maxStart.toFloat(),
                    modifier = Modifier.semantics {
                        contentDescription = "Start time"
                        stateDescription = timestamp(start)
                    },
                )
            }
            TrimValue("Clip length", durationLabel(length))
            if (max > min) {
                Slider(
                    value = length.toFloat(), enabled = !busy,
                    onValueChange = {
                        length = it.toLong().coerceIn(min, max)
                        start = start.coerceAtMost(video.durationMs - length)
                    },
                    onValueChangeFinished = { preview(false) },
                    valueRange = min.toFloat()..max.toFloat(),
                    modifier = Modifier.semantics {
                        contentDescription = "Clip length"
                        stateDescription = durationLabel(length)
                    },
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = pagePadding).padding(top = 8.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            FilledTonalButton(
                onClick = { preview(true) }, enabled = !busy,
                modifier = Modifier.weight(1f).heightIn(min = 52.dp),
            ) {
                Icon(Icons.Default.PlayArrow, null, Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Preview trim")
            }
            Button(
                onClick = { onSave(title.trim().ifEmpty { video.title }, start, length) },
                enabled = !busy,
                modifier = Modifier.weight(1f).heightIn(min = 52.dp),
            ) { Text(if (busy) "Saving…" else "Save clip") }
        }
    }
}

@Composable
private fun TrimValue(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        Text(value, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun VideoPreview(
    item: MediaItem,
    modifier: Modifier,
    autoPlay: Boolean,
    restart: Int,
    onFirstFrame: () -> Unit,
    onFailure: () -> Unit,
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val reportFrame by rememberUpdatedState(onFirstFrame)
    val reportFailure by rememberUpdatedState(onFailure)
    val player = remember(context) { ExoPlayer.Builder(context).build().apply {
        volume = 0f
        trackSelectionParameters = trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build()
    } }
    DisposableEffect(player, owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                player.playWhenReady = false
                player.stop()
            }
            if (event == Lifecycle.Event.ON_START && player.playbackState == Player.STATE_IDLE &&
                player.mediaItemCount > 0) {
                player.prepare()
            }
        }
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                reportFrame()
            }

            override fun onPlayerError(error: PlaybackException) {
                reportError(error)
                reportFailure()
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
    LaunchedEffect(item, restart, autoPlay) {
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

private fun clipDescription(clip: WallClip): String =
    durationLabel(clip.durationMs) + if (clip.loops) " loop" else " · plays once"

private fun durationLabel(ms: Long): String = String.format(Locale.getDefault(), "%.1f s", ms / 1000.0)

private fun timestamp(ms: Long): String =
    String.format(Locale.getDefault(), "%d:%04.1f", ms / 60_000, ms % 60_000 / 1000.0)
