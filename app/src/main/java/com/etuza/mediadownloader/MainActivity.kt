package com.etuza.mediadownloader

import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.webkit.WebView
import android.webkit.WebViewClient
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

class MainActivity : Activity() {
    companion object {
        private const val NAVY = 0xFF071426.toInt()
        private const val PANEL = 0xFF102B4C.toInt()
        private const val BLUE = 0xFF1769D2.toInt()
        private const val YELLOW = 0xFFFFD21F.toInt()
        private const val MUTED = 0xFF9FB3CC.toInt()
        private const val CATALOG_URL = "https://raw.githubusercontent.com/erickturwa0-netizen/mziki-movie-game/etuzamedia-rust/catalog.json"
        private const val CATALOG_EDITOR_URL = "https://github.com/erickturwa0-netizen/mziki-movie-game/edit/etuzamedia-rust/catalog.json"
        init { System.loadLibrary("etuza_engine") }
    }

    private val http = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(0, TimeUnit.SECONDS).build()
    private lateinit var list: LinearLayout
    private lateinit var status: TextView
    private lateinit var apiInput: EditText
    private lateinit var search: EditText
    private var media = JSONArray()
    private var selectedCategory = "All"
    private val externalCategories = listOf("All", "Movies", "Series", "Games")

    private external fun nativeValidateTelegramLink(link: String): Boolean
    private external fun nativeParseTelegramEmbedHtml(html: String): String

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("etuza", Context.MODE_PRIVATE)
        val database = EtuzaDatabase.get(this)
        val cachedCatalogue = database.loadCatalogue()
        if (cachedCatalogue.length() > 0) media = cachedCatalogue
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(28))
            setBackgroundColor(NAVY)
        }
        val pageScroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            setBackgroundColor(NAVY)
        }
        pageScroll.addView(root, ViewGroup.LayoutParams(-1, -2))

        val brand = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        brand.addView(TextView(this).apply {
            text = "ETUZA"; textSize = 27f; typeface = Typeface.DEFAULT_BOLD
            setTextColor(YELLOW)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        brand.addView(TextView(this).apply {
            text = "MEDIA"; textSize = 12f; typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE); setPadding(12, 7, 12, 7); background = rounded(BLUE, 9)
        })
        root.addView(brand, matchWrap())

        root.addView(TextView(this).apply {
            text = "Movies, series & games. All in one place."
            textSize = 13f; setTextColor(MUTED); setPadding(0, 3, 0, 14)
        }, matchWrap())

        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 18, 18, 18)
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF124C91.toInt(), 0xFF071426.toInt())).apply { cornerRadius = 20f }
        }
        hero.addView(TextView(this).apply {
            text = "ETUZA PICKS"; textSize = 11f; typeface = Typeface.DEFAULT_BOLD
            setTextColor(YELLOW)
        }, matchWrap())
        hero.addView(TextView(this).apply {
            text = "Your next\nfavourite starts here."
            textSize = 25f; typeface = Typeface.DEFAULT_BOLD; setTextColor(Color.WHITE)
            setPadding(0, 8, 0, 12)
        }, matchWrap())
        hero.addView(Button(this).apply {
            text = "EXPLORE MEDIA"; setTextColor(NAVY); textSize = 12f; typeface = Typeface.DEFAULT_BOLD
            background = rounded(YELLOW, 12)
            setOnClickListener { search.requestFocus(); search.showKeyboard() }
        }, LinearLayout.LayoutParams(-2, dp(44)))
        val heroLp = matchWrap().apply { bottomMargin = dp(15) }
        root.addView(hero, heroLp)

        search = EditText(this).apply {
            hint = "Search movies, series or games..."
            setSingleLine(true); textSize = 14f
            setTextColor(Color.WHITE); setHintTextColor(MUTED)
            setPadding(dp(14), 0, dp(14), 0)
            background = rounded(PANEL, 14)
            addTextChangedListener(SimpleTextWatcher { renderMedia() })
        }
        root.addView(search, LinearLayout.LayoutParams(-1, dp(48)).apply { bottomMargin = dp(12) })

        val navScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val nav = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        externalCategories.forEach { category ->
            val chip = TextView(this).apply {
                text = category; textSize = 13f; gravity = Gravity.CENTER
                typeface = Typeface.DEFAULT_BOLD; setPadding(dp(17), dp(10), dp(17), dp(10))
                setTextColor(if (category == selectedCategory) NAVY else MUTED)
                background = rounded(if (category == selectedCategory) YELLOW else PANEL, 30)
                setOnClickListener {
                    selectedCategory = category
                    rebuildNav(nav)
                    renderMedia()
                }
            }
            val lp = LinearLayout.LayoutParams(-2, dp(40)); lp.marginEnd = dp(8)
            nav.addView(chip, lp)
        }
        navScroll.addView(nav)
        root.addView(navScroll, LinearLayout.LayoutParams(-1, dp(44)).apply { bottomMargin = dp(12) })

        status = TextView(this).apply { text = "Inapakia public catalogue..."; textSize = 12f; setTextColor(YELLOW); setPadding(2, 4, 2, 8) }
        root.addView(status, matchWrap())

        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(list, matchWrap())

        val settings = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(10), 0, 0) }
        apiInput = EditText(this).apply {
            hint = "Public catalogue URL (https://...)"; setSingleLine(true)
            setTextColor(Color.WHITE); setHintTextColor(MUTED); textSize = 12f
            setText(prefs.getString("catalog", CATALOG_URL) ?: CATALOG_URL)
            background = rounded(PANEL, 10); setPadding(dp(12), 0, dp(12), 0)
        }
        settings.addView(apiInput, LinearLayout.LayoutParams(-1, dp(44)))
        settings.addView(Button(this).apply {
            text = "REFRESH CATALOGUE"; textSize = 12f; typeface = Typeface.DEFAULT_BOLD
            setTextColor(NAVY); background = rounded(YELLOW, 10)
            setOnClickListener {
                val url = apiInput.text.toString().trim()
                if (!url.startsWith("https://")) { status.text = "Catalogue URL lazima ianze na https://"; return@setOnClickListener }
                prefs.edit().putString("catalog", url).apply(); EtuzaDatabase.get(this@MainActivity).saveSetting("catalog_url", url); fetchMedia(url)
            }
        }, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(7) })
        settings.addView(Button(this).apply {
            text = "ADMIN DASHBOARD  + ADD MEDIA"; textSize = 11f; typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE); background = rounded(BLUE, 10)
            setOnClickListener { showAdminDialog() }
        }, LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(7) })
        settings.addView(Button(this).apply {
            text = "LOCAL HTTP STREAMING"; textSize = 12f; typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE); background = rounded(0xFF16805D.toInt(), 10)
            setOnClickListener { showLocalStreams() }
        }, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(7) })
        root.addView(settings, matchWrap())
        setContentView(pageScroll)
        if (!apiInput.text.isNullOrBlank()) fetchMedia(apiInput.text.toString().trim())
    }

    private fun showAdminDialog() {
        val form = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), dp(8)) }
        fun field(hintText: String): EditText {
            val input = EditText(this).apply { hint = hintText; setSingleLine(true); setTextColor(Color.WHITE); setHintTextColor(MUTED); textSize = 14f; background = rounded(PANEL, 10); setPadding(dp(12), 0, dp(12), 0) }
            form.addView(input, LinearLayout.LayoutParams(-1, dp(48)).apply { bottomMargin = dp(8) })
            return input
        }
        form.addView(TextView(this).apply { text = "ONGEZA MEDIA KWENYE ETUZA"; setTextColor(YELLOW); textSize = 18f; typeface = Typeface.DEFAULT_BOLD })
        val title = field("Jina la movie / series / game")
        val link = field("Telegram public post link")
        val category = field("Category: Movies, Series au Games")
        category.setText("Movies")
        val poster = field("Poster URL (optional)")
        AlertDialog.Builder(this).setTitle("ETUZA ADMIN").setView(form)
            .setNegativeButton("CANCEL", null)
            .setPositiveButton("GENERATE PUBLISH DATA") { _, _ ->
                val name = title.text.toString().trim()
                val telegram = link.text.toString().trim()
                val type = category.text.toString().trim().ifBlank { "Movies" }
                val cover = poster.text.toString().trim()
                if (name.isBlank() || !nativeValidateTelegramLink(telegram)) { status.text = "Weka jina na Telegram public post link sahihi."; return@setPositiveButton }
                val item = JSONObject().put("title", name).put("category", type).put("telegram_url", telegram)
                if (cover.startsWith("https://")) item.put("poster_url", cover)
                status.text = "Inasoma catalogue ya sasa ili kuongeza media bila kufuta zilizopo..."
                Thread {
                    try {
                        val response = http.newCall(Request.Builder().url(CATALOG_URL).build()).execute()
                        val body = response.use { if (!it.isSuccessful) throw Exception("Catalogue HTTP ${it.code}"); it.body?.string().orEmpty() }
                        val catalog = JSONObject(body)
                        val items = catalog.optJSONArray("items") ?: JSONArray()
                        items.put(item)
                        catalog.put("version", 1).put("items", items)
                        val payload = catalog.toString(2)
                        runOnUiThread {
                            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("ETUZA catalogue JSON", payload))
                            status.text = "Taarifa mpya imeongezwa kwenye JSON na kunakiliwa. Bandika kwenye catalog.json ya GitHub, kisha Save changes."
                            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(CATALOG_EDITOR_URL)))
                        }
                    } catch (e: Exception) { runOnUiThread { status.text = "Imeshindwa kusoma catalogue: ${e.message}" } }
                }.start()
            }.show()
    }

    private fun rebuildNav(nav: LinearLayout) {
        nav.removeAllViews()
        externalCategories.forEach { category ->
            val chip = TextView(this).apply {
                text = category; textSize = 13f; gravity = Gravity.CENTER
                typeface = Typeface.DEFAULT_BOLD; setPadding(dp(17), dp(10), dp(17), dp(10))
                setTextColor(if (category == selectedCategory) NAVY else MUTED)
                background = rounded(if (category == selectedCategory) YELLOW else PANEL, 30)
                setOnClickListener { selectedCategory = category; rebuildNav(nav); renderMedia() }
            }
            nav.addView(chip, LinearLayout.LayoutParams(-2, dp(40)).apply { marginEnd = dp(8) })
        }
    }

    private fun fetchMedia(base: String) {
        status.text = "Inatafuta media..."
        Thread {
            try {
                val response = http.newCall(Request.Builder().url(base).build()).execute()
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) throw Exception("HTTP ${response.code}")
                media = if (body.trim().startsWith("[")) JSONArray(body) else (JSONObject(body).optJSONArray("items") ?: JSONArray())
                EtuzaDatabase.get(this).saveCatalogue(media)
                runOnUiThread { renderMedia(); status.text = if (media.length() == 0) "Catalogue haina media bado." else "Media ${media.length()} zimepatikana • zimehifadhiwa SQLite." }
            } catch (e: Exception) {
                runOnUiThread {
                    val cached = EtuzaDatabase.get(this).loadCatalogue()
                    if (cached.length() > 0) { media = cached; renderMedia(); status.text = "Offline mode: media ${media.length()} kutoka SQLite cache." }
                    else status.text = "Imeshindikana kupakia: ${e.message}. Hakikisha catalogue URL inafunguka na kurudisha JSON."
                }
            }
        }.start()
    }

    private fun renderMedia() {
        if (!::list.isInitialized) return
        list.removeAllViews()
        val query = if (::search.isInitialized) search.text.toString().trim().lowercase() else ""
        val filtered = (0 until media.length()).mapNotNull { media.optJSONObject(it) }.filter { item ->
            val title = item.optString("title", item.optString("name", "")).lowercase()
            val category = item.optString("category", item.optString("type", "Movies")).lowercase()
            val categoryMatch = selectedCategory == "All" || category.contains(selectedCategory.lowercase().removeSuffix("s"))
            title.contains(query) && categoryMatch
        }
        val heading = TextView(this).apply {
            text = when (selectedCategory) { "All" -> "Popular on ETUZA"; "Games" -> "Android Games"; else -> "Browse $selectedCategory" }
            textSize = 19f; typeface = Typeface.DEFAULT_BOLD; setTextColor(Color.WHITE); setPadding(0, 5, 0, 12)
        }
        list.addView(heading, matchWrap())
        if (filtered.isEmpty()) {
            list.addView(TextView(this).apply {
                text = if (media.length() == 0) "Media mpya zitaonekana hapa admin akiziongeza." else "Hakuna matokeo yaliyopatikana."
                textSize = 13f; setTextColor(MUTED); setPadding(4, 16, 4, 20)
            }, matchWrap())
            return
        }
        filtered.forEachIndexed { index, item ->
            val name = item.optString("title", item.optString("name", "Media ${index + 1}"))
            val category = item.optString("category", item.optString("type", "MOVIE")).uppercase()
            val telegramLink = item.optString("telegram_url", item.optString("url", ""))
            val directUrl = item.optString("download_url", item.optString("media_url", ""))
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(12, 12, 12, 12); background = rounded(PANEL, 15)
            }
            val poster = FrameLayout(this).apply {
                background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(BLUE, 0xFF071426.toInt())).apply { cornerRadius = 10f }
            }
            poster.addView(TextView(this).apply {
                text = "ETUZA"; textSize = 12f; typeface = Typeface.DEFAULT_BOLD
                setTextColor(YELLOW); gravity = Gravity.CENTER
            }, FrameLayout.LayoutParams(-1, -1))
            card.addView(poster, LinearLayout.LayoutParams(dp(82), dp(112)))
            val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(12, 0, 0, 0) }
            info.addView(TextView(this).apply { text = category; textSize = 10f; typeface = Typeface.DEFAULT_BOLD; setTextColor(YELLOW) }, matchWrap())
            info.addView(TextView(this).apply { text = name; textSize = 15f; typeface = Typeface.DEFAULT_BOLD; setTextColor(Color.WHITE); setPadding(0, 5, 0, 8) }, matchWrap())
            val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            actions.addView(Button(this).apply {
                text = "▶ PLAY"; textSize = 10f; typeface = Typeface.DEFAULT_BOLD
                setTextColor(NAVY); background = rounded(YELLOW, 9)
                setOnClickListener { openMedia(telegramLink) }
            }, LinearLayout.LayoutParams(0, dp(40), 1f))
            actions.addView(Button(this).apply {
                text = "↓ SAVE"; textSize = 10f; typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE); background = rounded(BLUE, 9)
                setOnClickListener {
                    if (directUrl.startsWith("https://")) downloadMedia(directUrl, name)
                    else resolveTelegramDownload(telegramLink, name)
                }
            }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginStart = dp(6) })
            info.addView(actions, matchWrap())
            card.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
            list.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(11) })
        }
    }

    private fun telegramEmbedUrl(raw: String): String {
        val link = raw.trim()
        return if (link.contains("?")) "$link&embed=1" else "$link?embed=1"
    }

    private fun openMedia(url: String) {
        if (!nativeValidateTelegramLink(url)) {
            status.text = "Link si post ya Telegram public channel."
            return
        }
        try {
            val player = WebView(this).apply {
                setBackgroundColor(NAVY)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.mediaPlaybackRequiresUserGesture = true
                webViewClient = WebViewClient()
                loadUrl(telegramEmbedUrl(url))
            }
            val dialog = AlertDialog.Builder(this)
                .setTitle("ETUZA PLAYER")
                .setView(player)
                .setPositiveButton("CLOSE", null)
                .create()
            dialog.setOnDismissListener { player.stopLoading(); player.destroy() }
            dialog.show()
            dialog.window?.setLayout(-1, dp(560))
        } catch (e: Exception) {
            status.text = "Imeshindikana kufungua player: ${e.message}"
        }
    }

    private fun resolveTelegramDownload(postUrl: String, title: String) {
        if (!nativeValidateTelegramLink(postUrl)) {
            status.text = "Link si post ya Telegram public channel."
            return
        }
        status.text = "Inakagua kama Telegram imetoa direct video file..."
        Thread {
            try {
                val response = http.newCall(
                    Request.Builder()
                        .url(telegramEmbedUrl(postUrl))
                        .header("User-Agent", "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 Chrome/131 Mobile Safari/537.36")
                        .build()
                ).execute()
                val html = response.use {
                    if (!it.isSuccessful) throw Exception("Telegram HTTP ${it.code}")
                    it.body?.string().orEmpty()
                }
                val parsed = JSONObject(nativeParseTelegramEmbedHtml(html))
                val direct = parsed.optString("video_url", "")
                runOnUiThread {
                    if (direct.startsWith("https://")) {
                        downloadMedia(direct, title)
                    } else {
                        status.text = "Telegram haijaonyesha direct MP4 kwa post hii. Fungua ▶ PLAY; download ya aina hii haiwezi kuthibitishwa."
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { status.text = "Imeshindikana kuchunguza media: ${e.message}" }
            }
        }.start()
    }

    private fun downloadMedia(url: String, title: String) {
        if (!url.startsWith("https://")) { status.text = "Direct HTTPS media URL haipo."; return }
        MediaTransfer.download(this, url, title) { message -> runOnUiThread { status.text = message } }
    }

    private fun showLocalStreams() {
        MediaTransfer.startServer(this)
        val files = MediaTransfer.files(this)
        if (files.isEmpty()) {
            AlertDialog.Builder(this).setTitle("ETUZA LOCAL STREAM")
                .setMessage("Bado hakuna faili lililokamilika. Pakua media kwanza; download ikikatika bonyeza SAVE tena ili iendelee.")
                .setPositiveButton("OK", null).show()
            return
        }
        val labels = files.map { "${it.name}  •  ${it.length() / (1024 * 1024)} MB" }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Chagua media ya ku-stream kupitia HTTP local")
            .setItems(labels) { _, which ->
                val url = MediaTransfer.urlFor(files[which])
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, url)
                }
                status.text = "Local stream: $url"
                startActivity(Intent.createChooser(send, "Tuma URL kwa VLC / MPV"))
            }
            .setNegativeButton("CLOSE", null).show()
    }

    private fun safeName(value: String): String {
        val cleaned = value.trim()
            .replace(Regex("[^A-Za-z0-9._ -]"), "_")
            .trim('.', ' ')
            .take(80)
            .ifBlank { "etuza-media" }
        return if (cleaned.endsWith(".mp4", ignoreCase = true)) cleaned else "$cleaned.mp4"
    }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun matchWrap() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    private fun EditText.showKeyboard() { requestFocus(); post { val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager; imm.showSoftInput(this, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT) } }
}

private class SimpleTextWatcher(val changed: () -> Unit) : android.text.TextWatcher {
    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { changed() }
    override fun afterTextChanged(s: android.text.Editable?) {}
}
