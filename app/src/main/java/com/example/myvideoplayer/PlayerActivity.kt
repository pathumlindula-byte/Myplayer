private fun setupExtrasOverlayAndButtons() {
    filterOverlay = View(this).apply {
        isClickable = false
        isFocusable = false
        setBackgroundColor(Color.TRANSPARENT)
        layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
    }
    val overlayIndex = (playerRoot.indexOfChild(controlsOverlay)).coerceAtLeast(0)
    playerRoot.addView(filterOverlay, overlayIndex)

    extraScroll = HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        layoutParams = RelativeLayout.LayoutParams(
            RelativeLayout.LayoutParams.WRAP_CONTENT,
            RelativeLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            addRule(RelativeLayout.ALIGN_PARENT_START)
            addRule(RelativeLayout.BELOW, R.id.btnBack)
            topMargin = dp(8f)
            marginStart = dp(12f)
            marginEnd = dp(12f)
        }
    }

    extraBar = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(2f), dp(4f), dp(2f), dp(4f))
    }

    // 1. EQ / Sound Boost (MEDIA3 only)
    btnSoundBoost = makeTopCircleButton(null, android.R.drawable.ic_menu_sort_by_size) {
        if (activeEngine != EngineMode.MEDIA3) {
            showCenterFeedback("Boost: Media3 Only")
        } else {
            val next = !soundBoostEnabled
            if (next && soundBoostPercent <= 100) soundBoostPercent = 150
            applySoundBoost(next)
            applyTopCircleStyles()
            showCenterFeedback(if (soundBoostEnabled) "Boost ${soundBoostPercent}%" else "Boost OFF")
        }
        scheduleHideControls()
    }

    // 2. Speed (1X)
    val speedBtn = Button(this).apply {
        text = "1X"
        textSize = 13f
        setTextColor(Color.WHITE)
        minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
        setPadding(0, 0, 0, 0)
        gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(dp(46f), dp(46f)).apply { marginEnd = dp(12f) }
        setOnClickListener { btnSpeed.performClick() }
    }

    // 3. Crop / Aspect Ratio
    btnAspectRatio = makeTopCircleButton(null, android.R.drawable.ic_menu_crop) {
        showCustomAspectDialog()
        scheduleHideControls()
    }

    // 4. Audio / Headphones
    val audioCircle = makeTopCircleButton(null, android.R.drawable.ic_lock_silent_mode_off) {
        btnAudio.performClick()
    }

    // 5. Rotate
    val rotateCircle = makeTopCircleButton(null, android.R.drawable.ic_menu_rotate) {
        btnRotate.performClick()
    }

    // 6. > (Opens only working quick actions: Subtitle Sync)
    btnToggleExtras = Button(this).apply {
        text = ">"
        textSize = 17f
        setTextColor(Color.WHITE)
        minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
        setPadding(0, 0, 0, 0)
        gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(dp(46f), dp(46f))
        setOnClickListener {
            showSubtitleSyncDialog()
            scheduleHideControls()
        }
    }

    extraBar.addView(btnSoundBoost)
    extraBar.addView(speedBtn)
    extraBar.addView(btnAspectRatio)
    extraBar.addView(audioCircle)
    extraBar.addView(rotateCircle)
    extraBar.addView(btnToggleExtras)

    extraScroll.addView(extraBar)
    controlsOverlay.addView(extraScroll)
    extraBar.tag = speedBtn
}
