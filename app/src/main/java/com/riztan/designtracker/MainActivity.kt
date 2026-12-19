package com.riztan.designtracker

import android.Manifest
import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.content.pm.PackageManager
import android.provider.MediaStore
import android.net.Uri
import android.widget.*
import android.text.Editable
import android.text.TextWatcher
import android.view.ViewGroup
import android.graphics.ImageDecoder
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.view.Gravity
import android.widget.ImageView
import java.util.Locale

class MainActivity : Activity() {

    private lateinit var searchBox: EditText
    private lateinit var resultText: TextView
    private lateinit var imageList: LinearLayout

    private val images = mutableListOf<ImageItem>()

    data class ImageItem(
        val name: String,
        val uri: Uri
    )

    private val permissionCode = 100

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
            textSize = 24f
            setTextColor(Color.rgb(25, 40, 65))
            gravity = Gravity.CENTER
        }

        val subtitle = TextView(this).apply {
            text = "Pencarian gambar berdasarkan nama file"
            textSize = 13f
            gravity = Gravity.CENTER
        }

        searchBox = EditText(this).apply {
            hint = "Cari nama gambar..."
            textSize = 16f
            setSingleLine(true)
            setPadding(15, 12, 15, 12)
        }

        resultText = TextView(this).apply {
            text = "Menunggu akses galeri..."
            textSize = 14f
            setPadding(0, 15, 0, 15)
        }

        imageList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val scroll = ScrollView(this).apply {
            addView(imageList)
        }

        root.addView(title)
        root.addView(subtitle)
        root.addView(searchBox)
        root.addView(resultText)
        root.addView(
            scroll,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        setContentView(root)

        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(
                s: CharSequence?, start: Int, count: Int, after: Int
            ) {}

            override fun onTextChanged(
                s: CharSequence?, start: Int, before: Int, count: Int
            ) {
                showResults(s.toString())
            }

            override fun afterTextChanged(s: Editable?) {}
        })
    }

    private fun requestGalleryPermission() {
        val permission = if (Build.VERSION.SDK_INT >= 33) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

        if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) {
            loadImages()
        } else {
            requestPermissions(arrayOf(permission), permissionCode)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)

        if (requestCode == permissionCode &&
            grantResults.isNotEmpty() &&
            grantResults[0] == PackageManager.PERMISSION_GRANTED
        ) {
            loadImages()
        } else {
            resultText.text = "Izin akses galeri belum diberikan."
        }
    }

    private fun loadImages() {
        Thread {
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
                    val name = cursor.getString(nameColumn) ?: continue
                    val id = cursor.getLong(idColumn)

                    val uri = Uri.withAppendedPath(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        id.toString()
                    )

                    newImages.add(ImageItem(name, uri))
                }
            }

            runOnUiThread {
                images.clear()
                images.addAll(newImages)
                showResults(searchBox.text.toString())
            }
        }.start()
    }

    private fun showResults(keyword: String) {
        imageList.removeAllViews()

        val query = keyword.trim().lowercase(Locale.getDefault())

        val filtered = if (query.isEmpty()) {
            images
        } else {
            images.filter {
                it.name.lowercase(Locale.getDefault()).contains(query)
            }
        }

        resultText.text =
            "Total gambar: ${images.size} | Hasil ditemukan: ${filtered.size}"

        filtered.forEach { item ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(5, 10, 5, 10)
            }

            val imageView = ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(90, 90)
                scaleType = ImageView.ScaleType.CENTER_CROP
                try {
                    setImageURI(item.uri)
                } catch (_: Exception) {}
            }

            val nameView = TextView(this).apply {
                text = item.name
                textSize = 14f
                setTextColor(Color.BLACK)
                setPadding(15, 0, 0, 0)
            }

            row.addView(imageView)
            row.addView(nameView)

            imageList.addView(row)
        }
    }
}
