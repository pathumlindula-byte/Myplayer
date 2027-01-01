package com.kaveenthsara.zenoplayer

import android.Manifest
import android.app.Activity
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private companion object {
        const val PREFS_NAME = "zeno_player_extras"
        const val MAGIC_MID = "#1B6B3E"
        const val STEEL = "#CBE5D6"
        const val SUBTEXT = "#B6D6C4"
        const val TAG_PILL = "zeno_floating_actions"
        const val TAG_BASE_TOP = "zeno_base_top_padding"
    }

    private data class VideoEntry(val uri: Uri, val title: String, val folder: String)

    private var btnScan: View? = null
    private var btnSettingsView: ImageButton? = null
    private var btnBatteryView: ImageButton? = null

    private var cachedFolders: List<String> = emptyList()
    private var cachedVideos: List<VideoEntry> = emptyList()
    private var insetsAttached = false
    private var activeDialog: AlertDialog? = null
    private val ioExecutor = Executors.newSingleThreadExecutor()

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            refreshHeaderAndFolders()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        btnScan = findViewById(resources.getIdentifier("btnScan", "id", packageName))
            ?: findViewById(resources.getIdentifier("btn_scan", "id", packageName))

        applyRootStatusBarPadding()

        btnScan?.setOnClickListener {
            if (!hasMediaPermission()) {
                ensureMediaPermissionAndLoad()
                return@setOnClickListener
            }
            refreshHeaderAndFolders {
                val list = cachedVideos
                if (list.isNotEmpty()) {
                    launchPlayerSafe(list.first().folder, list.map { it.uri }, list.map { it.title }, 0)
                } else {
                    toast(tr(this, "No videos found", "Videos හමු නොවුණි"))
                }
            }
        }

        attachHeaderPillNextToScan()
        applyHeaderButtonStyles()
        ensureMediaPermissionAndLoad()
    }

    override fun onResume() {
        super.onResume()
        applyRootStatusBarPadding()
        repositionHeaderPill()
        applyHeaderButtonStyles()
        if (isBatterySaverEnabled(this)) applyPowerSavingBrightness(this, true)
        if (hasMediaPermission()) refreshHeaderAndFolders()
    }

    override fun onDestroy() {
        ioExecutor.shutdown()
        activeDialog?.dismiss()
        activeDialog = null
        btnSettingsView = null
        btnBatteryView = null
        super.onDestroy()
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun applyRootStatusBarPadding() {
        val content = window?.decorView?.findViewById<ViewGroup>(android.R.id.content) ?: return
        val child = content.getChildAt(0) ?: return
        val baseTop = (child.getTag(TAG_BASE_TOP.hashCode()) as? Int) ?: child.paddingTop.also {
            child.setTag(TAG_BASE_TOP.hashCode(), it)
        }
        if (insetsAttached) {
            ViewCompat.requestApplyInsets(child)
            return
        }
        insetsAttached = true
        ViewCompat.setOnApplyWindowInsetsListener(child) { v, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.statusBars())
            v.setPadding(
                v.paddingLeft,
                baseTop + sysBars.top + dp(this, 6f),
                v.paddingRight,
                v.paddingBottom
            )
            repositionHeaderPill()
            insets
        }
        ViewCompat.requestApplyInsets(child)
    }

    private fun mediaPermission(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.READ_MEDIA_VIDEO
        else Manifest.permission.READ_EXTERNAL_STORAGE

    private fun hasMediaPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, mediaPermission()) == PackageManager.PERMISSION_GRANTED

    private fun ensureMediaPermissionAndLoad() {
        // permission තියෙනවා නම් load වෙන්නේ onResume එකෙන්
        if (!hasMediaPermission()) permissionLauncher.launch(arrayOf(mediaPermission()))
    }

    private fun refreshHeaderAndFolders(onDone: (() -> Unit)? = null) {
        if (ioExecutor.isShutdown) return
        ioExecutor.execute {
            val folders = LinkedHashSet<String>()
            val videos = ArrayList<VideoEntry>()

            runCatching {
                val proj = arrayOf(
                    MediaStore.Video.Media._ID,
                    MediaStore.Video.Media.DISPLAY_NAME,
                    MediaStore.Video.Media.BUCKET_DISPLAY_NAME
                )
                contentResolver.query(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    proj, null, null,
                    "${MediaStore.Video.Media.DATE_ADDED} DESC"
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                    val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                    val bucketCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
                    while (cursor.moveToNext()) {
                        val uri = ContentUris.withAppendedId(
                            MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cursor.getLong(idCol)
                        )
                        val bucket = cursor.getString(bucketCol).orEmpty()
                        val title = cursor.getString(nameCol).orEmpty()
                        if (bucket.isNotBlank()) folders.add(bucket)
                        videos.add(VideoEntry(uri, title.ifBlank { "Video" }, bucket.ifBlank { "Videos" }))
                    }
                }
            }

            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                cachedFolders = folders.toList()
                cachedVideos = videos
                repositionHeaderPill()
                applyHeaderButtonStyles()
                onDone?.invoke()
            }
        }
    }

    private fun attachHeaderPillNextToScan() {
        val root = window?.decorView?.findViewById<ViewGroup>(android.R.id.content) ?: return
        root.findViewWithTag<View>(TAG_PILL)?.let { root.removeView(it) }

        val btnSize = dp(this, 36f)
        val gap = dp(this, 8f)

        val pill = LinearLayout(this).apply {
            tag = TAG_PILL
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = FrameLayout.LayoutParams((btnSize * 2) + gap, btnSize).apply {
                gravity = Gravity.TOP or Gravity.END
                topMargin = dp(this@MainActivity, 96f)
                marginEnd = dp(this@MainActivity, 14f)
            }
        }

        val settingsBtn = ImageButton(this).apply {
            setImageResource(resolveGearIconRes(this@MainActivity))
            setColorFilter(Color.parseColor(STEEL))
            contentDescription = "Settings"
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            layoutParams = LinearLayout.LayoutParams(btnSize, btnSize).apply { marginEnd = gap }
            setOnClickListener { showSettingsDialog() }
        }

        val batteryBtn = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_lock_idle_charging)
            setColorFilter(Color.parseColor(STEEL))
            contentDescription = "Battery Saver"
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            layoutParams = LinearLayout.LayoutParams(btnSize, btnSize)
            setOnClickListener {
                toggleBatterySaver(this@MainActivity) { applyHeaderButtonStyles() }
            }
        }

        pill.addView(settingsBtn)
        pill.addView(batteryBtn)
        root.addView(pill)

        btnSettingsView = settingsBtn
        btnBatteryView = batteryBtn

        repositionHeaderPill()
    }

    private fun repositionHeaderPill() {
        val root = window?.decorView?.findViewById<ViewGroup>(android.R.id.content) ?: return
        val pill = root.findViewWithTag<View>(TAG_PILL) ?: run {
            attachHeaderPillNextToScan()
            return
        }
        val target = btnScan ?: return

        target.post {
            if (isFinishing || isDestroyed) return@post
            if (root.width <= 0 || target.height <= 0) return@post

            val rootLoc = IntArray(2)
            val scanLoc = IntArray(2)
            root.getLocationOnScreen(rootLoc)
            target.getLocationOnScreen(scanLoc)

            val lp = pill.layoutParams as? FrameLayout.LayoutParams ?: return@post
            lp.gravity = Gravity.TOP or Gravity.END
            lp.leftMargin = 0
            lp.topMargin = ((scanLoc[1] - rootLoc[1]) + target.height + dp(this, 8f))
                .coerceAtLeast(dp(this, 8f))
            lp.marginEnd = ((rootLoc[0] + root.width) - (scanLoc[0] + target.width))
                .coerceIn(dp(this, 12f), (root.width - lp.width - dp(this, 12f)).coerceAtLeast(dp(this, 12f)))
            pill.layoutParams = lp
            pill.bringToFront()
        }
    }

    private fun applyHeaderButtonStyles() {
        btnSettingsView?.background = glassDrawable(this, false)
        btnBatteryView?.background = glassDrawable(this, isBatterySaverEnabled(this))
    }

    fun launchPlayerSafe(folder: String, uris: List<Uri>, titles: List<String>, idx: Int) {
        if (uris.isEmpty() || isFinishing || isDestroyed) return
        val safe = idx.coerceIn(0, uris.lastIndex)
        val uri = uris[safe]
        val safeTitle = titles.getOrElse(safe) { "Video" }
        // videos ගොඩක් තියෙද්දී Intent එක ලොකු වෙලා fail වෙන එක වළක්වයි
        val from = (safe - 250).coerceAtLeast(0)
        val to = (from + 500).coerceAtMost(uris.size)
        val playlist = ArrayList(uris.subList(from, to).map { it.toString() })
        val p = prefs(this)
        val engineMode = p.getString("engine_mode", "MEDIA3") ?: "MEDIA3"
        val boost = p.getInt("sound_boost_percent", 100)
        val saver = p.getBoolean("battery_saver_enabled", false)

        val candidates = listOf(
            "$packageName.PlayerActivity",
            "com.kaveenthsara.zenoplayer.PlayerActivity"
        ).distinct()

        for (clsName in candidates) {
            val intent = Intent().apply {
                setClassName(packageName, clsName)
                data = uri
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                putExtra("video_uri", uri.toString())
                putStringArrayListExtra("playlist_uris", playlist)
                putExtra("video_index", safe - from)
                putExtra("video_title", safeTitle)
                putExtra("folder_name", folder)
                putExtra("engine_mode", engineMode)
                putExtra("sound_boost_percent", boost)
                putExtra("battery_saver_enabled", saver)
            }
            if (packageManager.resolveActivity(intent, 0) == null) continue
            val started = runCatching {
                startActivity(intent)
                @Suppress("DEPRECATION")
                overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
                true
            }.getOrDefault(false)
            if (started) return
        }

        val fallback = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "video/*")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching {
            startActivity(Intent.createChooser(fallback, "Open with"))
        }.onFailure {
            toast(tr(this, "Unable to open player", "Player විවෘත කළ නොහැක"))
        }
    }

    private fun showSettingsDialog() {
        if (isFinishing || isDestroyed) return
        activeDialog?.dismiss()

        val p = prefs(this)
        val currentEngine = p.getString("engine_mode", "MEDIA3") ?: "MEDIA3"
        val currentBoost = p.getInt("sound_boost_percent", 100)
        val lockEnabled = p.getBoolean("app_lock_enabled", false)
        val powerEnabled = p.getBoolean("battery_saver_enabled", false)
        val folderCount = cachedFolders.size

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardDrawable(this@MainActivity)
            setPadding(dp(this@MainActivity, 18f), dp(this@MainActivity, 16f), dp(this@MainActivity, 18f), dp(this@MainActivity, 16f))
        }

        card.addView(TextView(this).apply {
            text = tr(this@MainActivity, "Settings", "සැකසුම්")
            textSize = 20f
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, dp(this@MainActivity, 10f))
        })

        var dialog: AlertDialog? = null

        fun addRow(title: String, sub: String, isSwitch: Boolean, checked: Boolean, onClick: () -> Unit) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(this@MainActivity, 6f), dp(this@MainActivity, 11f), dp(this@MainActivity, 6f), dp(this@MainActivity, 11f))
            }
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            col.addView(TextView(this).apply {
                text = title
                textSize = 15f
                setTextColor(Color.WHITE)
            })
            col.addView(TextView(this).apply {
                text = sub
                textSize = 12f
                setTextColor(Color.parseColor(SUBTEXT))
            })
            row.addView(col)
            if (isSwitch) {
                row.addView(SwitchCompat(this).apply {
                    isChecked = checked
                    thumbTintList = ColorStateList.valueOf(Color.WHITE)
                    trackTintList = ColorStateList.valueOf(
                        if (checked) Color.parseColor(MAGIC_MID) else Color.parseColor("#3E5448")
                    )
                    setOnClickListener { runCatching { dialog?.dismiss() }; onClick() }
                })
            }
            row.setOnClickListener { runCatching { dialog?.dismiss() }; onClick() }
            card.addView(row)
        }

        addRow(
            "Power Saving Brightness",
            if (powerEnabled) "ON (0.15)" else "OFF",
            true,
            powerEnabled
        ) { toggleBatterySaver(this) { applyHeaderButtonStyles() } }

        addRow(
            tr(this, "Set / Change App Lock PIN", "App Lock PIN සකසන්න"),
            tr(this, "Protect videos with PIN", "PIN එකකින් ආරක්ෂා කරන්න"),
            false,
            false
        ) { showSetPinDialog() }

        addRow(
            tr(this, "Video Engine Switch", "Video Engine මාරු කරන්න"),
            "Current: $currentEngine",
            false,
            false
        ) {
            val next = if (currentEngine == "MEDIA3") "SYSTEM_LIGHT" else "MEDIA3"
            p.edit().putString("engine_mode", next).apply()
            toast("Engine: $next")
        }

        addRow("Default Sound Boost", "Current: $currentBoost%", false, false) {
            val next = when {
                currentBoost < 150 -> 150
                currentBoost < 200 -> 200
                else -> 100
            }
            p.edit().putInt("sound_boost_percent", next).apply()
            toast("Boost: $next%")
        }

        addRow(
            tr(this, "Export Snapshot Log", "Export Log සාදන්න"),
            "Folders: $folderCount",
            false,
            false
        ) {
            val dir = File(getExternalFilesDir(null) ?: filesDir, "exports").apply { mkdirs() }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val file = File(dir, "zeno_export_$stamp.txt")
            val saved = runCatching {
                file.writeText(
                    "Engine=$currentEngine\nBoost=$currentBoost%\nLock=$lockEnabled\nFolders=$folderCount\nPinnedVideos=${pinnedVideos(this).size}\n"
                )
            }.isSuccess
            toast(if (saved) "Saved: ${file.name}" else "Export failed")
        }

        addRow(
            tr(this, "Language (EN / SI)", "භාෂාව (EN / SI)"),
            currentLang(this),
            false,
            false
        ) {
            val next = if (currentLang(this) == "si") "en" else "si"
            p.edit().putString("app_language", next).putBoolean("language_selected", true).apply()
            recreate()
        }

        card.addView(Button(this).apply {
            text = tr(this@MainActivity, "CLOSE", "වසන්න")
            setTextColor(Color.WHITE)
            background = glassDrawable(this@MainActivity, false)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(this@MainActivity, 44f)
            ).apply { topMargin = dp(this@MainActivity, 10f) }
            setOnClickListener { runCatching { dialog?.dismiss() } }
        })

        dialog = AlertDialog.Builder(this).setView(card).create().apply {
            window?.setBackgroundDrawableResource(android.R.color.transparent)
            setOnDismissListener { if (activeDialog === this) activeDialog = null }
            runCatching { show() }
        }
        activeDialog = dialog
    }

    private fun showSetPinDialog() {
        if (isFinishing || isDestroyed) return
        activeDialog?.dismiss()

        val oldPin = prefs(this).getString("app_lock_pin", "").orEmpty()

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardDrawable(this@MainActivity)
            setPadding(dp(this@MainActivity, 18f), dp(this@MainActivity, 16f), dp(this@MainActivity, 18f), dp(this@MainActivity, 16f))
        }

        fun pinField(label: String) = EditText(this).apply {
            hint = label
            setHintTextColor(Color.parseColor(SUBTEXT))
            setTextColor(Color.WHITE)
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            background = squircleDrawable(this@MainActivity, false)
            setPadding(dp(this@MainActivity, 14f), dp(this@MainActivity, 12f), dp(this@MainActivity, 14f), dp(this@MainActivity, 12f))
        }

        val oldInput = pinField(tr(this, "Current PIN", "දැනට තියෙන PIN එක"))
        val newInput = pinField(tr(this, "New 4+ digit PIN (blank to clear)", "අලුත් PIN (ඉලක්කම් 4+)"))
        if (oldPin.isNotEmpty()) card.addView(oldInput)
        card.addView(newInput)

        var dialog: AlertDialog? = null
        card.addView(Button(this).apply {
            text = tr(this@MainActivity, "SAVE", "සුරකින්න")
            setTextColor(Color.WHITE)
            background = glassDrawable(this@MainActivity, true)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(this@MainActivity, 44f)
            ).apply { topMargin = dp(this@MainActivity, 12f) }
            setOnClickListener {
                if (oldPin.isNotEmpty() && oldInput.text.toString() != oldPin) {
                    oldInput.error = tr(this@MainActivity, "Wrong PIN", "PIN එක වැරදියි")
                    return@setOnClickListener
                }
                val pin = newInput.text.toString().trim()
                if (pin.isNotEmpty() && pin.length < 4) {
                    newInput.error = tr(this@MainActivity, "At least 4 digits", "ඉලක්කම් 4ක්වත් ඕනේ")
                    return@setOnClickListener
                }
                prefs(this@MainActivity).edit()
                    .putString("app_lock_pin", pin)
                    .putBoolean("app_lock_enabled", pin.isNotEmpty())
                    .apply()
                runCatching { dialog?.dismiss() }
            }
        })

        dialog = AlertDialog.Builder(this).setView(card).create().apply {
            window?.setBackgroundDrawableResource(android.R.color.transparent)
            setOnDismissListener { if (activeDialog === this) activeDialog = null }
            runCatching { show() }
        }
        activeDialog = dialog
    }

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun currentLang(context: Context): String =
        prefs(context).getString("app_language", "system") ?: "system"

    private fun tr(context: Context, en: String, si: String): String =
        if (currentLang(context) == "si") si else en

    private fun pinnedVideos(context: Context): Set<String> =
        prefs(context).getStringSet("pinned_videos", emptySet()) ?: emptySet()

    private fun isBatterySaverEnabled(context: Context): Boolean =
        prefs(context).getBoolean("battery_saver_enabled", false)

    private fun applyPowerSavingBrightness(activity: Activity, enabled: Boolean) {
        val lp = activity.window.attributes
        lp.screenBrightness =
            if (enabled) 0.15f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        activity.window.attributes = lp
    }

    private fun toggleBatterySaver(activity: Activity, onUpdated: () -> Unit) {
        val next = !isBatterySaverEnabled(activity)
        prefs(activity).edit().putBoolean("battery_saver_enabled", next).apply()
        applyPowerSavingBrightness(activity, next)
        onUpdated()
        toast(
            if (next) tr(activity, "Power Saving ON", "Power Saving සක්‍රියයි")
            else tr(activity, "Power Saving OFF", "Power Saving අක්‍රියයි")
        )
    }

    private fun resolveGearIconRes(context: Context): Int {
        val candidates = listOf("ic_menu_manage", "ic_settings", "baseline_settings_24")
        for (name in candidates) {
            val id = context.resources.getIdentifier(name, "drawable", context.packageName)
            if (id != 0) return id
        }
        return android.R.drawable.ic_menu_preferences
    }

    private fun glassDrawable(context: Context, active: Boolean): LayerDrawable {
        val radius = dp(context, 16f).toFloat()
        val glowOuter = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setStroke(
                dp(context, 2.5f),
                if (active) Color.parseColor("#8C45E388") else Color.parseColor("#4D45E388")
            )
            setColor(Color.TRANSPARENT)
        }
        val body = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            if (active) intArrayOf(Color.parseColor("#9419663A"), Color.parseColor("#8C0B331C"))
            else intArrayOf(Color.parseColor("#750F3820"), Color.parseColor("#6E071C10"))
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(context, 14.5f).toFloat()
            setStroke(
                dp(context, 1.2f),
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
        return LayerDrawable(arrayOf(glowOuter, body, sheen)).apply {
            setLayerInset(1, dp(context, 1f), dp(context, 1f), dp(context, 1f), dp(context, 1f))
            setLayerInset(2, dp(context, 2f), dp(context, 1.5f), dp(context, 2f), dp(context, 18f))
        }
    }

    private fun squircleDrawable(context: Context, active: Boolean): GradientDrawable = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        if (active) intArrayOf(Color.parseColor("#7A175933"), Color.parseColor("#700B2E1A"))
        else intArrayOf(Color.parseColor("#5C0D2918"), Color.parseColor("#5207170E"))
    ).apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(context, 16f).toFloat()
        setStroke(
            dp(context, 1.2f),
            if (active) Color.parseColor("#CC68EB9E") else Color.parseColor("#7A45E388")
        )
    }

    private fun cardDrawable(context: Context): LayerDrawable {
        val radius = dp(context, 24f).toFloat()
        val halo = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setStroke(dp(context, 4f), Color.parseColor("#A645E388"))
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
            cornerRadius = dp(context, 22f).toFloat()
            setStroke(dp(context, 1.5f), Color.parseColor("#F07AF5AE"))
        }
        return LayerDrawable(arrayOf(halo, body)).apply {
            setLayerInset(1, dp(context, 2f), dp(context, 2f), dp(context, 2f), dp(context, 2f))
        }
    }

    private fun dp(context: Context, v: Float): Int =
        (v * context.resources.displayMetrics.density).toInt()
}
