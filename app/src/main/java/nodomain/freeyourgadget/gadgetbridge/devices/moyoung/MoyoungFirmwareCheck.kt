package nodomain.freeyourgadget.gadgetbridge.devices.moyoung

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.appcompat.app.AlertDialog
import nodomain.freeyourgadget.gadgetbridge.R
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Asks the vendor server for a newer firmware and, if there is one, downloads the file to the phone.
 * Download only: nothing here talks to the watch, and nothing installs or flashes the file.
 */
object MoyoungFirmwareCheck {
    private const val NO_UPDATE_CODE = 300012

    @Volatile
    private var running = false

    @JvmStatic
    fun start(activity: Activity, device: GBDevice) {
        if (running) return
        val version = device.firmwareVersion
        if (version == null || !version.startsWith("MOY-")) {
            showError(activity, activity.getString(R.string.moyoung_fw_no_version))
            return
        }
        running = true
        val progress = AlertDialog.Builder(activity)
            .setTitle(R.string.moyoung_fw_check_title)
            .setMessage(R.string.moyoung_fw_checking)
            .setCancelable(false)
            .show()
        val app = activity.applicationContext
        val mac = device.address
        thread {
            var message: String? = null
            var error: String? = null
            var step = app.getString(R.string.moyoung_fw_step_check)
            try {
                // The firmware is ~1.5 MB and the link may be slow, so allow longer than OkHttp's defaults.
                val http = OkHttpClient.Builder()
                    .connectTimeout(15, TimeUnit.SECONDS)
                    .readTimeout(60, TimeUnit.SECONDS)
                    .callTimeout(5, TimeUnit.MINUTES)
                    .build()
                val url = "http://api2.crrepa.com/upgrade/factory?mac=" + Uri.encode(mac, ":") +
                        "&version=" + Uri.encode(version)
                val text = http.newCall(Request.Builder().url(url).build()).execute().use { response ->
                    val body = response.body.string()
                    if (!response.isSuccessful) throw IOException("HTTP " + response.code + ": " + body.take(200))
                    body
                }
                val json = JSONObject(text)
                val data = json.optJSONObject("data") ?: json
                val fileUrl = data.optString("url")
                if (json.optInt("code") == NO_UPDATE_CODE) {
                    message = app.getString(R.string.moyoung_fw_latest, version)
                } else if (fileUrl.isEmpty()) {
                    throw IOException(text.take(300))
                } else {
                    val md5 = data.optString("md5")
                    val expectedSize = data.optLong("size", -1L)
                    if (md5.isEmpty()) throw IOException("No md5: " + text.take(300))
                    val newVersion = data.optString("version", "firmware")
                    step = app.getString(R.string.moyoung_fw_step_download)
                    val extension = fileUrl.substringAfterLast('.', "bin").filter { it.isLetterOrDigit() }.take(5)
                    val name = newVersion.replace(Regex("[^A-Za-z0-9._-]"), "_") + "." + extension
                    val temp = File(app.cacheDir, name)
                    try {
                        val digest = MessageDigest.getInstance("MD5")
                        http.newCall(Request.Builder().url(fileUrl).build()).execute().use { response ->
                            if (!response.isSuccessful) throw IOException("HTTP " + response.code)
                            response.body.byteStream().use { input ->
                                temp.outputStream().use { output ->
                                    val buffer = ByteArray(8192)
                                    while (true) {
                                        val read = input.read(buffer)
                                        if (read < 0) break
                                        digest.update(buffer, 0, read)
                                        output.write(buffer, 0, read)
                                    }
                                }
                            }
                        }
                        if (expectedSize > 0 && temp.length() != expectedSize) {
                            throw IOException("Size mismatch: expected " + expectedSize + ", got " + temp.length())
                        }
                        val actual = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
                        if (!actual.equals(md5, ignoreCase = true)) {
                            throw IOException(app.getString(R.string.moyoung_fw_bad_md5, md5, actual))
                        }
                        step = app.getString(R.string.moyoung_fw_step_save)
                        message = app.getString(R.string.moyoung_fw_saved, newVersion, save(app, temp, name))
                    } finally {
                        temp.delete()
                    }
                }
            } catch (e: Throwable) {
                error = step + "\n" + e.javaClass.simpleName + ": " + (e.message ?: "")
            }
            running = false
            activity.runOnUiThread {
                progress.dismiss()
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                val failure = error
                if (failure != null) {
                    showError(activity, failure)
                } else {
                    AlertDialog.Builder(activity)
                        .setTitle(R.string.moyoung_fw_check_title)
                        .setMessage(message)
                        .setPositiveButton(android.R.string.ok, null)
                        .show()
                }
            }
        }
    }

    /** Copies the file to the phone Downloads folder and returns where it ended up. */
    private fun save(context: Context, file: File, name: String): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: throw IOException("No storage")
            return file.copyTo(File(dir, name), overwrite = true).absolutePath
        }
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: throw IOException("Cannot create file")
        try {
            val output = resolver.openOutputStream(uri) ?: throw IOException("Cannot open file")
            output.use { out -> file.inputStream().use { it.copyTo(out) } }
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        // Android renames duplicates, so read back the real name
        val saved = resolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
        return Environment.DIRECTORY_DOWNLOADS + "/" + (saved ?: name)
    }

    private fun showError(activity: Activity, text: String) {
        AlertDialog.Builder(activity)
            .setTitle(R.string.moyoung_fw_error_title)
            .setMessage(text)
            .setPositiveButton(android.R.string.ok, null)
            .setNeutralButton(R.string.moyoung_fw_copy) { _, _ ->
                val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("error", text))
            }
            .show()
    }
}
