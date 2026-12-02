package com.etuza.mediadownloader

import android.app.Activity
import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.view.Gravity
import android.view.ViewGroup
import android.widget.*
import org.json.JSONArray
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

class MainActivity : Activity() {
    companion object {
        init { System.loadLibrary("etuza_engine") }
    }
    private external fun nativeValidateTelegramLink(link: String): Boolean
    private val http = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(0, TimeUnit.SECONDS).build()
    private lateinit var list: LinearLayout
    private lateinit var status: TextView
    private lateinit var apiInput: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("etuza", Context.MODE_PRIVATE)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 28, 22, 18)
            setBackgroundColor(0xFF10131B.toInt())
        }
        val title = TextView(this).apply {
            text = "ETUZA MEDIA DOWNLOADER"
            textSize = 22f; setTextColor(0xFFFFFFFF.toInt()); gravity = Gravity.CENTER
        }
        root.addView(title, matchWrap())
        val subtitle = TextView(this).apply {
            text = "Tazama na pakua media zilizowekwa na admin"
            textSize = 13f; setTextColor(0xFFB8C0D4.toInt()); gravity = Gravity.CENTER
        }
        root.addView(subtitle, matchWrap())
        apiInput = EditText(this).apply {
            hint = "Backend URL (https://your-domain)"
            setSingleLine(true); setTextColor(-1); setHintTextColor(0xFF8A91A3.toInt())
            setText(prefs.getString("api", "") ?: "")
        }
        root.addView(apiInput, matchWrap())
        val load = Button(this).apply { text = "Hifadhi URL na Pakia Media" }
        root.addView(load, matchWrap())
        status = TextView(this).apply { setTextColor(0xFFFFD166.toInt()); text = "Weka URL ya backend ya ETUZA." }
        root.addView(status, matchWrap())
        val scroll = ScrollView(this)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(list)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        load.setOnClickListener {
            val base = apiInput.text.toString().trim().trimEnd('/')
            if (!base.startsWith("https://")) { status.text = "Tumia backend URL inayoanza na https://"; return@setOnClickListener }
            prefs.edit().putString("api", base).apply()
            fetchMedia(base)
        }
        if (!apiInput.text.isNullOrBlank()) fetchMedia(apiInput.text.toString().trim().trimEnd('/'))
    }

    private fun fetchMedia(base: String) {
        status.text = "Inatafuta media..."
        Thread {
            try {
                val response = http.newCall(Request.Builder().url("$base/api/public/media").get().build()).execute()
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) throw Exception("HTTP ${response.code}")
                val arr = JSONArray(body)
                runOnUiThread {
                    list.removeAllViews()
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i) ?: continue
                        val id = item.optString("id")
                        val name = item.optString("title", item.optString("name", "Media ${i + 1}"))
                        val card = LinearLayout(this).apply {
                            orientation = LinearLayout.VERTICAL; setPadding(12, 12, 12, 12)
                            setBackgroundColor(0xFF1D2330.toInt())
                        }
                        val label = TextView(this).apply {
                            text = name; textSize = 16f; setTextColor(-1)
                        }
                        card.addView(label, matchWrap())
                        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                        val stream = Button(this).apply {
                            text = "Tazama"
                            setOnClickListener { openMedia("$base/api/public/media/$id/stream") }
                        }
                        val download = Button(this).apply {
                            text = "Download"
                            setOnClickListener { downloadMedia("$base/api/public/media/$id/stream", name) }
                        }
                        actions.addView(stream, LinearLayout.LayoutParams(0, -2, 1f))
                        actions.addView(download, LinearLayout.LayoutParams(0, -2, 1f))
                        card.addView(actions, matchWrap())
                        val lp = LinearLayout.LayoutParams(-1, -2); lp.bottomMargin = 12
                        list.addView(card, lp)
                    }
                    status.text = if (arr.length() == 0) "Bado hakuna media zilizochapishwa." else "Media ${arr.length()} zimepatikana."
                }
            } catch (e: Exception) {
                runOnUiThread { status.text = "Imeshindikana kupakia: ${e.message}. Hakikisha backend API iko live." }
            }
        }.start()
    }

    private fun openMedia(url: String) {
        try { startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(url))) }
        catch (_: Exception) { status.text = "Hakuna video player iliyopatikana." }
    }

    private fun downloadMedia(url: String, title: String) {
        try {
            val request = DownloadManager.Request(Uri.parse(url))
                .setTitle(title).setDescription("ETUZA Media Downloader")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, safeName(title))
            (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
            status.text = "Download imeanzishwa."
        } catch (e: Exception) { status.text = "Download error: ${e.message}" }
    }

    private fun safeName(value: String) = value.replace(Regex("[^A-Za-z0-9._-]"), "_").take(80).ifBlank { "etuza_media" }
    private fun matchWrap() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
}
