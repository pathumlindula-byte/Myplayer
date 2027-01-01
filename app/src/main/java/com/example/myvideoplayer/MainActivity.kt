package com.kaveenthsara.zenoplayer

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.text.LineBreaker
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.InputType
import android.text.TextUtils
import android.util.LruCache
import android.util.Size
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.appcompat.widget.SwitchCompat
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.core.os.LocaleListCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private data class VideoItem(
        val uri: Uri,
        val title: String,
        val fileName: String,
        val durationMs: Long
    )

    private companion object {
        const val DOOM_MAGIC_GLOW = "#45E388"
        const val DOOM_MAGIC_MID = "#1B6B3E"
        const val DOOM_STEEL = "#CBE5D6"
        const val DOOM_SUBTEXT = "#B6D6C4"
        const val DOOM_WARN_TEXT = "#FFC2C2"
        const val DOOM_OK_TEXT = "#9EFFC8"
    }

    private val extrasPrefs by lazy { getSharedPreferences("zeno_player_extras", MODE_PRIVATE) }
    private val mainHandler = Handler(Looper.getMainLooper())
    private val thumbExecutor = Executors.newFixedThreadPool(3)
    private val thumbCache = object : LruCache<String, Bitmap>(80) {}

    private var btnScan: Button? = null
    private var btnSettingsView: View? = null
    private var btnBatteryView: View? = null
    private var pinActionBar: LinearLayout? = null

    private var cachedFolders: Map<String, List<VideoItem>> = emptyMap()
    private val selectedFolders = LinkedHashSet<String>()
    private var selectionMode = false
    private var lastScanMessage: String = "Scanning videos..."

    private var activeFolderName: String? = null
    private var fullScreenFolderView: View? = null

    private var isUnlockedThisSession = false
    private var isPromptShowing = false
    private var isLanguageDialogShowing = false
    private var isPinDialogShowing = false

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            loadVideoFolders()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching {
            val layoutId = resources.getIdentifier("activity_main", "layout", packageName)
            if (layoutId != 0) setContentView(layoutId) else setContentView(buildFallbackRootLayout())
        }.onFailure {
            setContentView(buildFallbackRootLayout())
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (activeFolderName != null) {
                    closeFolderFullScreen()
                } else if (selectionMode) {
                    exitSelectionMode()
                    renderFolders()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        runCatching { applySafeHeaderInsets() }
        runCatching { bindHeaderButtons() }
        runCatching { setupPinActionBar() }
        runCatching { applyHeaderButtonStyles() }
        runCatching { attachHeaderPressAnimations() }
        runCatching { applyAppLanguage(currentLang()) }
        runCatching { applyPowerSavingBrightness(extrasPrefs.getBoolean("battery_saver_enabled", false)) }
        runCatching { animateRootEntrance() }

        if (!extrasPrefs.getBoolean("language_selected", false)) {
            mainHandler.post { showFirstLaunchLanguageDialog() }
        } else {
            ensureMediaPermissionAndScan()
        }
    }

    override fun onResume() {
        super.onResume()
        runCatching { applyHeaderButtonStyles() }
        runCatching { applyPowerSavingBrightness(extrasPrefs.getBoolean("battery_saver_enabled", false)) }
        window?.decorView?.findViewWithTag<View>("zeno_floating_actions")?.bringToFront()
        pinActionBar?.let { if (it.visibility == View.VISIBLE) it.bringToFront() }
        fullScreenFolderView?.bringToFront()
        if (extrasPrefs.getBoolean("language_selected", false)) {
            enforceAppLockIfNeeded()
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        thumbExecutor.shutdownNow()
        super.onDestroy()
    }

    private fun animateRootEntrance() {
        val contentRoot = window?.decorView?.findViewById<ViewGroup>(android.R.id.content) ?: return
        val firstChild = contentRoot.getChildAt(0) ?: return
        firstChild.alpha = 0f
        firstChild.translationY = dp(18f).toFloat()
        firstChild.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(300L)
            .setInterpolator(DecelerateInterpolator(1.5f))
            .start()
    }

    private fun animatePressSpring(view: View) {
        view.animate().cancel()
        view.animate()
            .scaleX(0.92f)
            .scaleY(0.92f)
            .setDuration(75L)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                view.animate()
                    .scaleX(1.0f)
                    .scaleY(1.0f)
                    .setDuration(210L)
                    .setInterpolator(OvershootInterpolator(1.8f))
                    .start()
            }
            .start()
    }

    private fun attachPressAnimation(view: View) {
        view.setOnTouchListener { v, event ->
            if (event.action == MotionEvent.ACTION_DOWN) {
                animatePressSpring(v)
            }
            false
        }
    }

    private fun attachHeaderPressAnimations() {
        listOfNotNull(btnScan, btnSettingsView, btnBatteryView).forEach { attachPressAnimation(it) }
    }

    private fun animateListStagger(container: ViewGroup) {
        for (i in 0 until container.childCount) {
            val child = container.getChildAt(i)
            child.animate().cancel()
            child.alpha = 0f
            child.translationY = dp(22f).toFloat()
            child.scaleX = 0.97f
            child.scaleY = 0.97f
            child.animate()
                .alpha(1f)
                .translationY(0f)
                .scaleX(1f)
                .scaleY(1f)
                .setStartDelay((i * 32L).coerceAtMost(280L))
                .setDuration(250L)
                .setInterpolator(DecelerateInterpolator(1.4f))
                .start()
        }
    }

    private fun animateDialogCard(card: View) {
        card.alpha = 0f
        card.scaleX = 0.88f
        card.scaleY = 0.88f
        card.translationY = dp(16f).toFloat()
        card.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .translationY(0f)
            .setDuration(240L)
            .setInterpolator(OvershootInterpolator(1.25f))
            .start()
    }

    private fun dismissDialogAnimated(dialog: AlertDialog?, card: View, onAfterDismiss: (() -> Unit)? = null) {
        val dlg = dialog ?: run {
            onAfterDismiss?.invoke()
            return
        }
        if (!dlg.isShowing) {
            onAfterDismiss?.invoke()
            return
        }
        card.animate().cancel()
        card.animate()
            .alpha(0f)
            .scaleX(0.90f)
            .scaleY(0.90f)
            .translationY(dp(14f).toFloat())
            .setDuration(170L)
            .setInterpolator(AccelerateDecelerateInterpolator())
            .withEndAction {
                runCatching { dlg.dismiss() }
                card.alpha = 1f
                card.scaleX = 1f
                card.scaleY = 1f
                card.translationY = 0f
                onAfterDismiss?.invoke()
            }
            .start()
    }

    private fun currentLang(): String = extrasPrefs.getString("app_language", "system") ?: "system"

    private fun tr(en: String, si: String): String =
        if (currentLang() == "si") si else en

    private fun applyAppLanguage(tag: String) {
        val locales = when (tag) {
            "system" -> LocaleListCompat.getEmptyLocaleList()
            else -> LocaleListCompat.forLanguageTags(tag)
        }
        AppCompatDelegate.setApplicationLocales(locales)
        btnScan?.text = tr("SCAN", "ස්කෑන්")
        updatePinActionBar()
        renderFolders()
    }

    private fun clearTint(v: View) {
        ViewCompat.setBackgroundTintList(v, null)
    }

    private fun styleDialogWindow(dialog: AlertDialog, dim: Float = 0.24f) {
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setDimAmount(dim)
            clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
        }
    }

    private fun showAnimatedDialog(dialog: AlertDialog, card: View) {
        runCatching { dialog.show() }
        animateDialogCard(card)
    }

    private fun resolveGearIconRes(): Int {
        val candidates = listOf(
            "ic_menu_manage",
            "ic_settings",
            "baseline_settings_24"
        )
        for (name in candidates) {
            val drId = resources.getIdentifier(name, "drawable", packageName)
            if (drId != 0) return drId
        }
        return android.R.drawable.ic_menu_preferences
    }

    private fun buildFallbackRootLayout(): FrameLayout = FrameLayout(this).apply {
        setBackgroundColor(Color.parseColor("#050D08"))
        val header = LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16f), dp(14f), dp(16f), dp(12f))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val titleCol = LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleCol.addView(TextView(this@MainActivity).apply {
            text = "Zeno Player"
            textSize = 22f
            setTextColor(Color.WHITE)
        })
        titleCol.addView(TextView(this@MainActivity).apply {
            text = "by Kaveen Thathsara"
            textSize = 12f
            setTextColor(Color.parseColor(DOOM_SUBTEXT))
        })
        val scanBtn = Button(this@MainActivity).apply {
            id = View.generateViewId()
            tag = "zeno_scan_btn"
            text = tr("SCAN", "ස්කෑන්")
            setTextColor(Color.WHITE)
        }
        header.addView(titleCol)
        header.addView(scanBtn)
        addView(header)

        val scroll = ScrollView(this@MainActivity).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            ).apply {
                topMargin = dp(112f)
                bottomMargin = dp(96f)
                marginStart = dp(14f)
                marginEnd = dp(14f)
            }
        }
        val box = LinearLayout(this@MainActivity).apply {
            tag = "zeno_fallback_folders"
            orientation = LinearLayout.VERTICAL
        }
        scroll.addView(box)
        addView(scroll)
    }

    private fun applySafeHeaderInsets() {
        val contentRoot = window?.decorView?.findViewById<ViewGroup>(android.R.id.content) ?: return
        val firstChild = contentRoot.getChildAt(0) ?: return
        val baseLeft = firstChild.paddingLeft
        val baseRight = firstChild.paddingRight
        val baseBottom = firstChild.paddingBottom

        ViewCompat.setOnApplyWindowInsetsListener(firstChild) { v, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val topPad = (sysBars.top + dp(18f)).coerceAtLeast(dp(44f))
            v.setPadding(
                baseLeft + sysBars.left,
                topPad,
                baseRight + sysBars.right,
                baseBottom + sysBars.bottom
            )
            syncFolderContainerTopMargin(topPad)
            insets
        }
        ViewCompat.requestApplyInsets(firstChild)
    }

    private fun syncFolderContainerTopMargin(topPad: Int) {
        val container = findFolderContainer() ?: return
        val target = (container.parent as? ScrollView) ?: container
        val lp = target.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        val minTop = topPad + dp(78f)
        if (lp.topMargin < minTop) {
            lp.topMargin = minTop
            target.layoutParams = lp
        }
    }

    private fun pinnedSet(): MutableSet<String> =
        extrasPrefs.getStringSet("pinned_folders", emptySet())?.toMutableSet() ?: mutableSetOf()

    private fun savePinnedSet(set: Set<String>) {
        extrasPrefs.edit().putStringSet("pinned_folders", set.toSet()).apply()
    }

    private fun pinnedVideosSet(): MutableSet<String> =
        extrasPrefs.getStringSet("pinned_videos", emptySet())?.toMutableSet() ?: mutableSetOf()

    private fun savePinnedVideosSet(set: Set<String>) {
        extrasPrefs.edit().putStringSet("pinned_videos", set.toSet()).apply()
    }

    private fun makeGlass25DDrawable(active: Boolean): LayerDrawable {
        val radius = dp(16f).toFloat()
        val glowOuter = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setStroke(
                dp(2.5f),
                if (active) Color.parseColor("#8C45E388") else Color.parseColor("#4D45E388")
            )
            setColor(Color.TRANSPARENT)
        }
        val glassBody = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            if (active) intArrayOf(
                Color.parseColor("#9419663A"),
                Color.parseColor("#8C0B331C")
            ) else intArrayOf(
                Color.parseColor("#750F3820"),
                Color.parseColor("#6E071C10")
            )
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(14.5f).toFloat()
            setStroke(
                dp(1.2f),
                if (active) Color.parseColor("#E07AF5AE") else Color.parseColor("#8C45E388")
            )
        }
        val sheen = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.parseColor("#2EE8FFF1"), Color.parseColor("#00FFFFFF"))
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadii = floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f)
        }
        return LayerDrawable(arrayOf(glowOuter, glassBody, sheen)).apply {
            setLayerInset(1, dp(1f), dp(1f), dp(1f), dp(1f))
            setLayerInset(2, dp(2f), dp(1.5f), dp(2f), dp(18f))
        }
    }

    private fun makeSquircleDrawable(active: Boolean): GradientDrawable = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        if (active) intArrayOf(
            Color.parseColor("#7A175933"),
            Color.parseColor("#700B2E1A")
        ) else intArrayOf(
            Color.parseColor("#5C0D2918"),
            Color.parseColor("#5207170E")
        )
    ).apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(16f).toFloat()
        setStroke(
            dp(1.2f),
            if (active) Color.parseColor("#CC68EB9E") else Color.parseColor("#7A45E388")
        )
    }

    private fun makePlayButtonDrawable(): LayerDrawable = makeGlass25DDrawable(true)

    private fun makeSettingsCardDrawable(): LayerDrawable {
        val radius = dp(24f).toFloat()
        val softHalo = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setStroke(dp(4f), Color.parseColor("#A645E388"))
            setColor(Color.TRANSPARENT)
        }
        val body = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(
                Color.parseColor("#D30C331D"),
                Color.parseColor("#DC071E11"),
                Color.parseColor("#E504120A")
            )
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(22f).toFloat()
            setStroke(dp(1.5f), Color.parseColor("#F07AF5AE"))
        }
        return LayerDrawable(arrayOf(softHalo, body)).apply {
            setLayerInset(1, dp(2f), dp(2f), dp(2f), dp(2f))
        }
    }

    private fun showFirstLaunchLanguageDialog() {
        if (isLanguageDialogShowing || isFinishing || isDestroyed) return
        isLanguageDialogShowing = true

        val tags = arrayOf("en", "si", "ta", "hi", "es", "fr", "ar", "zh", "ja", "system")
        val labels = arrayOf(
            "English",
            "සිංහල (Sinhala)",
            "தமிழ் (Tamil)",
            "हिन्दी (Hindi)",
            "Español (Spanish)",
            "Français (French)",
            "العربية (Arabic)",
            "中文 (Chinese)",
            "日本語 (Japanese)",
            "System Default"
        )
        var selectedIdx = tags.indexOf(currentLang()).coerceAtLeast(0)

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = makeSettingsCardDrawable()
            setPadding(dp(18f), dp(16f), dp(18f), dp(16f))
        }
        card.addView(TextView(this).apply {
            text = "Choose Language / භාෂාව තෝරන්න"
            textSize = 18f
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, dp(12f))
        })

        val listScroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(300f)
            )
        }
        val listContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val optionViews = mutableListOf<TextView>()
        fun refreshOptions() {
            optionViews.forEachIndexed { idx, tv ->
                val active = idx == selectedIdx
                clearTint(tv)
                tv.background = makeGlass25DDrawable(active)
                tv.text = (if (active) "◉  " else "○  ") + labels[idx]
            }
        }

        labels.forEachIndexed { idx, _ ->
            val row = TextView(this).apply {
                textSize = 15f
                setTextColor(Color.WHITE)
                setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8f) }
                setOnClickListener {
                    animatePressSpring(this)
                    selectedIdx = idx
                    refreshOptions()
                }
            }
            optionViews.add(row)
            listContainer.addView(row)
        }
        refreshOptions()
        listScroll.addView(listContainer)
        card.addView(listScroll)

        var dialog: AlertDialog? = null
        card.addView(Button(this).apply {
            text = tr("CONTINUE", "ඉදිරියට")
            setTextColor(Color.WHITE)
            clearTint(this)
            background = makeGlass25DDrawable(true)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(46f)
            ).apply { topMargin = dp(10f) }
            setOnClickListener {
                animatePressSpring(this)
                val chosen = tags[selectedIdx]
                extrasPrefs.edit()
                    .putString("app_language", chosen)
                    .putBoolean("language_selected", true)
                    .apply()
                applyAppLanguage(chosen)
                isLanguageDialogShowing = false
                dismissDialogAnimated(dialog, card) {
                    ensureMediaPermissionAndScan()
                }
            }
        })

        dialog = AlertDialog.Builder(this)
            .setView(card)
            .setCancelable(false)
            .create().apply {
                styleDialogWindow(this, 0.24f)
                setOnDismissListener { isLanguageDialogShowing = false }
                showAnimatedDialog(this, card)
            }
    }

    private fun bindHeaderButtons() {
        val resIdScan = resources.getIdentifier("btnScan", "id", packageName)
        val scanFound: Button? = if (resIdScan != 0) findViewById(resIdScan) else null
        btnScan = scanFound ?: (window?.decorView?.findViewWithTag<View>("zeno_scan_btn") as? Button)

        btnScan?.apply {
            minWidth = 0
            minimumWidth = 0
            maxLines = 1
            text = tr("SCAN", "ස්කෑන්")
            setPadding(dp(14f), dp(8f), dp(14f), dp(8f))
            setOnClickListener {
                ensureMediaPermissionAndScan()
                Toast.makeText(this@MainActivity, tr("Scanning...", "ස්කෑන් වෙමින්..."), Toast.LENGTH_SHORT).show()
            }
        }

        val resIdSettings = resources.getIdentifier("btnSettings", "id", packageName)
        val resIdBattery = resources.getIdentifier("btnBatterySaver", "id", packageName)
        val gearRes = resolveGearIconRes()

        if (resIdSettings != 0) {
            btnSettingsView = findViewById<View>(resIdSettings)?.apply {
                if (this is ImageButton) setImageResource(gearRes)
                setOnClickListener { showZenoSettingsDialog() }
            }
        }
        if (resIdBattery != 0) {
            btnBatteryView = findViewById<View>(resIdBattery)?.apply {
                setOnClickListener { toggleBatterySaver() }
            }
        }

        val root = window?.decorView?.findViewById<ViewGroup>(android.R.id.content) ?: return
        root.findViewWithTag<View>("zeno_floating_actions")?.let { root.removeView(it) }

        val scanParent = btnScan?.parent as? ViewGroup
        val canAttachToScanRow = scanParent is LinearLayout &&
            scanParent.orientation == LinearLayout.HORIZONTAL &&
            btnScan != null

        if (canAttachToScanRow && scanParent != null) {
            val scanIdx = scanParent.indexOfChild(btnScan).coerceAtLeast(0)
            val settingsBtn = (btnSettingsView as? ImageButton) ?: ImageButton(this).apply {
                contentDescription = "Settings"
                scaleType = ImageView.ScaleType.CENTER_INSIDE
            }
            settingsBtn.setImageResource(gearRes)
            settingsBtn.setColorFilter(Color.parseColor(DOOM_STEEL))
            settingsBtn.layoutParams = LinearLayout.LayoutParams(dp(42f), dp(42f)).apply {
                marginEnd = dp(8f)
                gravity = Gravity.CENTER_VERTICAL
            }
            settingsBtn.setOnClickListener { showZenoSettingsDialog() }

            val batteryBtn = (btnBatteryView as? ImageButton) ?: ImageButton(this).apply {
                contentDescription = "Battery Saver"
                scaleType = ImageView.ScaleType.CENTER_INSIDE
            }
            batteryBtn.setImageResource(android.R.drawable.ic_lock_idle_charging)
            batteryBtn.setColorFilter(Color.parseColor(DOOM_STEEL))
            batteryBtn.layoutParams = LinearLayout.LayoutParams(dp(42f), dp(42f)).apply {
                marginEnd = dp(8f)
                gravity = Gravity.CENTER_VERTICAL
            }
            batteryBtn.setOnClickListener { toggleBatterySaver() }

            (settingsBtn.parent as? ViewGroup)?.removeView(settingsBtn)
            (batteryBtn.parent as? ViewGroup)?.removeView(batteryBtn)

            scanParent.addView(settingsBtn, scanIdx)
            scanParent.addView(batteryBtn, scanIdx + 1)

            btnSettingsView = settingsBtn
            btnBatteryView = batteryBtn
            return
        }

        val scanView = btnScan ?: return
        val rootLoc = IntArray(2)
        val scanLoc = IntArray(2)
        root.getLocationOnScreen(rootLoc)
        scanView.getLocationOnScreen(scanLoc)

        val btnSize = dp(42f)
        val gap = dp(8f)
        val pillWidth = (btnSize * 2) + gap
        val scanHeight = scanView.height.takeIf { it > 0 } ?: btnSize
        val topOffset = ((scanLoc[1] - rootLoc[1]) + (scanHeight - btnSize) / 2).coerceAtLeast(dp(12f))
        val rightOffset = ((rootLoc[0] + root.width) - scanLoc[0] + gap).coerceAtLeast(dp(12f))

        val pill = LinearLayout(this).apply {
            tag = "zeno_floating_actions"
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = FrameLayout.LayoutParams(pillWidth, btnSize).apply {
                gravity = Gravity.TOP or Gravity.END
                setMargins(0, topOffset, rightOffset, 0)
            }
        }

        val settingsBtn = ImageButton(this).apply {
            setImageResource(gearRes)
            setColorFilter(Color.parseColor(DOOM_STEEL))
            contentDescription = "Settings"
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            layoutParams = LinearLayout.LayoutParams(btnSize, btnSize).apply { marginEnd = gap }
            setOnClickListener { showZenoSettingsDialog() }
        }
        val batteryBtn = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_lock_idle_charging)
            setColorFilter(Color.parseColor(DOOM_STEEL))
            contentDescription = "Battery Saver"
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            layoutParams = LinearLayout.LayoutParams(btnSize, btnSize)
            setOnClickListener { toggleBatterySaver() }
        }

        pill.addView(settingsBtn)
        pill.addView(batteryBtn)
        btnSettingsView = settingsBtn
        btnBatteryView = batteryBtn

        root.addView(pill)
        pill.bringToFront()
    }

    private fun findFolderContainer(): LinearLayout? {
        val ids = listOf("folderContainer", "foldersContainer", "folderList", "videoFoldersContainer")
        for (name in ids) {
            val id = resources.getIdentifier(name, "id", packageName)
            if (id != 0) {
                val v = findViewById<View>(id)
                if (v is LinearLayout) return v
            }
        }
        val root = window?.decorView?.findViewById<ViewGroup>(android.R.id.content) ?: return null
        val existing = root.findViewWithTag<LinearLayout>("zeno_fallback_folders")
        if (existing != null) return existing

        val scroll = ScrollView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            ).apply {
                topMargin = dp(122f)
                bottomMargin = dp(96f)
                marginStart = dp(14f)
                marginEnd = dp(14f)
            }
        }
        val box = LinearLayout(this).apply {
            tag = "zeno_fallback_folders"
            orientation = LinearLayout.VERTICAL
        }
        scroll.addView(box)
        root.addView(scroll, 1.coerceAtMost(root.childCount))
        return box
    }

    private fun setupPinActionBar() {
        val root = window?.decorView?.findViewById<ViewGroup>(android.R.id.content) ?: return
        root.findViewWithTag<View>("zeno_pin_bar")?.let { root.removeView(it) }

        val bar = LinearLayout(this).apply {
            tag = "zeno_pin_bar"
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            background = makeSettingsCardDrawable()
            setPadding(dp(14f), dp(10f), dp(14f), dp(10f))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.TOP
                topMargin = dp(108f)
                marginStart = dp(14f)
                marginEnd = dp(14f)
            }
        }
        val tvCount = TextView(this).apply {
            tag = "pin_count"
            textSize = 14f
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnPin = Button(this).apply {
            text = tr("Pin", "පින්")
            textSize = 12f
            setTextColor(Color.WHITE)
            clearTint(this)
            background = makePlayButtonDrawable()
            minWidth = 0
            minimumWidth = 0
            setPadding(dp(14f), dp(6f), dp(14f), dp(6f))
            setOnClickListener {
                animatePressSpring(this)
                val pinned = pinnedSet()
                val allPinned = selectedFolders.isNotEmpty() && pinned.containsAll(selectedFolders)
                if (allPinned) pinned.removeAll(selectedFolders) else pinned.addAll(selectedFolders)
                savePinnedSet(pinned)
                exitSelectionMode()
                renderFolders()
            }
        }
        val btnCancel = Button(this).apply {
            text = "✕"
            textSize = 12f
            setTextColor(Color.WHITE)
            clearTint(this)
            background = makeGlass25DDrawable(false)
            minWidth = 0
            minimumWidth = 0
            setPadding(dp(12f), dp(6f), dp(12f), dp(6f))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(8f) }
            setOnClickListener {
                animatePressSpring(this)
                exitSelectionMode()
                renderFolders()
            }
        }
        bar.addView(tvCount)
        bar.addView(btnPin)
        bar.addView(btnCancel)
        root.addView(bar)
        bar.bringToFront()
        pinActionBar = bar
    }

    private fun enterSelectionMode(initialFolder: String) {
        selectionMode = true
        selectedFolders.clear()
        selectedFolders.add(initialFolder)
        updatePinActionBar()
        renderFolders()
    }

    private fun exitSelectionMode() {
        selectionMode = false
        selectedFolders.clear()
        pinActionBar?.animate()?.alpha(0f)?.setDuration(140L)?.withEndAction {
            pinActionBar?.visibility = View.GONE
            pinActionBar?.alpha = 1f
        }?.start()
    }

    private fun updatePinActionBar() {
        val bar = pinActionBar ?: return
        if (!selectionMode || selectedFolders.isEmpty()) {
            bar.visibility = View.GONE
            return
        }
        if (bar.visibility != View.VISIBLE) {
            bar.visibility = View.VISIBLE
            bar.alpha = 0f
            bar.translationY = -dp(12f).toFloat()
            bar.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(200L)
                .setInterpolator(DecelerateInterpolator())
                .start()
        }
        bar.bringToFront()
        bar.findViewWithTag<TextView>("pin_count")?.text =
            tr("${selectedFolders.size} folders selected", "${selectedFolders.size} ෆෝල්ඩර තෝරා ඇත")
        val btnPin = bar.getChildAt(1) as? Button
        val allPinned = pinnedSet().containsAll(selectedFolders)
        btnPin?.text = if (allPinned) tr("Unpin", "අන්පින්") else tr("Pin", "පින්")
    }

    private fun applyHeaderButtonStyles() {
        btnSettingsView?.let {
            clearTint(it)
            it.background = makeGlass25DDrawable(extrasPrefs.getBoolean("app_lock_enabled", false))
        }
        btnBatteryView?.let {
            clearTint(it)
            it.background = makeGlass25DDrawable(extrasPrefs.getBoolean("battery_saver_enabled", false))
        }
        btnScan?.let {
            clearTint(it)
            it.background = makeGlass25DDrawable(true)
        }
    }

    private fun applyPowerSavingBrightness(enabled: Boolean) {
        val lp = window.attributes
        lp.screenBrightness = if (enabled) {
            0.15f
        } else {
            WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
        window.attributes = lp
    }

    private fun toggleBatterySaver() {
        val next = !extrasPrefs.getBoolean("battery_saver_enabled", false)
        extrasPrefs.edit().putBoolean("battery_saver_enabled", next).apply()
        applyPowerSavingBrightness(next)
        applyHeaderButtonStyles()
        Toast.makeText(
            this,
            if (next) tr("Power Saving ON", "Power Saving සක්‍රියයි") else tr("Power Saving OFF", "Power Saving අක්‍රියයි"),
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun showZenoSettingsDialog() {
        if (isFinishing || isDestroyed) return
        val currentEngine = extrasPrefs.getString("engine_mode", "MEDIA3") ?: "MEDIA3"
        val currentBoost = extrasPrefs.getInt("sound_boost_percent", 100)
        val lockEnabled = extrasPrefs.getBoolean("app_lock_enabled", false)
        val powerSavingEnabled = extrasPrefs.getBoolean("battery_saver_enabled", false)
        val langLabel = when (currentLang()) {
            "en" -> "English"
            "si" -> "සිංහල"
            "ta" -> "தமிழ்"
            "hi" -> "हिन्दी"
            else -> currentLang().uppercase(Locale.US)
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = makeSettingsCardDrawable()
            setPadding(dp(18f), dp(16f), dp(18f), dp(16f))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4f), dp(2f), dp(4f), dp(12f))
        }
        val gear = ImageView(this).apply {
            setImageResource(resolveGearIconRes())
            setColorFilter(Color.parseColor(DOOM_STEEL))
            layoutParams = LinearLayout.LayoutParams(dp(22f), dp(22f)).apply { marginEnd = dp(10f) }
        }
        val headerTitle = TextView(this).apply {
            text = tr("Settings", "සැකසුම්")
            textSize = 20f
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val closeBtn = TextView(this).apply {
            text = "✕"
            textSize = 18f
            setTextColor(Color.parseColor(DOOM_STEEL))
            setPadding(dp(8f), dp(2f), dp(8f), dp(2f))
        }
        header.addView(gear)
        header.addView(headerTitle)
        header.addView(closeBtn)
        card.addView(header)

        var dialogRef: AlertDialog? = null
        closeBtn.setOnClickListener { dismissDialogAnimated(dialogRef, card) }

        val rowsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun addDivider() {
            rowsContainer.addView(View(this).apply {
                setBackgroundColor(Color.parseColor("#557AF5AE"))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1f))
            })
        }
        fun makeRow(
            iconRes: Int,
            title: String,
            subtitle: String,
            isSwitch: Boolean = false,
            switchChecked: Boolean = false,
            isDisabledInfo: Boolean = false,
            onClick: () -> Unit
        ): View {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(6f), dp(11f), dp(6f), dp(11f))
            }
            val icon = ImageView(this).apply {
                setImageResource(iconRes)
                setColorFilter(if (isDisabledInfo) Color.parseColor(DOOM_WARN_TEXT) else Color.parseColor(DOOM_STEEL))
                layoutParams = LinearLayout.LayoutParams(dp(24f), dp(24f)).apply { marginEnd = dp(14f) }
            }
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            col.addView(TextView(this).apply {
                text = title
                textSize = 15f
                setTextColor(if (isDisabledInfo) Color.parseColor(DOOM_WARN_TEXT) else Color.WHITE)
            })
            col.addView(TextView(this).apply {
                text = subtitle
                textSize = 12f
                setTextColor(Color.parseColor(DOOM_SUBTEXT))
            })
            row.addView(icon)
            row.addView(col)
            if (isSwitch) {
                row.addView(SwitchCompat(this).apply {
                    isChecked = switchChecked
                    thumbTintList = ColorStateList.valueOf(Color.WHITE)
                    trackTintList = ColorStateList.valueOf(
                        if (switchChecked) Color.parseColor(DOOM_MAGIC_MID) else Color.parseColor("#3E5448")
                    )
                    setOnClickListener { dismissDialogAnimated(dialogRef, card) { onClick() } }
                })
            } else {
                row.addView(TextView(this).apply {
                    text = "›"
                    textSize = 22f
                    setTextColor(Color.parseColor(DOOM_STEEL))
                })
            }
            row.setOnClickListener { dismissDialogAnimated(dialogRef, card) { onClick() } }
            return row
        }

        rowsContainer.addView(
            makeRow(
                android.R.drawable.ic_lock_idle_charging,
                tr("Power Saving Brightness", "Power Saving Brightness"),
                if (powerSavingEnabled) tr("ON (Dimmed)", "සක්‍රියයි") else tr("OFF", "අක්‍රියයි"),
                true,
                powerSavingEnabled
            ) { toggleBatterySaver() }
        )
        addDivider()
        rowsContainer.addView(
            makeRow(
                android.R.drawable.ic_lock_lock,
                tr("Set / Change App Lock PIN", "App Lock PIN සකසන්න / වෙනස් කරන්න"),
                tr("Protect your videos with a PIN", "වීඩියෝ PIN එකකින් ආරක්ෂා කරන්න")
            ) { showSetPinDialog() }
        )
        addDivider()
        rowsContainer.addView(
            makeRow(
                android.R.drawable.ic_secure,
                tr("Enable / Disable App Lock", "App Lock සක්‍රිය / අක්‍රිය කරන්න"),
                if (lockEnabled) tr("ON", "සක්‍රියයි") else tr("OFF", "අක්‍රියයි"),
                true,
                lockEnabled
            ) { toggleAppLockWithAuth() }
        )
        addDivider()
        rowsContainer.addView(
            makeRow(
                android.R.drawable.ic_media_play,
                tr("Video Engine Switch", "Video Engine මාරු කරන්න"),
                tr("Current: $currentEngine", "දැනට: $currentEngine")
            ) {
                val next = if (currentEngine == "MEDIA3") "SYSTEM_LIGHT" else "MEDIA3"
                extrasPrefs.edit().putString("engine_mode", next).apply()
                Toast.makeText(this, "Engine: $next", Toast.LENGTH_SHORT).show()
            }
        )
        addDivider()
        rowsContainer.addView(
            makeRow(
                android.R.drawable.ic_lock_silent_mode_off,
                tr("Default Sound Boost", "Default Sound Boost"),
                tr("Current: $currentBoost%", "දැනට: $currentBoost%")
            ) {
                val next = when { currentBoost < 150 -> 150; currentBoost < 200 -> 200; else -> 100 }
                extrasPrefs.edit().putInt("sound_boost_percent", next).apply()
                Toast.makeText(this, "Boost: $next%", Toast.LENGTH_SHORT).show()
            }
        )
        addDivider()
        rowsContainer.addView(
            makeRow(
                android.R.drawable.ic_menu_recent_history,
                tr("Open Last Exported History", "අවසන් Export History බලන්න"),
                tr("Recent exports", "මෑත exports")
            ) { showLatestExportDialog() }
        )
        addDivider()
        rowsContainer.addView(
            makeRow(
                android.R.drawable.ic_menu_myplaces,
                tr("Select Language", "භාෂාව තෝරන්න"),
                langLabel
            ) { showLanguageDialog() }
        )
        addDivider()
        rowsContainer.addView(
            makeRow(
                android.R.drawable.ic_dialog_alert,
                tr("Feature Compatibility & Notes", "Feature Status & Notes"),
                tr("Tap to view status list", "තත්ත්ව ලැයිස්තුව බලන්න"),
                isDisabledInfo = true
            ) { showUnsupportedFeaturesVerticalList() }
        )

        val bottomClose = Button(this).apply {
            text = "✕"
            textSize = 16f
            setTextColor(Color.WHITE)
            clearTint(this)
            background = makeGlass25DDrawable(false)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(42f)
            ).apply { topMargin = dp(10f) }
            setOnClickListener { dismissDialogAnimated(dialogRef, card) }
        }
        card.addView(ScrollView(this).apply { addView(rowsContainer) })
        card.addView(bottomClose)

        dialogRef = AlertDialog.Builder(this).setView(card).create().apply {
            styleDialogWindow(this, 0.24f)
            setCanceledOnTouchOutside(true)
            showAnimatedDialog(this, card)
        }
    }

    private data class FeatureStatusItem(
        val title: String,
        val note: String,
        val supported: Boolean
    )

    private fun showUnsupportedFeaturesVerticalList() {
        if (isFinishing || isDestroyed) return

        val items = listOf(
            FeatureStatusItem(
                "Audio Picker",
                tr("Depends on PlayerActivity Media3 TrackSelector", "PlayerActivity Media3 TrackSelector මත රඳා පවතී"),
                true
            ),
            FeatureStatusItem(
                "Sound Boost (>100%)",
                tr("Active via Media3 LoudnessEnhancer", "Media3 LoudnessEnhancer මගින් සක්‍රියයි"),
                true
            ),
            FeatureStatusItem(
                "SRT Subtitle Sync",
                tr("Active via PlayerActivity offset wiring", "PlayerActivity offset wiring මගින් සක්‍රියයි"),
                true
            ),
            FeatureStatusItem(
                "Sinhala / Multi-Language UI",
                tr("Active in MainActivity via tr()", "MainActivity හි tr() මගින් සක්‍රියයි"),
                true
            ),
            FeatureStatusItem(
                "Folder & Video Pinning",
                tr("Long-press folders or videos to pin/unpin", "ෆෝල්ඩර හෝ වීඩියෝ long-press කර pin කරන්න"),
                true
            ),
            FeatureStatusItem(
                "Export History Viewer",
                tr("Active (creates snapshot log if empty)", "සක්‍රියයි (නැත්නම් log සාදයි)"),
                true
            )
        )

        val rootCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = makeSettingsCardDrawable()
            setPadding(dp(18f), dp(16f), dp(18f), dp(16f))
        }

        rootCard.addView(TextView(this).apply {
            text = tr("Feature Status & Notes", "අංගවල තත්ත්වය")
            textSize = 18f
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, dp(10f))
        })

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(360f)
            )
        }

        val verticalList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        items.forEachIndexed { index, item ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = makeSquircleDrawable(active = item.supported)
                setPadding(dp(14f), dp(10f), dp(14f), dp(10f))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8f) }
            }
            val badge = if (item.supported) "✓ " else "✕ "
            row.addView(TextView(this).apply {
                text = "${index + 1}. $badge${item.title}"
                textSize = 14.5f
                setTextColor(Color.parseColor(if (item.supported) DOOM_OK_TEXT else DOOM_WARN_TEXT))
            })
            row.addView(TextView(this).apply {
                text = item.note
                textSize = 12f
                setTextColor(Color.parseColor(DOOM_SUBTEXT))
                setPadding(0, dp(2f), 0, 0)
            })
            verticalList.addView(row)
        }

        scroll.addView(verticalList)
        rootCard.addView(scroll)

        var dialog: AlertDialog? = null
        rootCard.addView(Button(this).apply {
            text = tr("CLOSE", "වසන්න")
            setTextColor(Color.WHITE)
            clearTint(this)
            background = makeGlass25DDrawable(true)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(44f)
            ).apply { topMargin = dp(10f) }
            setOnClickListener { dismissDialogAnimated(dialog, rootCard) }
        })

        dialog = AlertDialog.Builder(this)
            .setView(rootCard)
            .create().apply {
                styleDialogWindow(this, 0.24f)
                showAnimatedDialog(this, rootCard)
            }
    }

    private fun showLanguageDialog() {
        val tags = arrayOf("system", "en", "si", "ta", "hi", "es", "fr", "ar", "zh", "ja")
        val labels = arrayOf(
            "System Default",
            "English",
            "සිංහල (Sinhala)",
            "தமிழ் (Tamil)",
            "हिन्दी (Hindi)",
            "Español",
            "Français",
            "العربية",
            "中文",
            "日本語"
        )
        var selectedIdx = tags.indexOf(currentLang()).coerceAtLeast(0)

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = makeSettingsCardDrawable()
            setPadding(dp(18f), dp(16f), dp(18f), dp(16f))
        }
        card.addView(TextView(this).apply {
            text = tr("Select Language", "භාෂාව තෝරන්න")
            textSize = 18f
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, dp(12f))
        })

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(320f)
            )
        }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val views = mutableListOf<TextView>()
        fun refresh() {
            views.forEachIndexed { i, tv ->
                val active = i == selectedIdx
                clearTint(tv)
                tv.background = makeGlass25DDrawable(active)
                tv.text = (if (active) "◉  " else "○  ") + labels[i]
            }
        }
        labels.forEachIndexed { i, _ ->
            val tv = TextView(this).apply {
                textSize = 15f
                setTextColor(Color.WHITE)
                setPadding(dp(14f), dp(11f), dp(14f), dp(11f))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8f) }
                setOnClickListener { animatePressSpring(this); selectedIdx = i; refresh() }
            }
            views.add(tv)
            box.addView(tv)
        }
        refresh()
        scroll.addView(box)
        card.addView(scroll)

        var dialog: AlertDialog? = null
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10f) }
        }
        btnRow.addView(Button(this).apply {
            text = tr("CANCEL", "අවලංගු")
            setTextColor(Color.WHITE)
            clearTint(this)
            background = makeGlass25DDrawable(false)
            layoutParams = LinearLayout.LayoutParams(0, dp(44f), 1f).apply { marginEnd = dp(8f) }
            setOnClickListener { dismissDialogAnimated(dialog, card) }
        })
        btnRow.addView(Button(this).apply {
            text = tr("APPLY", "යොදන්න")
            setTextColor(Color.WHITE)
            clearTint(this)
            background = makeGlass25DDrawable(true)
            layoutParams = LinearLayout.LayoutParams(0, dp(44f), 1f)
            setOnClickListener {
                val chosen = tags[selectedIdx]
                extrasPrefs.edit().putString("app_language", chosen).putBoolean("language_selected", true).apply()
                applyAppLanguage(chosen)
                dismissDialogAnimated(dialog, card)
            }
        })
        card.addView(btnRow)

        dialog = AlertDialog.Builder(this).setView(card).create().apply {
            styleDialogWindow(this, 0.24f)
            showAnimatedDialog(this, card)
        }
    }

    private fun showSetPinDialog() {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = makeSettingsCardDrawable()
            setPadding(dp(18f), dp(16f), dp(18f), dp(16f))
        }
        card.addView(TextView(this).apply {
            text = tr("Set / Change App Lock PIN", "App Lock PIN සකසන්න / වෙනස් කරන්න")
            textSize = 18f
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, dp(10f))
        })
        val input = EditText(this).apply {
            hint = tr("Enter 4+ digit PIN (blank to clear)", "ඉලක්කම් 4+ PIN එකක් දෙන්න")
            setHintTextColor(Color.parseColor(DOOM_SUBTEXT))
            setTextColor(Color.WHITE)
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            background = makeSquircleDrawable(active = false)
            setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
        }
        card.addView(input)

        var dialog: AlertDialog? = null
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12f) }
        }
        row.addView(Button(this).apply {
            text = tr("CANCEL", "අවලංගු")
            setTextColor(Color.WHITE)
            clearTint(this)
            background = makeGlass25DDrawable(false)
            layoutParams = LinearLayout.LayoutParams(0, dp(44f), 1f).apply { marginEnd = dp(8f) }
            setOnClickListener { dismissDialogAnimated(dialog, card) }
        })
        row.addView(Button(this).apply {
            text = tr("SAVE", "සුරකින්න")
            setTextColor(Color.WHITE)
            clearTint(this)
            background = makeGlass25DDrawable(true)
            layoutParams = LinearLayout.LayoutParams(0, dp(44f), 1f)
            setOnClickListener {
                val pin = input.text.toString().trim()
                extrasPrefs.edit().putString("app_lock_pin", pin).putBoolean("app_lock_enabled", pin.isNotEmpty()).apply()
                isUnlockedThisSession = pin.isEmpty()
                applyHeaderButtonStyles()
                dismissDialogAnimated(dialog, card)
            }
        })
        card.addView(row)

        dialog = AlertDialog.Builder(this).setView(card).create().apply {
            styleDialogWindow(this, 0.24f)
            showAnimatedDialog(this, card)
        }
    }

    private fun toggleAppLockWithAuth() {
        val cur = extrasPrefs.getBoolean("app_lock_enabled", false)
        val pin = extrasPrefs.getString("app_lock_pin", "") ?: ""
        if (!cur && pin.isEmpty()) { showSetPinDialog(); return }
        if (cur) {
            verifyPinOrBiometric {
                extrasPrefs.edit().putBoolean("app_lock_enabled", false).apply()
                isUnlockedThisSession = true
                applyHeaderButtonStyles()
            }
        } else {
            extrasPrefs.edit().putBoolean("app_lock_enabled", true).apply()
            applyHeaderButtonStyles()
        }
    }

    private fun enforceAppLockIfNeeded() {
        if (extrasPrefs.getBoolean("app_lock_enabled", false) && !isUnlockedThisSession && !isPromptShowing && !isPinDialogShowing) {
            verifyPinOrBiometric { isUnlockedThisSession = true }
        }
    }

    private fun verifyPinOrBiometric(onSuccess: () -> Unit) {
        val savedPin = extrasPrefs.getString("app_lock_pin", "") ?: ""
        val strictPinOnly = extrasPrefs.getBoolean("strict_app_pin_only", true)
        if (strictPinOnly) {
            if (savedPin.isNotEmpty()) showPinUnlockDialog(onSuccess) else showSetPinDialog()
            return
        }

        val canBio = runCatching {
            BiometricManager.from(this).canAuthenticate(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK
            ) == BiometricManager.BIOMETRIC_SUCCESS
        }.getOrDefault(false)
        if (!canBio) { showPinUnlockDialog(onSuccess); return }

        isPromptShowing = true
        runCatching {
            BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult) { isPromptShowing = false; onSuccess() }
                override fun onAuthenticationError(c: Int, s: CharSequence) { isPromptShowing = false; showPinUnlockDialog(onSuccess) }
            }).authenticate(
                BiometricPrompt.PromptInfo.Builder()
                    .setTitle("Zeno Player Locked")
                    .setSubtitle("Biometric or App PIN")
                    .setAllowedAuthenticators(
                        BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK
                    )
                    .build()
            )
        }.onFailure {
            isPromptShowing = false
            showPinUnlockDialog(onSuccess)
        }
    }

    private fun showPinUnlockDialog(onSuccess: () -> Unit) {
        if (isPinDialogShowing || isFinishing || isDestroyed) return
        val saved = extrasPrefs.getString("app_lock_pin", "") ?: ""
        if (saved.isEmpty()) { showSetPinDialog(); return }
        isPinDialogShowing = true

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = makeSettingsCardDrawable()
            setPadding(dp(18f), dp(16f), dp(18f), dp(16f))
        }
        card.addView(TextView(this).apply {
            text = tr("Unlock Zeno Player", "Zeno Player අගුළු අරින්න")
            textSize = 18f
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, dp(10f))
        })
        val input = EditText(this).apply {
            hint = tr("Enter Zeno Player PIN", "PIN ඇතුළත් කරන්න")
            setHintTextColor(Color.parseColor(DOOM_SUBTEXT))
            setTextColor(Color.WHITE)
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            background = makeSquircleDrawable(active = false)
            setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
        }
        card.addView(input)

        var dialog: AlertDialog? = null
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12f) }
        }
        row.addView(Button(this).apply {
            text = tr("EXIT", "පිටවන්න")
            setTextColor(Color.WHITE)
            clearTint(this)
            background = makeGlass25DDrawable(false)
            layoutParams = LinearLayout.LayoutParams(0, dp(44f), 1f).apply { marginEnd = dp(8f) }
            setOnClickListener {
                isPinDialogShowing = false
                dismissDialogAnimated(dialog, card) { finishAffinity() }
            }
        })
        row.addView(Button(this).apply {
            text = tr("UNLOCK", "අරින්න")
            setTextColor(Color.WHITE)
            clearTint(this)
            background = makeGlass25DDrawable(true)
            layoutParams = LinearLayout.LayoutParams(0, dp(44f), 1f)
            setOnClickListener {
                if (input.text.toString().trim() == saved) {
                    isPinDialogShowing = false
                    dismissDialogAnimated(dialog, card) { onSuccess() }
                } else {
                    Toast.makeText(this@MainActivity, tr("Wrong PIN", "වැරදි PIN"), Toast.LENGTH_SHORT).show()
                    input.text?.clear()
                }
            }
        })
        card.addView(row)

        dialog = AlertDialog.Builder(this).setView(card).setCancelable(false).create().apply {
            styleDialogWindow(this, 0.24f)
            setOnDismissListener { isPinDialogShowing = false }
            showAnimatedDialog(this, card)
        }
    }

    private fun createSampleExportLog(): File {
        val exportsDir = File(getExternalFilesDir(null) ?: filesDir, "exports").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val file = File(exportsDir, "zeno_export_$stamp.txt")
        val content = buildString {
            appendLine("Zeno Player Export Summary")
            appendLine("Engine: ${extrasPrefs.getString("engine_mode", "MEDIA3")}")
            appendLine("Sound Boost: ${extrasPrefs.getInt("sound_boost_percent", 100)}%")
            appendLine("Battery Saver: ${extrasPrefs.getBoolean("battery_saver_enabled", false)}")
            appendLine("Folders: ${cachedFolders.size}")
            appendLine("Pinned folders: ${pinnedSet().joinToString()}")
            appendLine("Pinned videos: ${pinnedVideosSet().size}")
        }
        file.writeText(content)
        return file
    }

    private fun showLatestExportDialog() {
        val exportsDir = File(getExternalFilesDir(null) ?: filesDir, "exports")
        val latest = exportsDir.listFiles()?.maxByOrNull { it.lastModified() }
        if (latest == null) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = makeSettingsCardDrawable()
                setPadding(dp(18f), dp(16f), dp(18f), dp(16f))
            }
            card.addView(TextView(this).apply {
                text = tr("No exports yet", "තවම exports නැත")
                textSize = 18f
                setTextColor(Color.WHITE)
                setPadding(0, 0, 0, dp(10f))
            })
            card.addView(TextView(this).apply {
                text = tr("Create a snapshot log now?", "දැන් export log එකක් සාදන්නද?")
                textSize = 13f
                setTextColor(Color.parseColor(DOOM_SUBTEXT))
            })
            var dialog: AlertDialog? = null
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = dp(12f) }
            }
            row.addView(Button(this).apply {
                text = tr("CLOSE", "වසන්න")
                setTextColor(Color.WHITE)
                clearTint(this)
                background = makeGlass25DDrawable(false)
                layoutParams = LinearLayout.LayoutParams(0, dp(44f), 1f).apply { marginEnd = dp(8f) }
                setOnClickListener { dismissDialogAnimated(dialog, card) }
            })
            row.addView(Button(this).apply {
                text = tr("EXPORT LOG", "LOG සාදන්න")
                setTextColor(Color.WHITE)
                clearTint(this)
                background = makeGlass25DDrawable(true)
                layoutParams = LinearLayout.LayoutParams(0, dp(44f), 1f)
                setOnClickListener {
                    createSampleExportLog()
                    dismissDialogAnimated(dialog, card) { showLatestExportDialog() }
                }
            })
            card.addView(row)
            dialog = AlertDialog.Builder(this).setView(card).create().apply {
                styleDialogWindow(this, 0.24f)
                showAnimatedDialog(this, card)
            }
            return
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = makeSettingsCardDrawable()
            setPadding(dp(18f), dp(16f), dp(18f), dp(16f))
        }
        card.addView(TextView(this).apply {
            text = latest.name
            textSize = 18f
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, dp(10f))
        })
        card.addView(ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(260f))
            addView(TextView(this@MainActivity).apply {
                text = runCatching { latest.readText() }.getOrDefault("")
                textSize = 13f
                setTextColor(Color.parseColor(DOOM_SUBTEXT))
            })
        })
        var dialog: AlertDialog? = null
        card.addView(Button(this).apply {
            text = tr("OK", "හරි")
            setTextColor(Color.WHITE)
            clearTint(this)
            background = makeGlass25DDrawable(true)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44f)).apply { topMargin = dp(10f) }
            setOnClickListener { dismissDialogAnimated(dialog, card) }
        })
        dialog = AlertDialog.Builder(this).setView(card).create().apply {
            styleDialogWindow(this, 0.24f)
            showAnimatedDialog(this, card)
        }
    }

    private fun ensureMediaPermissionAndScan() {
        val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) arrayOf(Manifest.permission.READ_MEDIA_VIDEO)
        else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        if (perms.all { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }) {
            loadVideoFolders()
        } else {
            lastScanMessage = "Video permission needed. Tap to allow."
            renderFolders()
            runCatching { permissionLauncher.launch(perms) }
        }
    }

    private fun resolveFolderName(bucket: String?, relPath: String?, dataPath: String?): String {
        val b = bucket?.trim().orEmpty()
        if (b.isNotEmpty() && b != "0") return b
        val r = relPath?.trim('/')?.split('/')?.lastOrNull { it.isNotBlank() && it != "0" }
        if (!r.isNullOrBlank()) return r
        val p = dataPath?.let { File(it).parentFile?.name }?.trim()
            ?.takeIf { it.isNotBlank() && it != "0" && it != "emulated" && it != "storage" }
        return p ?: "Internal Videos"
    }

    private fun loadVideoFolders() {
        val map = LinkedHashMap<String, MutableList<VideoItem>>()
        val proj = mutableListOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.BUCKET_DISPLAY_NAME,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.TITLE,
            MediaStore.Video.Media.DURATION
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) proj.add(MediaStore.Video.Media.RELATIVE_PATH)
        @Suppress("DEPRECATION") proj.add(MediaStore.Video.Media.DATA)

        runCatching {
            contentResolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                proj.toTypedArray(),
                null,
                null,
                "${MediaStore.Video.Media.DATE_ADDED} DESC"
            )?.use { c ->
                val idCol = c.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val bCol = c.getColumnIndex(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
                val dCol = c.getColumnIndex(MediaStore.Video.Media.DISPLAY_NAME)
                val tCol = c.getColumnIndex(MediaStore.Video.Media.TITLE)
                val durCol = c.getColumnIndex(MediaStore.Video.Media.DURATION)
                val rCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) c.getColumnIndex(MediaStore.Video.Media.RELATIVE_PATH) else -1
                @Suppress("DEPRECATION") val pCol = c.getColumnIndex(MediaStore.Video.Media.DATA)
                while (c.moveToNext()) {
                    val id = c.getLong(idCol)
                    val relPath = if (rCol >= 0) c.getString(rCol) else null
                    val dataPath = if (pCol >= 0) c.getString(pCol) else null
                    val folder = resolveFolderName(
                        if (bCol >= 0) c.getString(bCol) else null,
                        relPath,
                        dataPath
                    )
                    val rawDisplay = (if (dCol >= 0) c.getString(dCol) else null)?.trim()?.takeIf { it.isNotBlank() }
                    val rawTitle = (if (tCol >= 0) c.getString(tCol) else null)?.trim()?.takeIf { it.isNotBlank() }
                    val pathFileName = dataPath?.let { File(it).name }?.trim()?.takeIf { it.isNotBlank() }
                    val fileName = rawDisplay
                        ?: pathFileName
                        ?: rawTitle?.let { if (it.contains('.')) it else "$it.mp4" }
                        ?: "Video_$id.mp4"
                    val title = rawTitle
                        ?: fileName.substringBeforeLast('.').takeIf { it.isNotBlank() }
                        ?: "Video $id"
                    val durationMs = if (durCol >= 0) c.getLong(durCol).coerceAtLeast(0L) else 0L
                    val uri = Uri.withAppendedPath(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id.toString())
                    map.getOrPut(folder) { mutableListOf() }.add(VideoItem(uri, title, fileName, durationMs))
                }
            }
        }
        cachedFolders = map
        lastScanMessage = if (map.isEmpty()) "No videos found on device." else "Loaded ${map.size} folders."
        renderFolders()
    }

    private fun renderFolders() {
        val container = findFolderContainer() ?: return
        container.removeAllViews()

        if (cachedFolders.isEmpty()) {
            val emptyCard = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(18f), dp(16f), dp(18f), dp(16f))
                background = makeSquircleDrawable(active = false)
                setOnClickListener { ensureMediaPermissionAndScan() }
            }
            emptyCard.addView(TextView(this).apply {
                text = lastScanMessage
                textSize = 15f
                setTextColor(Color.WHITE)
            })
            emptyCard.addView(TextView(this).apply {
                text = "Tap to allow permission / rescan"
                textSize = 12f
                setTextColor(Color.parseColor(DOOM_SUBTEXT))
                setPadding(0, dp(4f), 0, 0)
            })
            attachPressAnimation(emptyCard)
            container.addView(emptyCard)
            animateListStagger(container)
            return
        }

        val pinned = pinnedSet()
        val sorted = cachedFolders.entries.sortedWith { a, b ->
            val ap = a.key in pinned
            val bp = b.key in pinned
            if (ap != bp) (if (ap) -1 else 1) else a.key.lowercase().compareTo(b.key.lowercase())
        }
        sorted.forEach { (folder, videos) ->
            val isPinned = folder in pinned
            val isSelected = folder in selectedFolders
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(18f), dp(14f), dp(18f), dp(14f))
                background = makeSquircleDrawable(isSelected || isPinned)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(10f) }
                setOnLongClickListener { enterSelectionMode(folder); true }
                setOnClickListener {
                    if (selectionMode) {
                        if (folder in selectedFolders) selectedFolders.remove(folder) else selectedFolders.add(folder)
                        if (selectedFolders.isEmpty()) exitSelectionMode() else updatePinActionBar()
                        renderFolders()
                    } else openFolderFullScreen(folder, videos)
                }
            }
            attachPressAnimation(row)
            val prefix = when {
                selectionMode && isSelected -> "☑ "
                selectionMode -> "☐ "
                isPinned -> "📌 "
                else -> ""
            }
            row.addView(TextView(this).apply { text = "$prefix$folder"; textSize = 18f; setTextColor(Color.WHITE) })
            row.addView(TextView(this).apply {
                text = "${videos.size} ${if (videos.size == 1) tr("video", "වීඩියෝව") else tr("videos", "වීඩියෝ")}"
                textSize = 13f
                setTextColor(Color.parseColor(DOOM_SUBTEXT))
            })
            container.addView(row)
        }
        animateListStagger(container)
    }

    private fun formatDuration(ms: Long): String {
        if (ms <= 0L) return "00:00"
        val totalSec = ms / 1000L
        val hours = totalSec / 3600L
        val mins = (totalSec % 3600L) / 60L
        val secs = totalSec % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs)
        } else {
            String.format(Locale.US, "%02d:%02d", mins, secs)
        }
    }

    private fun loadVideoThumbnailAsync(video: VideoItem, target: ImageView, durationView: TextView) {
        val key = video.uri.toString()
        thumbCache.get(key)?.let {
            target.setImageBitmap(it)
            if (video.durationMs > 0L) durationView.text = formatDuration(video.durationMs)
            return
        }
        target.tag = key
        thumbExecutor.execute {
            var bmp: Bitmap? = null
            var resolvedDuration = video.durationMs
            runCatching {
                bmp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    contentResolver.loadThumbnail(video.uri, Size(dp(180f), dp(112f)), null)
                } else {
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(this@MainActivity, video.uri)
                        if (resolvedDuration <= 0L) {
                            resolvedDuration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                                ?.toLongOrNull() ?: 0L
                        }
                        retriever.frameAtTime
                    } finally {
                        runCatching { retriever.release() }
                    }
                }
            }
            if (resolvedDuration <= 0L && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                runCatching {
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(this@MainActivity, video.uri)
                        resolvedDuration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                            ?.toLongOrNull() ?: 0L
                    } finally {
                        runCatching { retriever.release() }
                    }
                }
            }
            val finalBmp = bmp
            if (finalBmp != null) thumbCache.put(key, finalBmp)
            mainHandler.post {
                if (target.tag == key) {
                    if (finalBmp != null) {
                        target.alpha = 0f
                        target.setImageBitmap(finalBmp)
                        target.animate().alpha(1f).setDuration(180L).start()
                    }
                    if (resolvedDuration > 0L) durationView.text = formatDuration(resolvedDuration)
                }
            }
        }
    }

    private fun openFolderFullScreen(folder: String, videos: List<VideoItem>) {
        if (videos.isEmpty()) return
        val root = window?.decorView?.findViewById<ViewGroup>(android.R.id.content) ?: return
        closeFolderFullScreenImmediate()

        activeFolderName = folder

        val pinnedVideos = pinnedVideosSet()
        val orderedVideos = videos.sortedWith { a, b ->
            val ap = a.uri.toString() in pinnedVideos
            val bp = b.uri.toString() in pinnedVideos
            if (ap != bp) (if (ap) -1 else 1) else 0
        }

        val screen = LinearLayout(this).apply {
            tag = "zeno_fullscreen_folder"
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#88050D08"))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setPadding(dp(14f), dp(112f), dp(14f), dp(20f))
            isClickable = true
            isFocusable = true
        }

        val folderPill = Button(this).apply {
            text = "←  ${folder.uppercase(Locale.US)} (${orderedVideos.size})"
            textSize = 14f
            setTextColor(Color.WHITE)
            clearTint(this)
            background = makeGlass25DDrawable(true)
            minWidth = 0
            minimumWidth = 0
            setPadding(dp(18f), dp(10f), dp(18f), dp(10f))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12f) }
            setOnClickListener { closeFolderFullScreen() }
        }
        attachPressAnimation(folderPill)
        screen.addView(folderPill)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        val listBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        orderedVideos.forEachIndexed { idx, video ->
            val videoKey = video.uri.toString()
            val isVideoPinned = videoKey in pinnedVideos

            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12f), dp(12f), dp(14f), dp(12f))
                background = makeSquircleDrawable(active = isVideoPinned)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(12f) }
            }

            val thumbFrame = FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(106f), dp(66f))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor(DOOM_MAGIC_MID))
                    cornerRadius = dp(10f).toFloat()
                    setStroke(dp(1f), Color.parseColor("#887AF5AE"))
                }
                clipToOutline = true
            }
            val thumbView = ImageView(this).apply {
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                scaleType = ImageView.ScaleType.CENTER_CROP
                setBackgroundColor(Color.parseColor("#0A1A11"))
            }
            val durationBadge = TextView(this).apply {
                text = formatDuration(video.durationMs)
                textSize = 11f
                setTextColor(Color.WHITE)
                setPadding(dp(6f), dp(2f), dp(6f), dp(2f))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#CC000000"))
                    cornerRadius = dp(6f).toFloat()
                }
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    gravity = Gravity.BOTTOM or Gravity.END
                    setMargins(0, 0, dp(4f), dp(4f))
                }
            }
            thumbFrame.addView(thumbView)
            thumbFrame.addView(durationBadge)

            val titleTv = TextView(this).apply {
                text = if (isVideoPinned) "📌 ${video.fileName}" else video.fileName
                textSize = 13.5f
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(Color.WHITE)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    breakStrategy = LineBreaker.BREAK_STRATEGY_SIMPLE
                }
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f
                ).apply {
                    marginStart = dp(12f)
                    marginEnd = dp(10f)
                }
            }

            val playBtn = Button(this).apply {
                text = tr("PLAY", "ප්ලේ")
                textSize = 12f
                setTextColor(Color.WHITE)
                clearTint(this)
                background = makeGlass25DDrawable(true)
                minWidth = 0
                minimumWidth = 0
                setPadding(dp(16f), dp(8f), dp(16f), dp(8f))
                setOnClickListener { openVideosInPlayer(folder, orderedVideos, idx) }
            }
            attachPressAnimation(playBtn)

            card.setOnClickListener { openVideosInPlayer(folder, orderedVideos, idx) }
            card.setOnLongClickListener {
                animatePressSpring(card)
                val set = pinnedVideosSet()
                val nowPinned = if (videoKey in set) {
                    set.remove(videoKey)
                    false
                } else {
                    set.add(videoKey)
                    true
                }
                savePinnedVideosSet(set)
                Toast.makeText(
                    this,
                    if (nowPinned) tr("Video pinned", "වීඩියෝව Pin කළා") else tr("Video unpinned", "Pin ඉවත් කළා"),
                    Toast.LENGTH_SHORT
                ).show()
                openFolderFullScreen(folder, videos)
                true
            }

            card.addView(thumbFrame)
            card.addView(titleTv)
            card.addView(playBtn)
            listBox.addView(card)

            loadVideoThumbnailAsync(video, thumbView, durationBadge)
        }

        scroll.addView(listBox)
        screen.addView(scroll)

        root.addView(screen)
        window?.decorView?.findViewWithTag<View>("zeno_floating_actions")?.let { floating ->
            root.bringChildToFront(floating)
        }
        screen.bringToFront()
        fullScreenFolderView = screen

        screen.alpha = 0f
        screen.scaleX = 0.96f
        screen.scaleY = 0.96f
        screen.translationY = dp(24f).toFloat()
        screen.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .translationY(0f)
            .setDuration(240L)
            .setInterpolator(DecelerateInterpolator(1.5f))
            .withEndAction { animateListStagger(listBox) }
            .start()
    }

    private fun closeFolderFullScreenImmediate() {
        val root = window?.decorView?.findViewById<ViewGroup>(android.R.id.content)
        fullScreenFolderView?.let { v ->
            v.animate().cancel()
            root?.removeView(v)
        }
        fullScreenFolderView = null
        activeFolderName = null
    }

    private fun closeFolderFullScreen() {
        val root = window?.decorView?.findViewById<ViewGroup>(android.R.id.content)
        val view = fullScreenFolderView ?: run {
            activeFolderName = null
            return
        }
        fullScreenFolderView = null
        activeFolderName = null
        view.animate()
            .alpha(0f)
            .scaleX(0.96f)
            .scaleY(0.96f)
            .translationY(dp(18f).toFloat())
            .setDuration(180L)
            .setInterpolator(AccelerateDecelerateInterpolator())
            .withEndAction { root?.removeView(view) }
            .start()
    }

    private fun openVideosInPlayer(folder: String, videos: List<VideoItem>, idx: Int) {
        val safe = idx.coerceIn(0, videos.lastIndex)
        val candidates = listOf(
            "${packageName}.PlayerActivity",
            "com.kaveenthsara.zenoplayer.PlayerActivity",
            "com.example.myvideoplayer.PlayerActivity"
        ).distinct()

        val uri = videos[safe].uri
        val playlist = ArrayList(videos.map { it.uri.toString() })

        var launched = false
        for (clsName in candidates) {
            val intent = Intent().apply {
                setClassName(packageName, clsName)
                data = uri
                putExtra("video_uri", uri.toString())
                putStringArrayListExtra("playlist_uris", playlist)
                putExtra("video_index", safe)
                putExtra("video_title", videos[safe].title)
                putExtra("folder_name", folder)
                putExtra("engine_mode", extrasPrefs.getString("engine_mode", "MEDIA3"))
                putExtra("sound_boost_percent", extrasPrefs.getInt("sound_boost_percent", 100))
                putExtra("battery_saver_enabled", extrasPrefs.getBoolean("battery_saver_enabled", false))
            }
            val ok = runCatching {
                startActivity(intent)
                @Suppress("DEPRECATION")
                overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
                true
            }.getOrDefault(false)
            if (ok) {
                launched = true
                break
            }
        }

        if (!launched) {
            Toast.makeText(
                this,
                tr("PlayerActivity not found", "PlayerActivity හමු නොවීය"),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun dp(v: Float): Int = (v * resources.displayMetrics.density).toInt()
}
