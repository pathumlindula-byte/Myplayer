package com.example.myvideoplayer

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import android.widget.VideoView
import androidx.activity.OnBackPressedCallback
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
import com.kaveenthsara.zenoplayer.R
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class PlayerActivity : AppCompatActivity() {

    private enum class EngineMode {
        MEDIA3,
        SYSTEM_LIGHT
    }

    private data class BookmarkEntry(
        val positionMs: Long,
        val note: String
    )

    private data class FilterPreset(
        val name: String,
        val brightness: Float,
        val tintColor: Int
    )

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

    private lateinit var filterOverlay: View
    private lateinit var extraScroll: HorizontalScrollView
    private lateinit var extraBar: LinearLayout
    private lateinit var btnToggleExtras: Button
    private lateinit var btnSoundBoost: Button
    private lateinit var btnAspectRatio: Button
    private var audioCircleBtn: Button? = null
    private var rotateCircleBtn: Button? = null

    private var exoPlayer: ExoPlayer? = null
    private var systemVideoView: VideoView? = null
    private var activeEngine = EngineMode.MEDIA3
    private var useHardwareDecoder = true
    private var externalSubtitleUri: Uri? = null

    private var currentAudioSessionId: Int = 0
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var soundBoostPercent: Int = 100
    private var soundBoostEnabled = false

    private var customAspectIndex = 0
    private val aspectPresets = listOf(
        "Auto (Original)" to 0f,
        "16:9" to (16f / 9f),
        "4:3" to (4f / 3f),
        "21:9" to (21f / 9f)
    )

    private var subtitleOffsetMs: Long = 0L
    private val syncOptions = arrayOf("-2.0s", "-1.0s", "-0.5s", "0.0s (Reset)", "+0.5s", "+1.0s", "+2.0s")
    private val syncDeltas = longArrayOf(-2000L, -1000L, -500L, 0L, 500L, 1000L, 2000L)

    private var playlistUris: List<Uri> = emptyList()
    private var currentIndex: Int = 0

    private var isLocked = false
    private var isClosing = false
    private var controlsVisible = true
    private var isSeeking = false
    private var speedIndex = 0
    private val speeds = floatArrayOf(1.0f, 1.25f, 1.5f, 2.0f, 0.75f)

    private var currentScale = 1.0f
    private val minScale = 0.6f
    private val maxScale = 3.0f
    private var resizeModeIndex = 0

    private val extrasPrefs by lazy { getSharedPreferences("zeno_player_extras", MODE_PRIVATE) }
    private var batterySaverEnabled: Boolean
        get() = extrasPrefs.getBoolean("battery_saver_enabled", false)
        set(value) = extrasPrefs.edit().putBoolean("battery_saver_enabled", value).apply()

    private var activePresetIndex: Int
        get() = extrasPrefs.getInt("filter_preset_idx", 0)
        set(value) = extrasPrefs.edit().putInt("filter_preset_idx", value).apply()

    private val filterPresets = listOf(
        FilterPreset("Normal", -1f, Color.TRANSPARENT),
        FilterPreset("Cinema Warm", 0.88f, Color.parseColor("#24FFAE52")),
        FilterPreset("OLED Dim", 0.55f, Color.parseColor("#4D050A07")),
        FilterPreset("Crisp View", 1.0f, Color.parseColor("#1476E8A5"))
    )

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
            subtitleOffsetMs = 0L
            reloadCurrentMediaWithSubtitle(uri)
            showCenterFeedback("Subtitle Loaded")
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_player)

        soundBoostPercent = intent?.getIntExtra(
            "sound_boost_percent",
            extrasPrefs.getInt("sound_boost_percent", 100)
        )?.coerceIn(100, 300) ?: 100
        soundBoostEnabled = soundBoostPercent > 100

        loadPlaylistFromIntent()
        bindViews()
        setupExtrasOverlayAndButtons()
        applyDoomGreenSeekBar()
        hideSystemBars()

        activeEngine = loadSavedEngine()
        useHardwareDecoder = (activeEngine == EngineMode.MEDIA3)
        val resumePos = loadResumePosition(currentMediaId(), activeEngine)

        startEngine(activeEngine, startPositionMs = resumePos, playWhenReady = true)
        setDecoderBadge(isHw = activeEngine == EngineMode.MEDIA3)
        applyTopCircleStyles()
        applyMxStyleIcons()
        applyFilterPreset(activePresetIndex, updateBrightness = !batterySaverEnabled)
        if (batterySaverEnabled) {
            applyBatterySaverBrightness(true)
        }

        playerView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (customAspectIndex > 0) {
                applyCustomAspectRatio()
            }
        }

        setupButtons()
        setupBackHandler()
        setupPlayerGestures()
        applyIosHyperAnimations()
        setControlsVisible(true)
        ZenoMotion.openVideoPlayer(this, playerRoot)
    }

    private fun setupBackHandler() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                closeWithAnimation()
            }
        })
    }

    private fun closeWithAnimation() {
        if (isClosing || isFinishing) return
        isClosing = true
        saveResumePosition(currentMediaId(), activeEngine, currentPositionMs())
        ZenoMotion.closeVideoPlayer(this, playerRoot) { finish() }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        hideSystemBars()
        applyDoomGreenSeekBar()
        applyTopCircleStyles()
        applyMxStyleIcons()
        playerRoot.alpha = 0.65f
        playerRoot.animate().alpha(1f).setDuration(220L).start()
        playerView.post {
            if (customAspectIndex > 0) applyCustomAspectRatio()
        }
        setControlsVisible(controlsVisible)
    }

    private fun currentMediaId(): String =
        playlistUris.getOrNull(currentIndex)?.toString()
            ?: intent?.data?.toString()
            ?: intent?.getStringExtra("video_title")
            ?: "unknown_video"

    private fun loadSavedEngine(): EngineMode {
        val intentEngine = intent?.getStringExtra("engine_mode")
        val raw = intentEngine ?: extrasPrefs.getString("engine_mode", EngineMode.MEDIA3.name)
        return runCatching { EngineMode.valueOf(raw ?: EngineMode.MEDIA3.name) }
            .getOrElse { EngineMode.MEDIA3 }
    }

    private fun saveEngineMode(mode: EngineMode) {
        extrasPrefs.edit().putString("engine_mode", mode.name).apply()
    }

    private fun loadPlaylistFromIntent() {
        val extrasList = intent?.getStringArrayListExtra("playlist_uris")
            ?.mapNotNull { runCatching { Uri.parse(it) }.getOrNull() }
            .orEmpty()

        val primaryUri = intent?.data ?: intent?.getStringExtra("video_uri")?.let {
            runCatching { Uri.parse(it) }.getOrNull()
        }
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

    private fun applyDoomGreenSeekBar() {
        val trackHeight = dp(10f)
        val radius = trackHeight / 2f

        val outerShadow = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(Color.parseColor("#66020C07"))
            setSize(-1, trackHeight + dp(2f))
        }
        val bgTrack = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                Color.parseColor("#04140B"),
                Color.parseColor("#0E331E"),
                Color.parseColor("#185432")
            )
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setStroke(dp(1.2f), Color.parseColor("#8845E388"))
            setSize(-1, trackHeight)
        }
        val bgTopBevel = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(
                Color.parseColor("#1A7AF5AE"),
                Color.parseColor("#88D4FFE7"),
                Color.parseColor("#1A7AF5AE")
            )
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setSize(-1, dp(2f))
        }
        val bgLayer = LayerDrawable(arrayOf(outerShadow, bgTrack, bgTopBevel)).apply {
            setLayerInset(1, 0, dp(1f), 0, dp(1f))
            setLayerInset(2, dp(6f), dp(1.5f), dp(6f), trackHeight - dp(2f))
        }

        val fillBody = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                Color.parseColor("#B8FFDF"),
                Color.parseColor("#45E388"),
                Color.parseColor("#177A43"),
                Color.parseColor("#072615")
            )
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setStroke(dp(1f), Color.parseColor("#CC9CFFCA"))
            setSize(-1, trackHeight)
        }
        val fillShine = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                Color.parseColor("#88FFFFFF"),
                Color.parseColor("#00FFFFFF")
            )
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setSize(-1, dp(4f))
        }
        val fillStack = LayerDrawable(arrayOf(fillBody, fillShine)).apply {
            setLayerInset(1, dp(2f), dp(1f), dp(2f), trackHeight / 2)
        }
        val clipProgress = ClipDrawable(fillStack, Gravity.START, ClipDrawable.HORIZONTAL)

        val progressDrawable = LayerDrawable(arrayOf(bgLayer, clipProgress)).apply {
            setId(0, android.R.id.background)
            setId(1, android.R.id.progress)
        }
        seekBar.progressDrawable = progressDrawable

        val aura = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#4445E388"))
            setSize(dp(30f), dp(30f))
        }
        val sphere = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(
                Color.parseColor("#9CFFCA"),
                Color.parseColor("#2EC76E"),
                Color.parseColor("#092B18")
            )
        ).apply {
            shape = GradientDrawable.OVAL
            setStroke(dp(1.8f), Color.parseColor("#E8FFF4"))
            setSize(dp(20f), dp(20f))
        }
        val specularDot = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#CCFFFFFF"))
            setSize(dp(6f), dp(6f))
        }
        seekBar.thumb = LayerDrawable(arrayOf(aura, sphere, specularDot)).apply {
            setLayerInset(1, dp(5f), dp(5f), dp(5f), dp(5f))
            setLayerInset(2, dp(8f), dp(7f), dp(16f), dp(17f))
        }
        seekBar.splitTrack = false
    }

    private fun setupExtrasOverlayAndButtons() {
        filterOverlay = View(this).apply {
            isClickable = false
            isFocusable = false
            setBackgroundColor(Color.TRANSPARENT)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        val overlayIndex = (playerRoot.indexOfChild(controlsOverlay)).coerceAtLeast(0)
        playerRoot.addView(filterOverlay, overlayIndex)

        extraScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = RelativeLayout.LayoutParams(
                RelativeLayout.LayoutParams.WRAP_CONTENT,
                RelativeLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                addRule(RelativeLayout.ALIGN_PARENT_START)
                addRule(RelativeLayout.BELOW, R.id.btnBack)
                topMargin = dp(8f)
                marginStart = dp(12f)
                marginEnd = dp(12f)
            }
        }

        extraBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2f), dp(4f), dp(2f), dp(4f))
        }

        btnSoundBoost = makeTopCircleButton(null) {
            if (activeEngine != EngineMode.MEDIA3) {
                showCenterFeedback("Boost: Media3 Only")
            } else {
                val next = !soundBoostEnabled
                if (next && soundBoostPercent <= 100) soundBoostPercent = 150
                applySoundBoost(next)
                applyTopCircleStyles()
                showCenterFeedback(if (soundBoostEnabled) "Boost ${soundBoostPercent}%" else "Boost OFF")
            }
            scheduleHideControls()
        }

        val speedBtn = Button(this).apply {
            text = "1X"
            textSize = 13f
            setTextColor(Color.WHITE)
            minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
            setPadding(0, 0, 0, 0)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(46f), dp(46f)).apply { marginEnd = dp(12f) }
            setOnClickListener { btnSpeed.performClick() }
        }

        btnAspectRatio = makeTopCircleButton(null) {
            showCustomAspectDialog()
            scheduleHideControls()
        }

        audioCircleBtn = makeTopCircleButton(null) {
            btnAudio.performClick()
        }

        rotateCircleBtn = makeTopCircleButton(null) {
            btnRotate.performClick()
        }

        btnToggleExtras = Button(this).apply {
            text = ">"
            textSize = 17f
            setTextColor(Color.WHITE)
            minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
            setPadding(0, 0, 0, 0)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(46f), dp(46f))
            setOnClickListener {
                showSubtitleSyncDialog()
                scheduleHideControls()
            }
        }

        extraBar.addView(btnSoundBoost)
        extraBar.addView(speedBtn)
        extraBar.addView(btnAspectRatio)
        audioCircleBtn?.let { extraBar.addView(it) }
        rotateCircleBtn?.let { extraBar.addView(it) }
        extraBar.addView(btnToggleExtras)

        extraScroll.addView(extraBar)
        controlsOverlay.addView(extraScroll)
        extraBar.tag = speedBtn
    }

    private fun makeTopCircleButton(label: String?, onClick: () -> Unit): Button = Button(this).apply {
        if (label != null) {
            text = label
            textSize = 11f
            setTextColor(Color.WHITE)
        }
        minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
        setPadding(dp(11f), dp(11f), dp(11f), dp(11f))
        gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(dp(46f), dp(46f)).apply { marginEnd = dp(12f) }
        setOnClickListener { onClick() }
    }

    private fun makeTopCircleDrawable(active: Boolean): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(if (active) Color.parseColor("#B81D3A2A") else Color.parseColor("#8C1E2022"))
        setStroke(dp(1.2f), if (active) Color.parseColor("#CC7AF5AE") else Color.parseColor("#77FFFFFF"))
    }

    private fun applyTopCircleStyles() {
        val speedBtn = extraBar.tag as? Button
        val circles = listOfNotNull(
            btnSoundBoost,
            speedBtn,
            btnAspectRatio,
            audioCircleBtn,
            rotateCircleBtn,
            btnToggleExtras
        )
        circles.forEach { b ->
            val isActive = when (b) {
                btnSoundBoost -> soundBoostEnabled
                btnAspectRatio -> customAspectIndex > 0
                else -> false
            }
            b.background = makeTopCircleDrawable(isActive)
        }
    }

    private fun makeMxVectorIcon(type: String, sizeDp: Float = 22f): Drawable {
        val size = dp(sizeDp).coerceAtLeast(16)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = dp(2.2f).toFloat()
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        val w = size.toFloat()
        val h = size.toFloat()

        when (type) {
            "eq" -> {
                val xs = listOf(w * 0.24f, w * 0.50f, w * 0.76f)
                val ys = listOf(h * 0.34f, h * 0.64f, h * 0.42f)
                xs.forEachIndexed { i, x ->
                    c.drawLine(x, h * 0.18f, x, h * 0.82f, p)
                    c.drawCircle(x, ys[i], dp(3.1f).toFloat(), fill)
                }
            }
            "crop" -> {
                val m = w * 0.22f
                val l = w * 0.22f
                c.drawLine(m, m + l, m, m, p); c.drawLine(m, m, m + l, m, p)
                c.drawLine(w - m - l, m, w - m, m, p); c.drawLine(w - m, m, w - m, m + l, p)
                c.drawLine(m, h - m - l, m, h - m, p); c.drawLine(m, h - m, m + l, h - m, p)
                c.drawLine(w - m - l, h - m, w - m, h - m, p); c.drawLine(w - m, h - m - l, w - m, h - m, p)
                c.drawCircle(w * 0.5f, h * 0.5f, dp(2.2f).toFloat(), fill)
            }
            "headphones" -> {
                val pad = w * 0.20f
                c.drawArc(pad, h * 0.18f, w - pad, h * 0.82f, 180f, 180f, false, p)
                c.drawRoundRect(pad - dp(1f), h * 0.52f, pad + dp(5f), h * 0.84f, 6f, 6f, fill)
                c.drawRoundRect(w - pad - dp(5f), h * 0.52f, w - pad + dp(1f), h * 0.84f, 6f, 6f, fill)
            }
            "rotate" -> {
                val pad = w * 0.22f
                c.drawArc(pad, pad, w - pad, h - pad, 30f, 285f, false, p)
                val path = Path().apply {
                    moveTo(w * 0.76f, h * 0.18f)
                    lineTo(w * 0.88f, h * 0.36f)
                    lineTo(w * 0.64f, h * 0.36f)
                    close()
                }
                c.drawPath(path, fill)
            }
            "back" -> {
                c.drawLine(w * 0.82f, h * 0.50f, w * 0.22f, h * 0.50f, p)
                c.drawLine(w * 0.46f, h * 0.24f, w * 0.20f, h * 0.50f, p)
                c.drawLine(w * 0.46f, h * 0.76f, w * 0.20f, h * 0.50f, p)
            }
            "play" -> {
                val path = Path().apply {
                    moveTo(w * 0.28f, h * 0.20f)
                    lineTo(w * 0.82f, h * 0.50f)
                    lineTo(w * 0.28f, h * 0.80f)
                    close()
                }
                c.drawPath(path, fill)
            }
            "pause" -> {
                c.drawRoundRect(w * 0.24f, h * 0.22f, w * 0.43f, h * 0.78f, 4f, 4f, fill)
                c.drawRoundRect(w * 0.57f, h * 0.22f, w * 0.76f, h * 0.78f, 4f, 4f, fill)
            }
            "next" -> {
                val path = Path().apply {
                    moveTo(w * 0.20f, h * 0.24f)
                    lineTo(w * 0.64f, h * 0.50f)
                    lineTo(w * 0.20f, h * 0.76f)
                    close()
                }
                c.drawPath(path, fill)
                c.drawRoundRect(w * 0.70f, h * 0.24f, w * 0.82f, h * 0.76f, 3f, 3f, fill)
            }
            "prev" -> {
                val path = Path().apply {
                    moveTo(w * 0.80f, h * 0.24f)
                    lineTo(w * 0.36f, h * 0.50f)
                    lineTo(w * 0.80f, h * 0.76f)
                    close()
                }
                c.drawPath(path, fill)
                c.drawRoundRect(w * 0.18f, h * 0.24f, w * 0.30f, h * 0.76f, 3f, 3f, fill)
            }
            "lock" -> {
                c.drawRoundRect(w * 0.24f, h * 0.46f, w * 0.76f, h * 0.84f, 6f, 6f, fill)
                c.drawArc(w * 0.32f, h * 0.18f, w * 0.68f, h * 0.54f, 180f, 180f, false, p)
            }
        }
        return BitmapDrawable(resources, bmp)
    }

    private fun applyMxStyleIcons() {
        btnBack.setImageDrawable(makeMxVectorIcon("back", 24f))
        btnRotate.setImageDrawable(makeMxVectorIcon("rotate", 22f))
        btnLock.setImageDrawable(makeMxVectorIcon("lock", 22f))
        btnPrev.setImageDrawable(makeMxVectorIcon("prev", 24f))
        btnNext.setImageDrawable(makeMxVectorIcon("next", 24f))
        val playing = exoPlayer?.isPlaying == true || systemVideoView?.isPlaying == true
        btnPlayPause.setImageDrawable(makeMxVectorIcon(if (playing) "pause" else "play", 28f))

        btnSoundBoost.setCompoundDrawablesWithIntrinsicBounds(makeMxVectorIcon("eq", 22f), null, null, null)
        btnAspectRatio.setCompoundDrawablesWithIntrinsicBounds(makeMxVectorIcon("crop", 22f), null, null, null)
        audioCircleBtn?.setCompoundDrawablesWithIntrinsicBounds(makeMxVectorIcon("headphones", 22f), null, null, null)
        rotateCircleBtn?.setCompoundDrawablesWithIntrinsicBounds(makeMxVectorIcon("rotate", 22f), null, null, null)
    }

    private fun animatePressSpring(view: View) {
        view.animate().cancel()
        view.animate()
            .scaleX(0.86f)
            .scaleY(0.86f)
            .setDuration(75L)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                view.animate()
                    .scaleX(1.0f)
                    .scaleY(1.0f)
                    .setDuration(220L)
                    .setInterpolator(OvershootInterpolator(1.9f))
                    .start()
            }
            .start()
    }

    private fun animateControlsVisibility(visible: Boolean) {
        controlsOverlay.animate().cancel()
        val slideY = dp(18f).toFloat()

        if (visible) {
            if (controlsOverlay.visibility != View.VISIBLE) {
                controlsOverlay.visibility = View.VISIBLE
                controlsOverlay.alpha = 0f
                controlsOverlay.translationY = slideY
            }
            controlsOverlay.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(240L)
                .setInterpolator(DecelerateInterpolator(1.4f))
                .start()

            extraBar.post {
                for (i in 0 until extraBar.childCount) {
                    val child = extraBar.getChildAt(i)
                    child.animate().cancel()
                    child.alpha = 0f
                    child.translationY = -dp(10f).toFloat()
                    child.scaleX = 0.9f
                    child.scaleY = 0.9f
                    child.animate()
                        .alpha(1f)
                        .translationY(0f)
                        .scaleX(1f)
                        .scaleY(1f)
                        .setStartDelay((i * 28L).coerceAtMost(160L))
                        .setDuration(230L)
                        .setInterpolator(OvershootInterpolator(1.25f))
                        .start()
                }
            }
        } else {
            controlsOverlay.animate()
                .alpha(0f)
                .translationY(slideY * 0.7f)
                .setDuration(170L)
                .setInterpolator(AccelerateInterpolator(1.2f))
                .withEndAction {
                    if (!controlsVisible) {
                        controlsOverlay.visibility = View.GONE
                        controlsOverlay.translationY = 0f
                    }
                }
                .start()
        }
    }

    private fun animateFeedbackPop(message: String) {
        tvCenterFeedback.text = message
        tvCenterFeedback.animate().cancel()
        tvCenterFeedback.visibility = View.VISIBLE
        tvCenterFeedback.alpha = 0f
        tvCenterFeedback.scaleX = 0.82f
        tvCenterFeedback.scaleY = 0.82f
        tvCenterFeedback.translationY = dp(8f).toFloat()

        tvCenterFeedback.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .translationY(0f)
            .setDuration(180L)
            .setInterpolator(OvershootInterpolator(1.6f))
            .start()

        feedbackHandler.removeCallbacks(hideFeedbackRunnable)
        feedbackHandler.postDelayed({
            tvCenterFeedback.animate()
                .alpha(0f)
                .scaleX(0.92f)
                .scaleY(0.92f)
                .setDuration(150L)
                .withEndAction { tvCenterFeedback.visibility = View.GONE }
                .start()
        }, 850L)
    }

    private fun animateSeekThumb(active: Boolean) {
        val thumb = seekBar.thumb ?: return
        val targetScale = if (active) 1.28f else 1.0f
        ValueAnimator.ofFloat(if (active) 1.0f else 1.28f, targetScale).apply {
            duration = 160L
            interpolator = OvershootInterpolator(1.5f)
            addUpdateListener { va ->
                val s = va.animatedValue as Float
                val size = (dp(24f) * s).toInt().coerceAtLeast(dp(20f))
                thumb.setBounds(0, 0, size, size)
                seekBar.invalidate()
            }
            start()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun applyIosHyperAnimations() {
        for (i in 0 until extraBar.childCount) {
            extraBar.getChildAt(i).setOnTouchListener { v, event ->
                if (event.action == MotionEvent.ACTION_DOWN) animatePressSpring(v)
                false
            }
        }
        listOf(btnBack, btnPrev, btnPlayPause, btnNext, btnLock, btnRotate, btnCrop, btnZoom).forEach { b ->
            b.setOnTouchListener { v, event ->
                if (event.action == MotionEvent.ACTION_DOWN) animatePressSpring(v)
                false
            }
        }
    }

    private fun applySoundBoost(enabled: Boolean) {
        soundBoostEnabled = enabled
        val sessionId = currentAudioSessionId
        if (sessionId <= 0) return

        val gainMb = if (enabled) {
            val extraRatio = ((soundBoostPercent - 100).coerceAtLeast(0)) / 100f
            (extraRatio * 1500f).toInt().coerceAtLeast(600)
        } else {
            0
        }

        try {
            if (loudnessEnhancer == null) {
                loudnessEnhancer = LoudnessEnhancer(sessionId)
            }
            loudnessEnhancer?.setTargetGain(gainMb)
            loudnessEnhancer?.enabled = enabled
        } catch (_: Exception) {
        }
    }

    private fun releaseSoundBoost() {
        try {
            loudnessEnhancer?.enabled = false
            loudnessEnhancer?.release()
        } catch (_: Exception) {
        }
        loudnessEnhancer = null
    }

    private fun showCustomAspectDialog() {
        val labels = aspectPresets.map { it.first }.toTypedArray()
        val dialog = AlertDialog.Builder(this)
            .setTitle("Custom Aspect Ratio")
            .setSingleChoiceItems(labels, customAspectIndex) { d, which ->
                customAspectIndex = which
                applyCustomAspectRatio()
                applyTopCircleStyles()
                showCenterFeedback(aspectPresets[which].first)
                d.dismiss()
            }
            .create()
        dialog.show()
        ZenoMotion.animatePopup(dialog)
    }

    private fun applyCustomAspectRatio() {
        val targetRatio = aspectPresets.getOrElse(customAspectIndex) { aspectPresets.first() }.second
        val surface = playerView.videoSurfaceView ?: return
        val w = playerView.width
        val h = playerView.height
        if (w <= 0 || h <= 0) return

        if (targetRatio <= 0f) {
            surface.layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            applySurfaceScale(currentScale)
            return
        }

        val viewRatio = w.toFloat() / h.toFloat()
        val lp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        if (viewRatio > targetRatio) {
            lp.height = h
            lp.width = (h * targetRatio).toInt()
        } else {
            lp.width = w
            lp.height = (w / targetRatio).toInt()
        }
        lp.gravity = Gravity.CENTER
        surface.layoutParams = lp
        applySurfaceScale(currentScale)
    }

    private fun showSubtitleSyncDialog() {
        val currentIdx = syncDeltas.indexOfFirst { it == subtitleOffsetMs }.takeIf { it >= 0 } ?: 3
        val dialog = AlertDialog.Builder(this)
            .setTitle("Subtitle Sync")
            .setSingleChoiceItems(syncOptions, currentIdx) { d, which ->
                subtitleOffsetMs = syncDeltas[which]
                val subUri = externalSubtitleUri
                if (subUri != null && activeEngine == EngineMode.MEDIA3) {
                    reloadCurrentMediaWithSubtitle(subUri)
                }
                showCenterFeedback("Sub Sync: ${syncOptions[which]}")
                d.dismiss()
            }
            .create()
        dialog.show()
        ZenoMotion.animatePopup(dialog)
    }

    private fun reloadCurrentMediaWithSubtitle(sourceUri: Uri) {
        val player = exoPlayer ?: return
        val pos = player.currentPosition
        val shouldPlay = player.playWhenReady
        val currentUri = playlistUris.getOrNull(currentIndex) ?: intent?.data ?: return
        val effectiveSubUri = if (subtitleOffsetMs != 0L) {
            buildShiftedSrtUri(sourceUri, subtitleOffsetMs) ?: sourceUri
        } else {
            sourceUri
        }
        player.setMediaItem(buildMediaItem(currentUri, effectiveSubUri), pos)
        player.prepare()
        player.playWhenReady = shouldPlay
    }

    private fun buildShiftedSrtUri(sourceUri: Uri, offsetMs: Long): Uri? {
        if (offsetMs == 0L) return sourceUri
        return runCatching {
            val raw = contentResolver.openInputStream(sourceUri)?.bufferedReader()?.readText() ?: return null
            val shifted = shiftSrtTimestamps(raw, offsetMs)
            val outFile = File(cacheDir, "sync_sub_${currentIndex}.srt")
            outFile.writeText(shifted)
            Uri.fromFile(outFile)
        }.getOrNull()
    }

    private fun shiftSrtTimestamps(srt: String, offsetMs: Long): String {
        val regex = Regex("""(\d{2}):(\d{2}):(\d{2}),(\d{3})\s*-->\s*(\d{2}):(\d{2}):(\d{2}),(\d{3})""")
        fun toMs(h: String, m: String, s: String, ms: String): Long =
            h.toLong() * 3_600_000L + m.toLong() * 60_000L + s.toLong() * 1_000L + ms.toLong()

        fun fmt(totalMs: Long): String {
            val clamped = totalMs.coerceAtLeast(0L)
            val h = clamped / 3_600_000L
            val rem1 = clamped % 3_600_000L
            val m = rem1 / 60_000L
            val rem2 = rem1 % 60_000L
            val s = rem2 / 1_000L
            val ms = rem2 % 1_000L
            return "%02d:%02d:%02d,%03d".format(h, m, s, ms)
        }

        return regex.replace(srt) { match ->
            val (h1, m1, s1, ms1, h2, m2, s2, ms2) = match.destructured
            val start = (toMs(h1, m1, s1, ms1) + offsetMs).coerceAtLeast(0L)
            val end = (toMs(h2, m2, s2, ms2) + offsetMs).coerceAtLeast(start + 250L)
            "${fmt(start)} --> ${fmt(end)}"
        }
    }

    private fun startEngine(engine: EngineMode, startPositionMs: Long, playWhenReady: Boolean) {
        activeEngine = engine
        saveEngineMode(engine)
        releaseAllEngines()

        val activeUri = playlistUris.getOrNull(currentIndex)
        tvTitle.text = intent?.getStringExtra("video_title")
            ?: activeUri?.lastPathSegment
            ?: "Zeno Player"

        when (engine) {
            EngineMode.MEDIA3 -> {
                playerView.visibility = View.VISIBLE
                systemVideoView?.visibility = View.GONE
                buildMedia3Player(startPositionMs, playWhenReady)
            }
            EngineMode.SYSTEM_LIGHT -> {
                playerView.visibility = View.GONE
                val vv = systemVideoView ?: VideoView(this).also { created ->
                    created.layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                    val pvIdx = playerRoot.indexOfChild(playerView).coerceAtLeast(0)
                    playerRoot.addView(created, pvIdx)
                    systemVideoView = created
                }
                vv.visibility = View.VISIBLE
                if (activeUri != null) {
                    vv.setVideoURI(activeUri)
                    vv.setOnPreparedListener { mp ->
                        if (startPositionMs > 0L) mp.seekTo(startPositionMs.toInt().coerceAtMost(mp.duration.coerceAtLeast(0)))
                        val dur = mp.duration.coerceAtLeast(0)
                        seekBar.max = dur
                        tvTotalTime.text = formatTime(dur.toLong())
                        if (playWhenReady) mp.start()
                        applyTopCircleStyles()
                    }
                    vv.setOnCompletionListener {
                        btnPlayPause.setImageDrawable(makeMxVectorIcon("play", 28f))
                        setControlsVisible(true)
                    }
                }
                progressHandler.removeCallbacks(progressRunnable)
                progressHandler.post(progressRunnable)
            }
        }
    }

    private fun releaseAllEngines() {
        progressHandler.removeCallbacks(progressRunnable)
        releaseSoundBoost()
        currentAudioSessionId = 0
        exoPlayer?.release()
        exoPlayer = null
        systemVideoView?.stopPlayback()
    }

    private fun currentPositionMs(): Long = when (activeEngine) {
        EngineMode.MEDIA3 -> exoPlayer?.currentPosition ?: 0L
        EngineMode.SYSTEM_LIGHT -> systemVideoView?.currentPosition?.toLong() ?: 0L
    }

    private fun saveResumePosition(mediaId: String, engine: EngineMode, posMs: Long) {
        extrasPrefs.edit()
            .putLong("resume_${engine.name}_$mediaId", posMs.coerceAtLeast(0L))
            .putString("last_media_id", mediaId)
            .putLong("last_position_ms", posMs.coerceAtLeast(0L))
            .apply()
    }

    private fun loadResumePosition(mediaId: String, engine: EngineMode): Long =
        extrasPrefs.getLong("resume_${engine.name}_$mediaId", 0L)

    private fun addBookmark(mediaId: String, posMs: Long, note: String) {
        val set = extrasPrefs.getStringSet("bm_$mediaId", emptySet())?.toMutableSet() ?: mutableSetOf()
        set.add("$posMs|${note.replace("|", " ")}")
        extrasPrefs.edit().putStringSet("bm_$mediaId", set).apply()
    }

    private fun getBookmarks(mediaId: String): List<BookmarkEntry> {
        val set = extrasPrefs.getStringSet("bm_$mediaId", emptySet()) ?: emptySet()
        return set.mapNotNull { row ->
            val parts = row.split("|", limit = 2)
            val pos = parts.firstOrNull()?.toLongOrNull() ?: return@mapNotNull null
            BookmarkEntry(pos, parts.getOrElse(1) { "" })
        }.sortedBy { it.positionMs }
    }

    private fun showBookmarkDialog() {
        val id = currentMediaId()
        val pos = currentPositionMs()
        val list = getBookmarks(id)
        val input = EditText(this).apply { hint = "Note @ ${formatTime(pos)}" }
        val summary = if (list.isEmpty()) "No bookmarks yet." else
            list.joinToString("\n") { "${formatTime(it.positionMs)} — ${it.note}" }

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(12f), dp(20f), dp(4f))
            addView(TextView(this@PlayerActivity).apply { text = summary })
            addView(input)
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle("Timestamp Bookmarks")
            .setView(box)
            .setPositiveButton("Save") { _, _ ->
                addBookmark(id, pos, input.text.toString().trim())
                showCenterFeedback("Bookmark Saved")
            }
            .setNegativeButton("Close", null)
            .create()
        dialog.show()
        ZenoMotion.animatePopup(dialog)
    }

    private fun showFilterPresetDialog() {
        val names = filterPresets.map { it.name }.toTypedArray()
        val dialog = AlertDialog.Builder(this)
            .setTitle("Filter Presets")
            .setItems(names) { _, idx ->
                activePresetIndex = idx
                applyFilterPreset(idx, updateBrightness = !batterySaverEnabled)
                showCenterFeedback(filterPresets[idx].name)
            }
            .create()
        dialog.show()
        ZenoMotion.animatePopup(dialog)
    }

    private fun applyFilterPreset(index: Int, updateBrightness: Boolean) {
        val preset = filterPresets.getOrElse(index) { filterPresets.first() }
        filterOverlay.setBackgroundColor(preset.tintColor)
        if (updateBrightness && preset.brightness >= 0f) {
            val attrs = window.attributes
            attrs.screenBrightness = preset.brightness.coerceIn(0.15f, 1.0f)
            window.attributes = attrs
        }
    }

    private fun applyBatterySaverBrightness(enabled: Boolean) {
        val attrs = window.attributes
        if (enabled) {
            if (!extrasPrefs.contains("prev_brightness")) {
                val current = if (attrs.screenBrightness >= 0f) {
                    attrs.screenBrightness
                } else {
                    val sys = runCatching {
                        Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS)
                    }.getOrDefault(140)
                    (sys / 255f).coerceIn(0.15f, 1.0f)
                }
                extrasPrefs.edit().putFloat("prev_brightness", current).apply()
            }
            attrs.screenBrightness = 0.22f
        } else {
            val prev = extrasPrefs.getFloat(
                "prev_brightness",
                WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            )
            attrs.screenBrightness = prev
            extrasPrefs.edit().remove("prev_brightness").apply()
        }
        window.attributes = attrs
    }

    private fun exportHistoryReport() {
        val mediaId = currentMediaId()
        val pos = currentPositionMs()
        saveResumePosition(mediaId, activeEngine, pos)

        val dir = File(getExternalFilesDir(null) ?: filesDir, "exports").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val outFile = File(dir, "zeno_history_$stamp.txt")
        val bookmarks = getBookmarks(mediaId)

        val text = buildString {
            appendLine("Zeno Player Export")
            appendLine("Engine: ${activeEngine.name}")
            appendLine("Media: $mediaId")
            appendLine("Resume Position: ${formatTime(pos)} ($pos ms)")
            appendLine("Battery Saver: $batterySaverEnabled")
            appendLine("Sound Boost: $soundBoostEnabled ($soundBoostPercent%)")
            appendLine("Aspect Ratio: ${aspectPresets.getOrElse(customAspectIndex) { aspectPresets.first() }.first}")
            appendLine("Subtitle Sync Offset: ${subtitleOffsetMs} ms")
            appendLine("Filter Preset: ${filterPresets.getOrElse(activePresetIndex) { filterPresets.first() }.name}")
            appendLine("Bookmarks:")
            bookmarks.forEach { appendLine(" - ${formatTime(it.positionMs)} : ${it.note}") }
        }
        outFile.writeText(text)
        Toast.makeText(this, "Exported: ${outFile.name}", Toast.LENGTH_LONG).show()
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

    private fun buildMedia3Player(startPositionMs: Long, playWhenReady: Boolean) {
        progressHandler.removeCallbacks(progressRunnable)
        releaseSoundBoost()
        currentAudioSessionId = 0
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
        if (activeUri != null) {
            val subUri = externalSubtitleUri
            val effectiveSubUri = if (subUri != null && subtitleOffsetMs != 0L) {
                buildShiftedSrtUri(subUri, subtitleOffsetMs) ?: subUri
            } else {
                subUri
            }
            player.setMediaItem(buildMediaItem(activeUri, effectiveSubUri), startPositionMs)
            player.prepare()
            player.playWhenReady = playWhenReady
        }

        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                currentAudioSessionId = audioSessionId
                if (soundBoostEnabled) {
                    applySoundBoost(true)
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                btnPlayPause.setImageDrawable(makeMxVectorIcon(if (isPlaying) "pause" else "play", 28f))
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    val duration = player.duration.coerceAtLeast(0L)
                    seekBar.max = duration.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                    tvTotalTime.text = formatTime(duration)
                    if (customAspectIndex > 0) {
                        applyCustomAspectRatio()
                    }
                } else if (playbackState == Player.STATE_ENDED) {
                    btnPlayPause.setImageDrawable(makeMxVectorIcon("play", 28f))
                    if (player.repeatMode != Player.REPEAT_MODE_ONE) {
                        setControlsVisible(true)
                    }
                }
            }
        })

        progressHandler.post(progressRunnable)
    }

    private fun setupButtons() {
        btnBack.setOnClickListener { closeWithAnimation() }

        btnHw.setOnClickListener {
            val pos = currentPositionMs()
            val shouldPlay = exoPlayer?.playWhenReady ?: systemVideoView?.isPlaying ?: true
            saveResumePosition(currentMediaId(), activeEngine, pos)
            useHardwareDecoder = true
            setDecoderBadge(isHw = true)
            startEngine(EngineMode.MEDIA3, pos, shouldPlay)
            applyTopCircleStyles()
            showCenterFeedback("HW (Media3) Locked")
            scheduleHideControls()
        }

        btnSw.setOnClickListener {
            val pos = currentPositionMs()
            val shouldPlay = exoPlayer?.playWhenReady ?: systemVideoView?.isPlaying ?: true
            saveResumePosition(currentMediaId(), activeEngine, pos)
            useHardwareDecoder = false
            setDecoderBadge(isHw = false)
            startEngine(EngineMode.SYSTEM_LIGHT, pos, shouldPlay)
            applyTopCircleStyles()
            showCenterFeedback("SW (System Light) Locked")
            scheduleHideControls()
        }

        btnAudio.setOnClickListener {
            val player = exoPlayer
            if (player == null) {
                showCenterFeedback("Audio Picker: Media3 Only")
                return@setOnClickListener
            }
            val audioGroups = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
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
                    val fmt = group.getTrackFormat(tIdx)
                    val lang = fmt.language ?: "Track ${gIdx + 1}"
                    val ch = fmt.channelCount.takeIf { it > 0 }?.let { "${it}ch" } ?: ""
                    val label = (fmt.label?.let { "$it ($lang)" } ?: "Audio ($lang $ch)").trim()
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

            val dialog = AlertDialog.Builder(this)
                .setTitle("Audio")
                .setItems(labels.toTypedArray()) { _, which -> actions[which].invoke() }
                .create()
            dialog.show()
            ZenoMotion.animatePopup(dialog)
            scheduleHideControls()
        }

        btnSubtitle.setOnClickListener {
            val player = exoPlayer
            if (player == null) {
                subtitlePickerLauncher.launch(arrayOf("*/*"))
                return@setOnClickListener
            }
            val textGroups = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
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

            val dialog = AlertDialog.Builder(this)
                .setTitle("Subtitles")
                .setItems(labels.toTypedArray()) { _, which -> actions[which].invoke() }
                .create()
            dialog.show()
            ZenoMotion.animatePopup(dialog)
            scheduleHideControls()
        }

        btnSpeed.setOnClickListener {
            speedIndex = (speedIndex + 1) % speeds.size
            val speed = speeds[speedIndex]
            exoPlayer?.playbackParameters = PlaybackParameters(speed)
            val label = "${speed.toString().removeSuffix(".0")}X"
            btnSpeed.text = label
            (extraBar.tag as? Button)?.text = label
            showCenterFeedback("${speed}X")
            scheduleHideControls()
        }

        btnCrop.setOnClickListener {
            customAspectIndex = 0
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
            saveResumePosition(currentMediaId(), activeEngine, currentPositionMs())
            val player = exoPlayer
            if (playlistUris.size > 1 && (player?.currentPosition ?: 0L) < 3_000L) {
                currentIndex = if (currentIndex - 1 < 0) playlistUris.lastIndex else currentIndex - 1
                externalSubtitleUri = null
                subtitleOffsetMs = 0L
                startEngine(activeEngine, 0L, true)
                showCenterFeedback("Previous Video")
            } else {
                player?.seekTo((player.currentPosition - 10_000L).coerceAtLeast(0L))
                showCenterFeedback("-10s")
            }
            scheduleHideControls()
        }

        btnNext.setOnClickListener {
            saveResumePosition(currentMediaId(), activeEngine, currentPositionMs())
            if (playlistUris.size > 1) {
                currentIndex = (currentIndex + 1) % playlistUris.size
                externalSubtitleUri = null
                subtitleOffsetMs = 0L
                startEngine(activeEngine, 0L, true)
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
            if (currentScale in 0.98f..1.02f && customAspectIndex == 0) {
                playerView.videoSurfaceView?.let { ZenoMotion.pulseVideoSurface(it, 0.012f) }
            }
            when (activeEngine) {
                EngineMode.MEDIA3 -> {
                    val player = exoPlayer ?: return@setOnClickListener
                    if (player.isPlaying) {
                        player.pause()
                    } else {
                        if (player.playbackState == Player.STATE_ENDED) player.seekTo(0L)
                        player.playWhenReady = true
                        player.play()
                    }
                }
                EngineMode.SYSTEM_LIGHT -> {
                    val vv = systemVideoView ?: return@setOnClickListener
                    if (vv.isPlaying) vv.pause() else vv.start()
                }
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

        btnLock.setOnClickListener { setLockedState(true) }
        btnUnlockFloating.setOnClickListener { setLockedState(false) }

        btnZoom.setOnClickListener {
            currentScale = if (currentScale > 1.05f || currentScale < 0.95f) 1.0f else 1.5f
            applySurfaceScale(currentScale)
            showCenterFeedback("Zoom ${(currentScale * 100).toInt()}%")
            scheduleHideControls()
        }

        btnFullScale.setOnClickListener {
            customAspectIndex = 0
            resetPinchZoom()
            resizeModeIndex = 2
            playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            showCenterFeedback("Full Scale")
            scheduleHideControls()
        }

        btnFullscreenResize.setOnClickListener {
            customAspectIndex = 0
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
                animateSeekThumb(true)
            }

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                isSeeking = false
                animateSeekThumb(false)
                val target = (seekBar?.progress ?: 0).toLong()
                when (activeEngine) {
                    EngineMode.MEDIA3 -> exoPlayer?.seekTo(target)
                    EngineMode.SYSTEM_LIGHT -> systemVideoView?.seekTo(target.toInt())
                }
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
            ZenoMotion.playUnlockReveal(playerRoot)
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
                    val width = playerRoot.width.takeIf { it > 0 } ?: 1
                    val seekDeltaMs = 10_000L

                    when {
                        e.x < width * 0.35f -> {
                            val target = (currentPositionMs() - seekDeltaMs).coerceAtLeast(0L)
                            when (activeEngine) {
                                EngineMode.MEDIA3 -> exoPlayer?.seekTo(target)
                                EngineMode.SYSTEM_LIGHT -> systemVideoView?.seekTo(target.toInt())
                            }
                            showCenterFeedback("-10s")
                        }
                        e.x > width * 0.65f -> {
                            val duration = when (activeEngine) {
                                EngineMode.MEDIA3 -> exoPlayer?.duration?.takeIf { it > 0 } ?: Long.MAX_VALUE
                                EngineMode.SYSTEM_LIGHT -> systemVideoView?.duration?.takeIf { it > 0 }?.toLong() ?: Long.MAX_VALUE
                            }
                            val target = (currentPositionMs() + seekDeltaMs).coerceAtMost(duration)
                            when (activeEngine) {
                                EngineMode.MEDIA3 -> exoPlayer?.seekTo(target)
                                EngineMode.SYSTEM_LIGHT -> systemVideoView?.seekTo(target.toInt())
                            }
                            showCenterFeedback("+10s")
                        }
                        else -> {
                            val player = exoPlayer
                            val isZoomedOrShrunk = currentScale > 1.05f || currentScale < 0.95f
                            if (isZoomedOrShrunk || playerView.resizeMode != AspectRatioFrameLayout.RESIZE_MODE_FIT || customAspectIndex > 0) {
                                customAspectIndex = 0
                                resetPinchZoom()
                                resizeModeIndex = 0
                                playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                applyCustomAspectRatio()
                                applyTopCircleStyles()
                                showCenterFeedback("Reset 100%")
                            } else if (player != null) {
                                if (player.playbackState == Player.STATE_ENDED) {
                                    player.seekTo(0L)
                                    player.playWhenReady = true
                                    player.play()
                                } else if (player.isPlaying) {
                                    player.pause()
                                } else {
                                    player.play()
                                }
                            } else {
                                val vv = systemVideoView
                                if (vv != null) {
                                    if (vv.isPlaying) vv.pause() else vv.start()
                                }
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
        val target: View = when (activeEngine) {
            EngineMode.MEDIA3 -> playerView.videoSurfaceView ?: playerView
            EngineMode.SYSTEM_LIGHT -> systemVideoView ?: playerView
        }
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
        animateControlsVisibility(visible)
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
        animateFeedbackPop(message)
    }

    private fun updateProgress() {
        if (isSeeking) return
        val pos = currentPositionMs().coerceAtLeast(0L)
        seekBar.progress = pos.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        tvCurrentTime.text = formatTime(pos)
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

    override fun onPause() {
        super.onPause()
        saveResumePosition(currentMediaId(), activeEngine, currentPositionMs())
        exoPlayer?.pause()
    }

    override fun onStop() {
        super.onStop()
        saveResumePosition(currentMediaId(), activeEngine, currentPositionMs())
    }

    override fun onDestroy() {
        super.onDestroy()
        hideControlsHandler.removeCallbacks(hideControlsRunnable)
        progressHandler.removeCallbacks(progressRunnable)
        feedbackHandler.removeCallbacks(hideFeedbackRunnable)
        unlockBtnHandler.removeCallbacks(hideUnlockBtnRunnable)
        releaseAllEngines()
        systemVideoView = null
    }

    private fun dp(value: Float): Int = (value * resources.displayMetrics.density).toInt()
}
