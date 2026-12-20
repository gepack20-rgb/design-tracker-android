
package com.riztan.designtracker

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.View
import android.view.ViewGroup
import android.widget.*
import android.text.TextWatcher
import android.text.Editable
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.Executors

data class GalleryImage(
    val uri: Uri,
    val name: String,
    val size: Long,
    val mime: String
)

data class Project(
    val id: String,
    val name: String
)

class MainActivity : Activity() {

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var status: TextView
    private lateinit var searchInput: EditText
    private lateinit var projectInput: EditText
    private lateinit var projectInfo: TextView
    private lateinit var imageList: ListView
    private lateinit var countInfo: TextView
    private lateinit var imageAdapter: GalleryAdapter

    private val images = mutableListOf<GalleryImage>()
    private val projects = mutableListOf<Project>()

    private var filteredImages = emptyList<GalleryImage>()
    private var selectedProject: Project? = null

    private var scanRunning = false
    private var searchRunnable: Runnable? = null

    private val baseUrl: String
        get() = BuildConfig.SUPABASE_URL.trimEnd('/')

    private val apiKey: String
        get() = BuildConfig.SUPABASE_ANON_KEY

    private val bucket = "design-archives"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildInterface()
        checkConfiguration()
    }

    private fun buildInterface() {

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
        }

        val scroll = ScrollView(this)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        fun addText(text: String, size: Float = 16f): TextView {
            val view = TextView(this).apply {
                this.text = text
                textSize = size
                setPadding(0, 12, 0, 12)
            }
            content.addView(view)
            return view
        }

        fun addButton(text: String, action: () -> Unit) {
            val button = Button(this).apply {
                this.text = text
                setOnClickListener { action() }
            }

            content.addView(
                button,
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        addText("DESIGN TRACKER", 24f)
        addText("Pencarian dan Arsip Gambar")

        status = addText("Menyiapkan aplikasi...")
        projectInfo = addText("Proyek: belum dipilih")

        projectInput = EditText(this).apply {
            hint = "Nama proyek"
            setSingleLine(true)
        }
        content.addView(projectInput)

        addButton("MUAT DAFTAR PROYEK") {
            loadProjects()
        }

        addButton("BUAT PROYEK BARU") {
            createProject()
        }

        addText("GALERI GAMBAR", 20f)

        searchInput = EditText(this).apply {
            hint = "Cari berdasarkan nama file gambar"
            setSingleLine(true)
        }
        content.addView(searchInput)

        addButton("PINDAI GALERI HP") {
            checkGalleryPermission()
        }

        countInfo = addText("Belum ada gambar dipindai.")

        addButton("BERSIHKAN PENCARIAN") {
            searchInput.setText("")
            filterImages("")
        }

        imageList = ListView(this).apply {
            dividerHeight = 1
            isNestedScrollingEnabled = false
        }

        imageAdapter = GalleryAdapter()
        imageList.adapter = imageAdapter

        content.addView(
            imageList,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                600
            )
        )

        scroll.addView(content)

        root.addView(
            scroll,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        setContentView(root)

        searchInput.addTextChangedListener(
            object : TextWatcher {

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
                    scheduleSearch(s.toString())
                }

                override fun afterTextChanged(s: Editable?) {}
            }
        )
    }

    // Adapter mendaur ulang tampilan item.
    // Tidak membuat ribuan View sekaligus.

    private inner class GalleryAdapter : android.widget.BaseAdapter() {

        override fun getCount(): Int = filteredImages.size

        override fun getItem(position: Int): GalleryImage =
            filteredImages[position]

        override fun getItemId(position: Int): Long =
            position.toLong()

        override fun getView(
            position: Int,
            convertView: View?,
            parent: ViewGroup
        ): View {

            val row: LinearLayout
            val nameView: TextView
            val sizeView: TextView
            val uploadButton: Button

            if (convertView == null) {

                row = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(8, 12, 8, 12)
                }

                nameView = TextView(this@MainActivity).apply {
                    textSize = 15f
                }

                sizeView = TextView(this@MainActivity).apply {
                    textSize = 12f
                }

                uploadButton = Button(this@MainActivity)

                row.addView(nameView)
                row.addView(sizeView)
                row.addView(uploadButton)

                row.tag = arrayOf(nameView, sizeView, uploadButton)

            } else {

                row = convertView as LinearLayout

                val views = row.tag as Array<*>

                nameView = views[0] as TextView
                sizeView = views[1] as TextView
                uploadButton = views[2] as Button
            }

            val item = getItem(position)

            nameView.text = item.name
            sizeView.text = "Ukuran: ${formatSize(item.size)}"

            uploadButton.text = "ARSIPKAN GAMBAR INI"

            uploadButton.setOnClickListener {
                uploadImage(item)
            }

            return row
        }
    }

    private fun checkConfiguration() {

        if (baseUrl.isBlank() || apiKey.isBlank()) {
            status.text =
                "Konfigurasi Supabase kosong. Periksa GitHub Secrets."
            return
        }

        status.text = "Konfigurasi tersedia. Silakan muat proyek."
    }

    private fun checkGalleryPermission() {

        val permissions = when {

            Build.VERSION.SDK_INT >= 34 -> arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                "android.permission.READ_MEDIA_VISUAL_USER_SELECTED"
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
            scanGallery()
        } else {
            requestPermissions(permissions, 100)
        }
    }

    @Deprecated("Permission callback")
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
                scanGallery()
            } else {
                status.text = "Izin akses galeri belum diberikan."
            }
        }
    }

    // Pemindaian MediaStore berjalan di background.

    private fun scanGallery() {

        if (scanRunning) {
            status.text = "Pemindaian sedang berlangsung."
            return
        }

        scanRunning = true
        status.text = "Sedang memindai galeri..."

        executor.execute {

            try {

                val result = mutableListOf<GalleryImage>()

                val collection =
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI

                val projection = arrayOf(
                    MediaStore.Images.Media._ID,
                    MediaStore.Images.Media.DISPLAY_NAME,
                    MediaStore.Images.Media.SIZE,
                    MediaStore.Images.Media.MIME_TYPE
                )

                val sortOrder =
                    "${MediaStore.Images.Media.DATE_ADDED} DESC"

                val cursor: Cursor? = contentResolver.query(
                    collection,
                    projection,
                    null,
                    null,
                    sortOrder
                )

                cursor?.use {

                    val idColumn = it.getColumnIndexOrThrow(
                        MediaStore.Images.Media._ID
                    )

                    val nameColumn = it.getColumnIndexOrThrow(
                        MediaStore.Images.Media.DISPLAY_NAME
                    )

                    val sizeColumn = it.getColumnIndexOrThrow(
                        MediaStore.Images.Media.SIZE
                    )

                    val mimeColumn = it.getColumnIndexOrThrow(
                        MediaStore.Images.Media.MIME_TYPE
                    )

                    while (it.moveToNext()) {

                        val id = it.getLong(idColumn)

                        val name =
                            it.getString(nameColumn) ?: "Tanpa nama"

                        val size = it.getLong(sizeColumn)

                        val mime =
                            it.getString(mimeColumn) ?: "image/*"

                        val uri = Uri.withAppendedPath(
                            collection,
                            id.toString()
                        )

                        result.add(
                            GalleryImage(uri, name, size, mime)
                        )
                    }
                }

                runOnUiThread {

                    images.clear()
                    images.addAll(result)

                    scanRunning = false

                    filterImages(searchInput.text.toString())

                    status.text =
                        "Pemindaian selesai. ${images.size} gambar ditemukan."
                }

            } catch (e: Exception) {

                runOnUiThread {
                    scanRunning = false
                    status.text =
                        "Gagal memindai: ${e.message}"
                }
            }
        }
    }

    // Pencarian diberi jeda 300 ms.
    // Filter tidak dijalankan setiap ketukan.

    private fun scheduleSearch(keyword: String) {

        searchRunnable?.let {
            mainHandler.removeCallbacks(it)
        }

        val task = Runnable {
            filterImages(keyword)
        }

        searchRunnable = task

        mainHandler.postDelayed(task, 300)
    }

    private fun filterImages(keyword: String) {

        executor.execute {

            val result = if (keyword.isBlank()) {
                images.toList()
            } else {
                images.filter {
                    it.name.contains(keyword, ignoreCase = true)
                }
            }

            runOnUiThread {

                filteredImages = result
                imageAdapter.notifyDataSetChanged()

                countInfo.text =
                    "Ditemukan ${result.size} gambar dari ${images.size} gambar."
            }
        }
    }

    private fun formatSize(size: Long): String {

        val kb = size / 1024.0

        return if (kb >= 1024) {
            String.format("%.2f MB", kb / 1024)
        } else {
            String.format("%.2f KB", kb)
        }
    }

    private fun loadProjects() {

        if (!checkSupabase()) return

        status.text = "Memuat daftar proyek..."

        executor.execute {

            try {

                val response = request(
                    "GET",
                    "/rest/v1/projects?select=id,name"
                )

                val array = JSONArray(response)
                val result = mutableListOf<Project>()

                for (i in 0 until array.length()) {

                    val obj = array.getJSONObject(i)

                    result.add(
                        Project(
                            obj.getString("id"),
                            obj.getString("name")
                        )
                    )
                }

                runOnUiThread {

                    projects.clear()
                    projects.addAll(result)

                    if (selectedProject != null &&
                        projects.none {
                            it.id == selectedProject!!.id
                        }
                    ) {
                        selectedProject = null
                    }

                    if (projects.isNotEmpty()) {
                        showProjectChooser()
                    } else {
                        projectInfo.text = "Belum ada proyek."
                    }

                    status.text =
                        "${projects.size} proyek berhasil dimuat."
                }

            } catch (e: Exception) {

                runOnUiThread {
                    status.text =
                        "Gagal memuat proyek: ${e.message}"
                }
            }
        }
    }

    private fun showProjectChooser() {

        val names = projects.map { it.name }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Pilih proyek")
            .setItems(
                names,
                { _, which ->

                    selectedProject = projects[which]

                    projectInfo.text =
                        "Proyek: ${selectedProject!!.name}"
                }
            )
            .setNegativeButton("BATAL", null)
            .show()
    }

    private fun createProject() {

        if (!checkSupabase()) return

        val name = projectInput.text.toString().trim()

        if (name.isEmpty()) {
            projectInput.error = "Masukkan nama proyek"
            return
        }

        status.text = "Membuat proyek..."

        executor.execute {

            try {

                val body = JSONObject().put("name", name)

                val response = request(
                    "POST",
                    "/rest/v1/projects?select=id,name",
                    body.toString(),
                    "application/json",
                    "return=representation"
                )

                val array = JSONArray(response)

                if (array.length() == 0) {
                    throw IOException(
                        "Data proyek tidak dikembalikan."
                    )
                }

                val obj = array.getJSONObject(0)

                val project = Project(
                    obj.getString("id"),
                    obj.getString("name")
                )

                runOnUiThread {

                    selectedProject = project

                    projectInfo.text =
                        "Proyek: ${project.name}"

                    projectInput.setText("")

                    status.text = "Proyek berhasil dibuat."

                    loadProjects()
                }

            } catch (e: Exception) {

                runOnUiThread {
                    status.text =
                        "Gagal membuat proyek: ${e.message}"
                }
            }
        }
    }

    private fun uploadImage(item: GalleryImage) {

        if (!checkSupabase()) return

        val project = selectedProject

        if (project == null) {
            status.text =
                "Pilih atau buat proyek terlebih dahulu."
            return
        }

        status.text = "Mengunggah ${item.name}..."

        executor.execute {

            try {

                val extension = item.name.substringAfterLast(
                    ".",
                    "jpg"
                ).replace(Regex("[^a-zA-Z0-9]"), "")

                val safeName =
                    UUID.randomUUID().toString() + "." + extension

                val storagePath =
                    "${project.id}/$safeName"

                val connection = (
                    URL(
                        "$baseUrl/storage/v1/object/" +
                            "$bucket/$storagePath"
                    ).openConnection() as HttpURLConnection
                )

                try {

                    connection.requestMethod = "POST"
                    connection.connectTimeout = 30000
                    connection.readTimeout = 60000
                    connection.doOutput = true
                    connection.setChunkedStreamingMode(65536)

                    connection.setRequestProperty("apikey", apiKey)

                    connection.setRequestProperty(
                        "Authorization",
                        "Bearer $apiKey"
                    )

                    connection.setRequestProperty(
                        "Content-Type",
                        item.mime
                    )

                    connection.setRequestProperty(
                        "x-upsert",
                        "true"
                    )

                    contentResolver.openInputStream(item.uri).use { input ->

                        if (input == null) {
                            throw IOException(
                                "Gambar tidak dapat dibaca."
                            )
                        }

                        connection.outputStream.use { output ->
                            input.copyTo(output, 65536)
                        }
                    }

                    val code = connection.responseCode

                    if (code !in 200..299) {

                        val error = connection.errorStream
                            ?.bufferedReader()
                            ?.use { it.readText() }

                        throw IOException(
                            "Upload Storage gagal ($code): $error"
                        )
                    }

                } finally {
                    connection.disconnect()
                }

                val metadata = JSONObject()
                    .put("project_id", project.id)
                    .put("file_name", item.name)
                    .put("storage_path", storagePath)

                request(
                    "POST",
                    "/rest/v1/image_archives",
                    metadata.toString(),
                    "application/json",
                    "return=minimal"
                )

                runOnUiThread {
                    status.text =
                        "Berhasil mengarsipkan: ${item.name}"
                }

            } catch (e: Exception) {

                runOnUiThread {
                    status.text =
                        "Gagal mengarsipkan: ${e.message}"
                }
            }
        }
    }

    private fun checkSupabase(): Boolean {

        if (baseUrl.isBlank() || apiKey.isBlank()) {

            status.text =
                "SUPABASE_URL atau SUPABASE_ANON_KEY kosong."

            return false
        }

        return true
    }

    private fun request(
        method: String,
        path: String,
        body: String? = null,
        contentType: String = "application/json",
        prefer: String? = null
    ): String {

        val connection = (
            URL("$baseUrl$path").openConnection()
                as HttpURLConnection
        )

        try {

            connection.requestMethod = method
            connection.connectTimeout = 30000
            connection.readTimeout = 60000

            connection.setRequestProperty("apikey", apiKey)

            connection.setRequestProperty(
                "Authorization",
                "Bearer $apiKey"
            )

            connection.setRequestProperty(
                "Accept",
                "application/json"
            )

            if (body != null) {

                connection.doOutput = true

                connection.setRequestProperty(
                    "Content-Type",
                    contentType
                )

                if (prefer != null) {
                    connection.setRequestProperty(
                        "Prefer",
                        prefer
                    )
                }

                connection.outputStream.use {
                    it.write(body.toByteArray(Charsets.UTF_8))
                }
            }

            val code = connection.responseCode

            val response = if (code in 200..299) {

                connection.inputStream.bufferedReader()
                    .use { it.readText() }

            } else {

                connection.errorStream?.bufferedReader()
                    ?.use { it.readText() }
                    ?: "Tidak ada detail error"
            }

            if (code !in 200..299) {
                throw IOException("HTTP $code: $response")
            }

            return response

        } finally {
            connection.disconnect()
        }
    }

    override fun onDestroy() {

        searchRunnable?.let {
            mainHandler.removeCallbacks(it)
        }

        executor.shutdown()

        super.onDestroy()
    }
}
