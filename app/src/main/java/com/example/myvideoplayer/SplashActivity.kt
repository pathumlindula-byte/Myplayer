package com.example.myvideoplayer

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import androidx.appcompat.app.AppCompatActivity

class SplashActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private var launchedMain = false

    private val goMainRunnable = Runnable {
        if (launchedMain || isFinishing || isDestroyed) return@Runnable
        launchedMain = true

        startActivity(Intent(this, MainActivity::class.java))
        applyLaunchTransition()
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_splash)

        val logo = findViewById<View>(R.id.splashLogo)
        logo?.apply {
            alpha = 0f
            scaleX = 0.90f
            scaleY = 0.90f
            animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(420L)
                .start()
        }

        handler.postDelayed(goMainRunnable, 1150L)
    }

    private fun applyLaunchTransition() {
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

    override fun onDestroy() {
        handler.removeCallbacks(goMainRunnable)
        findViewById<View>(R.id.splashLogo)?.animate()?.cancel()
        super.onDestroy()
    }
}
