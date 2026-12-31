package com.example.myvideoplayer

import android.app.Activity
import android.app.Dialog
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.OvershootInterpolator

object ZenoMotion {

    fun enterFolder(activity: Activity) {
        @Suppress("DEPRECATION")
        activity.overridePendingTransition(android.R.anim.slide_in_left, android.R.anim.fade_out)
        activity.window?.decorView?.let { root ->
            root.animate().cancel()
            root.alpha = 0.85f
            root.scaleX = 0.96f
            root.scaleY = 0.96f
            root.animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(260L).setInterpolator(OvershootInterpolator(1.08f)).start()
        }
    }

    fun exitFolder(activity: Activity) {
        activity.window?.decorView?.let { root ->
            root.animate().cancel()
            root.animate().alpha(0.75f).scaleX(0.95f).scaleY(0.95f)
                .setDuration(180L).setInterpolator(AccelerateDecelerateInterpolator()).start()
        }
        @Suppress("DEPRECATION")
        activity.overridePendingTransition(android.R.anim.fade_in, android.R.anim.slide_out_right)
    }

    fun playUnlockReveal(root: View) {
        root.animate().cancel()
        root.alpha = 0f; root.scaleX = 0.90f; root.scaleY = 0.90f; root.translationY = 28f
        root.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f)
            .setDuration(360L).setInterpolator(OvershootInterpolator(1.22f)).start()
    }

    fun animatePopup(dialog: Dialog) {
        val decor = dialog.window?.decorView ?: return
        decor.post {
            decor.animate().cancel()
            decor.alpha = 0f; decor.scaleX = 0.84f; decor.scaleY = 0.84f; decor.translationY = 24f
            decor.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f)
                .setDuration(240L).setInterpolator(OvershootInterpolator(1.35f)).start()
        }
    }

    fun animateListItems(container: ViewGroup) {
        for (i in 0 until container.childCount) {
            val item = container.getChildAt(i)
            item.animate().cancel()
            item.alpha = 0f; item.translationY = 22f
            item.animate().alpha(1f).translationY(0f)
                .setStartDelay((i * 32L).coerceAtMost(240L))
                .setDuration(240L).setInterpolator(OvershootInterpolator(1.1f)).start()
        }
    }

    fun openVideoPlayer(activity: Activity, root: View) {
        @Suppress("DEPRECATION")
        activity.overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        root.post {
            root.animate().cancel()
            root.alpha = 0f; root.scaleX = 0.90f; root.scaleY = 0.90f; root.translationY = 24f
            root.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f)
                .setDuration(290L).setInterpolator(OvershootInterpolator(1.16f)).start()
        }
    }

    fun pulseVideoSurface(surface: View, scaleDelta: Float = 0.012f) {
        surface.animate().cancel()
        surface.animate().scaleX(1f + scaleDelta).scaleY(1f + scaleDelta).setDuration(90L)
            .withEndAction {
                surface.animate().scaleX(1f).scaleY(1f)
                    .setDuration(180L).setInterpolator(OvershootInterpolator(1.2f)).start()
            }.start()
    }

    fun closeVideoPlayer(activity: Activity, root: View, onFinish: () -> Unit) {
        root.animate().cancel()
        root.animate().alpha(0f).scaleX(0.91f).scaleY(0.91f).translationY(22f)
            .setDuration(190L).setInterpolator(AccelerateDecelerateInterpolator())
            .withEndAction {
                onFinish()
                @Suppress("DEPRECATION")
                activity.overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
            }.start()
    }
}
