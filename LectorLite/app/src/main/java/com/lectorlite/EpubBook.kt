package com.lectorlite

import android.net.Uri
import android.text.Html
import android.util.Xml
import android.webkit.WebResourceResponse
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.zip.ZipFile

/** Lectura mínima de EPUB: orden de capítulos (spine), índice y servir archivos al WebView. */
class EpubBook(private val zip: ZipFile) {
    val spine = ArrayList<String>()
    val toc = ArrayList<Pair<String, Int>>()
    var title = ""

    init {
        val container = String(read("META-INF/container.xml") ?: throw IOException("EPUB inválido"), Charsets.UTF_8)
        val opf = Regex("full-path\\s*=\\s*[\"']([^\"']+)[\"']").find(container)?.groupValues?.get(1)
            ?: throw IOException("EPUB sin archivo OPF")
        val dir = opf.substringBeforeLast('/', "")
        val manifest = HashMap<String, String>()
        val ids = ArrayList<String>()
        var nav: String? = null
        var ncx: String? = null

        val p = Xml.newPullParser()
        p.setInput(ByteArrayInputStream(read(opf) ?: throw IOException("EPUB sin archivo OPF")), null)
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG) {
                when (p.name.substringAfter(':')) {
                    "item" -> {
                        val id = p.getAttributeValue(null, "id") ?: ""
                        val href = p.getAttributeValue(null, "href") ?: ""
                        val props = p.getAttributeValue(null, "properties") ?: ""
                        val type = p.getAttributeValue(null, "media-type") ?: ""
                        manifest[id] = href
                        if (props.split(' ').contains("nav")) nav = href
                        if (type == "application/x-dtbncx+xml") ncx = href
                    }
                    "itemref" -> {
                        val idref = p.getAttributeValue(null, "idref")
                        if (idref != null) ids.add(idref)
                    }
                    "title" -> if (title.isEmpty()) {
                        title = try { p.nextText().trim() } catch (e: Exception) { "" }
                    }
                }
            }
            ev = p.next()
        }
        for (id in ids) {
            val h = manifest[id] ?: continue
            val path = resolve(dir, h)
            if (zip.getEntry(path) != null) spine.add(path)
        }
        val tocHref = nav ?: ncx
        if (tocHref != null) {
            try { loadToc(resolve(dir, tocHref)) } catch (e: Exception) {}
        }
    }

    private fun read(name: String): ByteArray? {
        val e = zip.getEntry(name) ?: return null
        return zip.getInputStream(e).use { it.readBytes() }
    }

    private fun resolve(dir: String, href: String): String {
        val h = Uri.decode(href.substringBefore('#'))
        val parts = ArrayList<String>()
        for (s in (if (dir.isEmpty()) h else "$dir/$h").split('/')) {
            when (s) {
                "", "." -> {}
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.size - 1)
                else -> parts.add(s)
            }
        }
        return parts.joinToString("/")
    }

    private fun loadToc(path: String) {
        val txt = String(read(path) ?: return, Charsets.UTF_8)
        val dir = path.substringBeforeLast('/', "")
        val pairs = ArrayList<Pair<String, String>>()
        if (path.endsWith(".ncx", true)) {
            val tx = Regex("<text[^>]*>(.*?)</text>", RegexOption.DOT_MATCHES_ALL)
            val src = Regex("<content[^>]*src\\s*=\\s*\"([^\"]*)\"")
            for (chunk in txt.split("<navPoint").drop(1)) {
                val l = tx.find(chunk)?.groupValues?.get(1)
                val s = src.find(chunk)?.groupValues?.get(1)
                if (l != null && s != null) pairs.add(l to s)
            }
        } else {
            val start = Regex("epub:type\\s*=\\s*\"[^\"]*toc[^\"]*\"").find(txt)?.range?.first ?: 0
            val end = txt.indexOf("</nav>", start).let { if (it < 0) txt.length else it }
            val a = Regex("<a[^>]*href\\s*=\\s*\"([^\"]*)\"[^>]*>(.*?)</a>", RegexOption.DOT_MATCHES_ALL)
            for (m in a.findAll(txt.substring(start, end))) pairs.add(m.groupValues[2] to m.groupValues[1])
        }
        for ((label, href) in pairs) {
            val idx = spine.indexOf(resolve(dir, href))
            if (idx >= 0) {
                val clean = Html.fromHtml(label).toString().replace(Regex("\\s+"), " ").trim()
                if (clean.isNotEmpty()) toc.add(clean to idx)
            }
        }
    }

    private fun mime(path: String) = when (path.substringAfterLast('.', "").lowercase()) {
        "xhtml", "html", "htm" -> "text/html"
        "css" -> "text/css"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "gif" -> "image/gif"
        "svg" -> "image/svg+xml"
        "webp" -> "image/webp"
        "ttf" -> "font/ttf"
        "otf" -> "font/otf"
        "woff" -> "font/woff"
        "woff2" -> "font/woff2"
        else -> "application/octet-stream"
    }

    /** Entrega un archivo del EPUB; a los capítulos les inyecta el estilo del lector y bloquea scripts. */
    fun serve(path: String, css: String): WebResourceResponse? {
        val e = zip.getEntry(path) ?: return null
        val type = mime(path)
        if (type != "text/html") return WebResourceResponse(type, null, zip.getInputStream(e))
        var html = zip.getInputStream(e).use { String(it.readBytes(), Charsets.UTF_8) }
        val csp = "<meta http-equiv=\"Content-Security-Policy\" content=\"script-src 'none'\">" +
            "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
        val head = Regex("<head(\\s[^>]*)?>", RegexOption.IGNORE_CASE).find(html)
        html = if (head != null) html.substring(0, head.range.last + 1) + csp + html.substring(head.range.last + 1)
        else csp + html
        val close = html.indexOf("</head>", ignoreCase = true)
        val style = "<style>$css</style>"
        html = if (close >= 0) html.substring(0, close) + style + html.substring(close) else html + style
        return WebResourceResponse(type, "UTF-8", ByteArrayInputStream(html.toByteArray(Charsets.UTF_8)))
    }
}
