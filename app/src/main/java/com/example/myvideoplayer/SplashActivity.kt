package com.example.myvideoplayer

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import androidx.appcompat.app.AppCompatActivity

class SplashActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private var isNavigating = false

    private val goHomeRunnable = Runnable {
        if (isFinishing || isNavigating) return@Runnable
        isNavigating = true

        val root = findViewById<View>(R.id.splashRoot)
        root?.animate()?.cancel()
        root?.animate()
            ?.alpha(0f)
            ?.setDuration(240L)
            ?.setInterpolator(AccelerateDecelerateInterpolator())
            ?.withEndAction {
                startActivity(Intent(this, MainActivity::class.java))
                applyOpenCloseTransition(isOpen = false)
                finish()
            }
            ?.start() ?: run {
            startActivity(Intent(this, MainActivity::class.java))
            applyOpenCloseTransition(isOpen = false)
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableFullScreen()
        setContentView(R.layout.activity_splash)

        val root = findViewById<View>(R.id.splashRoot)
        val logoGroup = findViewById<View>(R.id.splashLogoGroup)

        root?.alpha = 0f
        root?.animate()
            ?.alpha(1f)
            ?.setDuration(280L)
            ?.setInterpolator(AccelerateDecelerateInterpolator())
            ?.start()

        logoGroup?.alpha = 0f
        logoGroup?.scaleX = 0.94f
        logoGroup?.scaleY = 0.94f
        logoGroup?.animate()
            ?.alpha(1f)
            ?.scaleX(1f)
            ?.scaleY(1f)
            ?.setDuration(380L)
            ?.setInterpolator(AccelerateDecelerateInterpolator())
            ?.start()

        handler.postDelayed(goHomeRunnable, 1400L)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enableFullScreen()
    }

    private fun enableFullScreen() {
        try {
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

    private fun applyOpenCloseTransition(isOpen: Boolean) {
        try {
            val type = if (isOpen) Activity.OVERRIDE_TRANSITION_OPEN else Activity.OVERRIDE_TRANSITION_CLOSE
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                overrideActivityTransition(type, android.R.anim.fade_in, android.R.anim.fade_out)
            } else {
                @Suppress("DEPRECATION")
                overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
            }
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(goHomeRunnable)
        super.onDestroy()
    }
}
