package br.fiesta.launcher

import android.app.Activity
import android.app.SearchManager
import android.content.Intent
import android.content.pm.ResolveInfo
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import br.fiesta.launcher.Ui.MATCH
import br.fiesta.launcher.Ui.WRAP

/** Todos os apps instalados, com pesquisa no Google no topo. */
class AppsActivity : Activity() {
    private lateinit var pal: Palette
    private lateinit var grid: GridLayout
    private var all: List<ResolveInfo> = emptyList()
    private var showHidden = false
    private var query = ""
    private lateinit var hiddenChip: android.widget.TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pal = Palette.current(this)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_STABLE

        val root = Ui.col(this).apply { setBackgroundColor(pal.ink); setPadding(dp(22), dp(10), dp(22), dp(16)) }
        val top = Ui.row(this)
        val back = Ui.row(this).apply {
            background = Ui.round(pal.panel2, dp(999).toFloat(), dp(1), pal.line)
            setPadding(dp(12), dp(8), dp(18), dp(8))
            addView(IconView(context, "back", pal.text), Ui.lp(dp(18), dp(18)).apply { rightMargin = dp(6) })
            addView(Ui.text(context, "Início", 14f, pal.text))
            setOnClickListener { finish() }
        }
        top.addView(back)

        // barra de pesquisa: Enter pesquisa no Google; enquanto digita, filtra os apps
        val search = Ui.row(this).apply {
            background = Ui.round(pal.panel2, dp(999).toFloat(), dp(1), pal.line)
            setPadding(dp(16), 0, dp(8), 0)
        }
        search.addView(IconView(this, "search", pal.muted), Ui.lp(dp(18), dp(18)).apply { rightMargin = dp(10) })
        val input = EditText(this).apply {
            hint = "Pesquisar no Google ou procurar app"; setHintTextColor(pal.muted); setTextColor(pal.text)
            textSize = 15f; background = null; isSingleLine = true; imeOptions = EditorInfo.IME_ACTION_SEARCH
        }
        search.addView(input, Ui.lp(0, dp(44), 1f))
        val go = Ui.text(this, "Google", 14f, pal.onAccent, Fonts.medium).apply {
            background = Ui.round(pal.accent, dp(999).toFloat()); setPadding(dp(16), dp(8), dp(16), dp(8))
            setOnClickListener { google(input.text.toString()) }
        }
        search.addView(go)
        top.addView(search, Ui.lp(0, dp(48), 1f).apply { leftMargin = dp(16) })
        hiddenChip = Ui.text(this, "", 14f, pal.text).apply {
            background = Ui.round(pal.panel2, dp(999).toFloat(), dp(1), pal.line); setPadding(dp(16), dp(10), dp(16), dp(10))
            setOnClickListener { showHidden = !showHidden; fill(query) }
        }
        top.addView(hiddenChip, Ui.lp(WRAP, WRAP).apply { leftMargin = dp(12) })
        root.addView(top, Ui.lp(MATCH, WRAP))

        input.setOnEditorActionListener { _, id, ev ->
            if (id == EditorInfo.IME_ACTION_SEARCH || ev?.keyCode == KeyEvent.KEYCODE_ENTER) { google(input.text.toString()); true } else false
        }
        input.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) { fill(s?.toString().orEmpty()) }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })

        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        grid = GridLayout(this).apply { columnCount = 8; setPadding(0, dp(18), 0, dp(10)) }
        scroll.addView(grid, FrameLayout.LayoutParams(MATCH, WRAP))
        root.addView(scroll, Ui.lp(MATCH, 0, 1f))
        setContentView(root)

        val pm = packageManager
        all = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .filter { it.activityInfo.packageName != packageName }
            .sortedBy { it.loadLabel(pm).toString().lowercase() }
        fill("")
    }

    private fun fill(q: String) {
        query = q
        grid.removeAllViews()
        val pm = packageManager
        val cell = (resources.displayMetrics.widthPixels - dp(44)) / 8
        val hidden = Hidden.get(this)
        val nHidden = all.count { it.activityInfo.packageName in hidden }
        if (nHidden == 0) showHidden = false
        hiddenChip.visibility = if (nHidden > 0) View.VISIBLE else View.GONE
        hiddenChip.text = if (showHidden) "Voltar" else "Ocultos ($nHidden)"
        for (r in all) {
            val pkg = r.activityInfo.packageName
            if ((pkg in hidden) != showHidden) continue
            val label = r.loadLabel(pm).toString()
            if (q.isNotBlank() && !label.contains(q.trim(), ignoreCase = true)) continue
            val c = Ui.col(this).apply { gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(4), dp(10), dp(4), dp(10)) }
            val icon = ImageView(this).apply { setImageDrawable(r.loadIcon(pm)) }
            c.addView(icon, Ui.lp(dp(52), dp(52)))
            c.addView(Ui.text(this, label, 12f, pal.text).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; gravity = Gravity.CENTER },
                Ui.lp(MATCH, WRAP).apply { topMargin = dp(8) })
            c.setOnClickListener {
                val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    .setClassName(r.activityInfo.packageName, r.activityInfo.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                try { startActivity(i) } catch (_: Exception) { }
            }
            c.setOnLongClickListener {
                Hidden.toggle(this, pkg)
                android.widget.Toast.makeText(this, if (showHidden) "$label voltou para a lista" else "$label escondido. Veja em Ocultos.", android.widget.Toast.LENGTH_SHORT).show()
                fill(query); true
            }
            Ui.press(c)
            grid.addView(c, GridLayout.LayoutParams().apply { width = cell; height = WRAP })
        }
    }

    private fun google(q: String) {
        val text = q.trim()
        val i = if (text.isEmpty()) Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com"))
                else Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, text)
        try { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (_: Exception) { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(text))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}

/** Apps escondidos da lista (não desinstala nada). Segure um app para esconder ou mostrar. */
object Hidden {
    /** Apps do Google que não servem no carro: escondidos de início. */
    private val DEFAULT = setOf(
        "com.google.android.videos", "com.google.android.music", "com.google.android.apps.photos",
        "com.google.android.gm", "com.google.android.talk", "com.google.android.apps.docs",
        "com.google.android.apps.books", "com.google.android.apps.magazines", "com.google.android.play.games",
        "com.google.android.apps.plus", "com.google.android.keep", "com.android.email")
    private fun prefs(c: android.content.Context) = c.getSharedPreferences("apps", android.content.Context.MODE_PRIVATE)
    fun get(c: android.content.Context): Set<String> = prefs(c).getStringSet("hidden", null) ?: DEFAULT
    fun toggle(c: android.content.Context, pkg: String) {
        val s = get(c).toMutableSet(); if (!s.remove(pkg)) s.add(pkg)
        prefs(c).edit().putStringSet("hidden", s).apply()
    }
}
