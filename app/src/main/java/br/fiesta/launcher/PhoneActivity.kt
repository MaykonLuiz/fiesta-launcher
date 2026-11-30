package br.fiesta.launcher

import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import br.fiesta.launcher.Ui.MATCH
import br.fiesta.launcher.Ui.WRAP
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Telefone pelo Bluetooth: teclado, agenda, recentes e tela de chamada. */
class PhoneActivity : Screen() {
    override val screenTitle = "Telefone"
    override val icon = "phone"
    override val tint = 0xFF4CD964.toInt() to 0xFF1E9B4A.toInt()

    private lateinit var tvNumber: TextView
    private lateinit var tvConn: TextView
    private lateinit var list: LinearLayout
    private lateinit var search: EditText
    private lateinit var tabContacts: TextView
    private lateinit var tabRecent: TextView
    private lateinit var overlay: FrameLayout
    private lateinit var ovName: TextView
    private lateinit var ovNumber: TextView
    private lateinit var ovStatus: TextView
    private lateinit var ovButtons: LinearLayout
    private lateinit var ovPad: View
    private var number = StringBuilder()
    private var showRecent = false
    private val h = Handler(Looper.getMainLooper())
    private val callListener: () -> Unit = { renderCall() }
    private val timer = object : Runnable { override fun run() { renderStatus(); h.postDelayed(this, 1000) } }

    override fun headerExtra(row: LinearLayout) {
        tvConn = Ui.text(this, "", 13f, pal.muted)
        row.addView(tvConn)
    }

    override fun content(): View {
        val frame = FrameLayout(this)
        val row = Ui.row(this, Gravity.TOP)

        // teclado
        val left = FrameLayout(this).apply { background = Ui.card(context, pal) }
        val lc = Ui.col(this).apply { setPadding(dp(20), dp(14), dp(20), dp(14)); gravity = Gravity.CENTER_HORIZONTAL }
        val numRow = Ui.row(this)
        tvNumber = Ui.text(this, "", 34f, pal.text, Fonts.light).apply { gravity = Gravity.CENTER; maxLines = 1 }
        numRow.addView(View(this), Ui.lp(dp(44), dp(1)))
        numRow.addView(tvNumber, Ui.lp(0, dp(52), 1f))
        val del = roundButton("back", 44, Ui.CLEAR, pal.muted, 20) { if (number.isNotEmpty()) { number.setLength(number.length - 1); renderNumber() } }
        del.setOnLongClickListener { number.setLength(0); renderNumber(); true }
        numRow.addView(del)
        lc.addView(numRow, Ui.lp(MATCH, WRAP))
        lc.addView(keypad { k -> number.append(k); renderNumber() }, Ui.lp(MATCH, 0, 1f).apply { topMargin = dp(6) })
        val call = Ui.row(this, Gravity.CENTER).apply { background = Ui.round(0xFF22B35A.toInt(), dp(999).toFloat()); elevation = dp(4).toFloat() }
        call.addView(IconView(this, "phone", 0xFFFFFFFF.toInt(), 2f), Ui.lp(dp(22), dp(22)))
        call.addView(Ui.text(this, "Ligar", 17f, 0xFFFFFFFF.toInt(), Fonts.medium), Ui.lp(WRAP, WRAP).apply { leftMargin = dp(10) })
        call.setOnClickListener { dial(number.toString()) }
        Ui.press(call, 0.96f)
        lc.addView(call, Ui.lp(MATCH, dp(54)).apply { topMargin = dp(10) })
        left.addView(lc, Ui.flp(MATCH, MATCH))
        row.addView(left, Ui.lp(0, MATCH, 1f))

        // agenda e recentes
        val right = FrameLayout(this).apply { background = Ui.card(context, pal) }
        val rc = Ui.col(this).apply { setPadding(dp(18), dp(14), dp(18), dp(10)) }
        val tabs = Ui.row(this)
        tabContacts = chip("Contatos") { showRecent = false; renderList() }
        tabRecent = chip("Recentes") { showRecent = true; renderList() }
        tabs.addView(tabContacts); tabs.addView(tabRecent, Ui.lp(WRAP, WRAP).apply { leftMargin = dp(8) })
        val sbox = Ui.row(this).apply { background = Ui.round(pal.panel2, dp(999).toFloat(), dp(1), pal.line); setPadding(dp(14), 0, dp(10), 0) }
        sbox.addView(IconView(this, "search", pal.muted), Ui.lp(dp(16), dp(16)).apply { rightMargin = dp(8) })
        search = EditText(this).apply { hint = "Buscar contato"; setHintTextColor(pal.muted); setTextColor(pal.text); textSize = 14f; background = null; isSingleLine = true }
        search.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) { renderList() }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        sbox.addView(search, Ui.lp(0, dp(40), 1f))
        tabs.addView(sbox, Ui.lp(0, dp(42), 1f).apply { leftMargin = dp(12) })
        rc.addView(tabs)
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        list = Ui.col(this)
        scroll.addView(list, FrameLayout.LayoutParams(MATCH, WRAP))
        rc.addView(scroll, Ui.lp(MATCH, 0, 1f).apply { topMargin = dp(10) })
        right.addView(rc, Ui.flp(MATCH, MATCH))
        row.addView(right, Ui.lp(0, MATCH, 1.25f).apply { leftMargin = dp(14) })
        frame.addView(row, Ui.flp(MATCH, MATCH))

