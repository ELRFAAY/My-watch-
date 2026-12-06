package nodomain.freeyourgadget.gadgetbridge.devices.moyoung

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.util.LruCache
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nodomain.freeyourgadget.gadgetbridge.GBApplication
import nodomain.freeyourgadget.gadgetbridge.R
import nodomain.freeyourgadget.gadgetbridge.activities.AbstractGBActivity
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import nodomain.freeyourgadget.gadgetbridge.util.GB
import nodomain.freeyourgadget.gadgetbridge.util.kotlin.getParcelableCompat
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File

/**
 * In-app catalogue of MoYoung (Da Fit) watch faces: browse by category, tap a face to download it and
 * send it to the connected watch with the existing upload code ([MoyoungDeviceSupport.onInstallApp]).
 * Server API as used by dafit-canvas: api-cdn.moyoung.com/faces/v3/{tag-list,list,face-detail}.
 * Unofficial use of MoYoung's server: faces are downloaded one at a time on request, never bulk-copied.
 */
class MoyoungFaceCatalogueActivity : AbstractGBActivity() {

    private class Face(val id: Int, val name: String, val preview: String, val download: Int, val raw: String, val premium: Boolean)
    private class Tag(val id: Int, val name: String)

    private lateinit var device: GBDevice
    private val http = OkHttpClient()
    private val faces = ArrayList<Face>()
    private val tags = ArrayList<Tag>()
    private val thumbs = object : LruCache<String, Bitmap>(80) {}

    private var tagId = 0
    private var page = 1
    private var loading = false
    private var hasMore = true
    private var loadJob: Job? = null

    private lateinit var status: TextView
    private lateinit var progress: ProgressBar
    private lateinit var adapter: FaceAdapter

