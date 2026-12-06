package com.lectorlite

import android.app.Activity
import android.app.AlertDialog
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.util.LruCache
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.concurrent.Executors

class ReaderActivity : Activity() {
    private companion object {
        const val BASE = "https://epub.local/"
        const val FRAC_JS =
            "(function(){var m=document.documentElement.scrollHeight-innerHeight;return m>0?scrollY/m:0;})()"
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    }

    private lateinit var prefs: Prefs
    private lateinit var uri: Uri
    private lateinit var key: String
    private var name = ""
    private lateinit var root: FrameLayout
    private lateinit var bar: LinearLayout
    private lateinit var seek: SeekBar
    private lateinit var info: TextView
    private lateinit var status: TextView

    private var pv: PageView? = null
    private var web: WebView? = null
    private var source: PageSource? = null
    private var epub: EpubBook? = null
    private var opened: Opened? = null
    private var isPdf = false
    private var isEpub = false

    private var page = 0
    private var token = 0
    private var chapter = 0
    private var fraction = 0f
    private var pendingFraction = 0f
    private var pendingAnchor: String? = null
    private var loadToken = 0
    private var moved = false

    private val io = Executors.newSingleThreadExecutor()
    private val cache = object : LruCache<Int, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: Int, value: Bitmap) = value.byteCount
    }

    private fun dp(x: Int) = (x * resources.displayMetrics.density).toInt()
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        prefs = Prefs(this)
        val u = intent?.data
        if (u == null) { finish(); return }
        uri = u
        try {
            contentResolver.takePersistableUriPermission(u, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Exception) {}
        name = Util.displayName(this, u)
        key = u.toString()
        prefs.touch(key, name)
        buildUi()
        openBook()
    }

    // ---------- Interfaz ----------

    private fun buildUi() {
        root = FrameLayout(this)
        status = TextView(this).apply {
            textSize = 16f
            gravity = Gravity.CENTER
            text = "Abriendo…"
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }
        root.addView(status, FrameLayout.LayoutParams(MATCH, MATCH))
        info = TextView(this).apply { setTextColor(Color.WHITE); textSize = 14f }
        seek = SeekBar(this)
        val menu = Button(this).apply { text = "Menú"; setOnClickListener { showMenu() } }
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(seek, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(menu)
        }
        bar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setBackgroundColor(0xE6202020.toInt())
            visibility = View.GONE
            addView(info)
            addView(row)
        }
        root.addView(bar, FrameLayout.LayoutParams(MATCH, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        setContentView(root)
        applyTheme()
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, user: Boolean) { if (user) info.text = infoText(p) }
            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) { jump(s.progress) }
        })
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
    }

    private fun bgColor() = when (prefs.theme) {
        1 -> 0xFFF4ECD8.toInt()
        2 -> Color.BLACK
        else -> Color.WHITE
    }

    private fun fgColor() = when (prefs.theme) {
        1 -> 0xFF3B3226.toInt()
        2 -> 0xFFC8C8C8.toInt()
        else -> 0xFF111111.toInt()
    }

    private fun applyTheme() {
        val bg = bgColor()
        root.setBackgroundColor(bg)
        pv?.let { it.setBackgroundColor(bg); it.setFilter(if (isPdf) prefs.theme else 0) }
        web?.setBackgroundColor(bg)
        status.setTextColor(fgColor())
    }

    private fun fail(msg: String) {
        status.text = msg
        status.visibility = View.VISIBLE
    }

    private fun infoText(p: Int): String =
        if (isEpub) "$name\nCapítulo ${p + 1} / ${epub?.spine?.size ?: 0}  ·  ${(prefs.pct(key) * 100).toInt()} %"
        else "$name\nPágina ${p + 1} / ${source?.count ?: 0}"

    // ---------- Apertura ----------

    private fun openBook() {
        val ext = name.substringAfterLast('.', "").lowercase()
        io.execute {
            try {
                when (ext) {
                    "pdf" -> {
                        isPdf = true
                        val s = PdfSource(Util.seekablePfd(this, uri))
                        runOnUiThread { startImages(s) }
                    }
                    "epub" -> {
                        isEpub = true
                        val o = Util.openZip(this, uri)
                        val b = EpubBook(o.zip)
                        runOnUiThread { startEpub(o, b) }
                    }
                    "cbz", "cbr", "zip", "rar" -> {
                        val rar = Util.isRar(this, uri)
                        runOnUiThread {
                            status.text = if (rar) "Extrayendo CBR (solo la primera vez)…" else "Preparando cómic…"
                        }
                        val s = if (rar) Sources.rar(this, uri) else Sources.zip(this, uri)
                        runOnUiThread { startImages(s) }
                    }
                    else -> throw IOException("Formato no compatible: .$ext")
                }
            } catch (t: Throwable) {
                runOnUiThread { fail("No se pudo abrir el archivo:\n${t.message ?: t.javaClass.simpleName}") }
            }
        }
    }

    // ---------- PDF / cómics ----------

    private fun startImages(s: PageSource) {
        source = s
        if (s.count == 0) { fail("El archivo no contiene páginas."); return }
        val v = PageView(this)
        v.fitWidth = prefs.fitWidth(isPdf)
        v.onTap = { z -> tap(z) }
        pv = v
        root.addView(v, 0, FrameLayout.LayoutParams(MATCH, MATCH))
        status.visibility = View.GONE
        page = prefs.a(key).coerceIn(0, s.count - 1)
        seek.max = s.count - 1
        applyTheme()
        v.post { showPage(page, false) }
    }

    private fun showPage(i: Int, bottom: Boolean) {
        val s = source ?: return
        val v = pv ?: return
        if (i < 0 || i >= s.count) return
        if (v.width == 0) { v.post { showPage(i, bottom) }; return }
        page = i
        seek.progress = i
        prefs.save(key, i, 0f, if (s.count > 1) i.toFloat() / (s.count - 1) else 1f)
        info.text = infoText(i)
        val t = ++token
        val hit = cache.get(i)
        if (hit != null) { v.setBitmap(hit, bottom); prefetch(i + 1); return }
        val tw = (v.width * 1.4f).toInt()
        val th = (v.height * 1.4f).toInt()
        val fw = v.fitWidth
        io.execute {
            if (t != token) return@execute
            try {
                val b = s.render(i, tw, th, fw)
                cache.put(i, b)
                runOnUiThread { if (t == token) { v.setBitmap(b, bottom); prefetch(i + 1) } }
            } catch (e: Throwable) {
                runOnUiThread { toast("Error al mostrar la página: ${e.message}") }
            }
        }
    }

    private fun prefetch(i: Int) {
        val s = source ?: return
        val v = pv ?: return
        if (i >= s.count || cache.get(i) != null) return
        val tw = (v.width * 1.4f).toInt()
        val th = (v.height * 1.4f).toInt()
        val fw = v.fitWidth
        io.execute {
            try { if (cache.get(i) == null) cache.put(i, s.render(i, tw, th, fw)) } catch (_: Throwable) {}
        }
    }

    private fun toggleFit() {
        val v = pv ?: return
        v.fitWidth = !v.fitWidth
        prefs.setFitWidth(isPdf, v.fitWidth)
        cache.evictAll()
        showPage(page, false)
    }

    // ---------- EPUB ----------

    private fun epubCss(): String {
        val bg = String.format("#%06X", 0xFFFFFF and bgColor())
        val fg = String.format("#%06X", 0xFFFFFF and fgColor())
        val px = prefs.fontPx
        return "html{background:$bg !important;scroll-behavior:auto !important}" +
            "body{background:$bg !important;color:$fg !important;font-size:${px}px !important;" +
            "line-height:1.55 !important;margin:0 !important;padding:14px 18px !important;" +
            "text-align:left !important;overflow-wrap:break-word}" +
            "body *{color:$fg !important;background-color:transparent !important;max-width:100% !important}" +
            "p,div,li,span,td,blockquote{font-size:inherit !important}" +
            "a{text-decoration:underline}img,svg{max-width:100% !important;height:auto !important}"
    }

    private fun startEpub(o: Opened, b: EpubBook) {
        opened = o
        epub = b
        if (b.spine.isEmpty()) { fail("El EPUB no tiene capítulos legibles."); return }
        if (b.title.isNotBlank()) name = b.title
        val w = WebView(this)
        w.settings.apply {
            javaScriptEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            builtInZoomControls = false
            setSupportZoom(false)
            cacheMode = WebSettings.LOAD_NO_CACHE
        }
        w.isVerticalScrollBarEnabled = false
        w.overScrollMode = View.OVER_SCROLL_NEVER
        w.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                val u = request?.url
                val empty = ByteArrayInputStream(ByteArray(0))
                if (u == null || u.host != "epub.local") return WebResourceResponse("text/plain", "UTF-8", empty)
                return b.serve(u.path.orEmpty().removePrefix("/"), epubCss())
                    ?: WebResourceResponse("text/plain", "UTF-8", 404, "Not found", emptyMap(), empty)
            }

            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val u = request?.url ?: return true
                if (u.host == "epub.local") {
                    val idx = b.spine.indexOf(u.path.orEmpty().removePrefix("/"))
                    if (idx >= 0) loadChapter(idx, 0f, u.fragment)
                }
                return true
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                val t = loadToken
                applyScroll(t)
                view?.postDelayed({ applyScroll(t) }, 600)
            }
        }
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var sx = 0f
        var sy = 0f
        var tapOk = false
        w.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { sx = e.x; sy = e.y; tapOk = true }
                MotionEvent.ACTION_MOVE -> if (Math.abs(e.x - sx) > slop || Math.abs(e.y - sy) > slop) {
                    tapOk = false; moved = true
                }
                MotionEvent.ACTION_UP -> if (tapOk && e.eventTime - e.downTime < 400) {
                    val t = (v as WebView).hitTestResult.type
                    if (t != WebView.HitTestResult.SRC_ANCHOR_TYPE && t != WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) {
                        tap(if (e.x < v.width * 0.3f) -1 else if (e.x > v.width * 0.7f) 1 else 0)
                    }
                }
            }
            false
        }
        web = w
        root.addView(w, 0, FrameLayout.LayoutParams(MATCH, MATCH))
        status.visibility = View.GONE
        seek.max = b.spine.size - 1
        applyTheme()
        loadChapter(prefs.a(key).coerceIn(0, b.spine.size - 1), prefs.f(key), null)
    }

    private fun loadChapter(i: Int, f: Float, anchor: String?) {
        val b = epub ?: return
        if (i < 0 || i >= b.spine.size) return
        chapter = i
        pendingFraction = f
        pendingAnchor = anchor
        fraction = f.coerceAtLeast(0f)
        moved = false
        loadToken++
        seek.progress = i
        info.text = infoText(i)
        web?.loadUrl(BASE + Uri.encode(b.spine[i], "/"))
    }

    private fun applyScroll(t: Int) {
        if (t != loadToken || moved) return
        val a = pendingAnchor
        val js = if (a != null)
            "(function(){var a=${JSONObject.quote(a)};var e=document.getElementById(a)||document.getElementsByName(a)[0];if(e)e.scrollIntoView();})()"
        else
            "(function(){var m=document.documentElement.scrollHeight-innerHeight;var f=$pendingFraction;scrollTo(0,f<0?m:m*f);})()"
        web?.evaluateJavascript(js, null)
    }

    private fun epubTurn(dir: Int) {
        val w = web ?: return
        val b = epub ?: return
        moved = true
        val js = if (dir > 0)
            "(function(){var m=document.documentElement.scrollHeight-innerHeight;if(m<=2||scrollY>=m-2)return -1;scrollBy(0,Math.round(innerHeight*0.92));return Math.min(1,scrollY/m);})()"
        else
            "(function(){var m=document.documentElement.scrollHeight-innerHeight;if(scrollY<=1)return -1;scrollBy(0,-Math.round(innerHeight*0.92));return m>0?scrollY/m:0;})()"
        w.evaluateJavascript(js) { r ->
            val f = r?.toFloatOrNull() ?: return@evaluateJavascript
            if (f < 0f) {
                if (dir > 0) {
                    if (chapter + 1 < b.spine.size) loadChapter(chapter + 1, 0f, null) else toast("Fin del libro")
                } else if (chapter > 0) loadChapter(chapter - 1, -1f, null)
            } else {
                fraction = f
                saveEpub()
            }
        }
    }

    private fun saveEpub() {
        val n = epub?.spine?.size ?: return
        prefs.save(key, chapter, fraction, ((chapter + fraction) / n).coerceIn(0f, 1f))
        info.text = infoText(chapter)
    }

    private fun reloadEpub() {
        val w = web ?: return
        w.evaluateJavascript(FRAC_JS) { r -> loadChapter(chapter, r?.toFloatOrNull() ?: fraction, null) }
    }

    private fun showToc() {
        val b = epub ?: return
        val entries: List<Pair<String, Int>> =
            if (b.toc.isNotEmpty()) b.toc else b.spine.indices.map { "Capítulo ${it + 1}" to it }
        AlertDialog.Builder(this)
            .setItems(entries.map { it.first }.toTypedArray()) { _, i -> loadChapter(entries[i].second, 0f, null) }
            .show()
    }

    // ---------- Navegación común ----------

    private fun tap(z: Int) {
        if (z == 0 || bar.visibility == View.VISIBLE) {
            bar.visibility = if (bar.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            return
        }
        val forward = if (!isEpub && !isPdf && prefs.rtl) z < 0 else z > 0
        if (forward) next() else prev()
    }

    private fun next() {
        if (isEpub) { epubTurn(1); return }
        if (pv?.scrollStep(1) == true) return
        val s = source ?: return
        if (page + 1 < s.count) showPage(page + 1, false) else toast("Fin")
    }

    private fun prev() {
        if (isEpub) { epubTurn(-1); return }
        if (pv?.scrollStep(-1) == true) return
        if (page > 0) showPage(page - 1, true)
    }

    private fun jump(p: Int) {
        if (isEpub) loadChapter(p, 0f, null) else showPage(p, false)
    }

    private fun showMenu() {
        bar.visibility = View.GONE
        val items = ArrayList<Pair<String, () -> Unit>>()
        fun add(label: String, action: () -> Unit) { items.add(label to action) }
        add("Tema: ${listOf("Día", "Sepia", "Noche")[prefs.theme]}  (cambiar)") {
            prefs.theme = (prefs.theme + 1) % 3
            applyTheme()
            if (isEpub) reloadEpub()
        }
        if (isEpub) {
            add("Letra más grande") { prefs.fontPx += 2; reloadEpub() }
            add("Letra más pequeña") { prefs.fontPx -= 2; reloadEpub() }
            add("Índice") { showToc() }
        } else {
            add("Ajuste: ${if (pv?.fitWidth == true) "al ancho" else "página completa"}  (cambiar)") { toggleFit() }
            if (!isPdf) add("Dirección: ${if (prefs.rtl) "derecha a izquierda (manga)" else "izquierda a derecha"}  (cambiar)") {
                prefs.rtl = !prefs.rtl
            }
        }
        AlertDialog.Builder(this)
            .setItems(items.map { it.first }.toTypedArray()) { _, i -> items[i].second() }
            .show()
    }

    // ---------- Ciclo de vida ----------

    override fun onPause() {
        super.onPause()
        if (isEpub) {
            saveEpub()
            web?.evaluateJavascript(FRAC_JS) { r -> r?.toFloatOrNull()?.let { fraction = it; saveEpub() } }
        }
    }

    override fun onBackPressed() {
        if (bar.visibility == View.VISIBLE) bar.visibility = View.GONE else super.onBackPressed()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!isEpub) {
            cache.evictAll()
            pv?.postDelayed({ showPage(page, false) }, 250)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        io.shutdownNow()
        try { source?.close() } catch (_: Exception) {}
        try { opened?.close() } catch (_: Exception) {}
        web?.destroy()
    }
}
