private fun showUnsupportedFeaturesVerticalList() {
    if (isFinishing || isDestroyed) return

    val items = listOf(
        "Audio Picker" to "Multi-audio track selection තවම attach කරලා නෑ",
        "VLC Sound Boost (>100%)" to "System Light mode එකේ boost limit 100% වේ",
        "SRT Subtitle Sync" to "Subtitle timing offset/delay adjustment වැඩ නෑ",
        "Sinhala / Multi-Language UI" to "සමහර buttons/labels තවම English වලින් පේනවා",
        "Folder Video Multi-Select" to "Folder ඇතුළේ videos select කරන action bar එක සම්පූර්ණ නෑ",
        "Export History Viewer" to "Exports folder එකේ files නැත්නම් empty වේ"
    )

    val rootCard = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = makeSettingsCardDrawable()
        setPadding(dp(16f), dp(14f), dp(16f), dp(14f))
    }

    rootCard.addView(TextView(this).apply {
        text = "Unsupported / Not Working Features"
        textSize = 18f
        setTextColor(Color.WHITE)
        setPadding(0, 0, 0, dp(10f))
    })

    val scroll = ScrollView(this).apply {
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(360f)
        )
    }

    val verticalList = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }

    items.forEachIndexed { index, (feature, reason) ->
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = makeSquircleDrawable(active = false)
            setPadding(dp(14f), dp(10f), dp(14f), dp(10f))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(8f)
            }
        }
        row.addView(TextView(this).apply {
            text = "${index + 1}. $feature"
            textSize = 14.5f
            setTextColor(Color.parseColor("#F2B8B8"))
        })
        row.addView(TextView(this).apply {
            text = reason
            textSize = 12f
            setTextColor(Color.parseColor("#B8D4C4"))
            setPadding(0, dp(2f), 0, 0)
        })
        verticalList.addView(row)
    }

    scroll.addView(verticalList)
    rootCard.addView(scroll)

    var dialog: AlertDialog? = null
    rootCard.addView(Button(this).apply {
        text = "CLOSE"
        setTextColor(Color.WHITE)
        background = makeSquircleDrawable(active = true)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(44f)
        ).apply { topMargin = dp(10f) }
        setOnClickListener { runCatching { dialog?.dismiss() } }
    })

    dialog = AlertDialog.Builder(this)
        .setView(rootCard)
        .create().apply {
            window?.setBackgroundDrawableResource(android.R.color.transparent)
            runCatching { show() }
        }
}
