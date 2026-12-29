package com.example.myvideoplayer

import android.app.Activity
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.ImageButton
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot

class PlayerActivity : AppCompatActivity() {

    private data class SubtitleCue(
        val startMs: Long,
        val endMs: Long,
        val text: String
    )

    private var playerRoot: View? = null
    private lateinit var playerView: PlayerView
    private lateinit var tvSubtitleOverlay: TextView
    private lateinit var emptyVideoPrompt: View
    private var btnOpenVideo: ImageButton? = null
    private lateinit var gestureOverlay: View
    private lateinit var tvCenterFeedback: TextView
    private lateinit var controlsOverlay: View
    private var controlsTopGroup: View? = null
    private var controlsBottomGroup: View? = null
    private var btnUnlock: ImageButton? = null

    private var btnBack: ImageButton? = null
    private lateinit var tvVideoTitle: TextView
    private var btnAudioTrack: ImageButton? = null
    private var btnSubtitle: ImageButton? = null
    private var btnMoreOptions: ImageButton? = null
    private var btnDecoder: TextView? = null
    private var btnDecoderBadge: TextView? = null

    private var btnEqualizer: ImageButton? = null
    private var btnSpeed: TextView? = null
    private var btnAspectRatio: ImageButton? = null
    private var btnRotate: ImageButton? = null
    private var btnNextTop: ImageButton? = null
    private var btnQuickSkip: ImageButton? = null

    private lateinit var tvCurrentTime: TextView
    private lateinit var seekBar: SeekBar
    private lateinit var tvTotalTime: TextView

    private var btnLock: ImageButton? = null
    private var btnRewind: ImageButton? = null
    private var btnPrev: ImageButton? = null
    private var btnPlayPause: ImageButton? = null
    private var btnNext: ImageButton? = null
    private var btnForward: ImageButton? = null
    private var btnRepeat: ImageButton? = null
    private var btnZoom: ImageButton? = null
    private var btnFullScale: ImageButton? = null
    private var btnFullscreenResize: ImageButton? = null

    private var player: ExoPlayer? = null
    private lateinit var audioManager: AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var isSeeking = false
    private var isControlsLocked = false
    private var areControlsVisible = true
    private var hasPlayedEnterAnimation = false

    private var playlistUris: List<Uri> = emptyList()
    private var currentIndex: Int = -1

    private var speedIndex = 2
    private val speeds = floatArrayOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

    private var resizeModeIndex = 0
    private val resizeModes = intArrayOf(
        AspectRatioFrameLayout.RESIZE_MODE_FIT,
        AspectRatioFrameLayout.RESIZE_MODE_FILL,
        AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
        AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH,
        AspectRatioFrameLayout.RESIZE_MODE_FIXED_HEIGHT
    )
    private val resizeModeNames = arrayOf("Fit", "Fill", "Zoom to Fill", "Fixed W", "Fixed H")

    private var currentZoomScale = 1.0f
    private val minZoomScale = 0.75f
    private val maxZoomScale = 2.5f

    private var subtitleCues: List<SubtitleCue> = emptyList()
    private var subtitlesEnabled = true

    private var isSwipeDragging = false
    private var swipeSide: Int = 0
    private var swipeStartY = 0f
    private var startBrightness = 0.5f
    private var startVolume = 0

    private var isPinching = false
    private var twoFingerStartSpan = 0f
    private var twoFingerStartScale = 1.0f

