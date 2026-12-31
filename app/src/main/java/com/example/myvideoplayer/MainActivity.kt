package com.example.myvideoplayer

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
    private var doomAnimator: AnimatorSet? = null

    private var cachedFolders: Map<String, List<VideoItem>> = emptyMap()
    private val selectedFolders = LinkedHashSet<String>()
    private var selectionMode = false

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

        bindHeaderButtons()
        setupPinActionBar()
        attachCodeOnlyDoomSticker()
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
        if (extrasPrefs.getBoolean("language_selected", false)) {
            enforceAppLockIfNeeded()
        }
    }

    override fun onDestroy() {
        doomAnimator?.cancel()
        doomAnimator = null
        super.onDestroy()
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

        AlertDialog.Builder(this)
            .setTitle("Choose Language / භාෂාව තෝරන්න")
            .setCancelable(false)
            .setSingleChoiceItems(labels, selectedIdx) { _, which -> selectedIdx = which }
            .setPositiveButton("Continue") { dialog, _ ->
                val chosenTag = tags[selectedIdx]
                extrasPrefs.edit()
                    .putString("app_language", chosenTag)
                    .putBoolean("language_selected", true)
                    .apply()
                isLanguageDialogShowing = false
                dialog.dismiss()
                applySavedLanguage(recreateIfNeeded = true)
                ensureMediaPermissionAndScan()
            }
            .show()
    }

    private fun attachCodeOnlyDoomSticker() {
        val root = window?.decorView?.findViewById<ViewGroup>(android.R.id.content) ?: return
        val doomResId = resources.getIdentifier("doom_sticker", "drawable", packageName)
            .takeIf { it != 0 }
            ?: resources.getIdentifier("ic_launcher_foreground", "mipmap", packageName)
                .takeIf { it != 0 }
            ?: return

        if (root.findViewWithTag<View>("doom_sticker_overlay") != null) return

        val size = dp(54f)
        val sticker = ImageView(this).apply {
            tag = "doom_sticker_overlay"
            setImageResource(doomResId)
            alpha = 0.92f
            isClickable = false
            isFocusable = false
            layoutParams = FrameLayout.LayoutParams(size, size).apply {
                gravity = Gravity.BOTTOM or Gravity.END
                setMargins(0, 0, dp(14f), dp(18f))
            }
        }
        root.addView(sticker)

        val hopY = ObjectAnimator.ofFloat(sticker, View.TRANSLATION_Y, 0f, -dp(10f).toFloat(), 0f).apply {
            duration = 640L
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
        }
        val tilt = ObjectAnimator.ofFloat(sticker, View.ROTATION, -8f, 8f, -8f).apply {
            duration = 640L
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
        }
        val squashX = ObjectAnimator.ofFloat(sticker, View.SCALE_X, 1.0f, 1.09f, 0.95f, 1.0f).apply {
            duration = 640L
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
        }
        val squashY = ObjectAnimator.ofFloat(sticker, View.SCALE_Y, 1.0f, 0.91f, 1.06f, 1.0f).apply {
            duration = 640L
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
        }

        doomAnimator = AnimatorSet().apply {
            playTogether(hopY, tilt, squashX, squashY)
            start()
        }
    }

    private fun bindHeaderButtons() {
        val resIdScan = resources.getIdentifier("btnScan", "id", packageName)
        if (resIdScan != 0) {
            btnScan = findViewById(resIdScan)
            btnScan?.setOnClickListener {
                loadVideoFolders()
                Toast.makeText(this, "Scanning... Doom approves.", Toast.LENGTH_SHORT).show()
            }
        }

        val resIdSettings = resources.getIdentifier("btnSettings", "id", packageName)
        val resIdBattery = resources.getIdentifier("btnBatterySaver", "id", packageName)

        if (resIdSettings != 0 && resIdBattery != 0) {
            btnSettingsView = findViewById<View>(resIdSettings)?.apply {
                setOnClickListener { showZenoSettingsDialog() }
            }
            btnBatteryView = findViewById<View>(resIdBattery)?.apply {
                setOnClickListener { toggleBatterySaver() }
            }
            return
        }

        val scan = btnScan ?: return
        val parent = scan.parent as? ViewGroup ?: return

        val settingsBtn = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_menu_preferences)
            setColorFilter(Color.parseColor("#8CE8A9"))
            contentDescription = "Settings"
            layoutParams = LinearLayout.LayoutParams(dp(42f), dp(42f)).apply { marginEnd = dp(8f) }
            setOnClickListener { showZenoSettingsDialog() }
        }

        val batteryBtn = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_lock_idle_charging)
            setColorFilter(Color.parseColor("#8CE8A9"))
            contentDescription = "Battery Saver"
            layoutParams = LinearLayout.LayoutParams(dp(42f), dp(42f)).apply { marginEnd = dp(8f) }
            setOnClickListener { toggleBatterySaver() }
        }

        val scanIndex = parent.indexOfChild(scan).coerceAtLeast(0)
        parent.addView(batteryBtn, scanIndex)
        parent.addView(settingsBtn, scanIndex)

        btnBatteryView = batteryBtn
        btnSettingsView = settingsBtn
    }

    private fun setupPinActionBar() {
        val containerId = resources.getIdentifier("folderContainer", "id", packageName)
        val container = if (containerId != 0) findViewById<LinearLayout>(containerId) else null ?: return
        val parent = container.parent as? ViewGroup ?: return

        val bar = LinearLayout(this).apply {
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
                val allSelectedAlreadyPinned = selectedFolders.isNotEmpty() && pinned.containsAll(selectedFolders)
                if (allSelectedAlreadyPinned) pinned.removeAll(selectedFolders) else pinned.addAll(selectedFolders)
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
        val pinned = pinnedSet()
        btnPin?.text = if (pinned.containsAll(selectedFolders)) "Unpin" else "Pin"
    }

    private fun makeSquircleDrawable(active: Boolean): GradientDrawable {
        val radius = dp(14f).toFloat()
        val stroke = dp(1.4f)
        return if (active) {
            GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(
                    Color.parseColor("#7A48B874"),
                    Color.parseColor("#CC165232"),
                    Color.parseColor("#E6091F13")
                )
            ).apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = radius
                setStroke(stroke, Color.parseColor("#A8F0BE"))
            }
        } else {
            GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(
                    Color.parseColor("#661A2B22"),
                    Color.parseColor("#990B1510")
                )
            ).apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = radius
                setStroke(stroke, Color.parseColor("#6676E8A5"))
            }
        }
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
        val batteryOn = extrasPrefs.getBoolean("battery_saver_enabled", false)
        val lockOn = extrasPrefs.getBoolean("app_lock_enabled", false)
        btnSettingsView?.background = makeSquircleDrawable(active = lockOn)
        btnBatteryView?.background = makeSquircleDrawable(active = batteryOn)
        btnScan?.background = makeSquircleDrawable(active = true)
    }

    private fun toggleBatterySaver() {
        val next = !extrasPrefs.getBoolean("battery_saver_enabled", false)
        extrasPrefs.edit().putBoolean("battery_saver_enabled", next).apply()
        applyHeaderButtonStyles()
        Toast.makeText(
            this,
            if (next) "Battery Saver ON (Eco Doom)" else "Battery Saver OFF",
            Toast.LENGTH_SHORT
        ).show()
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
            alpha = 0f
            scaleX = 0.88f
            scaleY = 0.88f
            translationY = dp(28f).toFloat()
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4f), dp(2f), dp(4f), dp(12f))
        }
        val gear = ImageView(this).apply {
            setImageResource(android.R.drawable.ic_menu_preferences)
            setColorFilter(Color.parseColor("#8CF0A8"))
            layoutParams = LinearLayout.LayoutParams(dp(22f), dp(22f)).apply { marginEnd = dp(10f) }
        }
        val headerTitle = TextView(this).apply {
            text = "Settings"
            textSize = 20f
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val closeBtn = TextView(this).apply {
            text = "✕"
            textSize = 18f
            setTextColor(Color.parseColor("#DCEAE2"))
            setPadding(dp(8f), dp(2f), dp(8f), dp(2f))
        }
        header.addView(gear)
        header.addView(headerTitle)
        header.addView(closeBtn)
        card.addView(header)

        var dialogRef: AlertDialog? = null
        fun dismissWithAnim(afterAction: (() -> Unit)? = null) {
            val dlg = dialogRef ?: return
            if (isDismissingSettings) return
            isDismissingSettings = true
            gear.animate().rotationBy(-90f).setDuration(180L).start()
            card.animate()
                .alpha(0f)
                .scaleX(0.92f)
                .scaleY(0.92f)
                .translationY(dp(18f).toFloat())
                .setDuration(180L)
                .setInterpolator(AccelerateDecelerateInterpolator())
                .withEndAction {
                    runCatching { dlg.dismiss() }
                    afterAction?.invoke()
                }
                .start()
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
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                alpha = 0f
                translationX = dp(18f).toFloat()
            }
            val icon = ImageView(this).apply {
                setImageResource(iconRes)
                setColorFilter(if (isDisabledInfo) Color.parseColor("#E07A7A") else Color.parseColor("#8CF0A8"))
                layoutParams = LinearLayout.LayoutParams(dp(24f), dp(24f)).apply { marginEnd = dp(14f) }
            }
            val textCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val tvTitle = TextView(this).apply {
                text = title
                textSize = 15f
                setTextColor(if (isDisabledInfo) Color.parseColor("#F2B8B8") else Color.WHITE)
            }
            val tvSub = TextView(this).apply {
                text = subtitle
                textSize = 12f
                setTextColor(Color.parseColor("#A5C2B2"))
                setPadding(0, dp(2f), 0, 0)
            }
            textCol.addView(tvTitle)
            textCol.addView(tvSub)
            row.addView(icon)
            row.addView(textCol)

            if (isSwitch) {
                val sw = SwitchCompat(this).apply {
                    isChecked = switchChecked
                    thumbTintList = ColorStateList.valueOf(Color.WHITE)
                    trackTintList = ColorStateList.valueOf(
                        if (switchChecked) Color.parseColor("#35C773") else Color.parseColor("#384B41")
                    )
                    setOnClickListener { dismissWithAnim { onClick() } }
                }
                row.addView(sw)
            } else if (!isDisabledInfo) {
                val chev = TextView(this).apply {
                    text = "›"
                    textSize = 22f
                    setTextColor(Color.parseColor("#B6CFC1"))
                    setPadding(dp(8f), 0, dp(2f), 0)
                }
                row.addView(chev)
            }

            if (!isDisabledInfo) {
                row.setOnClickListener { dismissWithAnim { onClick() } }
            }
            animatedRows.add(row)
            return row
        }

        rowsContainer.addView(makeRow(android.R.drawable.ic_lock_lock, "Set / Change App Lock PIN", "Protect your videos with a PIN") { showSetPinDialog() })
        addDivider()
        rowsContainer.addView(makeRow(android.R.drawable.ic_secure, "Enable / Disable App Lock", if (lockEnabled) "App lock is currently ON" else "App lock is currently OFF", isSwitch = true, switchChecked = lockEnabled) { toggleAppLockWithAuth() })
        addDivider()
        rowsContainer.addView(makeRow(android.R.drawable.ic_media_play, "Video Engine Switch", if (currentEngine == "MEDIA3") "Current: ExoPlayer" else "Current: System Light") {
            val nextEngine = if (currentEngine == "MEDIA3") "SYSTEM_LIGHT" else "MEDIA3"
            extrasPrefs.edit().putString("engine_mode", nextEngine).apply()
            Toast.makeText(this, "Engine set to $nextEngine", Toast.LENGTH_SHORT).show()
        })
        addDivider()
        rowsContainer.addView(makeRow(android.R.drawable.ic_lock_silent_mode_off, "Default Sound Boost", "Current: ${currentBoost}%") {
            val nextBoost = when { currentBoost < 150 -> 150; currentBoost < 200 -> 200; else -> 100 }
            extrasPrefs.edit().putInt("sound_boost_percent", nextBoost).apply()
            Toast.makeText(this, "Sound Boost: $nextBoost%", Toast.LENGTH_SHORT).show()
        })
        addDivider()
        rowsContainer.addView(makeRow(android.R.drawable.ic_menu_recent_history, "Open Last Exported History", "View your recent exports") { showLatestExportDialog() })
        addDivider()
        rowsContainer.addView(makeRow(android.R.drawable.ic_menu_myplaces, "Select Language", langLabel) { showLanguageDialog() })
        addDivider()
        rowsContainer.addView(
            makeRow(
                android.R.drawable.ic_dialog_alert,
                "Not Supported in System Light",
                "Audio track picker, VLC boost (>100%), SRT sync",
                isDisabledInfo = true
            ) {}
        )

        val bottomClose = Button(this).apply {
            text = "✕"
            textSize = 16f
            setTextColor(Color.WHITE)
            background = makeSquircleDrawable(active = false)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(42f)
            ).apply { topMargin = dp(10f) }
            setOnClickListener { dismissWithAnim() }
        }

        card.addView(ScrollView(this).apply { addView(rowsContainer) })
        card.addView(bottomClose)

        dialogRef = AlertDialog.Builder(this)
            .setView(card)
            .create().apply {
                window?.setBackgroundDrawableResource(android.R.color.transparent)
                setCanceledOnTouchOutside(true)
                setOnCancelListener { isDismissingSettings = false }
                show()
            }

        card.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f)
            .setDuration(260L).setInterpolator(OvershootInterpolator(1.08f)).start()
        gear.animate().rotationBy(90f).setDuration(320L).setInterpolator(OvershootInterpolator(1.2f)).start()
        animatedRows.forEachIndexed { idx, row ->
            row.animate().alpha(1f).translationX(0f)
                .setStartDelay(60L + idx * 35L).setDuration(210L)
                .setInterpolator(AccelerateDecelerateInterpolator()).start()
        }
    }

    private fun showLanguageDialog() {
        val tags = arrayOf("system", "en", "si")
        val labels = arrayOf("System Default", "English", "සිංහල (Sinhala)")
        val currentTag = extrasPrefs.getString("app_language", "system") ?: "system"
        val checkedIdx = tags.indexOf(currentTag).coerceAtLeast(0)

        AlertDialog.Builder(this)
            .setTitle("Select Language")
            .setSingleChoiceItems(labels, checkedIdx) { dialog, which ->
                extrasPrefs.edit()
                    .putString("app_language", tags[which])
                    .putBoolean("language_selected", true)
                    .apply()
                applySavedLanguage(recreateIfNeeded = true)
                Toast.makeText(this, "Language: ${labels[which]}", Toast.LENGTH_SHORT).show()
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showSetPinDialog() {
        val currentPin = extrasPrefs.getString("app_lock_pin", "") ?: ""
        val input = EditText(this).apply {
            hint = if (currentPin.isEmpty()) "Enter new 4+ digit PIN" else "Enter new PIN (or blank to clear)"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(12f), dp(20f), dp(4f))
            addView(input)
        }
        AlertDialog.Builder(this)
            .setTitle("App Lock PIN")
            .setView(box)
            .setPositiveButton("Save") { _, _ ->
                val pin = input.text.toString().trim()
                extrasPrefs.edit().putString("app_lock_pin", pin).putBoolean("app_lock_enabled", pin.isNotEmpty()).apply()
                isUnlockedThisSession = pin.isEmpty()
                applyHeaderButtonStyles()
                Toast.makeText(this, if (pin.isNotEmpty()) "PIN Saved & Lock ON" else "PIN Cleared", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun toggleAppLockWithAuth() {
        val current = extrasPrefs.getBoolean("app_lock_enabled", false)
        val pin = extrasPrefs.getString("app_lock_pin", "") ?: ""
        if (!current && pin.isEmpty()) { showSetPinDialog(); return }
        if (current) {
            verifyPinOrBiometric {
                extrasPrefs.edit().putBoolean("app_lock_enabled", false).apply()
                isUnlockedThisSession = true
                applyHeaderButtonStyles()
                Toast.makeText(this, "App Lock OFF", Toast.LENGTH_SHORT).show()
            }
        } else {
            extrasPrefs.edit().putBoolean("app_lock_enabled", true).apply()
            applyHeaderButtonStyles()
            Toast.makeText(this, "App Lock ON", Toast.LENGTH_SHORT).show()
        }
    }

    private fun enforceAppLockIfNeeded() {
        val lockEnabled = extrasPrefs.getBoolean("app_lock_enabled", false)
        if (!lockEnabled || isUnlockedThisSession || isPromptShowing) return
        verifyPinOrBiometric { isUnlockedThisSession = true }
    }

    private fun verifyPinOrBiometric(onSuccess: () -> Unit) {
        val canBio = BiometricManager.from(this).canAuthenticate(
            BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        ) == BiometricManager.BIOMETRIC_SUCCESS

        if (canBio) {
            isPromptShowing = true
            val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    isPromptShowing = false; onSuccess()
                }
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    isPromptShowing = false; showPinUnlockDialog(onSuccess)
                }
            })
            prompt.authenticate(
                BiometricPrompt.PromptInfo.Builder()
                    .setTitle("Zeno Player Locked")
                    .setSubtitle("Unlock to continue")
                    .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                    .build()
            )
        } else {
            showPinUnlockDialog(onSuccess)
        }
    }

    private fun showPinUnlockDialog(onSuccess: () -> Unit) {
        val savedPin = extrasPrefs.getString("app_lock_pin", "") ?: ""
        if (savedPin.isEmpty()) { onSuccess(); return }
        val input = EditText(this).apply {
            hint = "Enter PIN"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        }
        AlertDialog.Builder(this)
            .setTitle("Unlock Zeno Player")
            .setView(input)
            .setCancelable(false)
            .setPositiveButton("Unlock") { _, _ ->
                if (input.text.toString().trim() == savedPin) onSuccess()
                else { Toast.makeText(this, "Wrong PIN", Toast.LENGTH_SHORT).show(); showPinUnlockDialog(onSuccess) }
            }
            .setNegativeButton("Exit") { _, _ -> finishAffinity() }
            .show()
    }

    private fun showLatestExportDialog() {
        val dir = File(getExternalFilesDir(null) ?: filesDir, "exports")
        val latest = dir.listFiles()?.maxByOrNull { it.lastModified() }
        if (latest == null) { Toast.makeText(this, "No exported history yet", Toast.LENGTH_SHORT).show(); return }
        AlertDialog.Builder(this).setTitle(latest.name)
            .setMessage(runCatching { latest.readText() }.getOrDefault("Unable to read export."))
            .setPositiveButton("OK", null).show()
    }

    private fun ensureMediaPermissionAndScan() {
        val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) arrayOf(Manifest.permission.READ_MEDIA_VIDEO)
        else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        val missing = perms.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) loadVideoFolders() else permissionLauncher.launch(missing.toTypedArray())
    }

    private fun resolveFolderName(bucketName: String?, relativePath: String?, dataPath: String?): String {
        val cleanBucket = bucketName?.trim().orEmpty()
        if (cleanBucket.isNotEmpty() && cleanBucket != "0") {
            return cleanBucket
        }

        val cleanRel = relativePath?.trim('/')?.split('/')?.lastOrNull { it.isNotBlank() && it != "0" }
        if (!cleanRel.isNullOrBlank()) {
            return cleanRel
        }

        val parentName = dataPath
            ?.let { File(it).parentFile?.name }
            ?.trim()
            ?.takeIf { it.isNotBlank() && it != "0" && it != "emulated" && it != "storage" }
        if (!parentName.isNullOrBlank()) {
            return parentName
        }

        return "Internal Videos"
    }

    private fun loadVideoFolders() {
        val map = LinkedHashMap<String, MutableList<VideoItem>>()
        val projection = mutableListOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.BUCKET_DISPLAY_NAME,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.TITLE
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            projection.add(MediaStore.Video.Media.RELATIVE_PATH)
        }
        @Suppress("DEPRECATION")
        projection.add(MediaStore.Video.Media.DATA)

        contentResolver.query(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            projection.toTypedArray(),
            null,
            null,
            "${MediaStore.Video.Media.DATE_ADDED} DESC"
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
            val bucketCol = cursor.getColumnIndex(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
            val displayCol = cursor.getColumnIndex(MediaStore.Video.Media.DISPLAY_NAME)
            val titleCol = cursor.getColumnIndex(MediaStore.Video.Media.TITLE)
            val relCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                cursor.getColumnIndex(MediaStore.Video.Media.RELATIVE_PATH)
            } else -1
            @Suppress("DEPRECATION")
            val dataCol = cursor.getColumnIndex(MediaStore.Video.Media.DATA)

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val bucket = if (bucketCol >= 0) cursor.getString(bucketCol) else null
                val relPath = if (relCol >= 0) cursor.getString(relCol) else null
                val dataPath = if (dataCol >= 0) cursor.getString(dataCol) else null
                val folderName = resolveFolderName(bucket, relPath, dataPath)

                val rawDisplay = if (displayCol >= 0) cursor.getString(displayCol) else null
                val rawTitle = if (titleCol >= 0) cursor.getString(titleCol) else null
                val videoTitle = rawTitle?.takeIf { it.isNotBlank() }
                    ?: rawDisplay?.substringBeforeLast('.')?.takeIf { it.isNotBlank() }
                    ?: "Video $id"

                val uri = Uri.withAppendedPath(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id.toString())
                map.getOrPut(folderName) { mutableListOf() }.add(VideoItem(uri, videoTitle))
            }
        }
        cachedFolders = map
        renderFolders()
    }

    private fun renderFolders() {
        val containerId = resources.getIdentifier("folderContainer", "id", packageName)
        val container = if (containerId != 0) findViewById<LinearLayout>(containerId) else null ?: return
        container.removeAllViews()

        val pinned = pinnedSet()
        val sorted = cachedFolders.entries.sortedWith { a, b ->
            val aPinned = a.key in pinned
            val bPinned = b.key in pinned
            if (aPinned != bPinned) {
                if (aPinned) -1 else 1
            } else {
                a.key.lowercase().compareTo(b.key.lowercase())
            }
        }

        sorted.forEach { (folderName, videos) ->
            val isPinned = folderName in pinned
            val isSelected = folderName in selectedFolders

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(18f), dp(14f), dp(18f), dp(14f))
                background = makeSquircleDrawable(active = isSelected || isPinned)
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(10f) }

                setOnLongClickListener {
                    enterSelectionMode(folderName)
                    true
                }
                setOnClickListener {
                    if (selectionMode) {
                        if (folderName in selectedFolders) selectedFolders.remove(folderName) else selectedFolders.add(folderName)
                        if (selectedFolders.isEmpty()) exitSelectionMode() else updatePinActionBar()
                        renderFolders()
                    } else {
                        showFolderVideosDialog(folderName, videos)
                    }
                }
            }

            val prefix = when {
                selectionMode && isSelected -> "☑ "
                selectionMode -> "☐ "
                isPinned -> "📌 "
                else -> ""
            }
            val title = TextView(this).apply {
                text = "$prefix$folderName"
                textSize = 18f
                setTextColor(Color.WHITE)
            }
            val count = TextView(this).apply {
                text = "${videos.size} ${if (videos.size == 1) "video" else "videos"}"
                textSize = 13f
                setTextColor(Color.parseColor("#B8D4C4"))
            }
            row.addView(title)
            row.addView(count)
            container.addView(row)
        }
    }

    private fun showFolderVideosDialog(folderName: String, videos: List<VideoItem>) {
        if (videos.isEmpty()) return
        val labels = videos.mapIndexed { idx, item -> "${idx + 1}. ${item.title}" }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("$folderName (${videos.size})")
            .setItems(labels) { _, which ->
                openFolderInPlayer(folderName, videos, startIndex = which)
            }
            .setPositiveButton("Play All") { _, _ ->
                openFolderInPlayer(folderName, videos, startIndex = 0)
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun openFolderInPlayer(folderName: String, videos: List<VideoItem>, startIndex: Int) {
        if (videos.isEmpty()) return
        val safeIdx = startIndex.coerceIn(0, videos.lastIndex)
        val uris = videos.map { it.uri }
        val intent = Intent(this, PlayerActivity::class.java).apply {
            data = uris[safeIdx]
            putStringArrayListExtra("playlist_uris", ArrayList(uris.map { it.toString() }))
            putExtra("video_index", safeIdx)
            putExtra("video_title", videos[safeIdx].title)
            putExtra("folder_name", folderName)
        }
        startActivity(intent)
    }

    private fun dp(value: Float): Int = (value * resources.displayMetrics.density).toInt()
}
