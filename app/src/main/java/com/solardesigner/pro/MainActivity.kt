package com.solardesigner.pro

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.Uri
import android.content.ContentValues
import android.os.Environment
import android.os.Build
import android.os.Bundle
import android.print.PrintAttributes
import android.print.PrintManager
import android.provider.MediaStore
import android.util.Base64
import android.util.Log
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private var printWebView: WebView? = null
    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var cameraPhotoUri: Uri? = null
    private var pendingChooserParams: WebChromeClient.FileChooserParams? = null

    private var pendingSaveBytes: ByteArray? = null
    private var pendingSaveFileName: String = "solar-project.json"
    private var pendingSaveMimeType: String = "application/json"

    private var sensorManager: SensorManager? = null
    private var compassActive: Boolean = false
    private var lastCompassNotifyMs: Long = 0L
    private val accelValues = FloatArray(3)
    private val magValues = FloatArray(3)
    private var hasAccel = false
    private var hasMag = false

    private val compassSensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (!compassActive) return
            var azimuthDeg: Double? = null
            when (event.sensor.type) {
                Sensor.TYPE_ROTATION_VECTOR -> {
                    val rotMat = FloatArray(9)
                    SensorManager.getRotationMatrixFromVector(rotMat, event.values)
                    val remapped = FloatArray(9)
                    SensorManager.remapCoordinateSystem(
                        rotMat,
                        SensorManager.AXIS_X,
                        SensorManager.AXIS_Y,
                        remapped
                    )
                    val orient = FloatArray(3)
                    SensorManager.getOrientation(remapped, orient)
                    val deg = Math.toDegrees(orient[0].toDouble())
                    azimuthDeg = ((deg % 360.0) + 360.0) % 360.0
                }
                Sensor.TYPE_ACCELEROMETER -> {
                    System.arraycopy(event.values, 0, accelValues, 0, 3)
                    hasAccel = true
                    azimuthDeg = computeAccelMagAzimuth()
                }
                Sensor.TYPE_MAGNETIC_FIELD -> {
                    System.arraycopy(event.values, 0, magValues, 0, 3)
                    hasMag = true
                    azimuthDeg = computeAccelMagAzimuth()
                }
            }
            if (azimuthDeg != null) {
                val now = System.currentTimeMillis()
                if (now - lastCompassNotifyMs >= 80L) {
                    lastCompassNotifyMs = now
                    val rounded = Math.round(azimuthDeg).toInt() % 360
                    runOnUiThread {
                        if (::webView.isInitialized) {
                            webView.evaluateJavascript(
                                "window.__onNativeCompassHeading && window.__onNativeCompassHeading($rounded);",
                                null
                            )
                        }
                    }
                }
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    private fun computeAccelMagAzimuth(): Double? {
        if (!hasAccel || !hasMag) return null
        val rotMat = FloatArray(9)
        val incMat = FloatArray(9)
        if (!SensorManager.getRotationMatrix(rotMat, incMat, accelValues, magValues)) return null
        val remapped = FloatArray(9)
        SensorManager.remapCoordinateSystem(
            rotMat,
            SensorManager.AXIS_X,
            SensorManager.AXIS_Y,
            remapped
        )
        val orient = FloatArray(3)
        SensorManager.getOrientation(remapped, orient)
        val deg = Math.toDegrees(orient[0].toDouble())
        return ((deg % 360.0) + 360.0) % 360.0
    }

    private fun startCompassSensorsInternal() {
        val sm = sensorManager ?: (getSystemService(SENSOR_SERVICE) as? SensorManager).also { sensorManager = it } ?: return
        compassActive = true
        val rotSensor = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        if (rotSensor != null) {
            sm.registerListener(compassSensorListener, rotSensor, SensorManager.SENSOR_DELAY_UI)
        } else {
            val acc = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            val mag = sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
            if (acc != null) sm.registerListener(compassSensorListener, acc, SensorManager.SENSOR_DELAY_UI)
            if (mag != null) sm.registerListener(compassSensorListener, mag, SensorManager.SENSOR_DELAY_UI)
        }
    }

    private fun stopCompassSensorsInternal() {
        compassActive = false
        try {
            sensorManager?.unregisterListener(compassSensorListener)
        } catch (_: Exception) {}
    }

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val cb = filePathCallback
        filePathCallback = null
        if (cb == null) return@registerForActivityResult

        if (result.resultCode == Activity.RESULT_OK) {
            val data = result.data
            val clipData = data?.clipData
            val singleUri = data?.data

            val results: Array<Uri>? = when {
                clipData != null && clipData.itemCount > 0 -> {
                    Array(clipData.itemCount) { idx -> clipData.getItemAt(idx).uri }
                }
                singleUri != null -> arrayOf(singleUri)
                cameraPhotoUri != null -> arrayOf(cameraPhotoUri!!)
                else -> null
            }
            cb.onReceiveValue(results)
        } else {
            cb.onReceiveValue(null)
        }
        cameraPhotoUri = null
    }

    private var pendingGeoOrigin: String? = null
    private var pendingGeoCallback: GeolocationPermissions.Callback? = null
    private var pendingJsLocationRequest: Boolean = false

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        val granted = (perms[Manifest.permission.ACCESS_FINE_LOCATION] == true) ||
            (perms[Manifest.permission.ACCESS_COARSE_LOCATION] == true)
        val geoCb = pendingGeoCallback
        val geoOrigin = pendingGeoOrigin
        pendingGeoCallback = null
        pendingGeoOrigin = null
        if (geoCb != null && geoOrigin != null) {
            geoCb.invoke(geoOrigin, granted, false)
        }
        if (pendingJsLocationRequest) {
            pendingJsLocationRequest = false
            if (granted) {
                fetchNativeLocationAndNotifyWebView()
            } else {
                webView.evaluateJavascript("window.__onNativeLocationError && window.__onNativeLocationError('Дозвіл на геолокацію відхилено');", null)
            }
        }
        if (!granted) {
            Toast.makeText(this, "Потрібен дозвіл на геолокацію", Toast.LENGTH_SHORT).show()
        }
    }

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val params = pendingChooserParams
        pendingChooserParams = null
        if (granted && params != null) {
            launchFileOrCameraChooser(params)
        } else {
            Toast.makeText(this, "Потрібен дозвіл на камеру", Toast.LENGTH_SHORT).show()
            filePathCallback?.onReceiveValue(null)
            filePathCallback = null
        }
    }

    private val createDocumentLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val tempFile = File(cacheDir, "pending_export.tmp")
        val memBytes = pendingSaveBytes
        val targetName = pendingSaveFileName
        val targetMime = pendingSaveMimeType
        pendingSaveBytes = null

        if (result.resultCode != Activity.RESULT_OK) {
            if (tempFile.exists()) tempFile.delete()
            return@registerForActivityResult
        }

        val uri = result.data?.data
        if (uri == null) {
            if (tempFile.exists()) tempFile.delete()
            Toast.makeText(this, "Не вибрано шлях збереження", Toast.LENGTH_SHORT).show()
            return@registerForActivityResult
        }

        try {
            val sourceBytes: ByteArray? = when {
                tempFile.exists() && tempFile.length() > 0L -> tempFile.readBytes()
                memBytes != null && memBytes.isNotEmpty() -> memBytes
                else -> null
            }

            if (sourceBytes == null || sourceBytes.isEmpty()) {
                Toast.makeText(
                    this,
                    "Помилка: дані для збереження порожні (0 Б)",
                    Toast.LENGTH_LONG
                ).show()
                return@registerForActivityResult
            }

            var wrotePrimary = false
            var primaryError: String? = null

            try {
                val pfd = contentResolver.openFileDescriptor(uri, "rwt")
                    ?: contentResolver.openFileDescriptor(uri, "wt")
                    ?: contentResolver.openFileDescriptor(uri, "w")
                if (pfd != null) {
                    pfd.use { descriptor ->
                        java.io.FileOutputStream(descriptor.fileDescriptor).use { fos ->
                            fos.write(sourceBytes)
                            fos.flush()
                            fos.fd.sync()
                        }
                    }
                    wrotePrimary = true
                } else {
                    val outStream = contentResolver.openOutputStream(uri, "wt")
                        ?: contentResolver.openOutputStream(uri)
                    if (outStream != null) {
                        outStream.use { raw ->
                            raw.write(sourceBytes)
                            raw.flush()
                        }
                        wrotePrimary = true
                    } else {
                        primaryError = "Не вдалося відкрити дескриптор/потік для URI"
                    }
                }
            } catch (e: Exception) {
                primaryError = e.message
                Log.w("SolarDesignerPRO", "Primary URI write failed", e)
            }

            saveInternalProjectCopy(targetName, sourceBytes)
            val fallbackUri = writeToDownloadsFallback(targetName, targetMime, sourceBytes)
            if (wrotePrimary) {
                Toast.makeText(this, "Збережено: $targetName (${sourceBytes.size} Б)", Toast.LENGTH_SHORT).show()
            } else if (fallbackUri != null) {
                Toast.makeText(
                    this,
                    "Збережено у Завантаження ($targetName, ${sourceBytes.size} Б)",
                    Toast.LENGTH_LONG
                ).show()
            } else {
                Toast.makeText(
                    this,
                    "Помилка запису (${sourceBytes.size} Б): ${primaryError ?: "невідома помилка"}",
                    Toast.LENGTH_LONG
                ).show()
            }
        } catch (e: Exception) {
            Log.e("SolarDesignerPRO", "Error writing document URI: $uri", e)
            Toast.makeText(this, "Помилка запису: ${e.message}", Toast.LENGTH_LONG).show()
        } finally {
            if (tempFile.exists()) tempFile.delete()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        webView = findViewById(R.id.webView)
        webView.settings.apply {
            databaseEnabled = true
            allowUniversalAccessFromFileURLs = true
            allowFileAccessFromFileURLs = true
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = true
            allowContentAccess = true
            setGeolocationEnabled(true)
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            useWideViewPort = true
            loadWithOverviewMode = true
        }
        webView.addJavascriptInterface(PrintBridge(this, webView), "AndroidPrint")
        webView.addJavascriptInterface(AndroidBridge(), "AndroidBridge")
        webView.webViewClient = WebViewClient()

        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                view: WebView?,
                callback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                filePathCallback?.onReceiveValue(null)
                filePathCallback = callback
                if (callback == null || fileChooserParams == null) return false

                if (fileChooserParams.isCaptureEnabled) {
                    val hasCam = ContextCompat.checkSelfPermission(
                        this@MainActivity,
                        Manifest.permission.CAMERA
                    ) == PackageManager.PERMISSION_GRANTED
                    if (!hasCam) {
                        pendingChooserParams = fileChooserParams
                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        return true
                    }
                }
                return launchFileOrCameraChooser(fileChooserParams)
            }

            override fun onGeolocationPermissionsShowPrompt(
                origin: String?,
                callback: GeolocationPermissions.Callback?
            ) {
                val hasFine = ContextCompat.checkSelfPermission(
                    this@MainActivity,
                    Manifest.permission.ACCESS_FINE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
                val hasCoarse = ContextCompat.checkSelfPermission(
                    this@MainActivity,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
                if (hasFine || hasCoarse) {
                    callback?.invoke(origin, true, false)
                } else {
                    pendingGeoOrigin = origin
                    pendingGeoCallback = callback
                    locationPermissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        )
                    )
                }
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) {
                    webView.goBack()
                } else {
                    finish()
                }
            }
        })

        webView.loadUrl("file:///android_asset/solar_designer_pro.html")
    }

    private fun launchFileOrCameraChooser(params: WebChromeClient.FileChooserParams): Boolean {
        return try {
            if (params.isCaptureEnabled) {
                val photoFile = createTempCameraFile()
                val uri = FileProvider.getUriForFile(
                    this,
                    "${packageName}.fileprovider",
                    photoFile
                )
                cameraPhotoUri = uri
                val captureIntent = Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
                    putExtra(MediaStore.EXTRA_OUTPUT, uri)
                    addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                fileChooserLauncher.launch(captureIntent)
                true
            } else {
                val acceptTypes = params.acceptTypes
                    .filter { it.isNotBlank() }
                    .toTypedArray()
                // ACTION_OPEN_DOCUMENT gives WebView a stable, readable content:// URI.
                // ACTION_GET_CONTENT can return temporary provider URIs that some Android
                // document providers do not let WebView's FileReader reopen reliably.
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = if (acceptTypes.size == 1 && acceptTypes[0] != "*/*") {
                        acceptTypes[0]
                    } else {
                        "*/*"
                    }
                    if (acceptTypes.isNotEmpty() && acceptTypes.none { it == "*/*" }) {
                        putExtra(Intent.EXTRA_MIME_TYPES, acceptTypes)
                    }
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                }
                fileChooserLauncher.launch(Intent.createChooser(intent, "Оберіть файл"))
                true
            }
        } catch (_: Exception) {
            filePathCallback?.onReceiveValue(null)
            filePathCallback = null
            false
        }
    }

    private fun createTempCameraFile(): File {
        val dir = File(cacheDir, "camera").apply { if (!exists()) mkdirs() }
        return File.createTempFile("solar_photo_", ".jpg", dir)
    }

    inner class AndroidBridge {
        @JavascriptInterface
        fun saveTextFile(content: String, fileName: String, mimeType: String) {
            runOnUiThread {
                try {
                    val bytes = content.toByteArray(Charsets.UTF_8)
                    val tempFile = File(cacheDir, "pending_export.tmp")
                    tempFile.outputStream().buffered().use { out ->
                        out.write(bytes)
                        out.flush()
                    }
                    Log.d("SolarDesignerPRO", "Prepared text export: ${tempFile.length()} bytes -> $fileName")
                    if (tempFile.length() <= 0L || bytes.isEmpty()) {
                        Toast.makeText(this@MainActivity, "Помилка: сформовано 0 байт", Toast.LENGTH_SHORT).show()
                        return@runOnUiThread
                    }
                    pendingSaveBytes = bytes
                    pendingSaveFileName = fileName
                    pendingSaveMimeType = mimeType
                    launchCreateDocument(fileName, "application/octet-stream")
                } catch (e: Exception) {
                    Log.e("SolarDesignerPRO", "saveTextFile error", e)
                    Toast.makeText(this@MainActivity, "Помилка підготовки файлу: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }

        @JavascriptInterface
        fun saveBase64File(base64Data: String, fileName: String, mimeType: String) {
            runOnUiThread {
                try {
                    val pureBase64 = base64Data.substringAfter(",", base64Data)
                    val decoded = Base64.decode(pureBase64, Base64.DEFAULT)
                    val tempFile = File(cacheDir, "pending_export.tmp")
                    tempFile.outputStream().buffered().use { out ->
                        out.write(decoded)
                        out.flush()
                    }
                    Log.d("SolarDesignerPRO", "Prepared base64 export: ${tempFile.length()} bytes -> $fileName")
                    if (tempFile.length() <= 0L) {
                        Toast.makeText(this@MainActivity, "Помилка: сформовано 0 байт", Toast.LENGTH_SHORT).show()
                        return@runOnUiThread
                    }
                    pendingSaveBytes = null
                    pendingSaveFileName = fileName
                    pendingSaveMimeType = mimeType
                    launchCreateDocument(fileName, mimeType.ifBlank { "application/octet-stream" })
                } catch (e: Exception) {
                    Log.e("SolarDesignerPRO", "saveBase64File error", e)
                    Toast.makeText(this@MainActivity, "Помилка декодування файлу: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }

        @JavascriptInterface
        fun printPage() {
            runOnUiThread {
                val printManager = getSystemService(PRINT_SERVICE) as PrintManager
                val adapter = webView.createPrintDocumentAdapter("SolarDesignerPRO")
                printManager.print("SolarDesignerPRO", adapter, null)
            }
        }

        @JavascriptInterface
        fun printCurrentView() {
            printPage()
        }

        @JavascriptInterface
        fun printHtml(htmlContent: String, jobTitle: String = "Report") {
            printHtmlReport(htmlContent, jobTitle)
        }

        @JavascriptInterface
        fun printHtmlReport(htmlContent: String, jobTitle: String) {
            runOnUiThread {
                val hiddenWebView = WebView(this@MainActivity)
                hiddenWebView.settings.javaScriptEnabled = false
                hiddenWebView.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) {
                        val printManager = getSystemService(PRINT_SERVICE) as PrintManager
                        val title = jobTitle.ifBlank { "Report" }
                        val adapter = hiddenWebView.createPrintDocumentAdapter(title)
                        val attrs = PrintAttributes.Builder()
                            .setMediaSize(PrintAttributes.MediaSize.ISO_A4)
                            .build()
                        printManager.print(title, adapter, attrs)
                        printWebView = hiddenWebView
                    }
                }
                hiddenWebView.loadDataWithBaseURL(null, htmlContent, "text/html", "UTF-8", null)
            }
        }

        @JavascriptInterface
        fun getSavedProjectNames(): String {
            return try {
                val dir = File(filesDir, "saved_projects")
                if (!dir.exists() || !dir.isDirectory) return "[]"
                val names = dir.listFiles()
                    ?.filter { it.isFile && it.length() > 0L }
                    ?.sortedByDescending { it.lastModified() }
                    ?.map { it.name }
                    ?: emptyList()
                org.json.JSONArray(names).toString()
            } catch (_: Exception) {
                "[]"
            }
        }

        @JavascriptInterface
        fun readSavedProjectContent(fileName: String): String {
            return try {
                val dir = File(filesDir, "saved_projects")
                if (!dir.exists()) return ""
                val exact = File(dir, fileName)
                if (exact.exists() && exact.length() > 0L) {
                    return exact.readText(Charsets.UTF_8)
                }
                val cleaned = fileName.replace(Regex(""" \(\d+\)(?=\.[^.]+$)"""), "")
                val cleanedFile = File(dir, cleaned)
                if (cleanedFile.exists() && cleanedFile.length() > 0L) {
                    return cleanedFile.readText(Charsets.UTF_8)
                }
                val latest = dir.listFiles()
                    ?.filter { it.isFile && it.length() > 0L }
                    ?.maxByOrNull { it.lastModified() }
                latest?.readText(Charsets.UTF_8) ?: ""
            } catch (_: Exception) {
                ""
            }
        }

        @JavascriptInterface
        fun requestNativeLocation() {
            runOnUiThread {
                val hasFine = ContextCompat.checkSelfPermission(
                    this@MainActivity,
                    Manifest.permission.ACCESS_FINE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
                val hasCoarse = ContextCompat.checkSelfPermission(
                    this@MainActivity,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
                if (hasFine || hasCoarse) {
                    fetchNativeLocationAndNotifyWebView()
                } else {
                    pendingJsLocationRequest = true
                    locationPermissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        )
                    )
                }
            }
        }

        @JavascriptInterface
        fun startCompassSensors() {
            runOnUiThread { startCompassSensorsInternal() }
        }

        @JavascriptInterface
        fun stopCompassSensors() {
            runOnUiThread { stopCompassSensorsInternal() }
        }

        @JavascriptInterface
        fun lookupAddressNative(query: String) {
            Thread {
                val resJson = geocodeAddressWithFallback(query)
                runOnUiThread {
                    val b64 = Base64.encodeToString(resJson.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
                    webView.evaluateJavascript(
                        "window.__onNativeGeocodeResult && window.__onNativeGeocodeResult('$b64');",
                        null
                    )
                }
            }.start()
        }
    
        @JavascriptInterface
        fun checkGitHubReleaseUpdate(repoSlug: String, currentVersionCode: Int, showIfUpToDate: Boolean) {
            checkGitHubReleasesInternal(repoSlug, currentVersionCode, showIfUpToDate)
        }
    }


    @SuppressLint("MissingPermission")
    private fun fetchNativeLocationAndNotifyWebView() {
        try {
            val lm = getSystemService(LOCATION_SERVICE) as android.location.LocationManager
            val providers = listOf(
                android.location.LocationManager.GPS_PROVIDER,
                android.location.LocationManager.NETWORK_PROVIDER,
                android.location.LocationManager.PASSIVE_PROVIDER
            )
            var bestLoc: android.location.Location? = null
            for (p in providers) {
                try {
                    val loc = lm.getLastKnownLocation(p)
                    if (loc != null && (bestLoc == null || loc.time > bestLoc.time)) {
                        bestLoc = loc
                    }
                } catch (_: Exception) {}
            }

            if (bestLoc != null) {
                sendLocationToWebView(bestLoc.latitude, bestLoc.longitude)
            }

            // Also request a fresh single update if any provider is enabled
            val activeProvider = when {
                lm.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER) -> android.location.LocationManager.GPS_PROVIDER
                lm.isProviderEnabled(android.location.LocationManager.NETWORK_PROVIDER) -> android.location.LocationManager.NETWORK_PROVIDER
                else -> null
            }

            if (activeProvider != null) {
                val listener = object : android.location.LocationListener {
                    override fun onLocationChanged(location: android.location.Location) {
                        try { lm.removeUpdates(this) } catch (_: Exception) {}
                        sendLocationToWebView(location.latitude, location.longitude)
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
                    override fun onProviderEnabled(provider: String) {}
                    override fun onProviderDisabled(provider: String) {}
                }
                lm.requestLocationUpdates(activeProvider, 0L, 0f, listener, mainLooper)
                webView.postDelayed({
                    try { lm.removeUpdates(listener) } catch (_: Exception) {}
                    if (bestLoc == null) {
                        webView.evaluateJavascript(
                            "window.__onNativeLocationError && window.__onNativeLocationError('Таймаут GPS. Перевірте, чи увімкнена геолокація на телефоні.');",
                            null
                        )
                    }
                }, 10000L)
            } else if (bestLoc == null) {
                webView.evaluateJavascript(
                    "window.__onNativeLocationError && window.__onNativeLocationError('Геолокація (GPS) вимкнена у налаштуваннях телефону.');",
                    null
                )
            }
        } catch (e: Exception) {
            val msg = (e.message ?: "Помилка GPS").replace("'", "\'")
            webView.evaluateJavascript(
                "window.__onNativeLocationError && window.__onNativeLocationError('$msg');",
                null
            )
        }
    }

    private fun sendLocationToWebView(lat: Double, lon: Double) {
        Thread {
            val label = reverseGeocodeLabel(lat, lon)
            val json = org.json.JSONObject().apply {
                put("ok", true)
                put("lat", lat)
                put("lon", lon)
                put("label", label)
            }.toString()
            val b64 = Base64.encodeToString(json.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
            runOnUiThread {
                webView.evaluateJavascript(
                    "window.__onNativeLocationSuccess && window.__onNativeLocationSuccess('$b64');",
                    null
                )
            }
        }.start()
    }

    private fun reverseGeocodeLabel(lat: Double, lon: Double): String {
        try {
            if (android.location.Geocoder.isPresent()) {
                val geocoder = android.location.Geocoder(this, java.util.Locale.getDefault())
                @Suppress("DEPRECATION")
                val list = geocoder.getFromLocation(lat, lon, 1)
                if (!list.isNullOrEmpty()) {
                    val addr = list[0]
                    val line = addr.getAddressLine(0)
                    if (!line.isNullOrBlank()) return line
                    val parts = listOfNotNull(addr.thoroughfare, addr.subThoroughfare, addr.locality)
                    if (parts.isNotEmpty()) return parts.joinToString(" ")
                }
            }
        } catch (_: Exception) {}
        return ""
    }

    private fun geocodeAddressWithFallback(query: String): String {
        val clean = query.trim()
        if (clean.isEmpty()) {
            return org.json.JSONObject().put("ok", false).put("error", "empty").toString()
        }
        // 1. Try Android native Geocoder first (uses Google Play Services geocoding, very reliable)
        try {
            if (android.location.Geocoder.isPresent()) {
                val geocoder = android.location.Geocoder(this, java.util.Locale.getDefault())
                @Suppress("DEPRECATION")
                val results = geocoder.getFromLocationName(clean, 1)
                if (!results.isNullOrEmpty()) {
                    val a = results[0]
                    val label = a.getAddressLine(0)?.takeIf { it.isNotBlank() } ?: clean
                    return org.json.JSONObject().apply {
                        put("ok", true)
                        put("lat", a.latitude)
                        put("lon", a.longitude)
                        put("label", label)
                    }.toString()
                }
            }
        } catch (e: Exception) {
            Log.w("SolarDesignerPRO", "Android Geocoder failed, trying Nominatim", e)
        }

        // 2. Fallback to Nominatim with explicit User-Agent header (required by OSM Nominatim policy)
        try {
            val encoded = java.net.URLEncoder.encode(clean, "UTF-8")
            val url = java.net.URL("https://nominatim.openstreetmap.org/search?format=json&limit=1&q=$encoded")
            val conn = (url.openConnection() as java.net.HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("User-Agent", "SolarDesignerPRO/1.0 (Android)")
                setRequestProperty("Accept", "application/json")
            }
            val code = conn.responseCode
            if (code in 200..299) {
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val arr = org.json.JSONArray(body)
                if (arr.length() > 0) {
                    val obj = arr.getJSONObject(0)
                    val lat = obj.getString("lat").toDouble()
                    val lon = obj.getString("lon").toDouble()
                    val disp = obj.optString("display_name", clean)
                        .split(",")
                        .take(3)
                        .joinToString(",")
                        .trim()
                        .ifBlank { clean }
                    return org.json.JSONObject().apply {
                        put("ok", true)
                        put("lat", lat)
                        put("lon", lon)
                        put("label", disp)
                    }.toString()
                }
            }
        } catch (e: Exception) {
            Log.w("SolarDesignerPRO", "Nominatim fallback failed", e)
        }

        return org.json.JSONObject().put("ok", false).put("error", "not_found").toString()
    }

    private fun saveInternalProjectCopy(fileName: String, bytes: ByteArray) {
        try {
            val safeName = if (fileName.isBlank()) "solar-project.json" else fileName
            val dir = File(filesDir, "saved_projects").apply { if (!exists()) mkdirs() }
            File(dir, safeName).writeBytes(bytes)
            File(filesDir, "last_project.json").writeBytes(bytes)
        } catch (e: Exception) {
            Log.w("SolarDesignerPRO", "Failed to write internal project copy", e)
        }
    }

    private fun writeToDownloadsFallback(fileName: String, mimeType: String, bytes: ByteArray): Uri? {
        return try {
            val safeName = if (fileName.isBlank()) "solar-project.json" else fileName
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                    put(MediaStore.Downloads.MIME_TYPE, mimeType.ifBlank { "application/json" })
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val dlUri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (dlUri != null) {
                    contentResolver.openOutputStream(dlUri, "wt")?.use { out ->
                        out.write(bytes)
                        out.flush()
                    } ?: contentResolver.openFileDescriptor(dlUri, "w")?.use { pfd ->
                        java.io.FileOutputStream(pfd.fileDescriptor).use { fos ->
                            fos.write(bytes)
                            fos.flush()
                        }
                    }
                    return dlUri
                }
            }
            @Suppress("DEPRECATION")
            val dlDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            if (!dlDir.exists()) dlDir.mkdirs()
            val outFile = File(dlDir, safeName)
            outFile.outputStream().use { out ->
                out.write(bytes)
                out.flush()
            }
            Uri.fromFile(outFile)
        } catch (e: Exception) {
            Log.e("SolarDesignerPRO", "Fallback write to Downloads failed", e)
            null
        }
    }

    private fun launchCreateDocument(fileName: String, mimeType: String) {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = mimeType.ifBlank { "*/*" }
            putExtra(Intent.EXTRA_TITLE, fileName)
        }
        createDocumentLauncher.launch(intent)
    }

    override fun onPause() {
        stopCompassSensorsInternal()
        super.onPause()
    }

    override fun onDestroy() {
        stopCompassSensorsInternal()
        printWebView?.destroy()
        printWebView = null
        webView.destroy()
        super.onDestroy()
    }

    private fun checkGitHubReleasesInternal(repoSlug: String, currentVersionCode: Int, showIfUpToDate: Boolean) {
        val cleanRepo = repoSlug.trim().removePrefix("https://github.com/").removePrefix("http://github.com/").trim('/')
        if (cleanRepo.isEmpty() || !cleanRepo.contains("/")) {
            if (showIfUpToDate) {
                runOnUiThread {
                    Toast.makeText(this, "Вкажіть GitHub репозиторій у форматі власник/репозиторій", Toast.LENGTH_SHORT).show()
                }
            }
            return
        }
        Thread {
            try {
                val apiUrl = java.net.URL("https://api.github.com/repos/$cleanRepo/releases/latest")
                val conn = (apiUrl.openConnection() as java.net.HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 10000
                    readTimeout = 10000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "SolarDesignerPRO-Updater")
                }
                val code = conn.responseCode
                if (code !in 200..299) {
                    conn.disconnect()
                    if (showIfUpToDate) {
                        runOnUiThread {
                            Toast.makeText(this, "GitHub Releases: відповідь $code", Toast.LENGTH_SHORT).show()
                        }
                    }
                    return@Thread
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()

                val json = org.json.JSONObject(body)
                val tagName = json.optString("tag_name", "").trim()
                val htmlUrl = json.optString("html_url", "https://github.com/$cleanRepo/releases")
                val notes = json.optString("body", "").trim()
                val remoteCode = parseVersionCodeFromTag(tagName)
                // Prefer the actual installed Android versionCode. The HTML value is a
                // fallback only, so stale WebView assets cannot cause endless updates.
                val installedCode = try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        packageManager.getPackageInfo(packageName, 0).longVersionCode.toInt()
                    } else {
                        @Suppress("DEPRECATION")
                        packageManager.getPackageInfo(packageName, 0).versionCode
                    }
                } catch (_: Exception) { currentVersionCode }
                val effectiveCurrentCode = maxOf(currentVersionCode, installedCode)

                val assets = json.optJSONArray("assets")
                var apkDownloadUrl: String? = null
                var apkFileName = "SolarDesignerPRO-update.apk"
                if (assets != null) {
                    // Never offer *-unsigned.apk: Android Package Installer rejects it.
                    // Prefer a clearly signed release APK if the release contains one.
                    var fallbackSignedUrl: String? = null
                    var fallbackSignedName: String? = null
                    for (i in 0 until assets.length()) {
                        val item = assets.optJSONObject(i) ?: continue
                        val name = item.optString("name", "")
                        if (!name.endsWith(".apk", ignoreCase = true)) continue
                        if (name.contains("unsigned", ignoreCase = true)) continue
                        val url = item.optString("browser_download_url", "")
                        if (url.isBlank()) continue
                        if (name.equals("app-release.apk", ignoreCase = true) ||
                            name.contains("signed", ignoreCase = true)) {
                            apkDownloadUrl = url
                            apkFileName = name
                            break
                        }
                        if (fallbackSignedUrl == null) {
                            fallbackSignedUrl = url
                            fallbackSignedName = name
                        }
                    }
                    if (apkDownloadUrl == null && fallbackSignedUrl != null) {
                        apkDownloadUrl = fallbackSignedUrl
                        apkFileName = fallbackSignedName ?: apkFileName
                    }
                }

                if (remoteCode > effectiveCurrentCode) {
                    runOnUiThread {
                        val msgBuilder = StringBuilder()
                        msgBuilder.append("Доступна нова версія: $tagName (встановлений код: $effectiveCurrentCode)")
                        if (apkDownloadUrl.isNullOrBlank()) {
                            msgBuilder.append("\n\nУ релізі немає підписаного APK. Файл *-unsigned.apk встановити не можна. Відкрийте реліз і додайте підписаний app-release.apk.")
                        }
                        if (notes.isNotBlank()) {
                            msgBuilder.append("\n\nЗміни:\n").append(notes.take(500))
                        }
                        android.app.AlertDialog.Builder(this)
                            .setTitle("Оновлення з GitHub Releases")
                            .setMessage(msgBuilder.toString())
                            .setPositiveButton(if (!apkDownloadUrl.isNullOrBlank()) "Завантажити та оновити" else "Відкрити реліз") { _, _ ->
                                if (!apkDownloadUrl.isNullOrBlank()) {
                                    downloadAndInstallApk(apkDownloadUrl!!, apkFileName, htmlUrl)
                                } else {
                                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(htmlUrl)))
                                }
                            }
                            .setNegativeButton("Пізніше", null)
                            .show()
                    }
                } else if (showIfUpToDate) {
                    runOnUiThread {
                        Toast.makeText(this, "Встановлена актуальна версія ($tagName)", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                Log.w("SolarUpdater", "GitHub check failed: ${e.message}")
                if (showIfUpToDate) {
                    runOnUiThread {
                        Toast.makeText(this, "Не вдалося перевірити оновлення: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }.start()
    }

    private fun parseVersionCodeFromTag(tag: String): Int {
        val cleaned = tag.trim().lowercase().removePrefix("v")
        // Handle decimal versions like 0.1 -> 1, 0.2 -> 2, 1.0 -> 10
        if (Regex("^\\d+\\.\\d+$").matches(cleaned)) {
            val parts = cleaned.split(".")
            val major = parts[0].toIntOrNull() ?: 0
            val minor = parts[1].toIntOrNull() ?: 0
            return major * 10 + minor
        }
        val digits = cleaned.replace(Regex("[^0-9]+"), " ").trim().split(" ").filter { it.isNotEmpty() }
        if (digits.isEmpty()) return 0
        return try {
            if (digits.size == 1) {
                digits[0].toInt()
            } else {
                val a = digits.getOrNull(0)?.toIntOrNull() ?: 0
                val b = digits.getOrNull(1)?.toIntOrNull() ?: 0
                val c = digits.getOrNull(2)?.toIntOrNull() ?: 0
                a * 10000 + b * 100 + c
            }
        } catch (_: Exception) {
            0
        }
    }

    private fun downloadAndInstallApk(downloadUrl: String, fileName: String, fallbackUrl: String) {
        Toast.makeText(this, "Завантаження $fileName...", Toast.LENGTH_SHORT).show()
        Thread {
            try {
                val outDir = File(cacheDir, "updates").apply { mkdirs() }
                val outFile = File(outDir, fileName)
                val url = java.net.URL(downloadUrl)
                val conn = (url.openConnection() as java.net.HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 15000
                    readTimeout = 30000
                    setRequestProperty("User-Agent", "SolarDesignerPRO-Updater")
                }
                conn.inputStream.use { input ->
                    outFile.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
                conn.disconnect()

                if (!outFile.exists() || outFile.length() < 1024) {
                    throw IllegalStateException("Завантажений файл APK порожній або пошкоджений")
                }

                runOnUiThread {
                    try {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
                            val settingsIntent = Intent(
                                android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:$packageName")
                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            startActivity(settingsIntent)
                            Toast.makeText(this, "Дозвольте встановлення з цього джерела та повторіть", Toast.LENGTH_LONG).show()
                            return@runOnUiThread
                        }
                        val apkUri = FileProvider.getUriForFile(this, "$packageName.fileprovider", outFile)
                        val installIntent = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(apkUri, "application/vnd.android.package-archive")
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        startActivity(installIntent)
                    } catch (ex: Exception) {
                        Log.w("SolarUpdater", "Install launch failed: ${ex.message}")
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl)))
                    }
                }
            } catch (e: Exception) {
                Log.w("SolarUpdater", "APK download failed: ${e.message}")
                runOnUiThread {
                    Toast.makeText(this, "Помилка завантаження APK, відкриваю сторінку релізу", Toast.LENGTH_SHORT).show()
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl)))
                    } catch (_: Exception) {}
                }
            }
        }.start()
    }

}
