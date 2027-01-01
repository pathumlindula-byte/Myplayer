package com.example.myvideoplayer

import android.app.Activity
import android.view.View
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import androidx.appcompat.app.AlertDialog

object ZenoMotion {

    fun openVideoPlayer(activity: Activity, root: View) {
        root.alpha = 0f
        root.scaleX = 0.96f
        root.scaleY = 0.96f
        root.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(240L)
            .setInterpolator(DecelerateInterpolator(1.4f))
            .start()
    }

    fun closeVideoPlayer(activity: Activity, root: View, onEnd: () -> Unit) {
        root.animate()
            .alpha(0f)
            .scaleX(0.96f)
            .scaleY(0.96f)
            .setDuration(180L)
            .setInterpolator(AccelerateInterpolator(1.2f))
            .withEndAction {
                if (!activity.isFinishing) onEnd()
            }
            .start()
    }

    fun animatePopup(dialog: AlertDialog) {
        val decor = dialog.window?.decorView ?: return
        decor.alpha = 0f
        decor.scaleX = 0.9f
        decor.scaleY = 0.9f
        decor.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(200L)
            .setInterpolator(OvershootInterpolator(1.3f))
            .start()
    }

    fun pulseVideoSurface(surface: View, amount: Float = 0.012f) {
        surface.animate().cancel()
        surface.animate()
            .scaleX(1f + amount)
            .scaleY(1f + amount)
            .setDuration(90L)
            .withEndAction {
                surface.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(140L)
                    .start()
            }
            .start()
    }

    fun playUnlockReveal(root: View) {
        root.animate()
            .alpha(1f)
            .setDuration(180L)
            .start()
    }
}
