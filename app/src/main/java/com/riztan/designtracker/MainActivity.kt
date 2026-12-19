package com.riztan.designtracker

import android.Manifest
import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.MediaStore
import android.net.Uri
import android.widget.*
import android.text.Editable
import android.text.TextWatcher
import android.graphics.Color
import android.view.Gravity
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

class MainActivity : Activity() {

    data class ImageItem(
        val name: String,
        val uri: Uri
    )

    private lateinit var searchBox: EditText
    private lateinit var resultText: TextView
    private lateinit var imageList: LinearLayout
    private lateinit var refreshButton: Button
    private lateinit var loadMoreButton: Button

    private var images: List<ImageItem> = emptyList()
    private var filteredImages: List<ImageItem> = emptyList()
    private var displayedCount = 0

    private val pageSize = 50
    private val handler = Handler(Looper.getMainLooper())
    private val searchVersion = AtomicInteger(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildInterface()
        requestGalleryPermission()
    }

    private fun buildInterface() {

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 25, 20, 20)
            setBackgroundColor(Color.rgb(245, 247, 250))
        }

        val title = TextView(this).apply {
            text = "DESIGN TRACKER"
            textSize = 25f
            setTextColor(Color.rgb(25, 40, 65))
            gravity = Gravity.CENTER
        }

        val subtitle = TextView(this).apply {
            text = "Pencarian seluruh gambar di galeri"
            textSize = 13f
            gravity = Gravity.CENTER
        }

        searchBox = EditText(this).apply {
            hint = "Masukkan nama file gambar..."
            textSize = 16f
            setSingleLine(true)
            setPadding(15, 12, 15, 12)
        }

        refreshButton = Button(this).apply {
            text = "Segarkan Galeri"
            setOnClickListener {
                loadImages()
            }
        }

        resultText = TextView(this).apply {
            text = "Menunggu akses galeri..."
            textSize = 14f
            setPadding(0, 12, 0, 12)
        }

        imageList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        loadMoreButton = Button(this).apply {
            text = "Muat 50 Hasil Berikutnya"
            visibility = android.view.View.GONE
            setOnClickListener {
                displayNextPage()
            }
        }

        val scroll = ScrollView(this).apply {
            addView(imageList)
        }

        root.addView(title)
        root.addView(subtitle)
        root.addView(searchBox)
        root.addView(refreshButton)
        root.addView(resultText)

        root.addView(
            scroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        root.addView(loadMoreButton)

        setContentView(root)

        searchBox.addTextChangedListener(object : TextWatcher {

            override fun beforeTextChanged(
                s: CharSequence?,
                start: Int,
                count: Int,
                after: Int
            ) {}

            override fun onTextChanged(
                s: CharSequence?,
                start: Int,
                before: Int,
                count: Int
            ) {
                searchImages(s.toString())
            }

            override fun afterTextChanged(s: Editable?) {}
        })
    }

    private fun requestGalleryPermission() {

        val permissions = when {
            Build.VERSION.SDK_INT >= 34 -> arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
            )

            Build.VERSION.SDK_INT >= 33 -> arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES
            )

            else -> arrayOf(
                Manifest.permission.READ_EXTERNAL_STORAGE
            )
        }

        val granted = permissions.any {
            checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
        }

        if (granted) {
            loadImages()
        } else {
            requestPermissions(permissions, 100)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(
            requestCode,
            permissions,
            grantResults
        )

        if (requestCode == 100) {
            if (grantResults.any {
                    it == PackageManager.PERMISSION_GRANTED
                }) {
                loadImages()
            } else {
                resultText.text = "Izin akses galeri belum diberikan."
            }
        }
    }

    private fun loadImages() {

        resultText.text = "Sedang membaca daftar gambar..."
        refreshButton.isEnabled = false

        Thread {

            try {

                val newImages = mutableListOf<ImageItem>()

                val projection = arrayOf(
                    MediaStore.Images.Media.DISPLAY_NAME,
                    MediaStore.Images.Media._ID
                )

                val sortOrder =
                    "${MediaStore.Images.Media.DATE_ADDED} DESC"

                contentResolver.query(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    null,
                    null,
                    sortOrder
                )?.use { cursor ->

                    val nameColumn = cursor.getColumnIndexOrThrow(
                        MediaStore.Images.Media.DISPLAY_NAME
                    )

                    val idColumn = cursor.getColumnIndexOrThrow(
                        MediaStore.Images.Media._ID
                    )

                    while (cursor.moveToNext()) {

                        val name = cursor.getString(nameColumn)
                            ?: continue

                        val id = cursor.getLong(idColumn)

                        val uri = Uri.withAppendedPath(
                            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                            id.toString()
                        )

                        newImages.add(
                            ImageItem(name, uri)
                        )
                    }
                }

                handler.post {

                    images = newImages

                    refreshButton.isEnabled = true

                    searchImages(searchBox.text.toString())

                }

            } catch (e: Exception) {

                handler.post {
                    refreshButton.isEnabled = true
                    resultText.text =
                        "Gagal membaca galeri: ${e.message}"
                }
            }

        }.start()
    }

    private fun searchImages(keyword: String) {

        val version = searchVersion.incrementAndGet()
        val query = keyword.trim().lowercase(Locale.getDefault())
        val snapshot = images

        resultText.text = "Mencari gambar..."

        Thread {

            val results = snapshot.filter {
                it.name.lowercase(Locale.getDefault()).contains(query)
            }

            handler.post {

                if (version != searchVersion.get()) return@post

                filteredImages = results
                displayedCount = 0

                imageList.removeAllViews()

                displayNextPage()
            }

        }.start()
    }

    private fun displayNextPage() {

        val end = minOf(
            displayedCount + pageSize,
            filteredImages.size
        )

        for (i in displayedCount until end) {

            val item = filteredImages[i]

            val row = TextView(this).apply {
                text = "🖼  ${item.name}"
                textSize = 14f
                setTextColor(Color.rgb(25, 40, 65))
                setPadding(12, 18, 12, 18)
                setBackgroundColor(Color.WHITE)

                setOnClickListener {
                    openImage(item.uri)
                }
            }

            imageList.addView(row)

            val separator = android.view.View(this).apply {
                setBackgroundColor(Color.LTGRAY)
            }

            imageList.addView(
                separator,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    1
                )
            )
        }

        displayedCount = end

        resultText.text =
            "Total gambar: ${images.size}\n" +
            "Hasil ditemukan: ${filteredImages.size}\n" +
            "Ditampilkan: $displayedCount"

        loadMoreButton.visibility =
            if (displayedCount < filteredImages.size) {
                android.view.View.VISIBLE
            } else {
                android.view.View.GONE
            }
    }

    private fun openImage(uri: Uri) {

        try {

            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "image/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }

            startActivity(intent)

        } catch (e: Exception) {

            Toast.makeText(
                this,
                "Gambar tidak dapat dibuka",
                Toast.LENGTH_SHORT
            ).show()
        }
    }
}
