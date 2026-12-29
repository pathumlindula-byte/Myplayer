package com.example.myvideoplayer

import android.Manifest
import android.app.Activity
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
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
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private data class VideoItem(
        val uri: Uri,
        val title: String,
        val folderName: String,
        val durationMs: Long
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

    private var currentMode = ViewMode.FOLDERS
    private var currentFolder: FolderGroup? = null

    private val folders = mutableListOf<FolderGroup>()
    private val videosInFolder = mutableListOf<VideoItem>()

    private val folderAdapter = FolderAdapter(folders) { folder ->
        openFolder(folder)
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
        setContentView(R.layout.activity_main)

        rvFolders = findViewById(R.id.rvFolders)
        btnScan = findViewById(R.id.btnScan)

        val container = findViewById<LinearLayout>(R.id.contentContainer)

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
            setOnClickListener { showFoldersMode() }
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
                    showFoldersMode()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        ensureVideoPermissionAndLoad()
    }

    override fun onResume() {
        super.onResume()
        if (hasVideoPermission()) {
            loadVideos()
        } else if (!isRequestingPermission) {
            showStatus("Videos පෙන්නන්න permission ඕනේ — SCAN tap කරන්න")
        }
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
                    val dataIdx = cursor.getColumnIndex(MediaStore.Video.Media.DATA)

                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idCol)
                        val uri = ContentUris.withAppendedId(collection, id)
                        if (!seenUris.add(uri)) continue

                        val title = cursor.getString(nameCol) ?: "Video"
                        val duration = cursor.getLong(durCol)
                        val rawPath = if (dataIdx >= 0) cursor.getString(dataIdx) else null
                        val parentFile = rawPath?.let { File(it).parentFile }
                        val folderPath = parentFile?.absolutePath ?: "Videos"
                        val folderName = parentFile?.name?.takeIf { it.isNotBlank() } ?: "Videos"

                        grouped.getOrPut(folderPath) { mutableListOf() }
                            .add(VideoItem(uri, title, folderName, duration))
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
                openFolder(updated)
                return
            }
        }
        showFoldersMode()
    }

    private fun showFoldersMode() {
        currentMode = ViewMode.FOLDERS
        currentFolder = null
        btnBack.visibility = View.GONE
        tvStatus.visibility = View.GONE
        rvFolders.visibility = View.VISIBLE
        rvFolders.adapter = folderAdapter
        folderAdapter.notifyDataSetChanged()
    }

    private fun openFolder(folder: FolderGroup) {
        currentMode = ViewMode.VIDEOS
        currentFolder = folder
        btnBack.text = "← ${folder.name} (${folder.videos.size})"
        btnBack.visibility = View.VISIBLE
        tvStatus.visibility = View.GONE
        rvFolders.visibility = View.VISIBLE
        videosInFolder.clear()
        videosInFolder.addAll(folder.videos)
        rvFolders.adapter = videoAdapter
        videoAdapter.notifyDataSetChanged()
    }

    private fun showStatus(message: String) {
        btnBack.visibility = View.GONE
        tvStatus.text = message
        tvStatus.visibility = View.VISIBLE
        rvFolders.visibility = View.GONE
    }

    private fun playVideo(video: VideoItem) {
        val intent = Intent(this, PlayerActivity::class.java).apply {
            data = video.uri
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

    private fun makeGlossyFolderDrawable(): Drawable {
        val base = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                Color.parseColor("#7A55C878"),
                Color.parseColor("#66248A42"),
                Color.parseColor("#59135226")
            )
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(14f).toFloat()
            setStroke(dp(1.5f), Color.parseColor("#99B8F2B8"))
        }

        val gloss = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                Color.parseColor("#4DFFFFFF"),
                Color.parseColor("#12FFFFFF"),
                Color.TRANSPARENT
            )
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(12f).toFloat()
        }

        return LayerDrawable(arrayOf(base, gloss)).apply {
            setLayerInset(1, dp(2f), dp(2f), dp(2f), dp(26f))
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

    private fun resolveDrawable(vararg names: String): Int {
        for (name in names) {
            val id = resources.getIdentifier(name, "drawable", packageName)
            if (id != 0) return id
        }
        return 0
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

            val iconBox = FrameLayout(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(56f), dp(56f)).apply {
                    marginEnd = dp(16f)
                }
                background = makeGlossyFolderDrawable()
                alpha = 0.85f
            }

            val ivIcon = ImageView(context).apply {
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                alpha = 0.9f
                val resId = resolveDrawable(
                    "ic_folder",
                    "ic_folder_zeno",
                    "folder_icon",
                    "bg_folder_icon",
                    "folder_tile",
                    "ic_zeno_folder"
                )
                if (resId != 0) setImageResource(resId)
            }
            iconBox.addView(ivIcon)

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
                addView(iconBox)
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
            val ivIcon: ImageView,
            val tvTitle: TextView,
            val tvDuration: TextView,
            val btnPlay: TextView
        ) : RecyclerView.ViewHolder(row)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val context = parent.context

            val iconBox = FrameLayout(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(52f), dp(52f)).apply {
                    marginEnd = dp(14f)
                }
                background = makeGlossyFolderDrawable()
                alpha = 0.85f
            }

            val ivIcon = ImageView(context).apply {
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                alpha = 0.9f
                val resId = resolveDrawable("ic_video", "ic_play", "ic_file_video")
                if (resId != 0) {
                    setImageResource(resId)
                } else {
                    setImageResource(android.R.drawable.ic_media_play)
                }
            }
            iconBox.addView(ivIcon)

            val textCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }

            val tvTitle = TextView(context).apply {
                textSize = 15f
                setTextColor(Color.WHITE)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }

            val tvDuration = TextView(context).apply {
                textSize = 12f
                setTextColor(Color.parseColor("#CCF0E6"))
                setPadding(0, dp(3f), 0, 0)
            }

            textCol.addView(tvTitle)
            textCol.addView(tvDuration)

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
                setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = dp(12f)
                }
                addView(iconBox)
                addView(textCol)
                addView(btnPlay)
            }

            return VH(row, ivIcon, tvTitle, tvDuration, btnPlay)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            holder.tvTitle.text = item.title
            holder.tvDuration.text = formatDuration(item.durationMs)
            holder.row.setOnClickListener { onClick(item) }
            holder.btnPlay.setOnClickListener { onClick(item) }
        }

        override fun getItemCount(): Int = items.size
    }
}
