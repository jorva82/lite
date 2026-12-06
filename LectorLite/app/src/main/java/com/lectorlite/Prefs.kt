package com.lectorlite

import android.content.Context

class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("lector", Context.MODE_PRIVATE)

    var theme: Int
        get() = sp.getInt("theme", 0)
        set(v) { sp.edit().putInt("theme", v).apply() }
    var fontPx: Int
        get() = sp.getInt("font", 19)
        set(v) { sp.edit().putInt("font", v.coerceIn(12, 40)).apply() }
    var rtl: Boolean
        get() = sp.getBoolean("rtl", false)
        set(v) { sp.edit().putBoolean("rtl", v).apply() }

    fun fitWidth(pdf: Boolean) = sp.getBoolean(if (pdf) "fit_pdf" else "fit_comic", pdf)
    fun setFitWidth(pdf: Boolean, v: Boolean) {
        sp.edit().putBoolean(if (pdf) "fit_pdf" else "fit_comic", v).apply()
    }

    fun save(key: String, a: Int, f: Float, pct: Float) {
        sp.edit().putInt("a:$key", a).putFloat("f:$key", f).putFloat("p:$key", pct).apply()
    }
    fun a(key: String) = sp.getInt("a:$key", 0)
    fun f(key: String) = sp.getFloat("f:$key", 0f)
    fun pct(key: String) = sp.getFloat("p:$key", 0f)

    fun recent(): List<Pair<String, String>> =
        (sp.getString("recent", "") ?: "").split("\n").filter { it.contains('\t') }
            .map { it.substringBefore('\t') to it.substringAfter('\t') }

    private fun store(l: List<Pair<String, String>>) {
        sp.edit().putString("recent", l.take(30).joinToString("\n") {
            it.first + "\t" + it.second.replace('\n', ' ').replace('\t', ' ')
        }).apply()
    }
    fun touch(uri: String, title: String) {
        store(listOf(uri to title) + recent().filter { it.first != uri })
    }
    fun remove(uri: String) { store(recent().filter { it.first != uri }) }
}
