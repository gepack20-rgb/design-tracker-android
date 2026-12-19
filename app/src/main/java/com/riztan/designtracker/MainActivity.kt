
package com.riztan.designtracker

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.text.Editable
import android.text.TextWatcher
import android.view.ViewGroup
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    private val baseUrl = BuildConfig.SUPABASE_URL.trimEnd('/')
    private val apiKey = BuildConfig.SUPABASE_ANON_KEY

    private var accessToken = ""
    private var userId = ""
    private var userEmail = ""

    private data class ImageItem(val name: String, val uri: Uri)
    private data class Project(val id: String, val name: String)

    private val images = mutableListOf<ImageItem>()
    private val filteredImages = mutableListOf<ImageItem>()
    private val projects = mutableListOf<Project>()

    private var selectedProject: Project? = null
    private var displayedCount = 0
    private val pageSize = 50

    private lateinit var mainLayout: LinearLayout
    private lateinit var imageList: LinearLayout
    private lateinit var resultText: TextView
    private lateinit var searchBox: EditText
    private lateinit var projectText: TextView
    private lateinit var loadMoreButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showLoginScreen()
    }

    private fun showLoginScreen() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 40, 32, 32)
        }

        layout.addView(label("DESIGN TRACKER", 24f))
        layout.addView(label("Masuk menggunakan akun website Design Tracker."))

        val email = EditText(this).apply {
            hint = "Email"
            inputType = 33
        }
        layout.addView(email, fullWidth())

        val password = EditText(this).apply {
            hint = "Password"
            inputType = 129
        }
        layout.addView(password, fullWidth())

        val loginButton = Button(this).apply {
            text = "MASUK"
        }
        layout.addView(loginButton, fullWidth())

        loginButton.setOnClickListener {
            val e = email.text.toString().trim()
            val p = password.text.toString()

            if (e.isEmpty() || p.isEmpty()) {
                toast("Email dan password harus diisi.")
                return@setOnClickListener
            }

            loginButton.isEnabled = false
            loginButton.text = "Menghubungkan..."

            Thread {
                try {
                    val body = JSONObject()
                        .put("email", e)
                        .put("password", p)

                    val response = request(
                        "POST",
                        "/auth/v1/token?grant_type=password",
                        body.toString(),
                        authenticated = false
                    )

                    val json = JSONObject(response)
                    accessToken = json.getString("access_token")
                    userId = json.getJSONObject("user").getString("id")
                    userEmail = e

                    runOnUiThread {
                        showMainScreen()
                        loadProjects()
                    }
                } catch (ex: Exception) {
                    runOnUiThread {
                        loginButton.isEnabled = true
                        loginButton.text = "MASUK"
                        toast("Login gagal: ${ex.message}")
                    }
                }
            }.start()
        }

        setContentView(layout)
    }

    private fun showMainScreen() {
        mainLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 20, 20, 20)
        }

        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        content.addView(label("DESIGN TRACKER", 23f))
        content.addView(label("Akun: $userEmail"))

        val addProjectButton = Button(this).apply {
            text = "BUAT PROYEK BARU"
        }
        content.addView(addProjectButton)

        projectText = label("Proyek: belum dipilih")
        content.addView(projectText)

        val chooseProjectButton = Button(this).apply {
            text = "PILIH PROYEK"
        }
        content.addView(chooseProjectButton)

        val refreshProjectsButton = Button(this).apply {
            text = "SEGARKAN DAFTAR PROYEK"
        }
        content.addView(refreshProjectsButton)

        content.addView(label("CARI GAMBAR DI GALERI", 18f))

        searchBox = EditText(this).apply {
            hint = "Masukkan nama file gambar..."
            singleLine = true
        }
        content.addView(searchBox, fullWidth())

        val refreshButton = Button(this).apply {
            text = "MUAT / SEGARKAN GALERI"
        }
        content.addView(refreshButton)

        resultText = label("Galeri belum dimuat.")
        content.addView(resultText)

        imageList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        content.addView(imageList)

        loadMoreButton = Button(this).apply {
            text = "MUAT 50 HASIL BERIKUTNYA"
            visibility = android.view.View.GONE
        }
        content.addView(loadMoreButton)

        val archiveButton = Button(this).apply {
            text = "LIHAT ARSIP CLOUD"
        }
        content.addView(archiveButton)

        val logoutButton = Button(this).apply {
            text = "KELUAR"
        }
        content.addView(logoutButton)

        addProjectButton.setOnClickListener { createProject() }
        chooseProjectButton.setOnClickListener { chooseProject() }
        refreshProjectsButton.setOnClickListener { loadProjects() }
        refreshButton.setOnClickListener { checkGalleryPermission() }
        loadMoreButton.setOnClickListener { showNextPage() }
        archiveButton.setOnClickListener { loadArchives() }

        logoutButton.setOnClickListener {
            accessToken = ""
            userId = ""
            projects.clear()
            selectedProject = null
            showLoginScreen()
        }

        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                filterImages(s.toString())
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        scroll.addView(content)
        mainLayout.addView(scroll)
        setContentView(mainLayout)

        checkGalleryPermission()
    }

    private fun checkGalleryPermission() {
        val permission = if (Build.VERSION.SDK_INT >= 33) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

        if (Build.VERSION.SDK_INT >= 23 &&
            checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(permission), 100)
        } else {
            loadGallery()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)

        if (requestCode == 100) {
            if (grantResults.isNotEmpty() &&
                grantResults[0] == PackageManager.PERMISSION_GRANTED
            ) {
                loadGallery()
            } else {
                toast("Izin akses galeri diperlukan.")
            }
        }
    }

    private fun loadGallery() {
        resultText.text = "Sedang membaca galeri..."
        Thread {
            val found = mutableListOf<ImageItem>()

            try {
                val projection = arrayOf(
                    MediaStore.Images.Media.DISPLAY_NAME,
                    MediaStore.Images.Media._ID
                )

                val sortOrder =
                    "${MediaStore.Images.Media.DATE_ADDED} DESC"

                val cursor: Cursor? = contentResolver.query(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    null,
                    null,
                    sortOrder
                )

                cursor?.use {
                    val nameColumn = it.getColumnIndexOrThrow(
                        MediaStore.Images.Media.DISPLAY_NAME
                    )
                    val idColumn = it.getColumnIndexOrThrow(
                        MediaStore.Images.Media._ID
                    )

                    while (it.moveToNext()) {
                        val name = it.getString(nameColumn) ?: continue
                        val id = it.getLong(idColumn)

                        val uri = Uri.withAppendedPath(
                            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                            id.toString()
                        )

                        found.add(ImageItem(name, uri))
                    }
                }
            } catch (ex: Exception) {
                runOnUiThread {
                    resultText.text = "Gagal membaca galeri: ${ex.message}"
                }
                return@Thread
            }

            runOnUiThread {
                images.clear()
                images.addAll(found)
                filterImages(searchBox.text.toString())
                resultText.text = "Galeri ditemukan: ${images.size} gambar."
            }
        }.start()
    }

    private fun filterImages(query: String) {
        val keyword = query.trim().lowercase(Locale.getDefault())

        filteredImages.clear()
        filteredImages.addAll(
            images.filter {
                it.name.lowercase(Locale.getDefault()).contains(keyword)
            }
        )

        displayedCount = 0
        imageList.removeAllViews()
        showNextPage()
    }

    private fun showNextPage() {
        val end = minOf(displayedCount + pageSize, filteredImages.size)

        for (i in displayedCount until end) {
            val item = filteredImages[i]

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(8, 12, 8, 12)
            }

            row.addView(label(item.name))

            val openButton = Button(this).apply {
                text = "BUKA GAMBAR"
            }
            row.addView(openButton)

            openButton.setOnClickListener {
                try {
                    val intent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(item.uri, "image/*")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    startActivity(intent)
                } catch (ex: Exception) {
                    toast("Tidak bisa membuka gambar.")
                }
            }

            val uploadButton = Button(this).apply {
                text = "ARSIPKAN KE PROYEK"
            }
            row.addView(uploadButton)

            uploadButton.setOnClickListener {
                val project = selectedProject
                if (project == null) {
                    toast("Pilih proyek terlebih dahulu.")
                } else {
                    uploadImage(item, project)
                }
            }

            imageList.addView(row)
            imageList.addView(
                android.view.View(this).apply {
                    setBackgroundColor(0xFFDDDDDD.toInt())
                },
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    1
                )
            )
        }

        displayedCount = end

        resultText.text =
            "Ditemukan ${filteredImages.size} gambar. Ditampilkan $displayedCount."

        loadMoreButton.visibility =
            if (displayedCount < filteredImages.size) {
                android.view.View.VISIBLE
            } else {
                android.view.View.GONE
            }
    }

    private fun loadProjects() {
        Thread {
            try {
                val response = request(
                    "GET",
                    "/rest/v1/projects?select=id,name,status,created_at&order=created_at.desc"
                )

                val array = JSONArray(response)
                val result = mutableListOf<Project>()

                for (i in 0 until array.length()) {
                    val item = array.getJSONObject(i)
                    result.add(
                        Project(
                            item.getString("id"),
                            item.getString("name")
                        )
                    )
                }

                runOnUiThread {
                    projects.clear()
                    projects.addAll(result)

                    if (selectedProject != null &&
                        projects.none { it.id == selectedProject!!.id }
                    ) {
                        selectedProject = null
                    }

                    projectText.text =
                        "Proyek: ${selectedProject?.name ?: "belum dipilih"}"

                    toast("Daftar proyek diperbarui: ${projects.size}")
                }
            } catch (ex: Exception) {
                runOnUiThread {
                    toast("Gagal memuat proyek: ${ex.message}")
                }
            }
        }.start()
    }

    private fun createProject() {
        val input = EditText(this).apply {
            hint = "Nama proyek"
        }

        AlertDialog.Builder(this)
            .setTitle("Buat proyek baru")
            .setView(input)
            .setPositiveButton("BUAT") { _, _ ->
                val name = input.text.toString().trim()

                if (name.isEmpty()) {
                    toast("Nama proyek harus diisi.")
                    return@setPositiveButton
                }

                Thread {
                    try {
                        val body = JSONObject()
                            .put("user_id", userId)
                            .put("name", name)

                        request(
                            "POST",
                            "/rest/v1/projects",
                            body.toString(),
                            extraHeaders = mapOf(
                                "Prefer" to "return=representation"
                            )
                        )

                        runOnUiThread {
                            toast("Proyek berhasil dibuat.")
                            loadProjects()
                        }
                    } catch (ex: Exception) {
                        runOnUiThread {
                            toast("Gagal membuat proyek: ${ex.message}")
                        }
                    }
                }.start()
            }
            .setNegativeButton("BATAL", null)
            .show()
    }

    private fun chooseProject() {
        if (projects.isEmpty()) {
            toast("Belum ada proyek. Buat proyek terlebih dahulu.")
            return
        }

        val names = projects.map { it.name }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Pilih proyek")
            .setItems(names) { _, which ->
                selectedProject = projects[which]
                projectText.text = "Proyek: ${selectedProject!!.name}"
            }
            .show()
    }

    private fun uploadImage(item: ImageItem, project: Project) {
        AlertDialog.Builder(this)
            .setTitle("Arsipkan gambar?")
            .setMessage("Gambar ${item.name} akan diunggah ke proyek ${project.name}.")
            .setPositiveButton("UNGGAH") { _, _ ->
                Thread {
                    try {
                        val input = contentResolver.openInputStream(item.uri)
                            ?: throw Exception("Gambar tidak bisa dibaca.")

                        val bytes = input.use { it.readBytes() }

                        val safeName = item.name
                            .replace(Regex("[^A-Za-z0-9._() -]"), "_")
                            .replace(" ", "_")
                            .takeLast(120)

                        val timestamp = System.currentTimeMillis()
                        val storagePath =
                            "$userId/${project.id}/$timestamp-$safeName"

                        val encodedPath = storagePath
                            .split("/")
                            .joinToString("/") {
                                URLEncoder.encode(it, "UTF-8")
                            }

                        requestBytes(
                            "/storage/v1/object/design-archives/$encodedPath",
                            bytes,
                            "image/*"
                        )

                        val archive = JSONObject()
                            .put("user_id", userId)
                            .put("project_id", project.id)
                            .put("file_name", item.name)
                            .put("storage_path", storagePath)

                        request(
                            "POST",
                            "/rest/v1/image_archives",
                            archive.toString(),
                            extraHeaders = mapOf(
                                "Prefer" to "return=minimal"
                            )
                        )

                        runOnUiThread {
                            toast("Gambar berhasil diarsipkan.")
                        }
                    } catch (ex: Exception) {
                        runOnUiThread {
                            toast("Upload gagal: ${ex.message}")
                        }
                    }
                }.start()
            }
            .setNegativeButton("BATAL", null)
            .show()
    }

    private fun loadArchives() {
        Thread {
            try {
                val response = request(
                    "GET",
                    "/rest/v1/image_archives?select=id,project_id,file_name,storage_path,created_at&order=created_at.desc"
                )

                val array = JSONArray(response)
                val names = ArrayList<String>()
                val paths = ArrayList<String>()

                for (i in 0 until array.length()) {
                    val item = array.getJSONObject(i)
                    names.add(item.getString("file_name"))
                    paths.add(item.getString("storage_path"))
                }

                runOnUiThread {
                    if (names.isEmpty()) {
                        toast("Belum ada arsip.")
                        return@runOnUiThread
                    }

                    AlertDialog.Builder(this)
                        .setTitle("Arsip Cloud")
                        .setItems(names.toTypedArray()) { _, which ->
                            openArchive(paths[which])
                        }
                        .setNegativeButton("TUTUP", null)
                        .show()
                }
            } catch (ex: Exception) {
                runOnUiThread {
                    toast("Gagal memuat arsip: ${ex.message}")
                }
            }
        }.start()
    }

    private fun openArchive(storagePath: String) {
        Thread {
            try {
                val encodedPath = storagePath
                    .split("/")
                    .joinToString("/") {
                        URLEncoder.encode(it, "UTF-8")
                    }

                val body = JSONObject().put("expiresIn", 3600)

                val response = request(
                    "POST",
                    "/storage/v1/object/sign/design-archives/$encodedPath",
                    body.toString()
                )

                val signed = JSONObject(response).getString("signedURL")
                val fullUrl =
                    if (signed.startsWith("http")) signed else "$baseUrl$signed"

                runOnUiThread {
                    try {
                        startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(fullUrl))
                        )
                    } catch (ex: Exception) {
                        toast("Tidak bisa membuka arsip.")
                    }
                }
            } catch (ex: Exception) {
                runOnUiThread {
                    toast("Gagal membuka arsip: ${ex.message}")
                }
            }
        }.start()
    }

    private fun request(
        method: String,
        path: String,
        body: String? = null,
        authenticated: Boolean = true,
        extraHeaders: Map<String, String> = emptyMap()
    ): String {
        val connection =
            (URL("$baseUrl$path").openConnection() as HttpURLConnection)

        try {
            connection.requestMethod = method
            connection.connectTimeout = 20000
            connection.readTimeout = 30000
            connection.setRequestProperty("apikey", apiKey)
            connection.setRequestProperty("Content-Type", "application/json")

            if (authenticated) {
                connection.setRequestProperty(
                    "Authorization",
                    "Bearer $accessToken"
                )
            }

            extraHeaders.forEach { (key, value) ->
                connection.setRequestProperty(key, value)
            }

            if (body != null) {
                connection.doOutput = true
                connection.outputStream.use {
                    it.write(body.toByteArray(Charsets.UTF_8))
                }
            }

            val status = connection.responseCode
            val stream =
                if (status in 200..299) connection.inputStream
                else connection.errorStream

            val response = stream?.bufferedReader()?.use { it.readText() } ?: ""

            if (status !in 200..299) {
                throw Exception("HTTP $status: $response")
            }

            return response
        } finally {
            connection.disconnect()
        }
    }

    private fun requestBytes(
        path: String,
        bytes: ByteArray,
        contentType: String
    ) {
        val connection =
            (URL("$baseUrl$path").openConnection() as HttpURLConnection)

        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 30000
            connection.readTimeout = 60000
            connection.doOutput = true
            connection.setRequestProperty("apikey", apiKey)
            connection.setRequestProperty(
                "Authorization",
                "Bearer $accessToken"
            )
            connection.setRequestProperty("Content-Type", contentType)
            connection.setRequestProperty("x-upsert", "false")
            connection.setFixedLengthStreamingMode(bytes.size)

            connection.outputStream.use {
                it.write(bytes)
            }

            val status = connection.responseCode
            val stream =
                if (status in 200..299) connection.inputStream
                else connection.errorStream

            val response = stream?.bufferedReader()?.use { it.readText() } ?: ""

            if (status !in 200..299) {
                throw Exception("HTTP $status: $response")
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun label(
        text: String,
        size: Float = 15f
    ): TextView {
        return TextView(this).apply {
            this.text = text
            textSize = size
            setPadding(4, 10, 4, 10)
        }
    }

    private fun fullWidth(): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }
}
