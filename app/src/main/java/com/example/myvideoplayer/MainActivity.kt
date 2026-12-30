package com.kaveenthsara.zenoplayer

import android.Manifest
import android.app.Activity
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import android.text.TextUtils
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private data class VideoItem(
        val uri: Uri,
        val title: String,
        val folderName: String,
        val durationMs: Long,
        val dateAddedSec: Long
    )

    private data class FolderGroup(
        val name: String,
        val path: String,
        val videos: List<VideoItem>
    )

    private enum class ViewMode {
        FOLDERS,
        VIDEOS
    }

    private lateinit var rvFolders: RecyclerView
    private lateinit var tvStatus: TextView
    private lateinit var btnBack: Button
    private var btnScan: Button? = null
    private var isRequestingPermission = false
    private var isSwappingList = false

    private var currentMode = ViewMode.FOLDERS
    private var currentFolder: FolderGroup? = null

    private val folders = mutableListOf<FolderGroup>()
    private val videosInFolder = mutableListOf<VideoItem>()

    private val thumbExecutor = Executors.newFixedThreadPool(2)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val thumbCache = object : LinkedHashMap<Uri, Bitmap>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Uri, Bitmap>?): Boolean {
            val shouldRemove = size > 80
            if (shouldRemove) {
                eldest?.value?.let { bmp ->
                    if (!bmp.isRecycled) bmp.recycle()
                }
            }
            return shouldRemove
        }
    }

    private val folderAdapter = FolderAdapter(folders) { folder ->
        openFolder(folder, animate = true)
    }

    private val videoAdapter = VideoAdapter(videosInFolder) { video ->
        playVideo(video)
    }

    private val videoPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        isRequestingPermission = false
        val granted = grants.values.any { it }
        if (granted) {
            loadVideos()
        } else {
            showStatus("Videos පෙන්නන්න permission ඕනේ — SCAN tap කරලා Allow කරන්න")
            openAppSettings()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Edge-to-edge enable කරලා system bars insets වලට padding දෙනවා
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)

        val rootView = findViewById<View>(android.R.id.content)
        val container = findViewById<LinearLayout>(R.id.contentContainer)
        applySystemBarInsets(rootView, container)

        rvFolders = findViewById(R.id.rvFolders)
        btnScan = findViewById(R.id.btnScan)

        btnBack = Button(this).apply {
            text = "← Folders"
            textSize = 13f
            setTextColor(Color.WHITE)
            background = makePillButtonDrawable()
            setPadding(dp(16f), dp(6f), dp(16f), dp(6f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(38f)
            ).apply {
                bottomMargin = dp(12f)
            }
            visibility = View.GONE
            setOnClickListener { showFoldersMode(animate = true) }
        }
        container.addView(btnBack, 1)

        tvStatus = TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(48f)
            }
            gravity = Gravity.CENTER
            textSize = 15f
            setTextColor(Color.parseColor("#E0F2E9"))
            visibility = View.GONE
        }
        container.addView(tvStatus)

        rvFolders.layoutManager = LinearLayoutManager(this)
        rvFolders.adapter = folderAdapter

        btnScan?.setOnClickListener {
            if (hasVideoPermission()) {
                loadVideos()
                Toast.makeText(this, "Scanning videos...", Toast.LENGTH_SHORT).show()
            } else {
                requestVideoPermissions()
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (currentMode == ViewMode.VIDEOS) {
                    showFoldersMode(animate = true)
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        ensureVideoPermissionAndLoad()
    }

    private fun applySystemBarInsets(rootView: View, container: LinearLayout) {
        val baseLeft = container.paddingLeft
        val baseTop = container.paddingTop
        val baseRight = container.paddingRight
        val baseBottom = container.paddingBottom

        ViewCompat.setOnApplyWindowInsetsListener(rootView) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            container.setPadding(
                baseLeft + bars.left,
                baseTop + bars.top,
                baseRight + bars.right,
                baseBottom + bars.bottom
            )
            insets
        }
        ViewCompat.requestApplyInsets(rootView)
    }

    override fun onResume() {
        super.onResume()
        if (hasVideoPermission()) {
            loadVideos()
        } else if (!isRequestingPermission) {
            showStatus("Videos පෙන්නන්න permission ඕනේ — SCAN tap කරන්න")
        }
    }

    override fun onDestroy() {
        rvFolders.animate().cancel()
        btnBack.animate().cancel()
        mainHandler.removeCallbacksAndMessages(null)
        thumbExecutor.shutdownNow()
        synchronized(thumbCache) {
            thumbCache.values.forEach { bmp ->
                if (!bmp.isRecycled) bmp.recycle()
            }
            thumbCache.clear()
        }
        super.onDestroy()
    }

    private fun requiredVideoPermissions(): Array<String> {
        return when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
            )
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(
                Manifest.permission.READ_MEDIA_VIDEO
            )
            else -> arrayOf(
                Manifest.permission.READ_EXTERNAL_STORAGE
            )
        }
    }

    private fun hasVideoPermission(): Boolean {
        return requiredVideoPermissions().any { perm ->
            ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun requestVideoPermissions() {
        isRequestingPermission = true
        videoPermissionLauncher.launch(requiredVideoPermissions())
    }

    private fun ensureVideoPermissionAndLoad() {
        if (hasVideoPermission()) {
            loadVideos()
        } else {
            showStatus("Videos පෙන්නන්න permission ඕනේ — SCAN tap කරන්න")
            requestVideoPermissions()
        }
    }

    private fun openAppSettings() {
        try {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", packageName, null)
            }
            startActivity(intent)
        } catch (_: Exception) {
        }
    }

    private fun loadVideos() {
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.DATE_ADDED,
            MediaStore.Video.Media.DATA
        )

        val grouped = linkedMapOf<String, MutableList<VideoItem>>()
        val seenUris = HashSet<Uri>()

        val collections = buildList {
            add(MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL))
            }
        }

        for (collection in collections) {
            try {
                contentResolver.query(
                    collection,
                    projection,
                    null,
                    null,
                    "${MediaStore.Video.Media.DATE_ADDED} DESC"
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                    val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                    val durCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                    val dateIdx = cursor.getColumnIndex(MediaStore.Video.Media.DATE_ADDED)
                    val dataIdx = cursor.getColumnIndex(MediaStore.Video.Media.DATA)

                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idCol)
                        val uri = ContentUris.withAppendedId(collection, id)
                        if (!seenUris.add(uri)) continue

                        val title = cursor.getString(nameCol) ?: "Video"
                        val duration = cursor.getLong(durCol)
                        val dateAdded = if (dateIdx >= 0) cursor.getLong(dateIdx) else 0L
                        val rawPath = if (dataIdx >= 0) cursor.getString(dataIdx) else null
                        val parentFile = rawPath?.let { File(it).parentFile }
                        val folderPath = parentFile?.absolutePath ?: "Videos"
                        val folderName = parentFile?.name?.takeIf { it.isNotBlank() } ?: "Videos"

                        grouped.getOrPut(folderPath) { mutableListOf() }
                            .add(VideoItem(uri, title, folderName, duration, dateAdded))
                    }
                }
            } catch (_: Exception) {
            }
        }

        val result = grouped.map { (path, list) ->
            FolderGroup(
                name = list.firstOrNull()?.folderName ?: "Videos",
                path = path,
                videos = list
            )
        }

        folders.clear()
        folders.addAll(result)
        folderAdapter.notifyDataSetChanged()

        val totalVideos = result.sumOf { it.videos.size }
        if (totalVideos == 0) {
            showStatus("Videos හමු වුණේ නැහැ")
            return
        }

        if (currentMode == ViewMode.VIDEOS && currentFolder != null) {
            val updated = result.firstOrNull { it.path == currentFolder?.path }
            if (updated != null) {
                openFolder(updated, animate = false)
                return
            }
        }
        showFoldersMode(animate = false)
    }

    private fun loadThumbnailInto(imageView: ImageView, uri: Uri) {
        val cached = synchronized(thumbCache) { thumbCache[uri] }
        if (cached != null && !cached.isRecycled) {
            imageView.tag = uri
            imageView.setImageBitmap(cached)
            return
        }

        imageView.tag = uri
        imageView.setImageDrawable(makeTransparentPlayDrawable())

        thumbExecutor.execute {
            if (thumbExecutor.isShutdown) return@execute
            val bmp: Bitmap? = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    contentResolver.loadThumbnail(uri, Size(dp(112f), dp(76f)), null)
                } else {
                    val id = ContentUris.parseId(uri)
                    @Suppress("DEPRECATION")
                    MediaStore.Video.Thumbnails.getThumbnail(
                        contentResolver,
                        id,
                        MediaStore.Video.Thumbnails.MINI_KIND,
                        null
                    )
                }
            } catch (_: Exception) {
                null
            }

            if (bmp != null && !bmp.isRecycled) {
                synchronized(thumbCache) {
                    thumbCache[uri] = bmp
                }
                mainHandler.post {
                    if (!isFinishing && !isDestroyed && imageView.tag == uri) {
                        imageView.setImageBitmap(bmp)
                    }
                }
            }
        }
    }

    private fun isNewVideo(dateAddedSec: Long): Boolean {
        if (dateAddedSec <= 0L) return false
        val nowSec = System.currentTimeMillis() / 1000L
        return (nowSec - dateAddedSec) <= (3L * 24L * 3600L)
    }

    private fun animateListSwap(direction: Int, swapAction: () -> Unit) {
        if (isSwappingList) {
            rvFolders.animate().cancel()
            rvFolders.alpha = 1f
            rvFolders.translationX = 0f
            swapAction()
            isSwappingList = false
            return
        }

        isSwappingList = true
        val slideOffset = dp(36f).toFloat() * direction
        rvFolders.animate().cancel()
        rvFolders.animate()
            .alpha(0f)
            .translationX(-slideOffset * 0.5f)
            .setDuration(110L)
            .withEndAction {
                swapAction()
                rvFolders.alpha = 0f
                rvFolders.translationX = slideOffset
                rvFolders.animate()
                    .alpha(1f)
                    .translationX(0f)
                    .setDuration(190L)
                    .withEndAction {
                        isSwappingList = false
                    }
                    .start()
            }
            .start()
    }

    private fun showFoldersMode(animate: Boolean = false) {
        val wasVideos = currentMode == ViewMode.VIDEOS
        currentMode = ViewMode.FOLDERS
        currentFolder = null
        tvStatus.visibility = View.GONE
        rvFolders.visibility = View.VISIBLE

        val swap = {
            btnBack.animate().cancel()
            btnBack.visibility = View.GONE
            rvFolders.adapter = folderAdapter
            folderAdapter.notifyDataSetChanged()
        }

        if (animate && wasVideos) {
            animateListSwap(direction = -1, swapAction = swap)
        } else {
            rvFolders.alpha = 1f
            rvFolders.translationX = 0f
            swap()
        }
    }

    private fun openFolder(folder: FolderGroup, animate: Boolean = true) {
        val wasFolders = currentMode == ViewMode.FOLDERS
        currentMode = ViewMode.VIDEOS
        currentFolder = folder
        tvStatus.visibility = View.GONE
        rvFolders.visibility = View.VISIBLE

        val swap = {
            btnBack.text = "← ${folder.name} (${folder.videos.size})"
            btnBack.animate().cancel()
            btnBack.alpha = 0f
            btnBack.translationX = -dp(18f).toFloat()
            btnBack.visibility = View.VISIBLE
            btnBack.animate().alpha(1f).translationX(0f).setDuration(180L).start()

            videosInFolder.clear()
            videosInFolder.addAll(folder.videos)
            rvFolders.adapter = videoAdapter
            videoAdapter.notifyDataSetChanged()
        }

        if (animate && wasFolders) {
            animateListSwap(direction = 1, swapAction = swap)
        } else {
            rvFolders.alpha = 1f
            rvFolders.translationX = 0f
            swap()
        }
    }

    private fun showStatus(message: String) {
        btnBack.visibility = View.GONE
        tvStatus.text = message
        tvStatus.visibility = View.VISIBLE
        rvFolders.visibility = View.GONE
    }

    private fun playVideo(video: VideoItem) {
        val list = videosInFolder.ifEmpty { listOf(video) }
        val index = list.indexOfFirst { it.uri == video.uri }.coerceAtLeast(0)
        val uriStrings = ArrayList(list.map { it.uri.toString() })

        val intent = Intent(this, PlayerActivity::class.java).apply {
            data = video.uri
            putExtra("video_title", video.title)
            putStringArrayListExtra("playlist_uris", uriStrings)
            putExtra("video_index", index)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(intent)
        applyOpenTransition()
    }

    private fun applyOpenTransition() {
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

    private fun dp(value: Float): Int = (value * resources.displayMetrics.density).toInt()

    private fun makeGlassCardDrawable(): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(18f).toFloat()
            setColor(Color.parseColor("#5506120B"))
            setStroke(dp(1.2f), Color.parseColor("#8846A85E"))
        }
    }

    private fun makePillButtonDrawable(): GradientDrawable {
        return GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(
                Color.parseColor("#1D6F3A"),
                Color.parseColor("#2E9D52")
            )
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(20f).toFloat()
            setStroke(dp(1.5f), Color.parseColor("#AA8CE89E"))
        }
    }

    private fun makeNewBadgeDrawable(): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(4f).toFloat()
            setColor(Color.parseColor("#E53935"))
        }
    }

    private fun makeDurationBadgeDrawable(): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(4f).toFloat()
            setColor(Color.parseColor("#B3000000"))
        }
    }

    private fun makeMxFolderDrawable(): Drawable = object : Drawable() {
        private val backPath = Path()
        private val frontPath = Path()
        private val backPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.parseColor("#5245B56A")
        }
        private val frontPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(1.3f).toFloat()
            color = Color.parseColor("#A8A6F2BC")
        }

        override fun draw(canvas: Canvas) {
            val b = bounds
            val w = b.width().toFloat()
            val h = b.height().toFloat()
            if (w <= 0f || h <= 0f) return

            val left = b.left + w * 0.08f
            val right = b.right - w * 0.08f
            val top = b.top + h * 0.16f
            val bottom = b.bottom - h * 0.14f
            val r = dp(6f).toFloat()

            val backTop = top + h * 0.04f
            val tabW = (right - left) * 0.42f
            val tabH = dp(7f).toFloat()

            backPath.reset()
            backPath.moveTo(left, backTop + r)
            backPath.quadTo(left, backTop, left + r, backTop)
            backPath.lineTo(left + tabW - r, backTop)
            backPath.quadTo(left + tabW, backTop, left + tabW + r * 0.8f, backTop + tabH)
            backPath.lineTo(right - r, backTop + tabH)
            backPath.quadTo(right, backTop + tabH, right, backTop + tabH + r)
            backPath.lineTo(right, bottom - r)
            backPath.quadTo(right, bottom, right - r, bottom)
            backPath.lineTo(left + r, bottom)
            backPath.quadTo(left, bottom, left, bottom - r)
            backPath.close()
            canvas.drawPath(backPath, backPaint)

            val frontTop = top + h * 0.16f
            frontPath.reset()
            frontPath.moveTo(left, frontTop + r)
            frontPath.quadTo(left, frontTop, left + r, frontTop)
            frontPath.lineTo(right - r, frontTop)
            frontPath.quadTo(right, frontTop, right, frontTop + r)
            frontPath.lineTo(right, bottom - r)
            frontPath.quadTo(right, bottom, right - r, bottom)
            frontPath.lineTo(left + r, bottom)
            frontPath.quadTo(left, bottom, left, bottom - r)
            frontPath.close()

            frontPaint.shader = LinearGradient(
                0f, frontTop, 0f, bottom,
                intArrayOf(
                    Color.parseColor("#886BE08F"),
                    Color.parseColor("#662E9D52"),
                    Color.parseColor("#4D185E30")
                ),
                null,
                Shader.TileMode.CLAMP
            )

            canvas.drawPath(frontPath, frontPaint)
            canvas.drawPath(backPath, strokePaint)
            canvas.drawPath(frontPath, strokePaint)
        }

        override fun setAlpha(alpha: Int) {
            backPaint.alpha = alpha
            frontPaint.alpha = alpha
            strokePaint.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            backPaint.colorFilter = colorFilter
            frontPaint.colorFilter = colorFilter
            strokePaint.colorFilter = colorFilter
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    private fun makeTransparentPlayDrawable(): Drawable = object : Drawable() {
        private val tri = Path()
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.parseColor("#8866E08F")
        }
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(1.6f).toFloat()
            color = Color.parseColor("#D0C8F7D6")
        }

        override fun draw(canvas: Canvas) {
            val b = bounds
            val cx = b.exactCenterX()
            val cy = b.exactCenterY()
            val r = minOf(b.width(), b.height()) * 0.34f

            tri.reset()
            tri.moveTo(cx - r * 0.65f, cy - r)
            tri.lineTo(cx + r * 0.95f, cy)
            tri.lineTo(cx - r * 0.65f, cy + r)
            tri.close()

            canvas.drawPath(tri, fillPaint)
            canvas.drawPath(tri, strokePaint)
        }

        override fun setAlpha(alpha: Int) {
            fillPaint.alpha = alpha
            strokePaint.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            fillPaint.colorFilter = colorFilter
            strokePaint.colorFilter = colorFilter
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    private fun formatDuration(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val hours = totalSec / 3600L
        val min = (totalSec % 3600L) / 60L
        val sec = totalSec % 60L
        return if (hours > 0L) {
            String.format(Locale.getDefault(), "%d:%02d:%02d", hours, min, sec)
        } else {
            String.format(Locale.getDefault(), "%02d:%02d", min, sec)
        }
    }

    private inner class FolderAdapter(
        private val items: List<FolderGroup>,
        private val onClick: (FolderGroup) -> Unit
    ) : RecyclerView.Adapter<FolderAdapter.VH>() {

        inner class VH(
            val row: LinearLayout,
            val ivIcon: ImageView,
            val tvTitle: TextView,
            val tvCount: TextView
        ) : RecyclerView.ViewHolder(row)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val context = parent.context

            val ivIcon = ImageView(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(56f), dp(56f)).apply {
                    marginEnd = dp(16f)
                }
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                setImageDrawable(makeMxFolderDrawable())
            }

            val textCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }

            val tvTitle = TextView(context).apply {
                textSize = 18f
                setTextColor(Color.WHITE)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }

            val tvCount = TextView(context).apply {
                textSize = 14f
                setTextColor(Color.parseColor("#CCF0E6"))
                setPadding(0, dp(2f), 0, 0)
            }

            textCol.addView(tvTitle)
            textCol.addView(tvCount)

            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = makeGlassCardDrawable()
                setPadding(dp(16f), dp(14f), dp(16f), dp(14f))
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = dp(14f)
                }
                addView(ivIcon)
                addView(textCol)
            }

            return VH(row, ivIcon, tvTitle, tvCount)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            holder.tvTitle.text = item.name
            holder.tvCount.text = if (item.videos.size == 1) "1 video" else "${item.videos.size} videos"
            holder.row.setOnClickListener { onClick(item) }
        }

        override fun getItemCount(): Int = items.size
    }

    private inner class VideoAdapter(
        private val items: List<VideoItem>,
        private val onClick: (VideoItem) -> Unit
    ) : RecyclerView.Adapter<VideoAdapter.VH>() {

        inner class VH(
            val row: LinearLayout,
            val ivThumb: ImageView,
            val tvNew: TextView,
            val tvDurationBadge: TextView,
            val tvTitle: TextView,
            val btnPlay: TextView
        ) : RecyclerView.ViewHolder(row)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val context = parent.context

            val thumbBox = FrameLayout(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(96f), dp(62f)).apply {
                    marginEnd = dp(14f)
                }
                clipToOutline = true
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) {
                        outline.setRoundRect(0, 0, view.width, view.height, dp(8f).toFloat())
                    }
                }
            }

            val ivThumb = ImageView(context).apply {
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageDrawable(makeTransparentPlayDrawable())
            }

            val tvNew = TextView(context).apply {
                text = "NEW"
                textSize = 9f
                setTextColor(Color.WHITE)
                background = makeNewBadgeDrawable()
                setPadding(dp(5f), dp(2f), dp(5f), dp(2f))
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP or Gravity.START
                ).apply {
                    topMargin = dp(4f)
                    marginStart = dp(4f)
                }
            }

            val tvDurationBadge = TextView(context).apply {
                textSize = 10f
                setTextColor(Color.WHITE)
                background = makeDurationBadgeDrawable()
                setPadding(dp(5f), dp(1.5f), dp(5f), dp(1.5f))
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM or Gravity.END
                ).apply {
                    bottomMargin = dp(4f)
                    marginEnd = dp(4f)
                }
            }

            thumbBox.addView(ivThumb)
            thumbBox.addView(tvNew)
            thumbBox.addView(tvDurationBadge)

            val tvTitle = TextView(context).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                textSize = 15f
                setTextColor(Color.WHITE)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }

            val btnPlay = TextView(context).apply {
                text = "PLAY"
                textSize = 12f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                background = makePillButtonDrawable()
                setPadding(dp(14f), dp(8f), dp(14f), dp(8f))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginStart = dp(10f)
                }
            }

            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = makeGlassCardDrawable()
                setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = dp(12f)
                }
                addView(thumbBox)
                addView(tvTitle)
                addView(btnPlay)
            }

            return VH(row, ivThumb, tvNew, tvDurationBadge, tvTitle, btnPlay)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            holder.tvTitle.text = item.title
            holder.tvDurationBadge.text = formatDuration(item.durationMs)
            holder.tvNew.visibility = if (isNewVideo(item.dateAddedSec)) View.VISIBLE else View.GONE
            loadThumbnailInto(holder.ivThumb, item.uri)
            holder.row.setOnClickListener { onClick(item) }
            holder.btnPlay.setOnClickListener { onClick(item) }
        }

        override fun getItemCount(): Int = items.size
    }
}
