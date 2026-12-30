package com.kaveenthsara.zenoplayer

import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.RelativeLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import java.util.Locale

class PlayerActivity : AppCompatActivity() {

    private lateinit var playerRoot: FrameLayout
    private lateinit var playerView: PlayerView
    private lateinit var controlsOverlay: RelativeLayout
    private lateinit var tvCenterFeedback: TextView
    private lateinit var btnUnlockFloating: ImageButton

    private lateinit var btnBack: ImageButton
    private lateinit var tvTitle: TextView
    private lateinit var btnAudio: ImageButton
    private lateinit var btnSubtitle: ImageButton
    private lateinit var btnHw: Button
    private lateinit var btnSw: Button

    private var btnEqualizer: ImageButton? = null
    private lateinit var btnSpeed: Button
    private lateinit var btnCrop: ImageButton
    private lateinit var btnRotate: ImageButton
    private lateinit var btnPrev: ImageButton
    private var btnSkipForward: ImageButton? = null

    private lateinit var tvCurrentTime: TextView
    private lateinit var seekBar: SeekBar
    private lateinit var tvTotalTime: TextView

    private lateinit var btnLock: ImageButton
    private lateinit var btnRepeat: ImageButton
    private lateinit var btnPlayPause: ImageButton
    private lateinit var btnNext: ImageButton
    private lateinit var btnZoom: ImageButton
    private lateinit var btnFullScale: ImageButton
    private lateinit var btnFullscreenResize: ImageButton

    private var exoPlayer: ExoPlayer? = null
    private var useHardwareDecoder = true
    private var externalSubtitleUri: Uri? = null

    private var playlistUris: List<Uri> = emptyList()
    private var currentIndex: Int = 0

    private var isLocked = false
    private var controlsVisible = true
    private var isSeeking = false
    private var speedIndex = 0
    private val speeds = floatArrayOf(1.0f, 1.25f, 1.5f, 2.0f, 0.75f)

    private var currentScale = 1.0f
    private val minScale = 0.6f
    private val maxScale = 3.0f
    private var resizeModeIndex = 0

    private val hideControlsHandler = Handler(Looper.getMainLooper())
    private val hideControlsRunnable = Runnable { setControlsVisible(false) }

    private val progressHandler = Handler(Looper.getMainLooper())
    private val progressRunnable = object : Runnable {
        override fun run() {
            updateProgress()
            progressHandler.postDelayed(this, 500L)
        }
    }

    private val feedbackHandler = Handler(Looper.getMainLooper())
    private val hideFeedbackRunnable = Runnable { tvCenterFeedback.visibility = View.GONE }

    private val unlockBtnHandler = Handler(Looper.getMainLooper())
    private val hideUnlockBtnRunnable = Runnable { btnUnlockFloating.visibility = View.GONE }

    private lateinit var gestureDetector: GestureDetector
    private lateinit var scaleGestureDetector: ScaleGestureDetector

