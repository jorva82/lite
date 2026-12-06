package com.lectorlite

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var list: ListView
    private var items = listOf<Pair<String, String>>()

    private fun dp(x: Int) = (x * resources.displayMetrics.density).toInt()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        prefs = Prefs(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        val open = Button(this).apply {
            text = "Abrir libro (PDF, EPUB, CBZ, CBR)"
            setOnClickListener { pick() }
        }
        val hint = TextView(this).apply {
            text = "Recientes (mantén pulsado para quitar de la lista)"
            setPadding(0, dp(16), 0, dp(4))
        }
        list = ListView(this)
        root.addView(open)
        root.addView(hint)
        root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        list.setOnItemClickListener { _, _, pos, _ -> openBook(items[pos].first) }
        list.setOnItemLongClickListener { _, _, pos, _ ->
            prefs.remove(items[pos].first); refresh(); true
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        items = prefs.recent()
        val labels = items.map { "${it.second}\n${(prefs.pct(it.first) * 100).toInt()} % leído" }
        list.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, labels)
    }

    private fun pick() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(i, 1)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val u = data?.data ?: return
        if (resultCode != RESULT_OK) return
        try {
            contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Exception) {}
        openBook(u.toString())
    }

    private fun openBook(uri: String) {
        try {
            startActivity(Intent(this, ReaderActivity::class.java)
                .setData(Uri.parse(uri)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (e: Exception) {
            Toast.makeText(this, "No se pudo abrir", Toast.LENGTH_SHORT).show()
        }
    }
}
