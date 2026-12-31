package com.kaveenthsara.zenoplayer

import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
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
    private lateinit var btnBatterySaver: Button
    private lateinit var btnFilterPreset: Button
    private lateinit var btnBookmark: Button
    private lateinit var btnExportHistory: Button
    private lateinit var btnSoundBoost: Button
    private lateinit var btnAspectRatio: Button
    private lateinit var btnSubtitleSync: Button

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
    private var controlsVisible = true
    private var isSeeking = false
    private var speedIndex = 0
    private val speeds = floatArrayOf(1.0f, 1.25f, 1.5f, 2.0f, 0.75f)

    private var currentScale = 1.0f
    private val minScale = 0.6f
    private val maxScale = 3.0f
    private var resizeModeIndex = 0

    private val extrasPrefs by lazy { getSharedPreferences("zeno_player_extras", MODE_PRIVATE) }
    private var extraControlsVisible: Boolean
        get() = extrasPrefs.getBoolean("extra_controls_visible", true)
        set(value) = extrasPrefs.edit().putBoolean("extra_controls_visible", value).apply()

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
        hideSystemBars()

        activeEngine = loadSavedEngine()
        useHardwareDecoder = (activeEngine == EngineMode.MEDIA3)
        val resumePos = loadResumePosition(currentMediaId(), activeEngine)

        startEngine(activeEngine, startPositionMs = resumePos, playWhenReady = true)
        setDecoderBadge(isHw = activeEngine == EngineMode.MEDIA3)
        applySquircleStyles()
        applyFilterPreset(activePresetIndex, updateBrightness = !batterySaverEnabled)
        if (batterySaverEnabled) {
            applyBatterySaverBrightness(true)
        }
        applyExtraControlsVisibility(animate = false)

        playerView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (customAspectIndex > 0) {
                applyCustomAspectRatio()
            }
        }

        setupButtons()
        setupPlayerGestures()
        setControlsVisible(true)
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
                marginStart = dp(10f)
                marginEnd = dp(10f)
            }
        }

        extraBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(2f), dp(4f), dp(2f), dp(4f))
        }

        btnToggleExtras = makeMiniSquircleButton(">") {
            extraControlsVisible = !extraControlsVisible
            applyExtraControlsVisibility(animate = true)
            showCenterFeedback(if (extraControlsVisible) "Extras Shown" else "Extras Hidden")
            scheduleHideControls()
        }
        btnBatterySaver = makeMiniSquircleButton("BAT") {
            val next = !batterySaverEnabled
            batterySaverEnabled = next
            applyBatterySaverBrightness(next)
            applySquircleStyles()
            showCenterFeedback(if (next) "Battery Saver ON" else "Battery Saver OFF")
            scheduleHideControls()
        }
        btnFilterPreset = makeMiniSquircleButton("FX") {
            showFilterPresetDialog()
            scheduleHideControls()
        }
        btnBookmark = makeMiniSquircleButton("BM") {
            showBookmarkDialog()
            scheduleHideControls()
        }
        btnExportHistory = makeMiniSquircleButton("EXP") {
            exportHistoryReport()
            scheduleHideControls()
        }
        btnSoundBoost = makeMiniSquircleButton("BOOST") {
            if (activeEngine != EngineMode.MEDIA3) {
                showCenterFeedback("Boost: Media3 Only")
            } else {
                val next = !soundBoostEnabled
                if (next && soundBoostPercent <= 100) {
                    soundBoostPercent = 150
                }
                applySoundBoost(next)
                applySquircleStyles()
                showCenterFeedback(if (soundBoostEnabled) "Boost ${soundBoostPercent}%" else "Boost OFF")
            }
            scheduleHideControls()
        }
        btnAspectRatio = makeMiniSquircleButton("AR") {
            showCustomAspectDialog()
            scheduleHideControls()
        }
        btnSubtitleSync = makeMiniSquircleButton("SYNC") {
            showSubtitleSyncDialog()
            scheduleHideControls()
        }

        extraBar.addView(btnToggleExtras)
        extraBar.addView(btnBatterySaver)
        extraBar.addView(btnFilterPreset)
        extraBar.addView(btnBookmark)
        extraBar.addView(btnExportHistory)
        extraBar.addView(btnSoundBoost)
        extraBar.addView(btnAspectRatio)
        extraBar.addView(btnSubtitleSync)

        extraScroll.addView(extraBar)
        controlsOverlay.addView(extraScroll)
    }

    private fun makeMiniSquircleButton(label: String, onClick: () -> Unit): Button = Button(this).apply {
        text = label
        textSize = 11f
        setTextColor(Color.WHITE)
        minWidth = 0
        minimumWidth = 0
        minHeight = 0
        minimumHeight = 0
        setPadding(dp(10f), dp(5f), dp(10f), dp(5f))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34f)).apply {
            marginEnd = dp(6f)
        }
        setOnClickListener { onClick() }
    }

    private fun makeSquircleDrawable(active: Boolean, radiusDp: Float = 15f): GradientDrawable {
        val radius = dp(radiusDp).toFloat()
        val stroke = dp(1.2f)
        return if (active) {
            GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(
                    Color.parseColor("#6648B874"),
                    Color.parseColor("#CC14472B"),
                    Color.parseColor("#E6081A10")
                )
            ).apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = radius
                setStroke(stroke, Color.parseColor("#B88CE8A9"))
            }
        } else {
            GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(
                    Color.parseColor("#66232926"),
                    Color.parseColor("#880E1210")
                )
            ).apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = radius
                setStroke(stroke, Color.parseColor("#59D8E6DE"))
            }
        }
    }

    private fun applySquircleStyles() {
        btnToggleExtras.background = makeSquircleDrawable(active = extraControlsVisible)
        btnBatterySaver.background = makeSquircleDrawable(active = batterySaverEnabled)
        btnFilterPreset.background = makeSquircleDrawable(active = activePresetIndex > 0)
        btnBookmark.background = makeSquircleDrawable(active = getBookmarks(currentMediaId()).isNotEmpty())
        btnExportHistory.background = makeSquircleDrawable(active = false)
        btnSoundBoost.background = makeSquircleDrawable(active = soundBoostEnabled)
        btnAspectRatio.background = makeSquircleDrawable(active = customAspectIndex > 0)
        btnSubtitleSync.background = makeSquircleDrawable(active = subtitleOffsetMs != 0L)

        val playerButtons = listOf(
            btnSpeed, btnCrop, btnRotate, btnPrev, btnNext,
            btnZoom, btnFullScale, btnFullscreenResize
        )
        playerButtons.forEach { view ->
            view.background = makeSquircleDrawable(active = false, radiusDp = 16f)
        }
        btnLock.background = makeSquircleDrawable(active = isLocked, radiusDp = 16f)
        btnRepeat.background = makeSquircleDrawable(active = btnRepeat.isSelected, radiusDp = 16f)
        btnPlayPause.background = makeSquircleDrawable(active = exoPlayer?.isPlaying == true, radiusDp = 18f)
    }

    private fun applyExtraControlsVisibility(animate: Boolean) {
        val collapsible = listOf(
            btnBatterySaver, btnFilterPreset, btnBookmark, btnExportHistory,
            btnSoundBoost, btnAspectRatio, btnSubtitleSync
        )
        val visible = extraControlsVisible
        collapsible.forEach { btn ->
            btn.animate().cancel()
            if (visible) {
                btn.visibility = View.VISIBLE
                if (animate) {
                    btn.alpha = 0f
                    btn.translationX = -dp(14f).toFloat()
                    btn.animate().alpha(1f).translationX(0f).setDuration(150L).start()
                } else {
                    btn.alpha = 1f
                    btn.translationX = 0f
                }
            } else {
                if (animate) {
                    btn.animate().alpha(0f).translationX(-dp(14f).toFloat()).setDuration(120L)
                        .withEndAction {
                            btn.visibility = View.GONE
                            btn.alpha = 1f
                            btn.translationX = 0f
                        }.start()
                } else {
                    btn.visibility = View.GONE
                }
            }
        }
        btnToggleExtras.text = if (visible) "<" else ">"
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
        AlertDialog.Builder(this)
            .setTitle("Custom Aspect Ratio")
            .setSingleChoiceItems(labels, customAspectIndex) { dialog, which ->
                customAspectIndex = which
                applyCustomAspectRatio()
                applySquircleStyles()
                showCenterFeedback(aspectPresets[which].first)
                dialog.dismiss()
            }
            .show()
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
        AlertDialog.Builder(this)
            .setTitle("Subtitle Sync")
            .setSingleChoiceItems(syncOptions, currentIdx) { dialog, which ->
                subtitleOffsetMs = syncDeltas[which]
                val subUri = externalSubtitleUri
                if (subUri != null && activeEngine == EngineMode.MEDIA3) {
                    reloadCurrentMediaWithSubtitle(subUri)
                }
                applySquircleStyles()
                showCenterFeedback("Sub Sync: ${syncOptions[which]}")
                dialog.dismiss()
            }
            .show()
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
            val start = toMs(h1, m1, s1, ms1) + offsetMs
            val end = toMs(h2, m2, s2, ms2) + offsetMs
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
                        if (startPositionMs > 0L) mp.seekTo(startPositionMs.toInt())
                        seekBar.max = mp.duration.coerceAtLeast(0)
                        tvTotalTime.text = formatTime(mp.duration.coerceAtLeast(0).toLong())
                        if (playWhenReady) mp.start()
                        applySquircleStyles()
                    }
                    vv.setOnCompletionListener {
                        btnPlayPause.setImageResource(android.R.drawable.ic_media_play)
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

        AlertDialog.Builder(this)
            .setTitle("Timestamp Bookmarks")
            .setView(box)
            .setPositiveButton("Save") { _, _ ->
                addBookmark(id, pos, input.text.toString().trim())
                applySquircleStyles()
                showCenterFeedback("Bookmark Saved")
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun showFilterPresetDialog() {
        val names = filterPresets.map { it.name }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Filter Presets")
            .setItems(names) { _, idx ->
                activePresetIndex = idx
                applyFilterPreset(idx, updateBrightness = !batterySaverEnabled)
                applySquircleStyles()
                showCenterFeedback(filterPresets[idx].name)
            }
            .show()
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
                btnPlayPause.setImageResource(
                    if (isPlaying) android.R.drawable.ic_media_pause
                    else android.R.drawable.ic_media_play
                )
                applySquircleStyles()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    val duration = player.duration.coerceAtLeast(0L)
                    seekBar.max = duration.toInt()
                    tvTotalTime.text = formatTime(duration)
                    if (customAspectIndex > 0) {
                        applyCustomAspectRatio()
                    }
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
            val pos = currentPositionMs()
            val shouldPlay = exoPlayer?.playWhenReady ?: systemVideoView?.isPlaying ?: true
            saveResumePosition(currentMediaId(), activeEngine, pos)
            useHardwareDecoder = true
            setDecoderBadge(isHw = true)
            startEngine(EngineMode.MEDIA3, pos, shouldPlay)
            applySquircleStyles()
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
            applySquircleStyles()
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

            AlertDialog.Builder(this)
                .setTitle("Audio")
                .setItems(labels.toTypedArray()) { _, which -> actions[which].invoke() }
                .show()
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
            customAspectIndex = 0
            resetPinchZoom()
            resizeModeIndex = (resizeModeIndex + 1) % 3
            playerView.resizeMode = when (resizeModeIndex) {
                0 -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                1 -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                else -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            }
            applySquircleStyles()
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
            applySquircleStyles()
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
            applySquircleStyles()
            scheduleHideControls()
        }

        btnPlayPause.setOnClickListener {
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
            applySquircleStyles()
            scheduleHideControls()
        }

        btnRepeat.setOnClickListener {
            val player = exoPlayer ?: return@setOnClickListener
            val nextRepeat = player.repeatMode != Player.REPEAT_MODE_ONE
            btnRepeat.isSelected = nextRepeat
            player.repeatMode = if (nextRepeat) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            applySquircleStyles()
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
            applySquircleStyles()
            showCenterFeedback("Full Scale")
            scheduleHideControls()
        }

        btnFullscreenResize.setOnClickListener {
            customAspectIndex = 0
            resetPinchZoom()
            resizeModeIndex = 0
            playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            hideSystemBars()
            applySquircleStyles()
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
        applySquircleStyles()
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
                                applySquircleStyles()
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
        if (isSeeking) return
        val pos = currentPositionMs().coerceAtLeast(0L)
        seekBar.progress = pos.toInt()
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
