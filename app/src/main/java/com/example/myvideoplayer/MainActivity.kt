package com.kaveenthsara.zenoplayer

import android.Manifest
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateDecelerateInterpolator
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

class MainActivity : AppCompatActivity() {

    private data class VideoItem(
        val uri: Uri,
        val title: String
    )

    private val extrasPrefs by lazy { getSharedPreferences("zeno_player_extras", MODE_PRIVATE) }

    private var btnScan: Button? = null
    private var btnSettingsView: View? = null
    private var btnBatteryView: View? = null
    private var pinActionBar: LinearLayout? = null
    private var popupDoomAnimator: AnimatorSet? = null

    private var cachedFolders: Map<String, List<VideoItem>> = emptyMap()
    private val selectedFolders = LinkedHashSet<String>()
    private var selectionMode = false
    private var lastScanMessage: String = "Scanning videos..."

    private var isUnlockedThisSession = false
    private var isPromptShowing = false
    private var isLanguageDialogShowing = false
    private var isDismissingSettings = false

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            loadVideoFolders()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        applySavedLanguage(recreateIfNeeded = false)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        applySafeHeaderInsets()
        bindHeaderButtons()
        setupPinActionBar()
        applyHeaderButtonStyles()

        if (!extrasPrefs.getBoolean("language_selected", false)) {
            showFirstLaunchLanguageDialog()
        } else {
            ensureMediaPermissionAndScan()
        }
    }

    override fun onResume() {
        super.onResume()
        applyHeaderButtonStyles()
        window?.decorView?.findViewWithTag<View>("zeno_floating_actions")?.bringToFront()
        if (extrasPrefs.getBoolean("language_selected", false)) {
            enforceAppLockIfNeeded()
        }
    }

    override fun onDestroy() {
        stopPopupDoomSticker()
        super.onDestroy()
    }

    private fun stopPopupDoomSticker() {
        popupDoomAnimator?.cancel()
        popupDoomAnimator = null
    }

    private fun resolveDoomResId(): Int =
        resources.getIdentifier("doom_sticker", "drawable", packageName)
            .takeIf { it != 0 }
            ?: resources.getIdentifier("ic_launcher_foreground", "mipmap", packageName)
                .takeIf { it != 0 }
            ?: android.R.drawable.sym_def_app_icon

    private fun wrapWithCornerDoomSticker(card: View, atTop: Boolean = true): FrameLayout {
        stopPopupDoomSticker()

        val host = FrameLayout(this).apply {
            clipChildren = false
            clipToPadding = false
            setPadding(dp(8f), dp(14f), dp(8f), dp(14f))
        }

        val cardParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            if (atTop) topMargin = dp(14f) else bottomMargin = dp(14f)
        }
        host.addView(card, cardParams)

        val size = dp(48f)
        val sticker = ImageView(this).apply {
            setImageResource(resolveDoomResId())
            alpha = 0.98f
            elevation = dp(30f).toFloat()
            isClickable = false
            isFocusable = false
            layoutParams = FrameLayout.LayoutParams(size, size).apply {
                gravity = if (atTop) (Gravity.TOP or Gravity.END) else (Gravity.BOTTOM or Gravity.END)
                setMargins(0, if (atTop) -dp(12f) else 0, -dp(4f), if (atTop) 0 else -dp(12f))
            }
        }
        host.addView(sticker)
        sticker.bringToFront()

        val hopY = ObjectAnimator.ofFloat(sticker, View.TRANSLATION_Y, 0f, -dp(9f).toFloat(), 0f).apply {
            duration = 620L
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
        }
        val tilt = ObjectAnimator.ofFloat(sticker, View.ROTATION, -11f, 11f, -11f).apply {
            duration = 620L
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
        }
        val squashX = ObjectAnimator.ofFloat(sticker, View.SCALE_X, 1.0f, 1.12f, 0.94f, 1.0f).apply {
            duration = 620L
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
        }
        val squashY = ObjectAnimator.ofFloat(sticker, View.SCALE_Y, 1.0f, 0.90f, 1.08f, 1.0f).apply {
            duration = 620L
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
        }

        popupDoomAnimator = AnimatorSet().apply {
            playTogether(hopY, tilt, squashX, squashY)
            start()
        }
        return host
    }

    private fun applySafeHeaderInsets() {
        val contentRoot = window?.decorView?.findViewById<ViewGroup>(android.R.id.content) ?: return
        val firstChild = contentRoot.getChildAt(0) ?: return
        val baseLeft = firstChild.paddingLeft
        val baseRight = firstChild.paddingRight
        val baseBottom = firstChild.paddingBottom

        ViewCompat.setOnApplyWindowInsetsListener(firstChild) { v, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(
                baseLeft + sysBars.left,
                sysBars.top + dp(10f),
                baseRight + sysBars.right,
                baseBottom + sysBars.bottom
            )
            insets
        }
        ViewCompat.requestApplyInsets(firstChild)
    }

    private fun pinnedSet(): MutableSet<String> =
        extrasPrefs.getStringSet("pinned_folders", emptySet())?.toMutableSet() ?: mutableSetOf()

    private fun savePinnedSet(set: Set<String>) {
        extrasPrefs.edit().putStringSet("pinned_folders", set.toSet()).apply()
    }

    private fun applySavedLanguage(recreateIfNeeded: Boolean) {
        val tag = extrasPrefs.getString("app_language", "system") ?: "system"
        val locales = when (tag) {
            "en" -> LocaleListCompat.forLanguageTags("en")
            "si" -> LocaleListCompat.forLanguageTags("si")
            else -> LocaleListCompat.getEmptyLocaleList()
        }
        val current = AppCompatDelegate.getApplicationLocales()
        if (current.toLanguageTags() != locales.toLanguageTags()) {
            AppCompatDelegate.setApplicationLocales(locales)
            if (recreateIfNeeded) recreate()
        }
    }

    private fun showFirstLaunchLanguageDialog() {
        if (isLanguageDialogShowing || isFinishing) return
        isLanguageDialogShowing = true

        val tags = arrayOf("en", "si", "system")
        val labels = arrayOf("English", "සිංහල (Sinhala)", "System Default")
        var selectedIdx = 0

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = makeSettingsCardDrawable()
            setPadding(dp(18f), dp(16f), dp(18f), dp(16f))
            alpha = 0f
            scaleX = 0.9f
            scaleY = 0.9f
        }
        card.addView(TextView(this).apply {
            text = "Choose Language / භාෂාව තෝරන්න"
            textSize = 18f
            setTextColor(Color.WHITE)
            setPadding(0, 0, dp(34f), dp(12f))
        })

        val optionViews = mutableListOf<TextView>()
        fun refreshOptions() {
            optionViews.forEachIndexed { idx, tv ->
                val active = idx == selectedIdx
                tv.background = makeSquircleDrawable(active)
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
                    selectedIdx = idx
                    refreshOptions()
                }
            }
            optionViews.add(row)
            card.addView(row)
        }
        refreshOptions()

        var dialog: AlertDialog? = null
        card.addView(Button(this).apply {
            text = "CONTINUE"
            setTextColor(Color.WHITE)
            background = makeSquircleDrawable(true)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(44f)
            ).apply { topMargin = dp(6f) }
            setOnClickListener {
                extrasPrefs.edit()
                    .putString("app_language", tags[selectedIdx])
                    .putBoolean("language_selected", true)
                    .apply()
                isLanguageDialogShowing = false
                stopPopupDoomSticker()
                dialog?.dismiss()
                applySavedLanguage(recreateIfNeeded = true)
                ensureMediaPermissionAndScan()
            }
        })

        val host = wrapWithCornerDoomSticker(card, atTop = true)
        dialog = AlertDialog.Builder(this)
            .setView(host)
            .setCancelable(false)
            .create().apply {
                window?.setBackgroundDrawableResource(android.R.color.transparent)
                setOnDismissListener { stopPopupDoomSticker() }
                show()
            }

        card.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(240L)
            .setInterpolator(OvershootInterpolator(1.06f))
            .start()
    }

    private fun bindHeaderButtons() {
        val resIdScan = resources.getIdentifier("btnScan", "id", packageName)
        if (resIdScan != 0) {
            btnScan = findViewById<Button>(resIdScan)?.apply {
                minWidth = 0
                minimumWidth = 0
                setPadding(dp(14f), dp(8f), dp(14f), dp(8f))
                setOnClickListener {
                    ensureMediaPermissionAndScan()
                    Toast.makeText(this@MainActivity, "Scanning... Doom approves.", Toast.LENGTH_SHORT).show()
                }
            }
        }

        val resIdSettings = resources.getIdentifier("btnSettings", "id", packageName)
        val resIdBattery = resources.getIdentifier("btnBatterySaver", "id", packageName)
        if (resIdSettings != 0) {
            btnSettingsView = findViewById<View>(resIdSettings)?.apply {
                setOnClickListener { showZenoSettingsDialog() }
            }
        }
        if (resIdBattery != 0) {
            btnBatteryView = findViewById<View>(resIdBattery)?.apply {
                setOnClickListener { toggleBatterySaver() }
            }
        }

        if (btnSettingsView != null && btnBatteryView != null) return

        val root = window?.decorView?.findViewById<ViewGroup>(android.R.id.content) ?: return
        if (root.findViewWithTag<View>("zeno_floating_actions") != null) return

        val pill = LinearLayout(this).apply {
            tag = "zeno_floating_actions"
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            elevation = dp(20f).toFloat()
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.BOTTOM or Gravity.START
                setMargins(dp(16f), 0, 0, dp(28f))
            }
        }

        val settingsBtn = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_menu_preferences)
            setColorFilter(Color.parseColor("#8CF0A8"))
            contentDescription = "Settings"
            layoutParams = LinearLayout.LayoutParams(dp(46f), dp(46f)).apply { marginEnd = dp(8f) }
            setOnClickListener { showZenoSettingsDialog() }
        }
        val batteryBtn = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_lock_idle_charging)
            setColorFilter(Color.parseColor("#8CF0A8"))
            contentDescription = "Battery Saver"
            layoutParams = LinearLayout.LayoutParams(dp(46f), dp(46f))
            setOnClickListener { toggleBatterySaver() }
        }

        if (btnSettingsView == null) {
            pill.addView(settingsBtn)
            btnSettingsView = settingsBtn
        }
        if (btnBatteryView == null) {
            pill.addView(batteryBtn)
            btnBatteryView = batteryBtn
        }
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
                topMargin = dp(104f)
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
        root.addView(scroll, 1)
        return box
    }

    private fun setupPinActionBar() {
        val container = findFolderContainer() ?: return
        val parent = container.parent as? ViewGroup ?: return
        if (parent.findViewWithTag<View>("zeno_pin_bar") != null) return

        val bar = LinearLayout(this).apply {
            tag = "zeno_pin_bar"
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            background = makeSquircleDrawable(active = true)
            setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10f) }
        }
        val tvCount = TextView(this).apply {
            tag = "pin_count"
            textSize = 14f
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnPin = Button(this).apply {
            text = "Pin"
            textSize = 12f
            setTextColor(Color.WHITE)
            background = makeSquircleDrawable(active = true)
            setOnClickListener {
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
            background = makeSquircleDrawable(active = false)
            layoutParams = LinearLayout.LayoutParams(dp(44f), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(8f)
            }
            setOnClickListener {
                exitSelectionMode()
                renderFolders()
            }
        }
        bar.addView(tvCount)
        bar.addView(btnPin)
        bar.addView(btnCancel)

        val idx = parent.indexOfChild(container).coerceAtLeast(0)
        parent.addView(bar, idx)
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
        pinActionBar?.visibility = View.GONE
    }

    private fun updatePinActionBar() {
        val bar = pinActionBar ?: return
        if (!selectionMode || selectedFolders.isEmpty()) {
            bar.visibility = View.GONE
            return
        }
        bar.visibility = View.VISIBLE
        bar.findViewWithTag<TextView>("pin_count")?.text = "${selectedFolders.size} selected"
        val btnPin = bar.getChildAt(1) as? Button
        btnPin?.text = if (pinnedSet().containsAll(selectedFolders)) "Unpin" else "Pin"
    }

    private fun makeSquircleDrawable(active: Boolean): GradientDrawable = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        if (active) intArrayOf(
            Color.parseColor("#7A48B874"),
            Color.parseColor("#CC165232"),
            Color.parseColor("#E6091F13")
        ) else intArrayOf(
            Color.parseColor("#661A2B22"),
            Color.parseColor("#990B1510")
        )
    ).apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(14f).toFloat()
        setStroke(dp(1.4f), if (active) Color.parseColor("#A8F0BE") else Color.parseColor("#6676E8A5"))
    }

    private fun makeSettingsCardDrawable(): GradientDrawable = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        intArrayOf(
            Color.parseColor("#D910241A"),
            Color.parseColor("#E609140E"),
            Color.parseColor("#F2050A07")
        )
    ).apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(24f).toFloat()
        setStroke(dp(1.8f), Color.parseColor("#8CF0A8"))
    }

    private fun applyHeaderButtonStyles() {
        btnSettingsView?.background = makeSquircleDrawable(extrasPrefs.getBoolean("app_lock_enabled", false))
        btnBatteryView?.background = makeSquircleDrawable(extrasPrefs.getBoolean("battery_saver_enabled", false))
        btnScan?.background = makeSquircleDrawable(true)
    }

    private fun toggleBatterySaver() {
        val next = !extrasPrefs.getBoolean("battery_saver_enabled", false)
        extrasPrefs.edit().putBoolean("battery_saver_enabled", next).apply()
        applyHeaderButtonStyles()
        Toast.makeText(this, if (next) "Battery Saver ON (Eco Doom)" else "Battery Saver OFF", Toast.LENGTH_SHORT).show()
    }

    private fun showZenoSettingsDialog() {
        isDismissingSettings = false
        val currentEngine = extrasPrefs.getString("engine_mode", "MEDIA3") ?: "MEDIA3"
        val currentBoost = extrasPrefs.getInt("sound_boost_percent", 100)
        val lockEnabled = extrasPrefs.getBoolean("app_lock_enabled", false)
        val langLabel = when (extrasPrefs.getString("app_language", "system")) {
            "en" -> "English"
            "si" -> "සිංහල"
            else -> "System Default"
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = makeSettingsCardDrawable()
            setPadding(dp(16f), dp(14f), dp(16f), dp(14f))
            alpha = 0f; scaleX = 0.88f; scaleY = 0.88f; translationY = dp(28f).toFloat()
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4f), dp(2f), dp(34f), dp(12f))
        }
        val gear = ImageView(this).apply {
            setImageResource(android.R.drawable.ic_menu_preferences)
            setColorFilter(Color.parseColor("#8CF0A8"))
            layoutParams = LinearLayout.LayoutParams(dp(22f), dp(22f)).apply { marginEnd = dp(10f) }
        }
        val headerTitle = TextView(this).apply {
            text = "Settings"; textSize = 20f; setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val closeBtn = TextView(this).apply {
            text = "✕"; textSize = 18f; setTextColor(Color.parseColor("#DCEAE2"))
            setPadding(dp(8f), dp(2f), dp(8f), dp(2f))
        }
        header.addView(gear); header.addView(headerTitle); header.addView(closeBtn)
        card.addView(header)

        var dialogRef: AlertDialog? = null
        fun dismissWithAnim(afterAction: (() -> Unit)? = null) {
            val dlg = dialogRef ?: return
            if (isDismissingSettings) return
            isDismissingSettings = true
            stopPopupDoomSticker()
            gear.animate().rotationBy(-90f).setDuration(180L).start()
            card.animate().alpha(0f).scaleX(0.92f).scaleY(0.92f).translationY(dp(18f).toFloat())
                .setDuration(180L).setInterpolator(AccelerateDecelerateInterpolator())
                .withEndAction { runCatching { dlg.dismiss() }; afterAction?.invoke() }.start()
        }
        closeBtn.setOnClickListener { dismissWithAnim() }

        val rowsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val animatedRows = mutableListOf<View>()
        fun addDivider() {
            rowsContainer.addView(View(this).apply {
                setBackgroundColor(Color.parseColor("#2A76E8A5"))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1f))
            })
        }
        fun makeRow(iconRes: Int, title: String, subtitle: String, isSwitch: Boolean = false, switchChecked: Boolean = false, isDisabledInfo: Boolean = false, onClick: () -> Unit): View {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(6f), dp(11f), dp(6f), dp(11f))
                alpha = 0f; translationX = dp(18f).toFloat()
            }
            val icon = ImageView(this).apply {
                setImageResource(iconRes)
                setColorFilter(if (isDisabledInfo) Color.parseColor("#E07A7A") else Color.parseColor("#8CF0A8"))
                layoutParams = LinearLayout.LayoutParams(dp(24f), dp(24f)).apply { marginEnd = dp(14f) }
            }
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            col.addView(TextView(this).apply { text = title; textSize = 15f; setTextColor(if (isDisabledInfo) Color.parseColor("#F2B8B8") else Color.WHITE) })
            col.addView(TextView(this).apply { text = subtitle; textSize = 12f; setTextColor(Color.parseColor("#A5C2B2")) })
            row.addView(icon); row.addView(col)
            if (isSwitch) {
                row.addView(SwitchCompat(this).apply {
                    isChecked = switchChecked
                    thumbTintList = ColorStateList.valueOf(Color.WHITE)
                    trackTintList = ColorStateList.valueOf(if (switchChecked) Color.parseColor("#35C773") else Color.parseColor("#384B41"))
                    setOnClickListener { dismissWithAnim { onClick() } }
                })
            } else if (!isDisabledInfo) {
                row.addView(TextView(this).apply { text = "›"; textSize = 22f; setTextColor(Color.parseColor("#B6CFC1")) })
            }
            if (!isDisabledInfo) row.setOnClickListener { dismissWithAnim { onClick() } }
            animatedRows.add(row)
            return row
        }

        rowsContainer.addView(makeRow(android.R.drawable.ic_lock_lock, "Set / Change App Lock PIN", "Protect your videos with a PIN") { showSetPinDialog() })
        addDivider()
        rowsContainer.addView(makeRow(android.R.drawable.ic_secure, "Enable / Disable App Lock", if (lockEnabled) "ON" else "OFF", true, lockEnabled) { toggleAppLockWithAuth() })
        addDivider()
        rowsContainer.addView(makeRow(android.R.drawable.ic_media_play, "Video Engine Switch", "Current: $currentEngine") {
            val next = if (currentEngine == "MEDIA3") "SYSTEM_LIGHT" else "MEDIA3"
            extrasPrefs.edit().putString("engine_mode", next).apply()
            Toast.makeText(this, "Engine: $next", Toast.LENGTH_SHORT).show()
        })
        addDivider()
        rowsContainer.addView(makeRow(android.R.drawable.ic_lock_silent_mode_off, "Default Sound Boost", "Current: $currentBoost%") {
            val next = when { currentBoost < 150 -> 150; currentBoost < 200 -> 200; else -> 100 }
            extrasPrefs.edit().putInt("sound_boost_percent", next).apply()
            Toast.makeText(this, "Boost: $next%", Toast.LENGTH_SHORT).show()
        })
        addDivider()
        rowsContainer.addView(makeRow(android.R.drawable.ic_menu_recent_history, "Open Last Exported History", "Recent exports") { showLatestExportDialog() })
        addDivider()
        rowsContainer.addView(makeRow(android.R.drawable.ic_menu_myplaces, "Select Language", langLabel) { showLanguageDialog() })
        addDivider()
        rowsContainer.addView(makeRow(android.R.drawable.ic_dialog_alert, "Not Supported in System Light", "Audio picker, VLC boost (>100%), SRT sync", isDisabledInfo = true) {})

        val bottomClose = Button(this).apply {
            text = "✕"; textSize = 16f; setTextColor(Color.WHITE)
            background = makeSquircleDrawable(false)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42f)).apply { topMargin = dp(10f) }
            setOnClickListener { dismissWithAnim() }
        }
        card.addView(ScrollView(this).apply { addView(rowsContainer) })
        card.addView(bottomClose)

        val host = wrapWithCornerDoomSticker(card, atTop = true)
        dialogRef = AlertDialog.Builder(this).setView(host).create().apply {
            window?.setBackgroundDrawableResource(android.R.color.transparent)
            setCanceledOnTouchOutside(true)
            setOnCancelListener { isDismissingSettings = false; stopPopupDoomSticker() }
            setOnDismissListener { stopPopupDoomSticker() }
            show()
        }
        card.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).setDuration(260L).setInterpolator(OvershootInterpolator(1.08f)).start()
        gear.animate().rotationBy(90f).setDuration(320L).start()
        animatedRows.forEachIndexed { i, r -> r.animate().alpha(1f).translationX(0f).setStartDelay(60L + i * 35L).setDuration(210L).start() }
    }

    private fun showLanguageDialog() {
        val tags = arrayOf("system", "en", "si")
        val labels = arrayOf("System Default", "English", "සිංහල (Sinhala)")
        val checked = tags.indexOf(extrasPrefs.getString("app_language", "system")).coerceAtLeast(0)
        AlertDialog.Builder(this).setTitle("Select Language").setSingleChoiceItems(labels, checked) { d, w ->
            extrasPrefs.edit().putString("app_language", tags[w]).putBoolean("language_selected", true).apply()
            applySavedLanguage(true); d.dismiss()
        }.setNegativeButton("Cancel", null).show()
    }

    private fun showSetPinDialog() {
        val input = EditText(this).apply {
            hint = "Enter 4+ digit PIN (blank to clear)"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        }
        AlertDialog.Builder(this).setTitle("App Lock PIN").setView(input).setPositiveButton("Save") { _, _ ->
            val pin = input.text.toString().trim()
            extrasPrefs.edit().putString("app_lock_pin", pin).putBoolean("app_lock_enabled", pin.isNotEmpty()).apply()
            isUnlockedThisSession = pin.isEmpty(); applyHeaderButtonStyles()
        }.setNegativeButton("Cancel", null).show()
    }

    private fun toggleAppLockWithAuth() {
        val cur = extrasPrefs.getBoolean("app_lock_enabled", false)
        val pin = extrasPrefs.getString("app_lock_pin", "") ?: ""
        if (!cur && pin.isEmpty()) { showSetPinDialog(); return }
        if (cur) verifyPinOrBiometric { extrasPrefs.edit().putBoolean("app_lock_enabled", false).apply(); isUnlockedThisSession = true; applyHeaderButtonStyles() }
        else { extrasPrefs.edit().putBoolean("app_lock_enabled", true).apply(); applyHeaderButtonStyles() }
    }

    private fun enforceAppLockIfNeeded() {
        if (extrasPrefs.getBoolean("app_lock_enabled", false) && !isUnlockedThisSession && !isPromptShowing) {
            verifyPinOrBiometric { isUnlockedThisSession = true }
        }
    }

    private fun verifyPinOrBiometric(onSuccess: () -> Unit) {
        val canBio = BiometricManager.from(this).canAuthenticate(
            BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        ) == BiometricManager.BIOMETRIC_SUCCESS
        if (!canBio) { showPinUnlockDialog(onSuccess); return }
        isPromptShowing = true
        BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult) { isPromptShowing = false; onSuccess() }
            override fun onAuthenticationError(c: Int, s: CharSequence) { isPromptShowing = false; showPinUnlockDialog(onSuccess) }
        }).authenticate(
            BiometricPrompt.PromptInfo.Builder().setTitle("Zeno Player Locked").setSubtitle("Unlock to continue")
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL).build()
        )
    }

    private fun showPinUnlockDialog(onSuccess: () -> Unit) {
        val saved = extrasPrefs.getString("app_lock_pin", "") ?: ""
        if (saved.isEmpty()) { onSuccess(); return }
        val input = EditText(this).apply { inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD }
        AlertDialog.Builder(this).setTitle("Unlock Zeno Player").setView(input).setCancelable(false)
            .setPositiveButton("Unlock") { _, _ -> if (input.text.toString().trim() == saved) onSuccess() else showPinUnlockDialog(onSuccess) }
            .setNegativeButton("Exit") { _, _ -> finishAffinity() }.show()
    }

    private fun showLatestExportDialog() {
        val latest = File(getExternalFilesDir(null) ?: filesDir, "exports").listFiles()?.maxByOrNull { it.lastModified() }
        if (latest == null) { Toast.makeText(this, "No exports yet", Toast.LENGTH_SHORT).show(); return }
        AlertDialog.Builder(this).setTitle(latest.name).setMessage(runCatching { latest.readText() }.getOrDefault("")).setPositiveButton("OK", null).show()
    }

    private fun ensureMediaPermissionAndScan() {
        val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) arrayOf(Manifest.permission.READ_MEDIA_VIDEO)
        else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        if (perms.all { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }) {
            loadVideoFolders()
        } else {
            lastScanMessage = "Video permission needed. Tap to allow."
            renderFolders()
            permissionLauncher.launch(perms)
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
            MediaStore.Video.Media.TITLE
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
                val rCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) c.getColumnIndex(MediaStore.Video.Media.RELATIVE_PATH) else -1
                @Suppress("DEPRECATION") val pCol = c.getColumnIndex(MediaStore.Video.Media.DATA)
                while (c.moveToNext()) {
                    val id = c.getLong(idCol)
                    val folder = resolveFolderName(
                        if (bCol >= 0) c.getString(bCol) else null,
                        if (rCol >= 0) c.getString(rCol) else null,
                        if (pCol >= 0) c.getString(pCol) else null
                    )
                    val title = (if (tCol >= 0) c.getString(tCol) else null)?.takeIf { it.isNotBlank() }
                        ?: (if (dCol >= 0) c.getString(dCol) else null)?.substringBeforeLast('.')?.takeIf { it.isNotBlank() }
                        ?: "Video $id"
                    val uri = Uri.withAppendedPath(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id.toString())
                    map.getOrPut(folder) { mutableListOf() }.add(VideoItem(uri, title))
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
                setTextColor(Color.parseColor("#A5C2B2"))
                setPadding(0, dp(4f), 0, 0)
            })
            container.addView(emptyCard)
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
                    } else showFolderVideosDialog(folder, videos)
                }
            }
            val prefix = when {
                selectionMode && isSelected -> "☑ "
                selectionMode -> "☐ "
                isPinned -> "📌 "
                else -> ""
            }
            row.addView(TextView(this).apply { text = "$prefix$folder"; textSize = 18f; setTextColor(Color.WHITE) })
            row.addView(TextView(this).apply {
                text = "${videos.size} ${if (videos.size == 1) "video" else "videos"}"
                textSize = 13f
                setTextColor(Color.parseColor("#B8D4C4"))
            })
            container.addView(row)
        }
    }

    private fun showFolderVideosDialog(folder: String, videos: List<VideoItem>) {
        if (videos.isEmpty()) return
        val labels = videos.mapIndexed { i, v -> "${i + 1}. ${v.title}" }.toTypedArray()
        AlertDialog.Builder(this).setTitle("$folder (${videos.size})")
            .setItems(labels) { _, w -> openFolderInPlayer(folder, videos, w) }
            .setPositiveButton("Play All") { _, _ -> openFolderInPlayer(folder, videos, 0) }
            .setNegativeButton("Close", null).show()
    }

    private fun openFolderInPlayer(folder: String, videos: List<VideoItem>, idx: Int) {
        val safe = idx.coerceIn(0, videos.lastIndex)
        startActivity(Intent(this, PlayerActivity::class.java).apply {
            data = videos[safe].uri
            putStringArrayListExtra("playlist_uris", ArrayList(videos.map { it.uri.toString() }))
            putExtra("video_index", safe)
            putExtra("video_title", videos[safe].title)
            putExtra("folder_name", folder)
        })
    }

    private fun dp(v: Float): Int = (v * resources.displayMetrics.density).toInt()
}
