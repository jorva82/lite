package com.lectorlite

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

class Opened(val zip: ZipFile, private val pfd: ParcelFileDescriptor?) : Closeable {
    override fun close() {
        try { zip.close() } catch (_: Exception) {}
        try { pfd?.close() } catch (_: Exception) {}
    }
}

object Util {
    fun displayName(ctx: Context, uri: Uri): String {
        try {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val n = c.getString(0)
                    if (!n.isNullOrEmpty()) return n
                }
            }
        } catch (_: Exception) {}
        return uri.lastPathSegment ?: "libro"
    }

    private fun size(ctx: Context, uri: Uri): Long {
        try {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) return c.getLong(0)
            }
        } catch (_: Exception) {}
        return -1L
    }

    /** Copia el archivo a la caché (solo si no está ya copiado). Se guarda una sola copia. */
    fun cachedCopy(ctx: Context, uri: Uri): File {
        val f = File(ctx.cacheDir, "book_" + uri.toString().hashCode())
        ctx.cacheDir.listFiles()?.filter { it.name.startsWith("book_") && it.name != f.name }?.forEach { it.delete() }
        val s = size(ctx, uri)
        if (f.exists() && s > 0 && f.length() == s) return f
        val tmp = File(f.path + ".tmp")
        (ctx.contentResolver.openInputStream(uri) ?: throw IOException("No se pudo leer el archivo")).use { i ->
            tmp.outputStream().use { o -> i.copyTo(o, 64 * 1024) }
        }
        f.delete()
        tmp.renameTo(f)
        return f
    }

    /** Descriptor con acceso aleatorio (necesario para PdfRenderer). */
    fun seekablePfd(ctx: Context, uri: Uri): ParcelFileDescriptor {
        val pfd = ctx.contentResolver.openFileDescriptor(uri, "r") ?: throw IOException("No se pudo abrir")
        try {
            Os.lseek(pfd.fileDescriptor, 0, OsConstants.SEEK_CUR)
            return pfd
        } catch (e: ErrnoException) {
            pfd.close()
        }
        return ParcelFileDescriptor.open(cachedCopy(ctx, uri), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    /** Abre un ZIP (EPUB/CBZ): intenta la vía rápida y, si no, usa una copia en caché. */
    fun openZip(ctx: Context, uri: Uri): Opened {
        val pfd = ctx.contentResolver.openFileDescriptor(uri, "r")
        if (pfd != null) {
            try {
                return Opened(ZipFile(File("/proc/self/fd/" + pfd.fd)), pfd)
            } catch (e: Exception) {
                pfd.close()
            }
        }
        return Opened(ZipFile(cachedCopy(ctx, uri)), null)
    }

    fun isRar(ctx: Context, uri: Uri): Boolean {
        val s = ctx.contentResolver.openInputStream(uri) ?: return false
        return s.use {
            val b = ByteArray(4)
            it.read(b) == 4 && b[0] == 'R'.code.toByte() && b[1] == 'a'.code.toByte()
        }
    }

    fun isImage(path: String): Boolean {
        val p = path.lowercase().replace('\\', '/')
        if (p.startsWith("__macosx/") || p.split('/').any { it.startsWith(".") }) return false
        return p.endsWith(".jpg") || p.endsWith(".jpeg") || p.endsWith(".png") ||
            p.endsWith(".webp") || p.endsWith(".gif") || p.endsWith(".bmp")
    }

    fun natural(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val ca = a[i]
            val cb = b[j]
            if (ca.isDigit() && cb.isDigit()) {
                var si = i
                while (si < a.length && a[si].isDigit()) si++
                var sj = j
                while (sj < b.length && b[sj].isDigit()) sj++
                val na = a.substring(i, si).trimStart('0')
                val nb = b.substring(j, sj).trimStart('0')
                if (na.length != nb.length) return na.length - nb.length
                val c = na.compareTo(nb)
                if (c != 0) return c
                i = si
                j = sj
            } else {
                val c = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (c != 0) return c
                i++
                j++
            }
        }
        return (a.length - i) - (b.length - j)
    }
}