    private val subtitlePickerLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            uri ?: return@registerForActivityResult
            try {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
            }
            externalSubtitleUri = uri
            val player = exoPlayer ?: return@registerForActivityResult
            val pos = player.currentPosition
            val shouldPlay = player.playWhenReady
            val currentUri = playlistUris.getOrNull(currentIndex) ?: intent?.data ?: return@registerForActivityResult
            player.setMediaItem(buildMediaItem(currentUri, uri), pos)
            player.prepare()
            player.playWhenReady = shouldPlay
            showCenterFeedback("Subtitle Loaded")
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_player)

        loadPlaylistFromIntent()
        bindViews()
        hideSystemBars()
        buildPlayer(startPositionMs = 0L, playWhenReady = true)
        setDecoderBadge(isHw = true)
        setupButtons()
        setupPlayerGestures()
        setControlsVisible(true)
    }

    private fun loadPlaylistFromIntent() {
        val extrasList = intent?.getStringArrayListExtra("playlist_uris")
            ?.mapNotNull { runCatching { Uri.parse(it) }.getOrNull() }
            .orEmpty()

        val primaryUri = intent?.data ?: intent?.getStringExtra("video_uri")?.let(Uri::parse)
        playlistUris = when {
            extrasList.isNotEmpty() -> extrasList
            primaryUri != null -> listOf(primaryUri)
            else -> emptyList()
        }
        val extraIdx = intent?.getIntExtra("video_index", 0) ?: 0
        currentIndex = if (playlistUris.isEmpty()) 0 else extraIdx.coerceIn(0, playlistUris.lastIndex)
    }

    private fun bindViews() {
        playerRoot = findViewById(R.id.playerRoot)
        playerView = findViewById(R.id.playerView)
        controlsOverlay = findViewById(R.id.controlsOverlay)
        tvCenterFeedback = findViewById(R.id.tvCenterFeedback)
        btnUnlockFloating = findViewById(R.id.btnUnlockFloating)

        btnBack = findViewById(R.id.btnBack)
        tvTitle = findViewById(R.id.tvTitle)
        btnAudio = findViewById(R.id.btnAudio)
        btnSubtitle = findViewById(R.id.btnSubtitle)
        btnHw = findViewById(R.id.btnHw)
        btnSw = findViewById(R.id.btnSw)

        btnEqualizer = findViewById(R.id.btnEqualizer)
        btnEqualizer?.visibility = View.GONE

        btnSpeed = findViewById(R.id.btnSpeed)
        btnCrop = findViewById(R.id.btnCrop)
        btnRotate = findViewById(R.id.btnRotate)
        btnPrev = findViewById(R.id.btnPrev)
        btnSkipForward = findViewById(R.id.btnSkipForward)
        btnSkipForward?.visibility = View.GONE

        tvCurrentTime = findViewById(R.id.tvCurrentTime)
        seekBar = findViewById(R.id.seekBar)
        tvTotalTime = findViewById(R.id.tvTotalTime)

        btnLock = findViewById(R.id.btnLock)
        btnRepeat = findViewById(R.id.btnRepeat)
        btnPlayPause = findViewById(R.id.btnPlayPause)
        btnNext = findViewById(R.id.btnNext)
        btnZoom = findViewById(R.id.btnZoom)
        btnFullScale = findViewById(R.id.btnFullScale)
        btnFullscreenResize = findViewById(R.id.btnFullscreenResize)
    }

    private fun buildMediaItem(uri: Uri, subtitleUri: Uri?): MediaItem {
        val builder = MediaItem.Builder().setUri(uri)
        if (subtitleUri != null) {
            val mimeType = when {
                subtitleUri.toString().endsWith(".vtt", true) -> MimeTypes.TEXT_VTT
                subtitleUri.toString().endsWith(".ass", true) ||
                    subtitleUri.toString().endsWith(".ssa", true) -> MimeTypes.TEXT_SSA
                else -> MimeTypes.APPLICATION_SUBRIP
            }
            val subConfig = MediaItem.SubtitleConfiguration.Builder(subtitleUri)
                .setMimeType(mimeType)
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                .build()
            builder.setSubtitleConfigurations(listOf(subConfig))
        }
        return builder.build()
    }

    private fun buildPlayer(startPositionMs: Long, playWhenReady: Boolean) {
        progressHandler.removeCallbacks(progressRunnable)
        exoPlayer?.release()

        val extensionMode = if (useHardwareDecoder) {
            DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF
        } else {
            DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
        }

        val renderersFactory = DefaultRenderersFactory(this)
            .setExtensionRendererMode(extensionMode)
            .setEnableDecoderFallback(true)

        val player = ExoPlayer.Builder(this)
            .setRenderersFactory(renderersFactory)
            .build()
            .also { exoPlayer = it }

        playerView.player = player
        player.repeatMode = if (btnRepeat.isSelected) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        player.playbackParameters = PlaybackParameters(speeds[speedIndex])

        val activeUri = playlistUris.getOrNull(currentIndex)
        tvTitle.text = intent?.getStringExtra("video_title")
            ?: activeUri?.lastPathSegment
            ?: "Zeno Player"

        if (activeUri != null) {
            player.setMediaItem(buildMediaItem(activeUri, externalSubtitleUri), startPositionMs)
            player.prepare()
            player.playWhenReady = playWhenReady
        }

        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                btnPlayPause.setImageResource(
                    if (isPlaying) android.R.drawable.ic_media_pause
                    else android.R.drawable.ic_media_play
                )
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    val duration = player.duration.coerceAtLeast(0L)
                    seekBar.max = duration.toInt()
                    tvTotalTime.text = formatTime(duration)
                } else if (playbackState == Player.STATE_ENDED) {
                    btnPlayPause.setImageResource(android.R.drawable.ic_media_play)
                    if (player.repeatMode != Player.REPEAT_MODE_ONE) {
                        setControlsVisible(true)
                    }
                }
            }
        })

        progressHandler.post(progressRunnable)
    }

    private fun setupButtons() {
        btnBack.setOnClickListener { finish() }

        btnHw.setOnClickListener {
            val player = exoPlayer ?: return@setOnClickListener
            useHardwareDecoder = true
            setDecoderBadge(isHw = true)
            buildPlayer(player.currentPosition, player.playWhenReady)
            showCenterFeedback("HW Decoder")
            scheduleHideControls()
        }

        btnSw.setOnClickListener {
            val player = exoPlayer ?: return@setOnClickListener
            useHardwareDecoder = false
            setDecoderBadge(isHw = false)
            buildPlayer(player.currentPosition, player.playWhenReady)
            showCenterFeedback("SW Decoder")
            scheduleHideControls()
        }

        btnAudio.setOnClickListener {
            val player = exoPlayer ?: return@setOnClickListener
            val audioGroups = player.currentTracks.groups.filter {
                it.type == C.TRACK_TYPE_AUDIO && it.isSupported
            }
            val labels = mutableListOf(
                if (player.volume == 0f) "Unmute Audio" else "Mute Audio"
            )
            val actions = mutableListOf<() -> Unit>({
                val mute = player.volume > 0f
                player.volume = if (mute) 0f else 1f
                showCenterFeedback(if (mute) "Muted" else "Audio On")
            })

            audioGroups.forEachIndexed { gIdx, group ->
                for (tIdx in 0 until group.length) {
                    if (!group.isTrackSupported(tIdx)) continue
                    val fmt = group.getTrackFormat(tIdx)
                    val lang = fmt.language ?: "Track ${gIdx + 1}"
                    val label = fmt.label?.let { "$it ($lang)" } ?: "Audio ($lang)"
                    labels.add(label)
                    actions.add {
                        player.volume = 1f
                        player.trackSelectionParameters = player.trackSelectionParameters
                            .buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, tIdx))
                            .build()
                        showCenterFeedback(label)
                    }
                }
            }

            AlertDialog.Builder(this)
                .setTitle("Audio")
                .setItems(labels.toTypedArray()) { _, which -> actions[which].invoke() }
                .show()
            scheduleHideControls()
        }

        btnSubtitle.setOnClickListener {
            val player = exoPlayer ?: return@setOnClickListener
            val textGroups = player.currentTracks.groups.filter {
                it.type == C.TRACK_TYPE_TEXT && it.isSupported
            }
            val labels = mutableListOf(
                "Off (Disable Subtitles)",
                "Load External Subtitle (.srt/.vtt)"
            )
            val actions = mutableListOf<() -> Unit>(
                {
                    player.trackSelectionParameters = player.trackSelectionParameters
                        .buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                        .build()
                    showCenterFeedback("Subtitles Off")
                },
                {
                    subtitlePickerLauncher.launch(arrayOf("*/*"))
                }
            )

            textGroups.forEachIndexed { gIdx, group ->
                for (tIdx in 0 until group.length) {
                    if (!group.isTrackSupported(tIdx)) continue
                    val fmt = group.getTrackFormat(tIdx)
                    val lang = fmt.language ?: "Track ${gIdx + 1}"
                    val label = fmt.label?.let { "$it ($lang)" } ?: "Subtitle ($lang)"
                    labels.add(label)
                    actions.add {
                        player.trackSelectionParameters = player.trackSelectionParameters
                            .buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, tIdx))
                            .build()
                        showCenterFeedback(label)
                    }
                }
            }

            AlertDialog.Builder(this)
                .setTitle("Subtitles")
                .setItems(labels.toTypedArray()) { _, which -> actions[which].invoke() }
                .show()
            scheduleHideControls()
        }

        btnSpeed.setOnClickListener {
            speedIndex = (speedIndex + 1) % speeds.size
            val speed = speeds[speedIndex]
            exoPlayer?.playbackParameters = PlaybackParameters(speed)
            btnSpeed.text = "${speed.toString().removeSuffix(".0")}X"
            showCenterFeedback("${speed}X")
            scheduleHideControls()
        }

        btnCrop.setOnClickListener {
            resetPinchZoom()
            resizeModeIndex = (resizeModeIndex + 1) % 3
            playerView.resizeMode = when (resizeModeIndex) {
                0 -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                1 -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                else -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            }
            showCenterFeedback("Aspect Updated")
            scheduleHideControls()
        }

        btnRotate.setOnClickListener {
            requestedOrientation = if (requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE) {
                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            } else {
                ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            }
            scheduleHideControls()
        }

        btnPrev.setOnClickListener {
            val player = exoPlayer ?: return@setOnClickListener
            if (playlistUris.size > 1 && player.currentPosition < 3_000L) {
                currentIndex = if (currentIndex - 1 < 0) playlistUris.lastIndex else currentIndex - 1
                externalSubtitleUri = null
                buildPlayer(0L, true)
                showCenterFeedback("Previous Video")
            } else {
                player.seekTo((player.currentPosition - 10_000L).coerceAtLeast(0L))
                showCenterFeedback("-10s")
            }
            scheduleHideControls()
        }

        btnNext.setOnClickListener {
            if (playlistUris.size > 1) {
                currentIndex = (currentIndex + 1) % playlistUris.size
                externalSubtitleUri = null
                buildPlayer(0L, true)
                showCenterFeedback("Next Video")
            } else {
                val player = exoPlayer ?: return@setOnClickListener
                val duration = player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
                player.seekTo((player.currentPosition + 10_000L).coerceAtMost(duration))
                showCenterFeedback("+10s")
            }
            scheduleHideControls()
        }

        btnPlayPause.setOnClickListener {
            val player = exoPlayer ?: return@setOnClickListener
            if (player.isPlaying) {
                player.pause()
            } else {
                if (player.playbackState == Player.STATE_ENDED) {
                    player.seekTo(0L)
                }
                player.playWhenReady = true
                player.play()
            }
            scheduleHideControls()
        }

        btnRepeat.setOnClickListener {
            val player = exoPlayer ?: return@setOnClickListener
            val nextRepeat = player.repeatMode != Player.REPEAT_MODE_ONE
            btnRepeat.isSelected = nextRepeat
            player.repeatMode = if (nextRepeat) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            showCenterFeedback(if (nextRepeat) "Repeat One" else "Repeat Off")
            scheduleHideControls()
        }

        btnLock.setOnClickListener {
            setLockedState(true)
        }

        btnUnlockFloating.setOnClickListener {
            setLockedState(false)
        }

        btnZoom.setOnClickListener {
            currentScale = if (currentScale > 1.05f || currentScale < 0.95f) 1.0f else 1.5f
            applySurfaceScale(currentScale)
            showCenterFeedback("Zoom ${(currentScale * 100).toInt()}%")
            scheduleHideControls()
        }

        btnFullScale.setOnClickListener {
            resetPinchZoom()
            resizeModeIndex = 2
            playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            showCenterFeedback("Full Scale")
            scheduleHideControls()
        }

        btnFullscreenResize.setOnClickListener {
            resetPinchZoom()
            resizeModeIndex = 0
            playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            hideSystemBars()
            showCenterFeedback("Fit Screen")
            scheduleHideControls()
        }

        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) tvCurrentTime.text = formatTime(progress.toLong())
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {
                isSeeking = true
                hideControlsHandler.removeCallbacks(hideControlsRunnable)
            }

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                isSeeking = false
                exoPlayer?.seekTo((seekBar?.progress ?: 0).toLong())
                scheduleHideControls()
            }
        })
    }

    private fun setLockedState(locked: Boolean) {
        isLocked = locked
        if (locked) {
            setControlsVisible(false)
            showUnlockButtonTemporary()
            showCenterFeedback("Locked")
        } else {
            unlockBtnHandler.removeCallbacks(hideUnlockBtnRunnable)
            btnUnlockFloating.visibility = View.GONE
            setControlsVisible(true)
            showCenterFeedback("Unlocked")
        }
    }

    private fun showUnlockButtonTemporary() {
        btnUnlockFloating.visibility = View.VISIBLE
        unlockBtnHandler.removeCallbacks(hideUnlockBtnRunnable)
        unlockBtnHandler.postDelayed(hideUnlockBtnRunnable, 4000L)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupPlayerGestures() {
        scaleGestureDetector = ScaleGestureDetector(
            this,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    if (isLocked) return false
                    currentScale = (currentScale * detector.scaleFactor).coerceIn(minScale, maxScale)
                    applySurfaceScale(currentScale)
                    showCenterFeedback("Zoom ${(currentScale * 100).toInt()}%")
                    return true
                }
            }
        )

        gestureDetector = GestureDetector(
            this,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                    if (isLocked) {
                        showUnlockButtonTemporary()
                        showCenterFeedback("Locked")
                        return true
                    }
                    toggleControls()
                    return true
                }

                override fun onDoubleTap(e: MotionEvent): Boolean {
                    if (isLocked) {
                        showUnlockButtonTemporary()
                        return true
                    }
                    val player = exoPlayer ?: return true
                    val width = playerRoot.width.takeIf { it > 0 } ?: 1
                    val seekDeltaMs = 10_000L

                    when {
                        e.x < width * 0.35f -> {
                            player.seekTo((player.currentPosition - seekDeltaMs).coerceAtLeast(0L))
                            showCenterFeedback("-10s")
                        }
                        e.x > width * 0.65f -> {
                            val duration = player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
                            player.seekTo((player.currentPosition + seekDeltaMs).coerceAtMost(duration))
                            showCenterFeedback("+10s")
                        }
                        else -> {
                            val isZoomedOrShrunk = currentScale > 1.05f || currentScale < 0.95f
                            if (isZoomedOrShrunk || playerView.resizeMode != AspectRatioFrameLayout.RESIZE_MODE_FIT) {
                                resetPinchZoom()
                                resizeModeIndex = 0
                                playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                showCenterFeedback("Reset 100%")
                            } else if (player.playbackState == Player.STATE_ENDED) {
                                player.seekTo(0L)
                                player.playWhenReady = true
                                player.play()
                            } else if (player.isPlaying) {
                                player.pause()
                            } else {
                                player.play()
                            }
                        }
                    }
                    scheduleHideControls()
                    return true
                }
            }
        )

        val touchListener = View.OnTouchListener { _, event ->
            scaleGestureDetector.onTouchEvent(event)
            gestureDetector.onTouchEvent(event)
            true
        }

        playerRoot.setOnTouchListener(touchListener)

        controlsOverlay.setOnTouchListener { _, event ->
            if (isHitInteractiveChild(controlsOverlay, event.x, event.y)) {
                return@setOnTouchListener false
            }
            scaleGestureDetector.onTouchEvent(event)
            gestureDetector.onTouchEvent(event)
            true
        }
    }

    private fun isHitInteractiveChild(root: View, x: Float, y: Float): Boolean {
        if (root.visibility != View.VISIBLE) return false
        if (root is Button || root is ImageButton || root is SeekBar) {
            val rootLoc = IntArray(2)
            val childLoc = IntArray(2)
            controlsOverlay.getLocationOnScreen(rootLoc)
            root.getLocationOnScreen(childLoc)
            val touchX = x + rootLoc[0]
            val touchY = y + rootLoc[1]
            return touchX >= childLoc[0] && touchX <= childLoc[0] + root.width &&
                touchY >= childLoc[1] && touchY <= childLoc[1] + root.height
        }
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                if (isHitInteractiveChild(root.getChildAt(i), x, y)) return true
            }
        }
        return false
    }

    private fun applySurfaceScale(scale: Float) {
        val target: View = playerView.videoSurfaceView ?: playerView
        target.scaleX = scale
        target.scaleY = scale
    }

    private fun resetPinchZoom() {
        currentScale = 1.0f
        applySurfaceScale(1.0f)
    }

    private fun setDecoderBadge(isHw: Boolean) {
        val activeBg = ColorStateList.valueOf(Color.parseColor("#59FFAE"))
        val dimBg = ColorStateList.valueOf(Color.parseColor("#3359FFAE"))

        btnHw.backgroundTintList = if (isHw) activeBg else dimBg
        btnSw.backgroundTintList = if (!isHw) activeBg else dimBg

        btnHw.setTextColor(if (isHw) Color.BLACK else Color.parseColor("#59FFAE"))
        btnSw.setTextColor(if (!isHw) Color.BLACK else Color.parseColor("#59FFAE"))
    }

    private fun toggleControls() {
        setControlsVisible(!controlsVisible)
    }

    private fun setControlsVisible(visible: Boolean) {
        controlsVisible = visible
        controlsOverlay.visibility = if (visible) View.VISIBLE else View.GONE
        hideControlsHandler.removeCallbacks(hideControlsRunnable)
        if (visible && !isLocked) {
            scheduleHideControls()
        }
    }

    private fun scheduleHideControls() {
        hideControlsHandler.removeCallbacks(hideControlsRunnable)
        if (!isLocked) {
            hideControlsHandler.postDelayed(hideControlsRunnable, 4000L)
        }
    }

    private fun showCenterFeedback(message: String) {
        tvCenterFeedback.text = message
        tvCenterFeedback.visibility = View.VISIBLE
        feedbackHandler.removeCallbacks(hideFeedbackRunnable)
        feedbackHandler.postDelayed(hideFeedbackRunnable, 900L)
    }

    private fun updateProgress() {
        val player = exoPlayer ?: return
        if (!isSeeking) {
            val pos = player.currentPosition.coerceAtLeast(0L)
            seekBar.progress = pos.toInt()
            tvCurrentTime.text = formatTime(pos)
        }
    }

    private fun formatTime(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val min = totalSec / 60L
        val sec = totalSec % 60L
        return String.format(Locale.US, "%02d:%02d", min, sec)
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, playerRoot).let { controller ->
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        hideControlsHandler.removeCallbacks(hideControlsRunnable)
        progressHandler.removeCallbacks(progressRunnable)
        feedbackHandler.removeCallbacks(hideFeedbackRunnable)
        unlockBtnHandler.removeCallbacks(hideUnlockBtnRunnable)
        exoPlayer?.release()
        exoPlayer = null
    }
}
