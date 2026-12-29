package com.example.myvideoplayer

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

    private lateinit var playerView: PlayerView
    private lateinit var tvSubtitleOverlay: TextView
    private lateinit var emptyVideoPrompt: View
    private lateinit var btnOpenVideo: ImageButton
    private lateinit var gestureOverlay: View
    private lateinit var tvCenterFeedback: TextView
    private lateinit var controlsOverlay: View
    private lateinit var controlsTopGroup: View
    private lateinit var controlsBottomGroup: View
    private lateinit var btnUnlock: ImageButton

    private lateinit var btnBack: ImageButton
    private lateinit var tvVideoTitle: TextView
    private lateinit var btnAudioTrack: ImageButton
    private lateinit var btnSubtitle: ImageButton
    private lateinit var btnMoreOptions: ImageButton
    private lateinit var btnDecoder: TextView
    private lateinit var btnDecoderBadge: TextView

    private lateinit var btnEqualizer: ImageButton
    private lateinit var btnSpeed: TextView
    private lateinit var btnAspectRatio: ImageButton
    private lateinit var btnRotate: ImageButton
    private lateinit var btnNextTop: ImageButton
    private lateinit var btnQuickSkip: ImageButton

    private lateinit var tvCurrentTime: TextView
    private lateinit var seekBar: SeekBar
    private lateinit var tvTotalTime: TextView

    private lateinit var btnLock: ImageButton
    private lateinit var btnRewind: ImageButton
    private lateinit var btnPrev: ImageButton
    private lateinit var btnPlayPause: ImageButton
    private lateinit var btnNext: ImageButton
    private lateinit var btnForward: ImageButton
    private lateinit var btnRepeat: ImageButton
    private lateinit var btnZoom: ImageButton
    private var btnFullScale: ImageButton? = null
    private var btnFullscreenResize: ImageButton? = null

    private var player: ExoPlayer? = null
    private lateinit var audioManager: AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var isSeeking = false
    private var isControlsLocked = false
    private var areControlsVisible = true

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
        tvCenterFeedback.visibility = View.GONE
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableFullScreenImmersion()
        setContentView(R.layout.activity_player)

        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        startBrightness = getCurrentBrightness()

        bindViews()
        setupListeners()
        initPlayer()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (isControlsLocked) {
                    showCenterFeedback("Locked")
                } else {
                    finish()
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
        }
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

    private fun bindViews() {
        playerView = findViewById(R.id.playerView)
        tvSubtitleOverlay = findViewById(R.id.tvSubtitleOverlay)
        emptyVideoPrompt = findViewById(R.id.emptyVideoPrompt)
        btnOpenVideo = findViewById(R.id.btnOpenVideo)
        gestureOverlay = findViewById(R.id.gestureOverlay)
        tvCenterFeedback = findViewById(R.id.tvCenterFeedback)
        controlsOverlay = findViewById(R.id.controlsOverlay)
        controlsTopGroup = findViewById(R.id.controlsTopGroup)
        controlsBottomGroup = findViewById(R.id.controlsBottomGroup)
        btnUnlock = findViewById(R.id.btnUnlock)

        btnBack = findViewById(R.id.btnBack)
        tvVideoTitle = findViewById(R.id.tvVideoTitle)
        tvVideoTitle.isSelected = true
        btnAudioTrack = findViewById(R.id.btnAudioTrack)
        btnSubtitle = findViewById(R.id.btnSubtitle)
        btnMoreOptions = findViewById(R.id.btnMoreOptions)
        btnDecoder = findViewById(R.id.btnDecoder)
        btnDecoderBadge = findViewById(R.id.btnDecoderBadge)

        btnEqualizer = findViewById(R.id.btnEqualizer)
        btnSpeed = findViewById(R.id.btnSpeed)
        btnAspectRatio = findViewById(R.id.btnAspectRatio)
        btnRotate = findViewById(R.id.btnRotate)
        btnNextTop = findViewById(R.id.btnNextTop)
        btnQuickSkip = findView
