package com.example.myvideoplayer

import android.Manifest
import android.app.Activity
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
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

    private lateinit var rvFolders: RecyclerView
    private lateinit var tvStatus: TextView
    private var btnScan: Button? = null

    private val folders = mutableListOf<FolderGroup>()
    private val adapter = FolderAdapter(folders) { folder ->
        showVideosDialog(folder)
    }

    private val videoPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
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
        tvStatus = TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = 48
            }
            gravity = Gravity.CENTER
            textSize = 16f
            setTextColor(Color.parseColor("#E0F2E9"))
            visibility = View.GONE
        }
        container.addView(tvStatus)

        rvFolders.layoutManager = LinearLayoutManager(this)
        rvFolders.adapter = adapter

        btnScan?.setOnClickListener {
            if (hasVideoPermission()) {
                loadVideos()
                Toast.makeText(this, "Scanning videos...", Toast.LENGTH_SHORT).show()
            } else {
                videoPermissionLauncher.launch(requiredVideoPermission())
            }
        }

        ensureVideoPermissionAndLoad()
    }

    override fun onResume() {
        super.onResume()
        if (hasVideoPermission()) {
            loadVideos()
        } else {
            showStatus("Videos පෙන්නන්න permission ඕනේ — SCAN tap කරන්න")
        }
    }

    private fun requiredVideoPermission(): String {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_VIDEO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
    }

    private fun hasVideoPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            requiredVideoPermission()
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun ensureVideoPermissionAndLoad() {
        if (hasVideoPermission()) {
            loadVideos()
        } else {
            showStatus("Videos පෙන්නන්න permission ඕනේ — SCAN tap කරන්න")
            videoPermissionLauncher.launch(requiredVideoPermission())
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

                        val item = VideoItem(uri, title, folderName, duration)
                        grouped.getOrPut(folderPath) { mutableListOf() }.add(item)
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
        adapter.notifyDataSetChanged()

        val totalVideos = result.sumOf { it.videos.size }
        if (totalVideos == 0) {
            showStatus("Videos හමු වුණේ නැහැ")
        } else {
            tvStatus.visibility = View.GONE
            rvFolders.visibility = View.VISIBLE
        }
    }

    private fun showStatus(message: String) {
        tvStatus.text = message
        tvStatus.visibility = View.VISIBLE
        rvFolders.visibility = View.GONE
    }

    private fun showVideosDialog(folder: FolderGroup) {
        val titles = folder.videos.map { v ->
            "${v.title}  (${formatDuration(v.durationMs)})"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("${folder.name} (${folder.videos.size})")
            .setItems(titles) { _, which ->
                val video = folder.videos[which]
                val intent = Intent(this, PlayerActivity::class.java).apply {
                    data = video.uri
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(intent)
                applyOpenTransition()
            }
            .setNegativeButton("Close", null)
            .show()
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

    private fun formatDuration(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val min = totalSec / 60L
        val sec = totalSec % 60L
        return String.format(Locale.getDefault(), "%02d:%02d", min, sec)
    }

    private class FolderAdapter(
        private val items: List<FolderGroup>,
        private val onClick: (FolderGroup) -> Unit
    ) : RecyclerView.Adapter<FolderAdapter.VH>() {

        class VH(itemView: View) : RecyclerView.ViewHolder(itemView) {
            val tvTitle: TextView = itemView.findViewById(android.R.id.text1)
            val tvSubtitle: TextView = itemView.findViewById(android.R.id.text2)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val view = LayoutInflater.from(parent.context)
                .inflate(android.R.layout.simple_list_item_2, parent, false)
            return VH(view)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            holder.tvTitle.text = item.name
            holder.tvTitle.setTextColor(Color.WHITE)
            holder.tvSubtitle.text = "${item.videos.size} videos"
            holder.tvSubtitle.setTextColor(Color.parseColor("#B3E0F2E9"))
            holder.itemView.setOnClickListener { onClick(item) }
        }

        override fun getItemCount(): Int = items.size
    }
}
