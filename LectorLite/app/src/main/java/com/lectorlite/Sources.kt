package com.lectorlite

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.github.junrar.Junrar
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream

/** Una fuente de páginas como imagen (PDF o cómic). */
interface PageSource : Closeable {
    val count: Int
    fun render(index: Int, tw: Int, th: Int, fitWidth: Boolean): Bitmap
}

class PdfSource(private val pfd: ParcelFileDescriptor) : PageSource {
    private val r = PdfRenderer(pfd)
    override val count: Int get() = r.pageCount

    @Synchronized
    override fun render(index: Int, tw: Int, th: Int, fitWidth: Boolean): Bitmap {
        val p = r.openPage(index)
        try {
            val s = if (fitWidth) tw.toFloat() / p.width
            else minOf(tw.toFloat() / p.width, th.toFloat() / p.height)
            val bmp = Bitmap.createBitmap(
                maxOf(1, (p.width * s).toInt()), maxOf(1, (p.height * s).toInt()), Bitmap.Config.ARGB_8888
            )
            bmp.eraseColor(Color.WHITE)
            p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            return bmp
        } finally {
            p.close()
        }
    }

    @Synchronized
    override fun close() {
        try { r.close() } catch (_: Exception) {}
        try { pfd.close() } catch (_: Exception) {}
    }
}

/** Páginas de cómic: decodifica reduciendo la imagen y usando RGB_565 para ahorrar RAM. */
class ImageSource(
    private val n: Int,
    private val opener: (Int) -> InputStream,
    private val closer: () -> Unit
) : PageSource {
    override val count: Int get() = n

    override fun render(index: Int, tw: Int, th: Int, fitWidth: Boolean): Bitmap {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        opener(index).use { BitmapFactory.decodeStream(it, null, o) }
        var s = 1
        while (true) {
            val w2 = o.outWidth / (s * 2)
            val h2 = o.outHeight / (s * 2)
            val ok = if (fitWidth) w2 >= tw else (w2 >= tw && h2 >= th)
            if (ok) s *= 2 else break
        }
        val d = BitmapFactory.Options().apply {
            inSampleSize = s
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return opener(index).use { BitmapFactory.decodeStream(it, null, d) }
            ?: throw IOException("Imagen inválida")
    }

    override fun close() = closer()
}

object Sources {
    fun zip(ctx: Context, uri: Uri): PageSource {
        val o = Util.openZip(ctx, uri)
        val names = o.zip.entries().asSequence()
            .filter { !it.isDirectory && Util.isImage(it.name) }
            .map { it.name }
            .sortedWith(Comparator { a, b -> Util.natural(a, b) })
            .toList()
        return ImageSource(names.size, { o.zip.getInputStream(o.zip.getEntry(names[it])) }, { o.close() })
    }

    /** CBR: se extrae una vez a la caché (solo se guarda un cómic a la vez). */
    fun rar(ctx: Context, uri: Uri): PageSource {
        val base = File(ctx.cacheDir, "cbr")
        val dir = File(base, Integer.toHexString(uri.toString().hashCode()))
        val ok = File(dir, ".ok")
        if (!ok.exists()) {
            base.deleteRecursively()
            dir.mkdirs()
            (ctx.contentResolver.openInputStream(uri) ?: throw IOException("No se pudo leer el archivo")).use {
                Junrar.extract(it, dir)
            }
            ok.writeText("1")
        }
        val files = dir.walkTopDown()
            .filter { it.isFile && Util.isImage(it.relativeTo(dir).path) }
            .sortedWith(Comparator { a, b -> Util.natural(a.path, b.path) })
            .toList()
        return ImageSource(files.size, { files[it].inputStream() }, {})
    }
}
