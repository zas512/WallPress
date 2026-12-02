package com.livewalls.app

import android.app.KeyguardManager
import android.app.WallpaperManager
import android.app.wallpaper.WallpaperDescription
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.util.Log
import android.view.Display
import android.view.SurfaceHolder
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

@androidx.annotation.OptIn(UnstableApi::class)
class WakeWallpaperService : WallpaperService() {
    override fun onCreateEngine(): Engine = WakeEngine()

    private inner class WakeEngine : Engine(), DisplayManager.DisplayListener {

        private val main = Handler(Looper.getMainLooper())
        private val library = ClipLibrary(this@WakeWallpaperService)
        private val power = getSystemService(PowerManager::class.java)
        private val keyguard = getSystemService(KeyguardManager::class.java)
        private val displays = getSystemService(DisplayManager::class.java)
        private var displayId = Display.DEFAULT_DISPLAY
        private var holder: SurfaceHolder? = null
        private var player: ExoPlayer? = null
        private var clipForWake: WallClip? = null
        private var playLimit: Int? = 1
        private var completedPlays = 0
        private var animationFinished = false
        private var unlockedThisWake = false
        private var waitingUntilMs = 0L

        private val wakeCheck = Runnable { updatePlayback() }
        private val playbackTimeout = Runnable { finishAnimation() }
        private val screenReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                Log.d(TAG, "${intent.action} interactive=${power.isInteractive}")
                when (intent.action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        waitingUntilMs = 0L
                        resetWake()
                        releasePlayer()
                        return
                    }
                    Intent.ACTION_SCREEN_ON ->
                        waitingUntilMs = SystemClock.elapsedRealtime() + WAKE_SETTLE_MS
                    Intent.ACTION_USER_PRESENT -> if (!isPreview) {
                        unlockedThisWake = true
                        releasePlayer()
                        return
                    }
                    PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> if (power.isPowerSaveMode && !isPreview) {
                        stopRepeating()
                    }
                }
                updatePlayback()
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            updateLockEngineRegistration(wallpaperFlags)
            setOffsetNotificationsEnabled(false)
            displayId = displayContext?.display?.displayId ?: Display.DEFAULT_DISPLAY
            val screenFilter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            }
            registerReceiver(screenReceiver, screenFilter, Context.RECEIVER_EXPORTED)
            displays.registerDisplayListener(
                mainExecutor,
                DisplayManager.EVENT_TYPE_DISPLAY_STATE or DisplayManager.EVENT_TYPE_DISPLAY_CHANGED,
                this,
            )
        }

        override fun onSurfaceCreated(surfaceHolder: SurfaceHolder) {
            super.onSurfaceCreated(surfaceHolder)
            holder = surfaceHolder
            updatePlayback()
        }

        override fun onSurfaceChanged(surfaceHolder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(surfaceHolder, format, width, height)
            updatePlayback()
        }

        override fun onSurfaceDestroyed(surfaceHolder: SurfaceHolder) {
            holder = null
            releasePlayer()
            super.onSurfaceDestroyed(surfaceHolder)
        }

        override fun onVisibilityChanged(visible: Boolean) {
            updateLockEngineRegistration(wallpaperFlags)
            Log.d(TAG, "visible=$visible preview=$isPreview flags=$wallpaperFlags")
            if (!visible) releasePlayer()
            updatePlayback()
        }

        override fun onApplyWallpaper(which: Int): WallpaperDescription? {
            if (which and WallpaperManager.FLAG_LOCK != 0) library.activate(library.preview())
            return super.onApplyWallpaper(which)
        }

        override fun onWallpaperFlagsChanged(which: Int) {
            super.onWallpaperFlagsChanged(which)
            updateLockEngineRegistration(which)
            updatePlayback()
        }

        private fun updateLockEngineRegistration(which: Int) {
            setLockEngineAttached(this, !isPreview && which and WallpaperManager.FLAG_LOCK != 0)
        }

        override fun onDisplayAdded(displayId: Int) = Unit

        override fun onDisplayRemoved(displayId: Int) = Unit

        override fun onDisplayChanged(displayId: Int) {
            if (this.displayId == displayId) updatePlayback()
        }

        private fun updatePlayback() {
            main.removeCallbacks(wakeCheck)
            val displayState = displays.getDisplay(displayId)?.state ?: Display.STATE_UNKNOWN
            val sleeping = !power.isInteractive || displayState == Display.STATE_OFF ||
                displayState == Display.STATE_DOZE || displayState == Display.STATE_DOZE_SUSPEND
            if (sleeping) {
                resetWake()
                releasePlayer()
                waitForWakeSignals()
                return
            }

            val surfaceHolder = holder
            val eligible = isVisible && surfaceHolder?.surface?.isValid == true &&
                (isPreview || displayState == Display.STATE_ON &&
                    wallpaperFlags and WallpaperManager.FLAG_LOCK != 0 &&
                    !unlockedThisWake && keyguard.isKeyguardLocked)
            if (!eligible) {
                if (isPreview && !isVisible) resetWake()
                releasePlayer()
                waitForWakeSignals()
                return
            }

            if (animationFinished || player != null) return
            val current = clipForWake
            if (current == null) {
                waitingUntilMs = 0L
                val selected = if (isPreview) library.preview() else library.active()
                clipForWake = selected
                playLimit = when {
                    !selected.loops || power.isPowerSaveMode -> 1
                    library.limitLoops() -> 2
                    else -> null
                }
                startPlayback(surfaceHolder, selected)
            } else if (current.loops) {
                startPlayback(surfaceHolder, current)
            }
        }

        private fun waitForWakeSignals() {
            if (!unlockedThisWake && clipForWake == null && isVisible &&
                SystemClock.elapsedRealtime() < waitingUntilMs) {
                main.postDelayed(wakeCheck, 50)
            }
        }

        private fun startPlayback(surfaceHolder: SurfaceHolder, clip: WallClip) {
            val startedMs = SystemClock.elapsedRealtime()
            val enginePlayer = ExoPlayer.Builder(this@WakeWallpaperService).build()
            player = enginePlayer
            enginePlayer.volume = 0f
            enginePlayer.trackSelectionParameters = enginePlayer.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build()
            enginePlayer.setVideoScalingMode(C.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING)
            enginePlayer.setVideoSurfaceHolder(surfaceHolder)
            enginePlayer.repeatMode = if (playLimit?.let { completedPlays + 1 < it } != false) {
                Player.REPEAT_MODE_ONE
            } else Player.REPEAT_MODE_OFF
            enginePlayer.addListener(object : Player.Listener {
                private var rendered = false

                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) return
                    completedPlays++
                    if (playLimit == completedPlays + 1) enginePlayer.repeatMode = Player.REPEAT_MODE_OFF
                    Log.d(TAG, "repeating ${clip.id} preview=$isPreview")
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_ENDED) {
                        Log.d(TAG, "ended after ${completedPlays + 1} plays")
                        main.post { if (player === enginePlayer) finishAnimation() }
                    }
                }

                override fun onRenderedFirstFrame() {
                    if (!rendered) {
                        rendered = true
                        Log.d(TAG, "first frame after " +
                            (SystemClock.elapsedRealtime() - startedMs) + " ms")
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    Log.e(TAG, "Wallpaper video playback failed", error)
                    main.post { if (player === enginePlayer) finishAnimation() }
                }
            })
            playLimit?.let { scheduleTimeout(clip.durationMs * (it - completedPlays)) }
            enginePlayer.setMediaItem(MediaItem.fromUri(clip.video(this@WakeWallpaperService)))
            enginePlayer.prepare()
            Log.d(TAG, "play ${clip.id} preview=$isPreview flags=$wallpaperFlags limit=$playLimit")
            enginePlayer.play()
        }

        private fun stopRepeating() {
            val clip = clipForWake ?: return
            playLimit = completedPlays + 1
            player?.let {
                it.repeatMode = Player.REPEAT_MODE_OFF
                scheduleTimeout(clip.durationMs)
            }
        }

        private fun scheduleTimeout(durationMs: Long) {
            main.removeCallbacks(playbackTimeout)
            main.postDelayed(playbackTimeout, durationMs + STARTUP_ALLOWANCE_MS)
        }

        private fun resetWake() {
            clipForWake = null
            completedPlays = 0
            animationFinished = false
            unlockedThisWake = false
        }

        private fun finishAnimation() {
            animationFinished = true
            releasePlayer()
        }

        private fun releasePlayer() {
            main.removeCallbacks(wakeCheck)
            main.removeCallbacks(playbackTimeout)
            val activePlayer = player
            player = null
            activePlayer?.release()
            if (activePlayer != null) Log.d(TAG, "decoder released preview=$isPreview")
        }

        override fun onDestroy() {
            setLockEngineAttached(this, false)
            unregisterReceiver(screenReceiver)
            displays.unregisterDisplayListener(this)
            releasePlayer()
            super.onDestroy()
        }
    }

    companion object {
        // WallpaperManager reports the saved component even when its engine is disconnected.
        private val lockEngines = mutableSetOf<Engine>()
        private val attached = MutableStateFlow(false)
        internal val lockEngineAttached = attached.asStateFlow()

        private fun setLockEngineAttached(engine: Engine, connected: Boolean) {
            if (connected) lockEngines.add(engine) else lockEngines.remove(engine)
            attached.value = lockEngines.isNotEmpty()
        }

        private const val TAG = "LiveWallsWake"
        private const val STARTUP_ALLOWANCE_MS = 2_000L
        private const val WAKE_SETTLE_MS = 650L
    }
}