        overlay = callPanel()
        overlay.visibility = View.GONE
        frame.addView(overlay, Ui.flp(MATCH, MATCH))
        return frame
    }

    private fun keypad(onKey: (String) -> Unit): View {
        val g = GridLayout(this).apply { columnCount = 3; rowCount = 4 }
        val keys = listOf("1" to "", "2" to "ABC", "3" to "DEF", "4" to "GHI", "5" to "JKL", "6" to "MNO",
            "7" to "PQRS", "8" to "TUV", "9" to "WXYZ", "*" to "", "0" to "+", "#" to "")
        keys.forEachIndexed { i, (k, sub) ->
            val c = Ui.col(this).apply { gravity = Gravity.CENTER; background = Ui.round(pal.panel2, dp(16).toFloat(), dp(1), pal.line) }
        c.addView(Ui.text(this, k, 26f, pal.text, Fonts.light).apply { gravity = Gravity.CENTER })
        if (sub.isNotEmpty()) c.addView(Ui.text(this, sub, 9f, pal.muted, Fonts.medium, 0.2f).apply { gravity = Gravity.CENTER })
            c.setOnClickListener { onKey(k) }
            if (k == "0") c.setOnLongClickListener { onKey("+"); true }
            Ui.press(c, 0.93f)
            g.addView(c, GridLayout.LayoutParams(GridLayout.spec(i / 3, 1f), GridLayout.spec(i % 3, 1f)).apply {
                width = 0; height = 0; setMargins(dp(4), dp(4), dp(4), dp(4))
            })
        }
        return g
    }

    private fun renderNumber() { tvNumber.text = number.toString() }

    private fun dial(n: String) {
        val num = n.trim()
        if (num.isEmpty()) { toast("Digite um número ou escolha um contato"); return }
        if (!BtLink.isReady) { toast("Bluetooth da central ainda não respondeu. Abrindo o telefone de fábrica."); Apps.open(this, Apps.PHONE, name = "Telefone"); return }
        BtLink.dial(num)
    }

    private fun renderList() {
        tabContacts.background = if (!showRecent) Ui.round(pal.accent, dp(999).toFloat()) else Ui.round(pal.panel2, dp(999).toFloat(), dp(1), pal.line)
        tabContacts.setTextColor(if (!showRecent) pal.onAccent else pal.text)
        tabRecent.background = if (showRecent) Ui.round(pal.accent, dp(999).toFloat()) else Ui.round(pal.panel2, dp(999).toFloat(), dp(1), pal.line)
        tabRecent.setTextColor(if (showRecent) pal.onAccent else pal.text)
        list.removeAllViews()
        val q = search.text.toString().trim()
        if (showRecent) {
            val items = Recents.list(this)
            if (items.isEmpty()) { empty("As ligações feitas e recebidas aparecem aqui."); return }
            val fmt = SimpleDateFormat("dd/MM HH:mm", Locale("pt", "BR"))
            for (r in items) {
                if (q.isNotEmpty() && !(r.name.contains(q, true) || r.number.contains(q))) continue
                item(r.name.ifEmpty { r.number }, (if (r.dir == "in") "Recebida · " else "Feita · ") + fmt.format(Date(r.at)), r.number)
            }
        } else {
            val all = Contacts.all(this)
            if (all.isEmpty()) { empty("A agenda ainda não foi baixada do celular.\nConecte o celular e abra o telefone de fábrica uma vez para sincronizar."); return }
            var shown = 0
            for (c in all) {
                if (q.isNotEmpty() && !(c.name.contains(q, true) || c.number.contains(q))) continue
                item(c.name, c.number, c.number)
                if (++shown >= 150) break
            }
            if (shown == 0) empty("Nenhum contato encontrado.")
        }
    }

    private fun empty(msg: String) {
        list.addView(Ui.text(this, msg, 14f, pal.muted).apply { gravity = Gravity.CENTER; setLineSpacing(0f, 1.3f) },
            Ui.lp(MATCH, WRAP).apply { topMargin = dp(40) })
    }

    private fun item(title: String, sub: String, num: String) {
        val r = Ui.row(this).apply { setPadding(dp(6), dp(8), dp(6), dp(8)) }
        val av = FrameLayout(this).apply { background = Ui.round(pal.accentSoft(0x33), dp(999).toFloat()) }
        av.addView(Ui.text(this, title.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "#", 16f, pal.accent, Fonts.medium).apply { gravity = Gravity.CENTER }, Ui.flp(MATCH, MATCH))
        r.addView(av, Ui.lp(dp(40), dp(40)))
        val t = Ui.col(this)
        t.addView(Ui.text(this, title, 16f, pal.text).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        t.addView(Ui.text(this, sub, 12f, pal.muted).apply { maxLines = 1 }, Ui.lp(WRAP, WRAP).apply { topMargin = dp(3) })
        r.addView(t, Ui.lp(0, WRAP, 1f).apply { leftMargin = dp(12) })
        r.addView(roundButton("phone", 40, pal.panel2, 0xFF22B35A.toInt(), 18) { dial(num) })
        r.setOnClickListener { number.setLength(0); number.append(num); renderNumber() }
        list.addView(r, Ui.lp(MATCH, WRAP))
        list.addView(View(this).apply { setBackgroundColor(pal.line) }, Ui.lp(MATCH, 1).apply { leftMargin = dp(58) })
    }

    // ---------- tela de chamada ----------
    private fun callPanel(): FrameLayout {
        val f = FrameLayout(this).apply { background = Ui.vgrad(Ui.withAlpha(pal.ink, 0xF2), pal.ink, dp(20).toFloat()); isClickable = true }
        val c = Ui.col(this).apply { gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(30), dp(30), dp(30), dp(26)) }
        val av = FrameLayout(this).apply { background = Ui.diag(tint.first, tint.second, dp(999).toFloat()); elevation = dp(10).toFloat() }
        av.addView(IconView(this, "phone", 0xFFFFFFFF.toInt(), 1.6f), Ui.flp(dp(44), dp(44), Gravity.CENTER))
        c.addView(av, Ui.lp(dp(104), dp(104)))
        ovName = Ui.text(this, "", 36f, pal.text, Fonts.light).apply { gravity = Gravity.CENTER; maxLines = 1 }
        c.addView(ovName, Ui.lp(MATCH, WRAP).apply { topMargin = dp(18) })
        ovNumber = Ui.text(this, "", 17f, pal.muted).apply { gravity = Gravity.CENTER }
        c.addView(ovNumber, Ui.lp(MATCH, WRAP).apply { topMargin = dp(6) })
        ovStatus = Ui.text(this, "", 15f, pal.accent, Fonts.medium, 0.1f).apply { gravity = Gravity.CENTER }
        c.addView(ovStatus, Ui.lp(MATCH, WRAP).apply { topMargin = dp(10) })
        c.addView(View(this), Ui.lp(1, 0, 1f))
        ovPad = keypad { k -> k.firstOrNull()?.let { BtLink.dtmf(it) } }.apply { visibility = View.GONE }
        c.addView(ovPad, Ui.lp(dp(320), dp(200)))
        ovButtons = Ui.row(this, Gravity.CENTER)
        c.addView(ovButtons, Ui.lp(MATCH, WRAP).apply { topMargin = dp(14) })
        f.addView(c, Ui.flp(MATCH, MATCH))
        return f
    }

    private fun bigAction(label: String, icon: String, color: Int, action: () -> Unit): View {
        val col = Ui.col(this).apply { gravity = Gravity.CENTER_HORIZONTAL }
        val b = FrameLayout(this).apply { background = Ui.round(color, dp(999).toFloat(), if (color == pal.panel2) dp(1) else 0, pal.line) }
        b.addView(IconView(this, icon, if (color == pal.panel2) pal.text else 0xFFFFFFFF.toInt(), 2f), Ui.flp(dp(28), dp(28), Gravity.CENTER))
        b.setOnClickListener { action() }
        Ui.press(b, 0.9f)
        col.addView(b, Ui.lp(dp(70), dp(70)))
        col.addView(Ui.text(this, label, 13f, pal.muted), Ui.lp(WRAP, WRAP).apply { topMargin = dp(8) })
        return col.also { it.layoutParams = Ui.lp(WRAP, WRAP).apply { leftMargin = dp(22); rightMargin = dp(22) } }
    }

    private fun renderCall() {
        if (Call.state == Call.State.IDLE) {
            overlay.visibility = View.GONE; h.removeCallbacks(timer); ovPad.visibility = View.GONE
            if (showRecent) renderList()
            return
        }
        overlay.visibility = View.VISIBLE
        ovName.text = Call.name.ifEmpty { Call.number.ifEmpty { "Número privado" } }
        ovNumber.text = if (Call.name.isNotEmpty()) Call.number else ""
        ovButtons.removeAllViews()
        val red = 0xFFE5484D.toInt(); val green = 0xFF22B35A.toInt()
        when (Call.state) {
            Call.State.RINGING -> {
                ovButtons.addView(bigAction("Recusar", "phone", red) { BtLink.hangup() })
                ovButtons.addView(bigAction("Atender", "phone", green) { BtLink.answer() })
            }
            else -> {
                ovButtons.addView(bigAction("Teclado", "apps", pal.panel2) { ovPad.visibility = if (ovPad.visibility == View.VISIBLE) View.GONE else View.VISIBLE })
                ovButtons.addView(bigAction("Desligar", "phone", red) { BtLink.hangup() })
                ovButtons.addView(bigAction("Som no celular", "sound", pal.panel2) { BtLink.switchAudio() })
            }
        }
        h.removeCallbacks(timer); h.post(timer)
    }

    private fun renderStatus() {
        ovStatus.text = when (Call.state) {
            Call.State.RINGING -> "CHAMADA RECEBIDA"
            Call.State.DIALING -> "CHAMANDO…"
            Call.State.ACTIVE -> { val s = (System.currentTimeMillis() - Call.since) / 1000; "EM CHAMADA · %d:%02d".format(s / 60, s % 60) }
            else -> ""
        }
    }

    override fun onResume() {
        super.onResume()
        BtLink.connect(this)
        Call.listen(callListener)
        renderList(); renderNumber(); renderCall()
        h.postDelayed({
            BtLink.phoneConnected { ok -> tvConn.text = when (ok) { true -> "Celular conectado"; false -> "Nenhum celular conectado"; null -> "" } }
        }, 600)
    }

    override fun onPause() {
        super.onPause()
        Call.unlisten(callListener)
        h.removeCallbacksAndMessages(null)
    }
}
