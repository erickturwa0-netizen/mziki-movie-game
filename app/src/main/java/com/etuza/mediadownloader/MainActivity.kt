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
import android.text.InputType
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
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import android.util.Base64
import java.util.concurrent.TimeUnit

class MainActivity : Activity() {
    companion object {
        private const val NAVY = 0xFF07111F.toInt()
        private const val PANEL = 0xFF0E1D30.toInt()
        private const val BLUE = 0xFF168BFF.toInt()
        private const val YELLOW = 0xFFFFC928.toInt()
        private const val MUTED = 0xFF9BA8BA.toInt()
        private const val CATALOG_URL = "https://raw.githubusercontent.com/erickturwa0-netizen/mziki-movie-game/etuzamedia-rust/catalog.json"
        private const val GITHUB_CONTENTS_API = "https://api.github.com/repos/erickturwa0-netizen/mziki-movie-game/contents/catalog.json"
        private const val CATALOG_BRANCH = "etuzamedia-rust"
        init { System.loadLibrary("etuza_engine") }
    }

    private val http = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(0, TimeUnit.SECONDS).build()
    private lateinit var list: LinearLayout
    private lateinit var status: TextView
    private lateinit var apiInput: EditText
    private lateinit var search: EditText
    private var media = JSONArray()
    private var selectedCategory = "All"
    private var logoTapCount = 0
    private var lastLogoTapAt = 0L
    private var adminHoldTriggered = false
    private val secretHandler = android.os.Handler(android.os.Looper.getMainLooper())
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
        val secretLogo = TextView(this).apply {
            text = "ETUZA"; textSize = 27f; typeface = Typeface.DEFAULT_BOLD
            setTextColor(YELLOW)
            // Secret Admin: Triple Tap + 10s Long Press on Logo
            setOnTouchListener { _, event ->
                when (event.action) {
                    android.view.MotionEvent.ACTION_DOWN -> {
                        val now = android.os.SystemClock.elapsedRealtime()
                        if (logoTapCount == 2 && now - lastLogoTapAt < 700L) {
                            adminHoldTriggered = false
                            secretHandler.postDelayed({
                                adminHoldTriggered = true
                                performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                                val pin = EditText(this@MainActivity).apply {
                                    hint = "Admin PIN"
                                    inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
                                }
                                AlertDialog.Builder(this@MainActivity).setTitle("Secure access")
                                    .setView(pin).setPositiveButton("UNLOCK") { _, _ ->
                                        if (pin.text.toString() == "1234") showAdminDialog()
                                        else Toast.makeText(this@MainActivity, "PIN si sahihi", Toast.LENGTH_SHORT).show()
                                    }.setNegativeButton("CANCEL", null).show()
                                logoTapCount = 0
                            }, 10_000L)
                        }
                        true
                    }
                    android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                        if (adminHoldTriggered) {
                            secretHandler.removeCallbacksAndMessages(null)
                            logoTapCount = 0
                        } else {
                            secretHandler.removeCallbacksAndMessages(null)
                            val now = android.os.SystemClock.elapsedRealtime()
                            logoTapCount = if (logoTapCount < 2 && now - lastLogoTapAt < 700L) logoTapCount + 1 else 1
                            lastLogoTapAt = now
                        }
                        true
                    }
                    else -> true
                }
            }
        }
        brand.addView(secretLogo, LinearLayout.LayoutParams(0, -2, 1f))
        brand.addView(TextView(this).apply {
            text = "MEDIA"; textSize = 12f; typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE); setPadding(12, 7, 12, 7); background = rounded(BLUE, 9)
        })
        root.addView(brand, matchWrap())

        root.addView(TextView(this).apply {
            text = "Your entertainment, one place."
            textSize = 13f; setTextColor(MUTED); setPadding(0, 3, 0, 14)
        }, matchWrap())

        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 18, 18, 18)
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF124C91.toInt(), 0xFF071426.toInt())).apply { cornerRadius = 20f }
        }
        hero.addView(TextView(this).apply {
            text = "ETUZA ORIGINAL  •  FEATURED"; textSize = 11f; typeface = Typeface.DEFAULT_BOLD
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
            text = "LOCAL HTTP STREAMING"; textSize = 12f; typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE); background = rounded(0xFF16805D.toInt(), 10)
            setOnClickListener { showLocalStreams() }
        }, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(7) })
        root.addView(settings, matchWrap())
        setContentView(pageScroll)
        if (!apiInput.text.isNullOrBlank()) fetchMedia(apiInput.text.toString().trim())
    }

    private fun showAdminDialog() {
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }
        fun field(hintText: String): EditText {
            val input = EditText(this).apply {
                hint = hintText
                setSingleLine(true)
                setTextColor(Color.WHITE)
                setHintTextColor(MUTED)
                textSize = 14f
                background = rounded(PANEL, 10)
                setPadding(dp(12), 0, dp(12), 0)
            }
            form.addView(input, LinearLayout.LayoutParams(-1, dp(48)).apply { bottomMargin = dp(8) })
            return input
        }

        form.addView(TextView(this).apply {
            text = "ONGEZA MEDIA KWENYE ETUZA"
            setTextColor(YELLOW)
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
        })
        val title = field("Jina la movie / series / game")
        val link = field("Telegram public post link")
        val category = field("Category: Movies, Series au Games")
        category.setText("Movies")
        val poster = field("Poster URL (optional)")
        val token = field("GitHub fine-grained token (weka mara moja)")
        token.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD

        val connectionStatus = TextView(this).apply {
            text = if (AdminTokenVault.load(this@MainActivity).isNullOrBlank()) "GitHub: haijaunganishwa" else "GitHub: token imehifadhiwa kwenye simu"
            textSize = 11f
            setTextColor(MUTED)
            setPadding(2, 0, 2, dp(6))
        }
        form.addView(Button(this).apply {
            text = "UNGANISHA GITHUB"
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(NAVY)
            background = rounded(YELLOW, 10)
            setOnClickListener {
                val candidate = token.text.toString().trim().ifBlank {
                    AdminTokenVault.load(this@MainActivity).orEmpty()
                }
                if (candidate.isBlank()) {
                    connectionStatus.text = "Weka GitHub token ili kuunganisha."
                    connectionStatus.setTextColor(0xFFFF7777.toInt())
                    return@setOnClickListener
                }
                connectionStatus.text = "Inathibitisha GitHub token na ruhusa..."
                setTextColor(NAVY)
                Thread {
                    try {
                        val request = Request.Builder()
                            .url("$GITHUB_CONTENTS_API?ref=$CATALOG_BRANCH")
                            .header("Accept", "application/vnd.github+json")
                            .header("Authorization", "Bearer $candidate")
                            .header("X-GitHub-Api-Version", "2022-11-28")
                            .header("User-Agent", "ETUZA-Media-Downloader")
                            .get()
                            .build()
                        http.newCall(request).execute().use { response ->
                            val body = response.body?.string().orEmpty()
                            if (!response.isSuccessful) {
                                throw Exception(githubError(response.code, body))
                            }
                            val file = JSONObject(body)
                            if (file.optString("sha").isBlank()) {
                                throw Exception("GitHub imejibu bila taarifa ya catalog.json.")
                            }
                        }
                        AdminTokenVault.save(this@MainActivity, candidate)
                        runOnUiThread {
                            connectionStatus.text = "IMEUNGANISHWA ✓ Token imehifadhiwa salama. Sasa unaweza Publish."
                            connectionStatus.setTextColor(0xFF55DDAA.toInt())
                            status.text = "GitHub admin imeunganishwa kikamilifu."
                        }
                    } catch (e: Exception) {
                        runOnUiThread {
                            connectionStatus.text = "Muunganisho umeshindikana: ${e.message}"
                            connectionStatus.setTextColor(0xFFFF7777.toInt())
                        }
                    }
                }.start()
            }
        }, LinearLayout.LayoutParams(-1, dp(44)).apply { bottomMargin = dp(7) })
        form.addView(connectionStatus)
        form.addView(TextView(this).apply {
            text = "Token inasimbwa na Android Keystore kwenye simu hii. Ruhusa: repository mziki-movie-game pekee → Contents: Read and write. Usiishiriki na mtu."
            textSize = 11f
            setTextColor(MUTED)
            setPadding(2, 0, 2, dp(6))
        })

        AlertDialog.Builder(this).setTitle("ETUZA ADMIN").setView(form)
            .setNegativeButton("CANCEL", null)
            .setPositiveButton("PUBLISH") { _, _ ->
                val name = title.text.toString().trim()
                val telegram = link.text.toString().trim()
                val type = category.text.toString().trim().ifBlank { "Movies" }
                val cover = poster.text.toString().trim()
                val enteredToken = token.text.toString().trim()
                val adminToken = enteredToken.ifBlank { AdminTokenVault.load(this@MainActivity).orEmpty() }

                if (name.isBlank() || !nativeValidateTelegramLink(telegram)) {
                    status.text = "Weka jina na Telegram public post link sahihi."
                    return@setPositiveButton
                }
                if (adminToken.isBlank()) {
                    status.text = "Weka GitHub fine-grained token mara ya kwanza ili kuunganisha admin."
                    return@setPositiveButton
                }

                val item = JSONObject()
                    .put("title", name)
                    .put("category", type)
                    .put("telegram_url", telegram)
                if (cover.startsWith("https://")) item.put("poster_url", cover)

                publishCatalogueItem(item, adminToken, enteredToken.isNotBlank())
            }.show()
    }

    private fun publishCatalogueItem(item: JSONObject, adminToken: String, saveTokenAfterSuccess: Boolean) {
        status.text = "Inachapisha media moja kwa moja kwenye ETUZA catalogue..."
        Thread {
            try {
                val headers = Request.Builder()
                    .header("Accept", "application/vnd.github+json")
                    .header("Authorization", "Bearer $adminToken")
                    .header("X-GitHub-Api-Version", "2022-11-28")
                    .header("User-Agent", "ETUZA-Media-Downloader")

                val getRequest = headers
                    .url("$GITHUB_CONTENTS_API?ref=$CATALOG_BRANCH")
                    .get()
                    .build()
                val currentText = http.newCall(getRequest).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        throw Exception("GitHub API HTTP ${response.code}: ${body.take(140)}")
                    }
                    body
                }
                val currentFile = JSONObject(currentText)
                // Save a newly entered token as soon as GitHub confirms repository access.
                // This prevents re-entry when a later catalogue update fails.
                if (saveTokenAfterSuccess) {
                    AdminTokenVault.save(this@MainActivity, adminToken)
                }
                val blobSha = currentFile.optString("sha")
                if (blobSha.isBlank()) throw Exception("GitHub haikurudisha SHA ya catalog.json.")

                val encodedCurrent = currentFile.optString("content").replace(Regex("\\s"), "")
                if (encodedCurrent.isBlank()) throw Exception("GitHub imerudisha catalogue tupu.")
                val currentBytes = Base64.decode(encodedCurrent, Base64.DEFAULT)
                val currentCatalog = JSONObject(String(currentBytes, Charsets.UTF_8))
                val items = currentCatalog.optJSONArray("items") ?: JSONArray()
                items.put(item)
                currentCatalog.put("version", currentCatalog.optInt("version", 1))
                    .put("items", items)

                val payload = currentCatalog.toString(2)
                val update = JSONObject()
                    .put("message", "ETUZA: publish media - ${item.optString("title")}")
                    .put("content", Base64.encodeToString(payload.toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
                    .put("sha", blobSha)
                    .put("branch", CATALOG_BRANCH)

                val putRequest = Request.Builder()
                    .url(GITHUB_CONTENTS_API)
                    .header("Accept", "application/vnd.github+json")
                    .header("Authorization", "Bearer $adminToken")
                    .header("X-GitHub-Api-Version", "2022-11-28")
                    .header("User-Agent", "ETUZA-Media-Downloader")
                    .put(update.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()

                val publishedText = http.newCall(putRequest).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        throw Exception("Publish imekataliwa (HTTP ${response.code}): ${body.take(180)}")
                    }
                    body
                }
                val commitSha = JSONObject(publishedText)
                    .optJSONObject("commit")?.optString("sha").orEmpty()

                runOnUiThread {
                    status.text = "PUBLISHED ✓ ${item.optString("title")} imeongezwa. ${if (commitSha.isNotBlank()) "Commit: ${commitSha.take(7)}" else ""}"
                    fetchMedia(CATALOG_URL)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    status.text = "Publish imeshindikana: ${e.message}. Hakiki token na ruhusa ya Contents: Read and write."
                }
            }
        }.start()
    }

    private fun githubError(code: Int, body: String): String {
        val detail = try {
            JSONObject(body).optString("message").ifBlank { body.take(160) }
        } catch (_: Exception) {
            body.take(160)
        }
        val hint = when (code) {
            401 -> "Token si sahihi, ime-expire au imefutwa."
            403 -> "GitHub imekataa ruhusa. Hakikisha Contents: Read and write na token haijafikia rate limit."
            404 -> "Repository, branch au catalog.json haionekani kwa token hii."
            409, 422 -> "GitHub imegundua mgongano wa toleo au ombi lisilokubalika. Jaribu tena."
            else -> "HTTP $code"
        }
        return "$hint ($detail)"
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