    private val pickVideoLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            playlistUris = listOf(uri)
            currentIndex = 0
            playAtIndex(0)
        }
    }

    private val pickSubtitleLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
            }
            loadSubtitleFromUri(uri)
        }
    }

    private val progressRunnable = object : Runnable {
        override fun run() {
            updateProgress()
            updateSubtitleOverlay()
            mainHandler.postDelayed(this, 250L)
        }
    }

    private val hideControlsRunnable = Runnable {
        if (!isControlsLocked && player?.isPlaying == true) {
            setControlsVisible(false)
        }
    }

    private val hideFeedbackRunnable = Runnable {
        tvCenterFeedback.animate().cancel()
        tvCenterFeedback.animate()
            .alpha(0f)
            .setDuration(140L)
            .withEndAction {
                tvCenterFeedback.visibility = View.GONE
                tvCenterFeedback.alpha = 1f
            }
            .start()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyOpenTransition()
        enableFullScreenImmersion()
        setContentView(R.layout.activity_player)

        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        startBrightness = getCurrentBrightness()

        bindViews()
        setupButtonAnimations()
        setupListeners()
        initPlayer()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (isControlsLocked) {
                    showCenterFeedback("Locked")
                } else {
                    finishWithTransition()
                }
            }
        })

        val initialUri = intent?.data
        if (initialUri != null) {
            buildFolderPlaylist(initialUri)
            if (currentIndex >= 0 && playlistUris.isNotEmpty()) {
                playAtIndex(currentIndex)
            } else {
                playlistUris = listOf(initialUri)
                currentIndex = 0
                playAtIndex(0)
            }
        } else {
            showEmptyPrompt(true)
            animatePlayerEnterOnce()
        }
    }

    private fun applyOpenTransition() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                overrideActivityTransition(
                    Activity.OVERRIDE_TRANSITION_OPEN,
                    android.R.anim.fade_in,
                    android.R.anim.fade_out
                )
            } else {
                @Suppress("DEPRECATION")
                overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
            }
        } catch (_: Exception) {
        }
    }

    private fun finishWithTransition() {
        playerRoot?.animate()?.cancel()
        playerRoot?.animate()
            ?.alpha(0f)
            ?.setDuration(140L)
            ?.setInterpolator(AccelerateDecelerateInterpolator())
            ?.withEndAction {
                finish()
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        overrideActivityTransition(
                            Activity.OVERRIDE_TRANSITION_CLOSE,
                            android.R.anim.fade_in,
                            android.R.anim.fade_out
                        )
                    } else {
                        @Suppress("DEPRECATION")
                        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
                    }
                } catch (_: Exception) {
                }
            }
            ?.start() ?: finish()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            enableFullScreenImmersion()
        }
    }

    private fun enableFullScreenImmersion() {
        try {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val lp = window.attributes
                lp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                window.attributes = lp
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                window.setDecorFitsSystemWindows(false)
                window.insetsController?.let { controller ->
                    controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                    controller.systemBarsBehavior =
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
            } else {
                @Suppress("DEPRECATION")
                window.decorView.systemUiVisibility = (
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        or View.SYSTEM_UI_FLAG_FULLSCREEN
                    )
            }
        } catch (_: Exception) {
        }
    }

    private fun applyVideoZoomScale(scale: Float, showToastLabel: Boolean = true) {
        val clamped = scale.coerceIn(minZoomScale, maxZoomScale)
        currentZoomScale = clamped
        val targetView: View = playerView.videoSurfaceView ?: playerView
        targetView.scaleX = clamped
        targetView.scaleY = clamped
        if (showToastLabel) {
            val pct = (clamped * 100f).toInt()
            showCenterFeedback("Zoom $pct%")
        }
    }

    private fun resetZoomToFit() {
        currentZoomScale = 1.0f
        resizeModeIndex = 0
        playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
        val targetView: View = playerView.videoSurfaceView ?: playerView
        targetView.scaleX = 1.0f
        targetView.scaleY = 1.0f
    }

    private fun <T : View> findViewByName(name: String): T? {
        val id = resources.getIdentifier(name, "id", packageName)
        if (id == 0) return null
        @Suppress("UNCHECKED_CAST")
        return findViewById<View>(id) as? T
    }

    private fun bindViews() {
        playerRoot = findViewByName<View>("playerRoot")
        playerView = findViewByName<PlayerView>("playerView") ?: PlayerView(this)
        tvSubtitleOverlay = findViewByName<TextView>("tvSubtitleOverlay") ?: TextView(this)
        emptyVideoPrompt = findViewByName<View>("emptyVideoPrompt") ?: View(this)
        btnOpenVideo = findViewByName<ImageButton>("btnOpenVideo")
        gestureOverlay = findViewByName<View>("gestureOverlay") ?: View(this)
        tvCenterFeedback = findViewByName<TextView>("tvCenterFeedback") ?: TextView(this)
        controlsOverlay = findViewByName<View>("controlsOverlay") ?: View(this)
        controlsTopGroup = findViewByName<View>("controlsTopGroup")
        controlsBottomGroup = findViewByName<View>("controlsBottomGroup")
        btnUnlock = findViewByName<ImageButton>("btnUnlock")

        btnBack = findViewByName<ImageButton>("btnBack")
        tvVideoTitle = findViewByName<TextView>("tvVideoTitle") ?: TextView(this)
        tvVideoTitle.isSelected = true
        btnAudioTrack = findViewByName<ImageButton>("btnAudioTrack")
        btnSubtitle = findViewByName<ImageButton>("btnSubtitle")
        btnMoreOptions = findViewByName<ImageButton>("btnMoreOptions")
        btnDecoder = findViewByName<TextView>("btnDecoder")
        btnDecoderBadge = findViewByName<TextView>("btnDecoderBadge")

        btnEqualizer = findViewByName<ImageButton>("btnEqualizer")
        btnSpeed = findViewByName<TextView>("btnSpeed")
        btnAspectRatio = findViewByName<ImageButton>("btnAspectRatio")
        btnRotate = findViewByName<ImageButton>("btnRotate")
        btnNextTop = findViewByName<ImageButton>("btnNextTop")
        btnQuickSkip = findViewByName<ImageButton>("btnQuickSkip")

        tvCurrentTime = findViewByName<TextView>("tvCurrentTime") ?: TextView(this)
        seekBar = findViewByName<SeekBar>("seekBar") ?: SeekBar(this)
        tvTotalTime = findViewByName<TextView>("tvTotalTime") ?: TextView(this)

        btnLock = findViewByName<ImageButton>("btnLock")
        btnRewind = findViewByName<ImageButton>("btnRewind")
        btnPrev = findViewByName<ImageButton>("btnPrev")
        btnPlayPause = findViewByName<ImageButton>("btnPlayPause")
        btnNext = findViewByName<ImageButton>("btnNext")
        btnForward = findViewByName<ImageButton>("btnForward")
        btnRepeat = findViewByName<ImageButton>("btnRepeat")
        btnZoom = findViewByName<ImageButton>("btnZoom")
        btnFullScale = findViewByName<ImageButton>("btnFullScale")
        btnFullscreenResize = findViewByName<ImageButton>("btnFullscreenResize")
    }

    private fun setupButtonAnimations() {
        val views = listOfNotNull(
            btnOpenVideo,
            btnUnlock,
            btnBack,
            btnAudioTrack,
            btnSubtitle,
            btnMoreOptions,
            btnDecoder,
            btnDecoderBadge,
            btnEqualizer,
            btnSpeed,
            btnAspectRatio,
            btnRotate,
            btnNextTop,
            btnQuickSkip,
            btnLock,
            btnRewind,
            btnPrev,
            btnPlayPause,
            btnNext,
            btnForward,
            btnRepeat,
            btnZoom,
            btnFullScale,
            btnFullscreenResize
        )
        attachPressBounce(*views.toTypedArray())
    }

    private fun attachPressBounce(vararg views: View) {
        val interpolator = AccelerateDecelerateInterpolator()
        for (v in views) {
            v.setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        view.animate().cancel()
                        view.animate()
                            .alpha(0.75f)
                            .scaleX(0.96f)
                            .scaleY(0.96f)
                            .setDuration(75L)
                            .setInterpolator(interpolator)
                            .start()
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        view.animate().cancel()
                        view.animate()
                            .alpha(1f)
                            .scaleX(1f)
                            .scaleY(1f)
                            .setDuration(130L)
                            .setInterpolator(interpolator)
                            .start()
                    }
                }
                false
            }
        }
    }

    private fun animatePlayerEnterOnce() {
        if (hasPlayedEnterAnimation) return
        hasPlayedEnterAnimation = true

        playerRoot?.let { root ->
            root.alpha = 0f
            root.animate()
                .alpha(1f)
                .setDuration(220L)
                .setInterpolator(AccelerateDecelerateInterpolator())
                .start()
        }
    }

    private fun animateVideoSwitch(direction: Int) {
        val targetView: View = playerView.videoSurfaceView ?: playerView
        val offset = if (direction >= 0) 60f else -60f
        targetView.animate().cancel()
        targetView.translationX = offset
        targetView.alpha = 0.4f
        targetView.animate()
            .translationX(0f)
            .alpha(1f)
            .setDuration(200L)
            .setInterpolator(AccelerateDecelerateInterpolator())
            .start()
    }

    private fun animateControlsVisibility(show: Boolean) {
        controlsOverlay.animate().cancel()
        controlsTopGroup?.animate()?.cancel()
        controlsBottomGroup?.animate()?.cancel()

        val interpolator = AccelerateDecelerateInterpolator()
        if (show) {
            controlsOverlay.visibility = View.VISIBLE
            controlsOverlay.alpha = 0f
            controlsTopGroup?.translationY = -10f
            controlsBottomGroup?.translationY = 10f

            controlsOverlay.animate().alpha(1f).setDuration(150L).setInterpolator(interpolator).start()
            controlsTopGroup?.animate()?.translationY(0f)?.setDuration(170L)?.setInterpolator(interpolator)?.start()
            controlsBottomGroup?.animate()?.translationY(0f)?.setDuration(170L)?.setInterpolator(interpolator)?.start()
        } else {
            controlsOverlay.animate()
                .alpha(0f)
                .setDuration(130L)
                .setInterpolator(interpolator)
                .withEndAction {
                    controlsOverlay.visibility = View.GONE
                    controlsOverlay.alpha = 1f
                    controlsTopGroup?.translationY = 0f
                    controlsBottomGroup?.translationY = 0f
                }
                .start()
        }
    }

    private fun initPlayer() {
        val exo = ExoPlayer.Builder(this).build()
        player = exo
        playerView.player = exo
        playerView.useController = false
        playerView.controllerAutoShow = false
        playerView.hideController()

        exo.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                updatePlayPauseIcon(isPlaying)
                if (isPlaying) {
                    scheduleHideControls()
                } else {
                    mainHandler.removeCallbacks(hideControlsRunnable)
                    if (!isControlsLocked) setControlsVisible(true)
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                updateProgress()
                if (playbackState == Player.STATE_ENDED && currentIndex + 1 < playlistUris.size) {
                    playAtIndex(currentIndex + 1, direction = 1)
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                Toast.makeText(
                    this@PlayerActivity,
                    "Video play කරන්න බැරි වුණා: ${error.errorCodeName}",
                    Toast.LENGTH_SHORT
                ).show()
            }
        })
    }

    private fun buildFolderPlaylist(targetUri: Uri) {
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DATA,
            MediaStore.Video.Media.DATE_ADDED
        )

        val entries = mutableListOf<Pair<String?, Uri>>()
        var targetFolder: String? = null

        try {
            contentResolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                "${MediaStore.Video.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val dataCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATA)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val path = cursor.getString(dataCol)
                    val uri = ContentUris.withAppendedId(
                        MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                        id
                    )
                    val parentPath = if (!path.isNullOrEmpty()) File(path).parentFile?.absolutePath else null
                    entries.add(parentPath to uri)
                    if (uri == targetUri) {
                        targetFolder = parentPath
                    }
                }
            }
        } catch (_: Exception) {
        }

        val filtered = if (targetFolder != null) {
            entries.filter { it.first == targetFolder }.map { it.second }
        } else {
            emptyList()
        }

        if (filtered.isNotEmpty()) {
            playlistUris = filtered
            currentIndex = filtered.indexOf(targetUri).coerceAtLeast(0)
        } else {
            playlistUris = listOf(targetUri)
            currentIndex = 0
        }
    }

    private fun fingerDistance(event: MotionEvent): Float {
        if (event.pointerCount < 2) return 0f
        val dx = event.getX(0) - event.getX(1)
        val dy = event.getY(0) - event.getY(1)
        return hypot(dx.toDouble(), dy.toDouble()).toFloat()
    }

    private fun setupListeners() {
        btnBack?.setOnClickListener { finishWithTransition() }

        btnOpenVideo?.setOnClickListener {
            pickVideoLauncher.launch("video/*")
        }

        val gestureDetector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (isControlsLocked) {
                    val unlock = btnUnlock
                    if (unlock != null) {
                        unlock.visibility = if (unlock.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                    }
                } else {
                    setControlsVisible(!areControlsVisible, animate = true)
                    if (areControlsVisible) scheduleHideControls()
                }
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (isControlsLocked) return true
                val width = gestureOverlay.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
                if (e.x < width * 0.4f) {
                    seekBy(-10_000L, "-10s")
                } else if (e.x > width * 0.6f) {
                    seekBy(10_000L, "+10s")
                } else {
                    togglePlayPause()
                }
                return true
            }
        })

        val scaleGestureDetector = ScaleGestureDetector(
            this,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                    isPinching = true
                    isSwipeDragging = false
                    mainHandler.removeCallbacks(hideControlsRunnable)
                    return true
                }

                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    applyVideoZoomScale(currentZoomScale * detector.scaleFactor)
                    return true
                }

                override fun onScaleEnd(detector: ScaleGestureDetector) {
                    if (areControlsVisible) scheduleHideControls()
                }
            }
        )

        gestureOverlay.setOnTouchListener { v, event ->
            try {
                scaleGestureDetector.onTouchEvent(event)

                if (isControlsLocked) {
                    if (event.pointerCount == 1) {
                        gestureDetector.onTouchEvent(event)
                    }
                    if (event.actionMasked == MotionEvent.ACTION_UP) {
                        v.performClick()
                    }
                    return@setOnTouchListener true
                }

                if (event.pointerCount >= 2) {
                    isSwipeDragging = false
                    if (!isPinching) {
                        isPinching = true
                        twoFingerStartSpan = fingerDistance(event).coerceAtLeast(1f)
                        twoFingerStartScale = currentZoomScale
                        mainHandler.removeCallbacks(hideControlsRunnable)
                    } else if (twoFingerStartSpan > 0f) {
                        val currentSpan = fingerDistance(event)
                        val ratio = currentSpan / twoFingerStartSpan
                        applyVideoZoomScale(twoFingerStartScale * ratio)
                    }
                    return@setOnTouchListener true
                }

                if (isPinching && event.actionMasked == MotionEvent.ACTION_POINTER_UP) {
                    isPinching = false
                    twoFingerStartSpan = 0f
                    val remainingIndex = if (event.actionIndex == 0 && event.pointerCount > 1) 1 else 0
                    if (remainingIndex < event.pointerCount) {
                        swipeStartY = event.getY(remainingIndex)
                    }
                    return@setOnTouchListener true
                }

                if (!isPinching) {
                    gestureDetector.onTouchEvent(event)
                }

                val width = v.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
                val height = v.height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels

                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        isPinching = false
                        isSwipeDragging = false
                        swipeStartY = event.y
                        swipeSide = if (event.x < width * 0.5f) -1 else 1
                        startBrightness = getCurrentBrightness()
                        startVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (!isPinching) {
                            val dy = swipeStartY - event.y
                            if (!isSwipeDragging && abs(dy) > 28f) {
                                isSwipeDragging = true
                                mainHandler.removeCallbacks(hideControlsRunnable)
                            }
                            if (isSwipeDragging) {
                                val deltaFraction = dy / (height * 0.65f)
                                if (swipeSide == -1) {
                                    val newBright = (startBrightness + deltaFraction).coerceIn(0.05f, 1.0f)
                                    setWindowBrightness(newBright)
                                    showCenterFeedback("Brightness ${(newBright * 100).toInt()}%")
                                } else {
                                    val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                    val targetVol = (startVolume + (deltaFraction * maxVol).toInt()).coerceIn(0, maxVol)
                                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, 0)
                                    val percent = ((targetVol * 100f) / maxVol).toInt()
                                    showCenterFeedback("Volume $percent%")
                                }
                            }
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        isSwipeDragging = false
                        isPinching = false
                        twoFingerStartSpan = 0f
                        if (areControlsVisible) scheduleHideControls()
                        if (event.actionMasked == MotionEvent.ACTION_UP) v.performClick()
                    }
                }
            } catch (ex: Exception) {
                Toast.makeText(this@PlayerActivity, "Touch error: ${ex.message}", Toast.LENGTH_SHORT).show()
            }
            true
        }

        btnPlayPause?.setOnClickListener {
            togglePlayPause()
            scheduleHideControls()
        }

        btnRewind?.setOnClickListener {
            seekBy(-10_000L, "-10s")
            scheduleHideControls()
        }

        btnForward?.setOnClickListener {
            seekBy(10_000L, "+10s")
            scheduleHideControls()
        }

        btnQuickSkip?.setOnClickListener {
            seekBy(85_000L, "+85s")
            scheduleHideControls()
        }

        btnPrev?.setOnClickListener {
            if (playlistUris.isNotEmpty() && currentIndex > 0) {
                playAtIndex(currentIndex - 1, direction = -1)
            } else {
                player?.seekTo(0L)
                showCenterFeedback("Restart")
            }
            scheduleHideControls()
        }

        val nextAction = View.OnClickListener {
            if (playlistUris.isNotEmpty() && currentIndex + 1 < playlistUris.size) {
                playAtIndex(currentIndex + 1, direction = 1)
            } else {
                showCenterFeedback("Last Video")
            }
            scheduleHideControls()
        }
        btnNext?.setOnClickListener(nextAction)
        btnNextTop?.setOnClickListener(nextAction)

        btnSpeed?.setOnClickListener {
            speedIndex = (speedIndex + 1) % speeds.size
            val newSpeed = speeds[speedIndex]
            player?.setPlaybackSpeed(newSpeed)
            btnSpeed?.text = if (newSpeed % 1f == 0f) "${newSpeed.toInt()}X" else "${newSpeed}X"
            showCenterFeedback("${newSpeed}x")
            scheduleHideControls()
        }

        btnRotate?.setOnClickListener {
            val currentOrientation = resources.configuration.orientation
            requestedOrientation = if (currentOrientation == Configuration.ORIENTATION_LANDSCAPE) {
                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            } else {
                ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            }
            scheduleHideControls()
        }

        val cycleResizeMode = View.OnClickListener {
            resizeModeIndex = (resizeModeIndex + 1) % resizeModes.size
            playerView.resizeMode = resizeModes[resizeModeIndex]
            if (resizeModeIndex == 0) {
                applyVideoZoomScale(1.0f, showToastLabel = false)
            } else if (resizeModeIndex == 2) {
                applyVideoZoomScale(1.25f, showToastLabel = false)
            }
            showCenterFeedback(resizeModeNames[resizeModeIndex])
            scheduleHideControls()
        }
        btnAspectRatio?.setOnClickListener(cycleResizeMode)
        btnZoom?.setOnClickListener(cycleResizeMode)
        btnFullScale?.setOnClickListener(cycleResizeMode)
        btnFullscreenResize?.setOnClickListener(cycleResizeMode)

        btnRepeat?.setOnClickListener {
            val exo = player ?: return@setOnClickListener
            val nextMode = when (exo.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ONE
                Player.REPEAT_MODE_ONE -> Player.REPEAT_MODE_ALL
                else -> Player.REPEAT_MODE_OFF
            }
            exo.repeatMode = nextMode
            val label = when (nextMode) {
                Player.REPEAT_MODE_ONE -> "Repeat One"
                Player.REPEAT_MODE_ALL -> "Repeat All"
                else -> "Repeat Off"
            }
            showCenterFeedback(label)
            scheduleHideControls()
        }

        btnLock?.setOnClickListener {
            isControlsLocked = true
            controlsOverlay.animate().cancel()
            controlsOverlay.visibility = View.GONE
            btnUnlock?.visibility = View.VISIBLE
            showCenterFeedback("Controls Locked")
        }

        btnUnlock?.setOnClickListener {
            isControlsLocked = false
            btnUnlock?.visibility = View.GONE
            setControlsVisible(true, animate = true)
            showCenterFeedback("Controls Unlocked")
            scheduleHideControls()
        }

        btnAudioTrack?.setOnClickListener {
            showCenterFeedback("Audio Track")
            scheduleHideControls()
        }

        btnSubtitle?.setOnClickListener {
            if (subtitleCues.isEmpty()) {
                pickSubtitleLauncher.launch(arrayOf("*/*", "application/x-subrip", "text/plain"))
            } else {
                subtitlesEnabled = !subtitlesEnabled
                if (!subtitlesEnabled) {
                    tvSubtitleOverlay.visibility = View.GONE
                }
                showCenterFeedback(if (subtitlesEnabled) "Subtitles On" else "Subtitles Off")
            }
            scheduleHideControls()
        }

        btnSubtitle?.setOnLongClickListener {
            pickSubtitleLauncher.launch(arrayOf("*/*", "application/x-subrip", "text/plain"))
            true
        }

        btnMoreOptions?.setOnClickListener {
            pickVideoLauncher.launch("video/*")
            scheduleHideControls()
        }

        btnEqualizer?.setOnClickListener {
            try {
                startActivity(Intent("android.media.action.DISPLAY_AUDIO_EFFECT_CONTROL_PANEL"))
            } catch (_: Exception) {
                showCenterFeedback("Equalizer unavailable")
            }
            scheduleHideControls()
        }

        btnDecoder?.setOnClickListener {
            showCenterFeedback("HW Decoder")
            scheduleHideControls()
        }

        btnDecoderBadge?.setOnClickListener {
            showCenterFeedback("SW Badge")
            scheduleHideControls()
        }

        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    val duration = player?.duration?.takeIf { it > 0L } ?: 0L
                    val targetPos = (duration * progress) / 1000L
                    tvCurrentTime.text = formatTime(targetPos)
                }
            }

            override fun onStartTrackingTouch(sb: SeekBar?) {
                isSeeking = true
                mainHandler.removeCallbacks(hideControlsRunnable)
            }

            override fun onStopTrackingTouch(sb: SeekBar?) {
                val duration = player?.duration?.takeIf { it > 0L } ?: 0L
                val targetPos = (duration * (sb?.progress ?: 0)) / 1000L
                player?.seekTo(targetPos)
                isSeeking = false
                scheduleHideControls()
            }
        })
    }

    private fun playAtIndex(index: Int, direction: Int = 0) {
        if (index !in playlistUris.indices) return
        val shouldAnimateSwitch = currentIndex != -1 && currentIndex != index && direction != 0
        currentIndex = index
        val uri = playlistUris[index]
        subtitleCues = emptyList()
        tvSubtitleOverlay.visibility = View.GONE
        resetZoomToFit()

        showEmptyPrompt(false)
        tvVideoTitle.text = uri.lastPathSegment?.substringAfterLast('/') ?: "Zeno Player"
        player?.apply {
            setMediaItem(MediaItem.fromUri(uri))
            prepare()
            playWhenReady = true
        }
        if (shouldAnimateSwitch) {
            animateVideoSwitch(direction)
        }
        setControlsVisible(true, animate = !hasPlayedEnterAnimation)
        animatePlayerEnterOnce()
        scheduleHideControls()
    }

    private fun loadSubtitleFromUri(uri: Uri) {
        try {
            val cues = mutableListOf<SubtitleCue>()
            contentResolver.openInputStream(uri)?.use { inputStream ->
                val reader = BufferedReader(InputStreamReader(inputStream, Charsets.UTF_8))
                var line: String?
                var currentStart: Long? = null
                var currentEnd: Long? = null
                val textLines = mutableListOf<String>()

                fun flushCue() {
                    val s = currentStart
                    val e = currentEnd
                    if (s != null && e != null && textLines.isNotEmpty()) {
                        cues.add(SubtitleCue(s, e, textLines.joinToString("\n").trim()))
                    }
                    currentStart = null
                    currentEnd = null
                    textLines.clear()
                }

                while (true) {
                    line = reader.readLine() ?: break
                    val trimmed = line.trim()
                    if (trimmed.isEmpty()) {
                        flushCue()
                        continue
                    }
                    if (trimmed.contains("-->")) {
                        flushCue()
                        val parts = trimmed.split("-->")
                        if (parts.size == 2) {
                            currentStart = parseSrtTimestamp(parts[0].trim())
                            currentEnd = parseSrtTimestamp(parts[1].substringBefore(" ").trim())
                        }
                    } else if (currentStart != null && !trimmed.matches(Regex("^\\d+$"))) {
                        textLines.add(trimmed.replace(Regex("<[^>]*>"), ""))
                    }
                }
                flushCue()
            }

            subtitleCues = cues
            subtitlesEnabled = cues.isNotEmpty()
            if (cues.isNotEmpty()) {
                showCenterFeedback("Subtitle Loaded (${cues.size})")
            } else {
                showCenterFeedback("Invalid SRT File")
            }
        } catch (_: Exception) {
            showCenterFeedback("Subtitle Load Failed")
        }
    }

    private fun parseSrtTimestamp(raw: String): Long? {
        val clean = raw.replace(',', '.')
        val parts = clean.split(':')
        if (parts.size != 3) return null
        return try {
            val hours = parts[0].toLong()
            val minutes = parts[1].toLong()
            val secParts = parts[2].split('.')
            val seconds = secParts[0].toLong()
            val millis = if (secParts.size > 1) {
                secParts[1].take(3).padEnd(3, '0').toLong()
            } else {
                0L
            }
            ((hours * 3600L) + (minutes * 60L) + seconds) * 1000L + millis
        } catch (_: Exception) {
            null
        }
    }

    private fun updateSubtitleOverlay() {
        if (!subtitlesEnabled || subtitleCues.isEmpty()) {
            tvSubtitleOverlay.visibility = View.GONE
            return
        }
        val pos = player?.currentPosition ?: 0L
        val active = subtitleCues.firstOrNull { pos in it.startMs..it.endMs }
        if (active != null && active.text.isNotEmpty()) {
            tvSubtitleOverlay.text = active.text
            tvSubtitleOverlay.visibility = View.VISIBLE
        } else {
            tvSubtitleOverlay.visibility = View.GONE
        }
    }

    private fun getCurrentBrightness(): Float {
        return try {
            val current = window.attributes.screenBrightness
            if (current < 0f) 0.5f else current.coerceIn(0.05f, 1.0f)
        } catch (_: Exception) {
            0.5f
        }
    }

    private fun setWindowBrightness(value: Float) {
        try {
            val params: WindowManager.LayoutParams = window.attributes
            params.screenBrightness = value.coerceIn(0.05f, 1.0f)
            window.attributes = params
        } catch (_: Exception) {
        }
    }

    private fun togglePlayPause() {
        val exo = player ?: return
        if (exo.isPlaying) {
            exo.pause()
        } else {
            exo.play()
        }
    }

    private fun seekBy(deltaMs: Long, feedback: String) {
        val exo = player ?: return
        val duration = exo.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
        val target = (exo.currentPosition + deltaMs).coerceIn(0L, duration)
        exo.seekTo(target)
        updateProgress()
        updateSubtitleOverlay()
        showCenterFeedback(feedback)
    }

    private fun setControlsVisible(visible: Boolean, animate: Boolean = true) {
        areControlsVisible = visible
        if (animate) {
            animateControlsVisibility(visible)
        } else {
            controlsOverlay.animate().cancel()
            controlsOverlay.alpha = 1f
            controlsOverlay.visibility = if (visible) View.VISIBLE else View.GONE
        }
        enableFullScreenImmersion()
    }

    private fun scheduleHideControls() {
        mainHandler.removeCallbacks(hideControlsRunnable)
        mainHandler.postDelayed(hideControlsRunnable, 3500L)
    }

    private fun showCenterFeedback(text: String) {
        mainHandler.removeCallbacks(hideFeedbackRunnable)
        tvCenterFeedback.animate().cancel()
        tvCenterFeedback.text = text
        tvCenterFeedback.alpha = 0f
        tvCenterFeedback.scaleX = 0.92f
        tvCenterFeedback.scaleY = 0.92f
        tvCenterFeedback.visibility = View.VISIBLE
        tvCenterFeedback.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(120L)
            .setInterpolator(AccelerateDecelerateInterpolator())
            .start()
        mainHandler.postDelayed(hideFeedbackRunnable, 900L)
    }

    private fun showEmptyPrompt(show: Boolean) {
        emptyVideoPrompt.visibility = if (show) View.VISIBLE else View.GONE
        gestureOverlay.visibility = if (show) View.GONE else View.VISIBLE
        controlsOverlay.visibility = if (show) View.GONE else View.VISIBLE
    }

    private fun updatePlayPauseIcon(isPlaying: Boolean) {
        btnPlayPause?.setImageResource(
            if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        )
    }

    private fun updateProgress() {
        val exo = player ?: return
        val current = exo.currentPosition.coerceAtLeast(0L)
        val total = exo.duration.takeIf { it > 0L } ?: 0L

        if (!isSeeking) {
            tvCurrentTime.text = formatTime(current)
            val progress = if (total > 0L) ((current * 1000L) / total).toInt().coerceIn(0, 1000) else 0
            seekBar.progress = progress
        }
        tvTotalTime.text = formatTime(total)
    }

    private fun formatTime(ms: Long): String {
        val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.getDefault(), "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.getDefault(), "%02d:%02d", minutes, seconds)
        }
    }

    override fun onStart() {
        super.onStart()
        enableFullScreenImmersion()
        mainHandler.post(progressRunnable)
    }

    override fun onStop() {
        super.onStop()
        mainHandler.removeCallbacks(progressRunnable)
        mainHandler.removeCallbacks(hideControlsRunnable)
        player?.pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        mainHandler.removeCallbacksAndMessages(null)
        player?.release()
        player = null
    }
}
