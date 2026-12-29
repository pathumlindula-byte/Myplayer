package com.example.myvideoplayer

import android.Manifest
import android.app.Activity
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private data class VideoItem(
        val uri: Uri,
        val title: String,
        val durationMs: Long
    )

    private lateinit var rvVideos: RecyclerView
    private lateinit var tvEmpty: TextView
    private var btnScan: View? = null

    private val videoItems = mutableListOf<VideoItem>()
    private val adapter = VideoAdapter(videoItems) { item ->
        val intent = Intent(this, PlayerActivity::class.java).apply {
            data = item.uri
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(intent)
        applyOpenTransition()
    }

    private val videoPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            loadVideos()
        } else {
            showEmptyState("Videos පෙන්නන්න permission ඕනේ (Tap SCAN)")
            openAppSettingsToast()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        bindViews()
        setupRecyclerView()
        setupScanButton()

        ensureVideoPermissionAndLoad()
    }

    override fun onResume() {
        super.onResume()
        if (hasVideoPermission()) {
            loadVideos()
        }
    }

    private fun hasVideoPermission(): Boolean {
        val perm = requiredVideoPermission()
        return ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED
    }

    private fun requiredVideoPermission(): String {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_VIDEO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
    }

    private fun ensureVideoPermissionAndLoad() {
        if (hasVideoPermission()) {
            loadVideos()
        } else {
            videoPermissionLauncher.launch(requiredVideoPermission())
        }
    }

    private fun openAppSettingsToast() {
        Toast.makeText(
            this,
            "Settings -> Apps -> Zeno Player -> Permissions -> Videos Allow කරන්න",
            Toast.LENGTH_LONG
        ).show()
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

    private fun <T : View> findViewByName(name: String): T? {
        val id = resources.getIdentifier(name, "id", packageName)
        if (id == 0) return null
        @Suppress("UNCHECKED_CAST")
        return findViewById<View>(id) as? T
    }

    private fun bindViews() {
        rvVideos = findViewByName<RecyclerView>("rvVideos")
            ?: findViewByName<RecyclerView>("recyclerView")
            ?: findViewByName<RecyclerView>("videoRecyclerView")
            ?: RecyclerView(this)
        tvEmpty = findViewByName<TextView>("tvEmpty")
            ?: findViewByName<TextView>("tvEmptyState")
            ?: findViewByName<TextView>("emptyText")
            ?: TextView(this)
        btnScan = findViewByName<Button>("btnScan")
            ?: findViewByName<View>("btnScan")
            ?: findViewByName<View>("scanButton")
    }

    private fun setupRecyclerView() {
        rvVideos.layoutManager = LinearLayoutManager(this)
        rvVideos.adapter = adapter
    }

    private fun setupScanButton() {
        btnScan?.setOnClickListener {
            if (hasVideoPermission()) {
                loadVideos()
                Toast.makeText(this, "Scanning videos...", Toast.LENGTH_SHORT).show()
            } else {
                try {
                    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.fromParts("package", packageName, null)
                    }
                    startActivity(intent)
                } catch (_: Exception) {
                    videoPermissionLauncher.launch(requiredVideoPermission())
                }
            }
        }
    }

    private fun loadVideos() {
        val loaded = mutableListOf<VideoItem>()
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DURATION
        )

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

                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idCol)
                        val title = cursor.getString(nameCol) ?: "Video"
                        val duration = cursor.getLong(durCol)
                        val uri = ContentUris.withAppendedId(collection, id)
                        if (loaded.none { it.uri == uri }) {
                            loaded.add(VideoItem(uri, title, duration))
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }

        videoItems.clear()
        videoItems.addAll(loaded)
        adapter.notifyDataSetChanged()

        if (videoItems.isEmpty()) {
            showEmptyState("Videos හමු වුණේ නැහැ")
        } else {
            tvEmpty.visibility = View.GONE
            rvVideos.visibility = View.VISIBLE
        }
    }

    private fun showEmptyState(message: String) {
        tvEmpty.text = message
        tvEmpty.visibility = View.VISIBLE
        rvVideos.visibility = View.GONE
    }

    private class VideoAdapter(
        private val items: List<VideoItem>,
        private val onClick: (VideoItem) -> Unit
    ) : RecyclerView.Adapter<VideoAdapter.VH>() {

        class VH(itemView: View) : RecyclerView.ViewHolder(itemView) {
            val tvTitle: TextView = itemView.findViewById(android.R.id.text1)
            val tvDuration: TextView = itemView.findViewById(android.R.id.text2)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val view = LayoutInflater.from(parent.context)
                .inflate(android.R.layout.simple_list_item_2, parent, false)
            return VH(view)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            holder.tvTitle.text = item.title
            holder.tvDuration.text = formatDuration(item.durationMs)
            holder.itemView.setOnClickListener { onClick(item) }
        }

        override fun getItemCount(): Int = items.size

        private fun formatDuration(ms: Long): String {
            val totalSec = (ms / 1000L).coerceAtLeast(0L)
            val min = totalSec / 60L
            val sec = totalSec % 60L
            return String.format(Locale.getDefault(), "%02d:%02d", min, sec)
        }
    }
}
