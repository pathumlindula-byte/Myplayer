package com.kaveenthsara.zenoplayer

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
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
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.SwitchCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object ZenoMainExtras {

    private const val PREFS_NAME = "zeno_player_extras"
    private const val MAGIC_MID = "#1B6B3E"
    private const val STEEL = "#CBE5D6"
    private const val SUBTEXT = "#B6D6C4"
    private const val WARN_TEXT = "#FFC2C2"
    private const val OK_TEXT = "#9EFFC8"

    fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun currentLang(context: Context): String =
        prefs(context).getString("app_language", "system") ?: "system"

    fun tr(context: Context, en: String, si: String): String =
        if (currentLang(context) == "si") si else en

    fun pinnedFolders(context: Context): MutableSet<String> =
        prefs(context).getStringSet("pinned_folders", emptySet())?.toMutableSet() ?: mutableSetOf()

    fun savePinnedFolders(context: Context, set: Set<String>) {
        prefs(context).edit().putStringSet("pinned_folders", set.toSet()).apply()
    }

    fun pinnedVideos(context: Context): MutableSet<String> =
        prefs(context).getStringSet("pinned_videos", emptySet())?.toMutableSet() ?: mutableSetOf()

    fun savePinnedVideos(context: Context, set: Set<String>) {
        prefs(context).edit().putStringSet("pinned_videos", set.toSet()).apply()
    }

    fun isBatterySaverEnabled(context: Context): Boolean =
        prefs(context).getBoolean("battery_saver_enabled", false)

    fun applyPowerSavingBrightness(activity: Activity, enabled: Boolean) {
        val lp = activity.window.attributes
        lp.screenBrightness = if (enabled) {
            0.15f
        } else {
            WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
        activity.window.attributes = lp
    }

    fun toggleBatterySaver(activity: Activity, onUpdated: () -> Unit) {
        val next = !isBatterySaverEnabled(activity)
        prefs(activity).edit().putBoolean("battery_saver_enabled", next).apply()
        applyPowerSavingBrightness(activity, next)
        onUpdated()
        Toast.makeText(
            activity,
            if (next) tr(activity, "Power Saving ON", "Power Saving සක්‍රියයි")
            else tr(activity, "Power Saving OFF", "Power Saving අක්‍රියයි"),
            Toast.LENGTH_SHORT
        ).show()
    }

    fun resolveGearIconRes(context: Context): Int {
        val candidates = listOf("ic_menu_manage", "ic_settings", "baseline_settings_24")
        for (name in candidates) {
            val id = context.resources.getIdentifier(name, "drawable", context.packageName)
            if (id != 0) return id
        }
        return android.R.drawable.ic_menu_preferences
    }

    fun glassDrawable(context: Context, active: Boolean): LayerDrawable {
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

    fun squircleDrawable(context: Context, active: Boolean): GradientDrawable = GradientDrawable(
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

    /**
     * Status bar icons වලට overlap නොවී SCAN button එකේ වම් පැත්තේ header buttons දෙක තියයි.
     */
    fun attachHeaderPillNextToScan(
        activity: Activity,
        scanView: View?,
        onOpenSettings: () -> Unit,
        onToggleBattery: () -> Unit
    ): Pair<ImageButton?, ImageButton?> {
        val root = activity.window?.decorView?.findViewById<ViewGroup>(android.R.id.content)
            ?: return null to null
        root.findViewWithTag<View>("zeno_floating_actions")?.let { root.removeView(it) }

        val btnSize = dp(activity, 40f)
        val gap = dp(activity, 8f)
        val gearRes = resolveGearIconRes(activity)

        val pill = LinearLayout(activity).apply {
            tag = "zeno_floating_actions"
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = FrameLayout.LayoutParams((btnSize * 2) + gap, btnSize).apply {
                gravity = Gravity.TOP or Gravity.END
                topMargin = dp(activity, 68f)
                marginEnd = dp(activity, 12f)
            }
        }

        val settingsBtn = ImageButton(activity).apply {
            setImageResource(gearRes)
            setColorFilter(Color.parseColor(STEEL))
            contentDescription = "Settings"
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            layoutParams = LinearLayout.LayoutParams(btnSize, btnSize).apply { marginEnd = gap }
            setOnClickListener { onOpenSettings() }
        }
        val batteryBtn = ImageButton(activity).apply {
            setImageResource(android.R.drawable.ic_lock_idle_charging)
            setColorFilter(Color.parseColor(STEEL))
            contentDescription = "Battery Saver"
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            layoutParams = LinearLayout.LayoutParams(btnSize, btnSize)
            setOnClickListener { onToggleBattery() }
        }

        pill.addView(settingsBtn)
        pill.addView(batteryBtn)
        root.addView(pill)

        val target = scanView ?: return settingsBtn to batteryBtn
        target.post {
            val rootLoc = IntArray(2)
            val scanLoc = IntArray(2)
            root.getLocationOnScreen(rootLoc)
            target.getLocationOnScreen(scanLoc)

            val statusBarH = ViewCompat.getRootWindowInsets(root)
                ?.getInsets(WindowInsetsCompat.Type.statusBars())?.top ?: dp(activity, 28f)

            val desiredTop = (scanLoc[1] - rootLoc[1]) + ((target.height - btnSize) / 2)
            val safeTop = desiredTop.coerceAtLeast(statusBarH + dp(activity, 8f))
            val rightOfScan = ((rootLoc[0] + root.width) - scanLoc[0] + gap).coerceAtLeast(dp(activity, 12f))

            val lp = pill.layoutParams as? FrameLayout.LayoutParams ?: return@post
            lp.topMargin = safeTop
            lp.marginEnd = rightOfScan
            pill.layoutParams = lp
            pill.bringToFront()
        }

        return settingsBtn to batteryBtn
    }

    fun launchPlayerSafe(
        activity: Activity,
        folder: String,
        uris: List<Uri>,
        titles: List<String>,
        idx: Int
    ) {
        if (uris.isEmpty()) return
        val safe = idx.coerceIn(0, uris.lastIndex)
        val uri = uris[safe]
        val playlist = ArrayList(uris.map { it.toString() })
        val p = prefs(activity)

        val candidates = listOf(
            "${activity.packageName}.PlayerActivity",
            "com.kaveenthsara.zenoplayer.PlayerActivity",
            "com.example.myvideoplayer.PlayerActivity"
        ).distinct()

        for (clsName in candidates) {
            val intent = Intent().apply {
                setClassName(activity.packageName, clsName)
                setDataAndType(uri, "video/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                putExtra("video_uri", uri.toString())
                putStringArrayListExtra("playlist_uris", playlist)
                putExtra("video_index", safe)
                putExtra("video_title", titles.getOrElse(safe) { "Video" })
                putExtra("folder_name", folder)
                putExtra("engine_mode", p.getString("engine_mode", "MEDIA3"))
                putExtra("sound_boost_percent", p.getInt("sound_boost_percent", 100))
                putExtra("battery_saver_enabled", p.getBoolean("battery_saver_enabled", false))
            }
            val started = runCatching {
                activity.startActivity(intent)
                @Suppress("DEPRECATION")
                activity.overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
                true
            }.getOrDefault(false)
            if (started) return
        }

        val fallback = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "video/*")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { activity.startActivity(fallback) }.onFailure {
            Toast.makeText(
                activity,
                tr(activity, "Unable to open player", "Player විවෘත කළ නොහැක"),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    fun showSettingsDialog(
        activity: Activity,
        folderCount: Int,
        onLanguageChanged: (String) -> Unit,
        onBatteryToggled: () -> Unit,
        onLockChanged: () -> Unit
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        val p = prefs(activity)
        val currentEngine = p.getString("engine_mode", "MEDIA3") ?: "MEDIA3"
        val currentBoost = p.getInt("sound_boost_percent", 100)
        val lockEnabled = p.getBoolean("app_lock_enabled", false)
        val powerEnabled = p.getBoolean("battery_saver_enabled", false)

        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = cardDrawable(activity)
            setPadding(dp(activity, 18f), dp(activity, 16f), dp(activity, 18f), dp(activity, 16f))
        }

        card.addView(TextView(activity).apply {
            text = tr(activity, "Settings", "සැකසුම්")
            textSize = 20f
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, dp(10f))
        })

        var dialog: AlertDialog? = null

        fun addRow(title: String, sub: String, isSwitch: Boolean, checked: Boolean, onClick: () -> Unit) {
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(activity, 6f), dp(11f), dp(activity, 6f), dp(11f))
            }
            val col = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            col.addView(TextView(activity).apply {
                text = title
                textSize = 15f
                setTextColor(Color.WHITE)
            })
            col.addView(TextView(activity).apply {
                text = sub
                textSize = 12f
                setTextColor(Color.parseColor(SUBTEXT))
            })
            row.addView(col)
            if (isSwitch) {
                row.addView(SwitchCompat(activity).apply {
                    isChecked = checked
                    thumbTintList = ColorStateList.valueOf(Color.WHITE)
                    trackTintList = ColorStateList.valueOf(
                        if (checked) Color.parseColor(MAGIC_MID) else Color.parseColor("#3E5448")
                    )
                    setOnClickListener { dialog?.dismiss(); onClick() }
                })
            }
            row.setOnClickListener { dialog?.dismiss(); onClick() }
            card.addView(row)
        }

        addRow(
            tr(activity, "Power Saving Brightness", "Power Saving Brightness"),
            if (powerEnabled) "ON (0.15)" else "OFF",
            true,
            powerEnabled
        ) { toggleBatterySaver(activity, onBatteryToggled) }

        addRow(
            tr(activity, "Set / Change App Lock PIN", "App Lock PIN සකසන්න"),
            tr(activity, "Protect videos with PIN", "PIN එකකින් ආරක්ෂා කරන්න"),
            false,
            false
        ) { showSetPinDialog(activity, onLockChanged) }

        addRow(
            tr(activity, "Video Engine Switch", "Video Engine මාරු කරන්න"),
            "Current: $currentEngine",
            false,
            false
        ) {
            val next = if (currentEngine == "MEDIA3") "SYSTEM_LIGHT" else "MEDIA3"
            p.edit().putString("engine_mode", next).apply()
            Toast.makeText(activity, "Engine: $next", Toast.LENGTH_SHORT).show()
        }

        addRow(
            tr(activity, "Default Sound Boost", "Default Sound Boost"),
            "Current: $currentBoost%",
            false,
            false
        ) {
            val next = when { currentBoost < 150 -> 150; currentBoost < 200 -> 200; else -> 100 }
            p.edit().putInt("sound_boost_percent", next).apply()
            Toast.makeText(activity, "Boost: $next%", Toast.LENGTH_SHORT).show()
        }

        addRow(
            tr(activity, "Export Snapshot Log", "Export Log සාදන්න"),
            tr(activity, "Folders: $folderCount", "Folders: $folderCount"),
            false,
            false
        ) {
            val dir = File(activity.getExternalFilesDir(null) ?: activity.filesDir, "exports").apply { mkdirs() }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val file = File(dir, "zeno_export_$stamp.txt")
            file.writeText(
                "Engine=$currentEngine\nBoost=$currentBoost%\nLock=$lockEnabled\nFolders=$folderCount\nPinnedVideos=${pinnedVideos(activity).size}\n"
            )
            Toast.makeText(activity, "Saved: ${file.name}", Toast.LENGTH_SHORT).show()
        }

        addRow(
            tr(activity, "Language (EN / SI)", "භාෂාව (EN / SI)"),
            currentLang(activity),
            false,
            false
        ) {
            val next = if (currentLang(activity) == "si") "en" else "si"
            p.edit().putString("app_language", next).putBoolean("language_selected", true).apply()
            onLanguageChanged(next)
        }

        card.addView(Button(activity).apply {
            text = tr(activity, "CLOSE", "වසන්න")
            setTextColor(Color.WHITE)
            background = glassDrawable(activity, false)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(activity, 44f)
            ).apply { topMargin = dp(activity, 10f) }
            setOnClickListener { dialog?.dismiss() }
        })

        dialog = AlertDialog.Builder(activity).setView(card).create().apply {
            window?.setBackgroundDrawableResource(android.R.color.transparent)
            show()
        }
    }

    private fun showSetPinDialog(activity: Activity, onLockChanged: () -> Unit) {
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = cardDrawable(activity)
            setPadding(dp(activity, 18f), dp(activity, 16f), dp(activity, 18f), dp(activity, 16f))
        }
        val input = EditText(activity).apply {
            hint = tr(activity, "Enter 4+ digit PIN (blank to clear)", "PIN ඇතුළත් කරන්න")
            setHintTextColor(Color.parseColor(SUBTEXT))
            setTextColor(Color.WHITE)
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            background = squircleDrawable(activity, false)
            setPadding(dp(activity, 14f), dp(activity, 12f), dp(activity, 14f), dp(activity, 12f))
        }
        card.addView(input)

        var dialog: AlertDialog? = null
        card.addView(Button(activity).apply {
            text = tr(activity, "SAVE", "සුරකින්න")
            setTextColor(Color.WHITE)
            background = glassDrawable(activity, true)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(activity, 44f)
            ).apply { topMargin = dp(activity, 12f) }
            setOnClickListener {
                val pin = input.text.toString().trim()
                prefs(activity).edit()
                    .putString("app_lock_pin", pin)
                    .putBoolean("app_lock_enabled", pin.isNotEmpty())
                    .apply()
                onLockChanged()
                dialog?.dismiss()
            }
        })

        dialog = AlertDialog.Builder(activity).setView(card).create().apply {
            window?.setBackgroundDrawableResource(android.R.color.transparent)
            show()
        }
    }

    fun dp(context: Context, v: Float): Int =
        (v * context.resources.displayMetrics.density).toInt()
}