    private val prefs by lazy { getSharedPreferences("moyoung_catalogue", MODE_PRIVATE) }
    private val tpls: String get() = prefs.getString("tpls", "38") ?: "38"
    private val fv: String
        get() = device.firmwareVersion?.takeIf { it.startsWith("MOY-") } ?: "MOY-9542-2.0.8"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_moyoung_face_catalogue)
        title = getString(R.string.moyoung_catalogue_title)

        val intentDevice = intent.getParcelableCompat<GBDevice>(GBDevice.EXTRA_DEVICE)
        if (intentDevice == null) {
            GB.toast(this, "No device provided", Toast.LENGTH_LONG, GB.ERROR)
            finish()
            return
        }
        device = intentDevice

        status = findViewById(R.id.face_status)
        progress = findViewById(R.id.face_progress)
        val list = findViewById<RecyclerView>(R.id.face_list)
        val grid = GridLayoutManager(this, 3)
        adapter = FaceAdapter()
        list.layoutManager = grid
        list.adapter = adapter
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dy > 0 && !loading && hasMore && grid.findLastVisibleItemPosition() >= faces.size - 6) {
                    loadPage()
                }
            }
        })

        val spinner = findViewById<Spinner>(R.id.face_tag_spinner)
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val newTag = tags.getOrNull(position)?.id ?: 0
                if (newTag != tagId || faces.isEmpty()) {
                    tagId = newTag
                    reload()
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        loadTags(spinner)
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(0, 1, 0, R.string.moyoung_catalogue_face_type)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == 1) {
            val input = EditText(this)
            input.inputType = InputType.TYPE_CLASS_NUMBER
            input.setText(tpls)
            AlertDialog.Builder(this)
                .setTitle(R.string.moyoung_catalogue_face_type)
                .setMessage(getString(R.string.moyoung_catalogue_face_type_hint, fv))
                .setView(input)
                .setPositiveButton(android.R.string.ok) { _, _ ->
                    val value = input.text.toString().trim()
                    if (value.isNotEmpty()) {
                        prefs.edit().putString("tpls", value).apply()
                        reload()
                    }
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    // ---- network ----

    private fun api(path: String, params: Map<String, String>): JSONObject {
        val url = StringBuilder("https://api-cdn.moyoung.com/faces/v3/").append(path)
        var first = true
        for ((k, v) in params) {
            url.append(if (first) '?' else '&').append(k).append('=').append(Uri.encode(v))
            first = false
        }
        val request = Request.Builder().url(url.toString()).header("User-Agent", "okhttp/4.12.0").build()
        return http.newCall(request).execute().use { response ->
            val text = response.body.string()
            if (!response.isSuccessful) {
                throw java.io.IOException("HTTP " + response.code + ": " + text.take(120))
            }
            val json = JSONObject(text)
            if (json.optInt("code", -1) != 0) {
                throw java.io.IOException("API " + json.optInt("code") + ": " + json.optString("message"))
            }
            json
        }
    }

    private fun fullUrl(s: String): String =
        if (s.startsWith("http")) s else "https://qn-hscdn2.moyoung.com/" + s.trimStart('/')

    private fun loadTags(spinner: Spinner) {
        lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val data = api("tag-list", mapOf("tpls" to tpls, "fv" to fv, "lang" to "en", "tested" to "1", "per_page" to "1", "p" to "1")).optJSONArray("data")
                    val out = ArrayList<Tag>()
                    out.add(Tag(0, getString(R.string.moyoung_catalogue_all)))
                    if (data != null) {
                        for (i in 0 until data.length()) {
                            val t = data.getJSONObject(i)
                            out.add(Tag(t.optInt("id"), t.optString("tag_name")))
                        }
                    }
                    out
                }
                tags.clear()
                tags.addAll(result)
                spinner.adapter = ArrayAdapter(this@MoyoungFaceCatalogueActivity, android.R.layout.simple_spinner_dropdown_item, tags.map { it.name })
            } catch (e: Exception) {
                showError(e)
                if (faces.isEmpty() && !loading) reload()
            }
        }
    }

    private fun reload() {
        loadJob?.cancel()
        faces.clear()
        adapter.notifyDataSetChanged()
        page = 1
        hasMore = true
        loading = false
        loadPage()
    }

    private fun loadPage() {
        loading = true
        progress.visibility = View.VISIBLE
        status.visibility = View.GONE
        val perPage = 30
        loadJob = lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    // "API -4: empty face" on the first page usually means one of the filters does not
                    // fit this firmware: tag_id=0 ("all") and tested=1 are tried first, then dropped.
                    val base = mapOf("tpls" to tpls, "fv" to fv, "per_page" to perPage.toString(), "p" to page.toString(), "lang" to "en")
                    val attempts = ArrayList<Map<String, String>>()
                    if (tagId != 0) {
                        attempts.add(base + mapOf("tag_id" to tagId.toString(), "tested" to "1"))
                        attempts.add(base + mapOf("tag_id" to tagId.toString()))
                    } else {
                        attempts.add(base + mapOf("tested" to "1"))
                        attempts.add(base)
                        attempts.add(base + mapOf("tag_id" to "0", "tested" to "1"))
                    }
                    var lastError: java.io.IOException? = null
                    var data: JSONObject? = null
                    for (params in attempts) {
                        try {
                            data = api("list", params).optJSONObject("data")
                            lastError = null
                            break
                        } catch (e: java.io.IOException) {
                            lastError = e
                            if (e.message?.startsWith("API -4") != true || page > 1) break
                        }
                    }
                    if (lastError != null) throw lastError
                    val arr = data?.optJSONArray("faces")
                    val out = ArrayList<Face>()
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val f = arr.getJSONObject(i)
                            out.add(Face(f.optInt("id"), f.optString("name"), fullUrl(f.optString("preview")), f.optInt("download"), f.toString(), looksPremium(f)))
                        }
                    }
                    out
                }
                val start = faces.size
                // the server may cap a page below per_page, so do not stop on a short page:
                // stop only when a page brings nothing new
                val known = faces.map { it.id }.toHashSet()
                val fresh = result.filter { it.id !in known }
                faces.addAll(fresh)
                adapter.notifyItemRangeInserted(start, fresh.size)
                hasMore = fresh.isNotEmpty()
                page++
                if (faces.isEmpty()) {
                    status.text = getString(R.string.moyoung_catalogue_empty, tpls, fv)
                    status.visibility = View.VISIBLE
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // the server answers "API -4: empty face" for a page past the end of the list
                if (faces.isNotEmpty() && e.message?.startsWith("API -4") == true) {
                    hasMore = false
                } else {
                    showError(e)
                }
            } finally {
                loading = false
                progress.visibility = View.GONE
            }
        }
    }

    /** Faces the server would not give a file for (or that look paid): marked with a lock so they are not tried in vain. */
    private val lockedIds: MutableSet<Int> by lazy {
        (prefs.getStringSet("locked_ids", emptySet()) ?: emptySet()).mapNotNull { it.toIntOrNull() }.toMutableSet()
    }

    private fun isLocked(face: Face): Boolean = face.premium || lockedIds.contains(face.id)

    private fun looksPremium(f: JSONObject): Boolean {
        for (k in listOf("vip", "is_vip", "need_vip", "premium", "is_premium", "pay", "is_pay", "paid", "price", "charge", "fee")) {
            if (!f.has(k) || f.isNull(k)) continue
            val on = when (val v = f.opt(k)) {
                is Boolean -> v
                is Number -> v.toDouble() != 0.0
                is String -> v.isNotEmpty() && v != "0" && v != "false"
                else -> false
            }
            if (on) return true
        }
        return false
    }

    private fun showError(e: Exception) {
        status.text = getString(R.string.moyoung_catalogue_error, e.localizedMessage ?: e.javaClass.simpleName)
        status.visibility = View.VISIBLE
    }

    // ---- install ----

    private fun confirmInstall(face: Face) {
        if (!device.isInitialized) {
            GB.toast(this, getString(R.string.moyoung_catalogue_not_connected), Toast.LENGTH_LONG, GB.ERROR)
            return
        }
        AlertDialog.Builder(this)
            .setTitle(face.name)
            .setMessage(R.string.moyoung_catalogue_confirm)
            .setPositiveButton(R.string.moyoung_catalogue_install) { _, _ -> downloadAndInstall(face) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun downloadAndInstall(face: Face) {
        progress.visibility = View.VISIBLE
        lifecycleScope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    val detail = api("face-detail", mapOf("id" to face.id.toString(), "fv" to fv, "lang" to "en")).getJSONObject("data")
                    val fileUrl = fullUrl(detail.getString("file"))
                    val out = File(cacheDir, "moyoung_face_" + face.id + ".bin")
                    http.newCall(Request.Builder().url(fileUrl).build()).execute().use { response ->
                        if (!response.isSuccessful) throw java.io.IOException("HTTP " + response.code)
                        response.body.byteStream().use { input -> out.outputStream().use { input.copyTo(it) } }
                    }
                    out
                }
                GBApplication.deviceService(device)?.onInstallApp(Uri.fromFile(file), Bundle().apply { putInt("moyoung_face_id", face.id) })
                GB.toast(this@MoyoungFaceCatalogueActivity, getString(R.string.moyoung_catalogue_sending, face.name), Toast.LENGTH_LONG, GB.INFO)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e.message?.startsWith("API -4") == true) {
                    lockedIds.add(face.id)
                    prefs.edit().putStringSet("locked_ids", lockedIds.map { it.toString() }.toSet()).apply()
                    adapter.notifyDataSetChanged()
                    GB.toast(this@MoyoungFaceCatalogueActivity, getString(R.string.moyoung_catalogue_locked), Toast.LENGTH_LONG, GB.ERROR)
                } else {
                    GB.toast(this@MoyoungFaceCatalogueActivity, getString(R.string.moyoung_catalogue_error, e.localizedMessage ?: e.javaClass.simpleName), Toast.LENGTH_LONG, GB.ERROR)
                }
            } finally {
                progress.visibility = View.GONE
            }
        }
    }

    // ---- list ----

    private inner class FaceAdapter : RecyclerView.Adapter<FaceAdapter.Holder>() {
        inner class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val image: ImageView = view.findViewById(R.id.face_preview)
            val name: TextView = view.findViewById(R.id.face_name)
            var url: String? = null
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
            Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_moyoung_face, parent, false))

        override fun getItemCount(): Int = faces.size

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val face = faces[position]
            val locked = isLocked(face)
            holder.name.text = (if (locked) "\uD83D\uDD12 " else "") + face.name.ifEmpty { "#" + face.id }
            holder.itemView.alpha = if (locked) 0.5f else 1f
            holder.itemView.setOnClickListener {
                if (locked) {
                    GB.toast(this@MoyoungFaceCatalogueActivity, getString(R.string.moyoung_catalogue_locked), Toast.LENGTH_LONG, GB.ERROR)
                } else {
                    confirmInstall(face)
                }
            }
            // long press: show the raw data the server sent for this face (to find what marks premium faces)
            holder.itemView.setOnLongClickListener {
                AlertDialog.Builder(this@MoyoungFaceCatalogueActivity).setTitle("#" + face.id).setMessage(face.raw).setPositiveButton(android.R.string.ok, null).show()
                true
            }
            holder.url = face.preview
            val cached = thumbs.get(face.preview)
            if (cached != null) {
                holder.image.setImageBitmap(cached)
                return
            }
            holder.image.setImageDrawable(null)
            lifecycleScope.launch {
                val bmp = withContext(Dispatchers.IO) {
                    try {
                        http.newCall(Request.Builder().url(face.preview).build()).execute().use { r ->
                            if (r.isSuccessful) BitmapFactory.decodeStream(r.body.byteStream()) else null
                        }
                    } catch (e: Exception) {
                        null
                    }
                }
                if (bmp != null) {
                    thumbs.put(face.preview, bmp)
                    if (holder.url == face.preview) holder.image.setImageBitmap(bmp)
                }
            }
        }
    }
}
