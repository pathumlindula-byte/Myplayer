package com.example.myvideoplayer

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.appcompat.app.AppCompatActivity

class SplashActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private var launchedMain = false

    private val goMainRunnable = Runnable {
        if (launchedMain || isFinishing || isDestroyed) return@Runnable
        launchedMain = true
        startActivity(Intent(this, MainActivity::class.java))
        @Suppress("DEPRECATION")
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_splash)
        handler.postDelayed(goMainRunnable, 1100L)
    }

    override fun onDestroy() {
        handler.removeCallbacks(goMainRunnable)
        super.onDestroy()
    }
}
