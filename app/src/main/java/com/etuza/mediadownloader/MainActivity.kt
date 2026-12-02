package com.etuza.mediadownloader

import android.app.Activity
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import org.json.JSONArray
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("etuza", Context.MODE_PRIVATE)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 22, 18, 14)
            setBackgroundColor(NAVY)
        }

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

        status = TextView(this).apply { text = "Weka backend URL ili subiri media."; textSize = 12f; setTextColor(YELLOW); setPadding(2, 4, 2, 8) }
        root.addView(status, matchWrap())

        val scroll = ScrollView(this).apply { isFillViewport = true }
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(list)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val settings = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(10), 0, 0) }
        apiInput = EditText(this).apply {
            hint = "Admin backend URL (https://...)"; setSingleLine(true)
            setTextColor(Color.WHITE); setHintTextColor(MUTED); textSize = 12f
            setText(prefs.getString("api", "") ?: "")
            background = rounded(PANEL, 10); setPadding(dp(12), 0, dp(12), 0)
        }
        settings.addView(apiInput, LinearLayout.LayoutParams(-1, dp(44)))
        settings.addView(Button(this).apply {
            text = "CONNECT & REFRESH"; textSize = 12f; typeface = Typeface.DEFAULT_BOLD
            setTextColor(NAVY); background = rounded(YELLOW, 10)
            setOnClickListener {
                val base = apiInput.text.toString().trim().trimEnd('/')
                if (!base.startsWith("https://")) { status.text = "Backend URL lazima ianze na https://"; return@setOnClickListener }
                prefs.edit().putString("api", base).apply(); fetchMedia(base)
            }
        }, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(7) })
        root.addView(settings, matchWrap())
        setContentView(root)
        if (!apiInput.text.isNullOrBlank()) fetchMedia(apiInput.text.toString().trim().trimEnd('/'))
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
                val response = http.newCall(Request.Builder().url("$base/api/public/media").build()).execute()
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) throw Exception("HTTP ${response.code}")
                media = JSONArray(body)
                runOnUiThread { renderMedia(); status.text = if (media.length() == 0) "Bado hakuna media zilizochapishwa." else "Media ${media.length()} zimepatikana." }
            } catch (e: Exception) {
                runOnUiThread { status.text = "Imeshindikana kupakia: ${e.message}. Hakikisha backend API iko live." }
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
            val id = item.optString("id")
            val name = item.optString("title", item.optString("name", "Media ${index + 1}"))
            val category = item.optString("category", item.optString("type", "MOVIE")).uppercase()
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
                setOnClickListener { openMedia("${apiInput.text.toString().trim().trimEnd('/')}/api/public/media/$id/stream") }
            }, LinearLayout.LayoutParams(0, dp(40), 1f))
            actions.addView(Button(this).apply {
                text = "↓ SAVE"; textSize = 10f; typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE); background = rounded(BLUE, 9)
                setOnClickListener { downloadMedia("${apiInput.text.toString().trim().trimEnd('/')}/api/public/media/$id/stream", name) }
            }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginStart = dp(6) })
            info.addView(actions, matchWrap())
            card.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
            list.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(11) })
        }
    }

    private fun openMedia(url: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
        catch (_: Exception) { status.text = "Hakuna video player iliyopatikana." }
    }

    private fun downloadMedia(url: String, title: String) {
        try {
            val req = DownloadManager.Request(Uri.parse(url)).setTitle(title).setDescription("ETUZA Media Downloader")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, safeName(title))
            (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
            status.text = "Download imeanzishwa."
        } catch (e: Exception) { status.text = "Download error: ${e.message}" }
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
