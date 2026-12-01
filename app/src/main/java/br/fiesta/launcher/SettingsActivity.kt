package br.fiesta.launcher

import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityManager
import android.app.Dialog
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.wifi.ScanResult
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.Window
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import br.fiesta.launcher.Ui.MATCH
import br.fiesta.launcher.Ui.WRAP

@SuppressLint("MissingPermission")
class SettingsActivity : Activity() {

    private lateinit var pal: Palette
    private lateinit var prefs: Prefs
    private lateinit var pane: LinearLayout
    private val navButtons = LinkedHashMap<String, LinearLayout>()
    private var section = "tela"
    private val h = Handler(Looper.getMainLooper())

    private val wifi by lazy { applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager }
    private val bt: BluetoothAdapter? by lazy { BluetoothAdapter.getDefaultAdapter() }
    private var wifiList: LinearLayout? = null
    private var btFound: LinearLayout? = null
    private val found = LinkedHashMap<String, BluetoothDevice>()

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                WifiManager.SCAN_RESULTS_AVAILABLE_ACTION, WifiManager.NETWORK_STATE_CHANGED_ACTION,
                WifiManager.WIFI_STATE_CHANGED_ACTION -> if (section == "wifi") fillWifi()
                BluetoothDevice.ACTION_FOUND -> {
                    val d: BluetoothDevice? = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                    if (d != null && d.bondState != BluetoothDevice.BOND_BONDED) { found[d.address] = d; if (section == "bt") fillFound() }
                }
                BluetoothDevice.ACTION_BOND_STATE_CHANGED, BluetoothAdapter.ACTION_STATE_CHANGED -> if (section == "bt") show("bt")
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        pal = Palette.current(this)
        section = savedInstanceState?.getString("sec") ?: intent.getStringExtra("sec") ?: "tela"
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        setContentView(build())
        show(section)
    }

    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putString("sec", section) }

    override fun onResume() {
        super.onResume()
        if (section == "inicio" || section == "sistema") show(section)   // volta da tela de permissão / data e hora
        registerReceiver(receiver, IntentFilter().apply {
            addAction(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION); addAction(WifiManager.NETWORK_STATE_CHANGED_ACTION)
            addAction(WifiManager.WIFI_STATE_CHANGED_ACTION); addAction(BluetoothDevice.ACTION_FOUND)
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED); addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
        })
    }

    override fun onPause() {
        super.onPause()
        try { unregisterReceiver(receiver) } catch (_: Exception) {}
        try { bt?.cancelDiscovery() } catch (_: Exception) {}
    }

    private fun reopen() {
        startActivity(Intent(this, SettingsActivity::class.java).putExtra("sec", section))
        finish()
        @Suppress("DEPRECATION") overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }

    // ------------------------------------------------------------------ estrutura

    private fun build(): View {
        val root = Ui.col(this).apply { setBackgroundColor(pal.ink); setPadding(dp(22), dp(10), dp(22), dp(22)) }
        val top = Ui.row(this)
        val back = Ui.row(this).apply {
            background = Ui.round(pal.panel2, dp(999).toFloat(), dp(1), pal.line)
            setPadding(dp(12), dp(8), dp(18), dp(8))
            addView(IconView(context, "back", pal.text), Ui.lp(dp(18), dp(18)).apply { rightMargin = dp(6) })
            addView(Ui.text(context, "Início", 14f, pal.text))
            setOnClickListener { finish() }
        }
        Ui.press(back)
        top.addView(back)
        top.addView(Ui.text(this, "Ajustes", 22f, pal.text, Fonts.light), Ui.lp(WRAP, WRAP).apply { leftMargin = dp(18) })
        root.addView(top, Ui.lp(MATCH, dp(44)))

        val body = Ui.row(this, Gravity.TOP)
        val nav = Ui.col(this).apply { background = Ui.card(context, pal); setPadding(dp(10), dp(10), dp(10), dp(10)) }
        for ((key, label, icon) in listOf(
            Triple("tela", "Tela e cores", "screen"), Triple("inicio", "Início e apps", "home"),
            Triple("wifi", "Wi-Fi", "wifi"), Triple("bt", "Bluetooth", "bt"),
            Triple("som", "Som", "sound"), Triple("sistema", "Sistema", "chip"),
        )) {
            val b = Ui.row(this).apply {
                setPadding(dp(14), dp(12), dp(14), dp(12))
                addView(IconView(context, icon, pal.muted), Ui.lp(dp(20), dp(20)).apply { rightMargin = dp(12) })
                addView(Ui.text(context, label, 15f, pal.muted))
                setOnClickListener { show(key) }
            }
            navButtons[key] = b
            nav.addView(b, Ui.lp(MATCH, WRAP).apply { bottomMargin = dp(2) })
        }
        body.addView(nav, Ui.lp(dp(220), MATCH))

        val scroll = ScrollView(this).apply { background = Ui.card(context, pal); isVerticalScrollBarEnabled = true }
        pane = Ui.col(this).apply { setPadding(dp(28), dp(22), dp(28), dp(22)) }
        scroll.addView(pane, FrameLayout.LayoutParams(MATCH, WRAP))
        body.addView(scroll, Ui.lp(0, MATCH, 1f).apply { leftMargin = dp(18) })
        root.addView(body, Ui.lp(MATCH, 0, 1f).apply { topMargin = dp(12) })
        return root
    }

    private fun show(key: String) {
        section = key
        navButtons.forEach { (k, b) ->
            val on = k == key
            b.background = if (on) Ui.round(pal.accentSoft(), dp(12).toFloat()) else null
            (b.getChildAt(0) as IconView).set((b.getChildAt(0) as IconView).icon, if (on) pal.accent else pal.muted)
            (b.getChildAt(1) as TextView).setTextColor(if (on) pal.text else pal.muted)
        }
        pane.removeAllViews()
        wifiList = null; btFound = null
        when (key) {
            "tela" -> tela(); "inicio" -> inicio(); "wifi" -> wifiSec(); "bt" -> btSec(); "som" -> som(); else -> sistema()
        }
    }

    // ------------------------------------------------------------------ peças

    private fun title(s: String, sub: String? = null) {
        pane.addView(Ui.text(this, s, 22f, pal.text, Fonts.light))
        if (sub != null) pane.addView(Ui.text(this, sub, 13f, pal.muted), Ui.lp(WRAP, WRAP).apply { topMargin = dp(6) })
        pane.addView(View(this), Ui.lp(1, dp(10)))
    }

    private fun setting(t: String, d: String?, control: View?): LinearLayout {
        val r = Ui.row(this).apply { setPadding(0, dp(12), 0, dp(12)) }
        val txt = Ui.col(this)
        txt.addView(Ui.text(this, t, 15f, pal.text))
        if (d != null) txt.addView(Ui.text(this, d, 13f, pal.muted), Ui.lp(WRAP, WRAP).apply { topMargin = dp(3) })
        r.addView(txt, Ui.lp(0, WRAP, 1f))
        if (control != null) {
            val lp = (control.layoutParams as? LinearLayout.LayoutParams) ?: Ui.lp(WRAP, WRAP)
            lp.leftMargin = dp(16)
            r.addView(control, lp)
        }
        pane.addView(r, Ui.lp(MATCH, WRAP))
        pane.addView(View(this).apply { setBackgroundColor(pal.line) }, Ui.lp(MATCH, dp(1)))
        return r
    }

    private fun seg(options: List<Pair<String, String>>, selected: String, pick: (String) -> Unit): View {
        val s = Ui.row(this).apply { background = Ui.round(pal.panel2, dp(999).toFloat(), dp(1), pal.line); setPadding(dp(3), dp(3), dp(3), dp(3)) }
        for ((k, label) in options) {
            val on = k == selected
            val b = Ui.text(this, label, 13f, if (on) pal.onAccent else pal.muted, Fonts.medium).apply {
                setPadding(dp(14), dp(7), dp(14), dp(7))
                background = if (on) Ui.round(pal.accent, dp(999).toFloat()) else null
                setOnClickListener { pick(k) }
            }
            s.addView(b)
        }
        return s
    }

    private fun toggle(on: Boolean, change: (Boolean) -> Unit): View {
        val f = FrameLayout(this)
        var state = on
        val knob = View(this).apply { background = Ui.round(0xFFFFFFFF.toInt(), dp(999).toFloat()); elevation = dp(2).toFloat() }
        fun paint(anim: Boolean) {
            f.background = Ui.round(if (state) pal.accent else pal.track, dp(999).toFloat())
            val x = if (state) dp(20).toFloat() else 0f
            if (anim) knob.animate().translationX(x).setDuration(180).start() else knob.translationX = x
        }
        f.addView(knob, Ui.flp(dp(20), dp(20)).apply { leftMargin = dp(3); topMargin = dp(3) })
        f.layoutParams = Ui.lp(dp(46), dp(26))
        paint(false)
        f.setOnClickListener { state = !state; paint(true); change(state) }
        return f.also { it.minimumWidth = dp(46); it.minimumHeight = dp(26) }
    }

    private fun button(s: String, primary: Boolean = true, click: () -> Unit): TextView =
        Ui.text(this, s, 14f, if (primary) pal.onAccent else pal.text, Fonts.medium).apply {
            background = if (primary) Ui.round(pal.accent, dp(999).toFloat()) else Ui.round(pal.panel2, dp(999).toFloat(), dp(1), pal.line)
            setPadding(dp(18), dp(10), dp(18), dp(10))
            setOnClickListener { click() }
            Ui.press(this)
        }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    // ------------------------------------------------------------------ seções

    private fun tela() {
        title("Tela e cores")
        setting("Tema", "Automático: claro das 6h às 18h, escuro no resto do dia",
            seg(listOf("auto" to "Automático", "dia" to "Dia", "noite" to "Noite"), prefs.theme) { prefs.theme = it; reopen() })
        setting("Cor de destaque", "Relógio, botões e percurso", null)
        val chips = Ui.row(this).apply { setPadding(0, 0, 0, dp(12)) }
        for ((k, v) in Palette.ACCENTS) {
            val on = prefs.accent == k
            val chip = Ui.row(this).apply {
                background = Ui.round(if (on) pal.accentSoft() else pal.panel2, dp(999).toFloat(), dp(1), if (on) pal.accent else pal.line)
                setPadding(dp(12), dp(8), dp(14), dp(8))
                addView(View(context).apply { background = Ui.round(v.second, dp(999).toFloat()) }, Ui.lp(dp(12), dp(12)).apply { rightMargin = dp(8) })
                addView(Ui.text(context, v.first, 13f, pal.text))
                setOnClickListener { prefs.accent = k; reopen() }
            }
            chips.addView(chip, Ui.lp(WRAP, WRAP).apply { rightMargin = dp(8) })
        }
        pane.addView(chips)
        setting("Animação de entrada", "Planta técnica do manual virando o Fiesta vermelho quando a central liga", toggle(prefs.bootAnim) { prefs.bootAnim = it })
        setting("Som da entrada", "Traços do desenho e a partida do motor junto com a animação", toggle(prefs.bootSound) { prefs.bootSound = it })
        val photoBtns = Ui.row(this)
        photoBtns.addView(button("Trocar pelo celular") { photoDialog() })
        if (Photo.exists(this)) photoBtns.addView(button("Remover", false) {
            confirm("Remover a foto do carro?", "O início volta a mostrar o convite para enviar uma foto.", "Remover") { Photo.remove(this); show("tela") }
        }, Ui.lp(WRAP, WRAP).apply { leftMargin = dp(8) })
        setting("Foto do carro", if (Photo.exists(this)) "Aparece no início e na entrada" else "Nenhuma foto ainda", photoBtns)
        if (Photo.exists(this)) setting("Enquadramento da foto", "Arraste e aproxime para escolher o que aparece", button("Ajustar", false) { frameDialog() })

        setting("Luz dos botões", "Cor das luzes dos botões da central", null)
        val lights = Ui.row(this).apply { setPadding(0, 0, 0, dp(12)) }
        for ((v, pair) in ButtonLight.COLORS) {
            val on = prefs.buttonLight == v
            val chip = Ui.row(this).apply {
                background = Ui.round(if (on) pal.accentSoft() else pal.panel2, dp(999).toFloat(), dp(1), if (on) pal.accent else pal.line)
                setPadding(dp(10), dp(8), dp(12), dp(8))
                addView(View(context).apply {
                    background = if (v == 8) GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xFFE5484D.toInt(), 0xFF2FBF71.toInt(), 0xFF2F6FE0.toInt())).apply { cornerRadius = dp(999).toFloat() }
                                 else Ui.round(pair.second, dp(999).toFloat(), dp(1), pal.line)
                }, Ui.lp(dp(12), dp(12)).apply { rightMargin = dp(6) })
                addView(Ui.text(context, pair.first, 12f, pal.text))
                setOnClickListener {
                    val ok = ButtonLight.set(context, v)
                    prefs.buttonLight = v
                    toast(if (ok) "Luz dos botões: ${pair.first}" else "A central não aceitou a cor. Use o ajuste de fábrica.")
                    show("tela")
                }
            }
            lights.addView(chip, Ui.lp(WRAP, WRAP).apply { rightMargin = dp(6) })
        }
        pane.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(lights) })
    }

    // ---------- enquadramento da foto

    private fun frameDialog() {
        val bmp = Photo.load(this) ?: return
        val d = Dialog(this)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val box = Ui.col(this).apply { background = Ui.round(pal.panel, dp(20).toFloat(), dp(1), pal.line); setPadding(dp(24), dp(20), dp(24), dp(18)) }
        box.addView(Ui.text(this, "Ajustar enquadramento", 20f, pal.text, Fonts.light))
        box.addView(Ui.text(this, "Arraste a foto com o dedo. Use a barra para afastar ou aproximar.", 13f, pal.muted), Ui.lp(WRAP, WRAP).apply { topMargin = dp(4); bottomMargin = dp(12) })
        var zoom = prefs.photoZoom; var cx = prefs.photoX; var cy = prefs.photoY
        val frame = FrameLayout(this).apply { background = Ui.round(pal.ink, dp(14).toFloat()); clipToOutline = true }
        val iv = android.widget.ImageView(this).apply { setImageBitmap(bmp); scaleType = android.widget.ImageView.ScaleType.MATRIX }
        frame.addView(iv, Ui.flp(MATCH, MATCH))
        fun redraw() { if (iv.width > 0) iv.imageMatrix = Photo.matrix(bmp.width, bmp.height, iv.width, iv.height, zoom, cx, cy) }
        iv.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> redraw() }
        var lx = 0f; var ly = 0f
        iv.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> { lx = e.x; ly = e.y }
                android.view.MotionEvent.ACTION_MOVE -> {
                    val s = maxOf(v.width.toFloat() / bmp.width, v.height.toFloat() / bmp.height) * zoom
                    cx = (cx - (e.x - lx) / (bmp.width * s)).coerceIn(0f, 1f)
                    cy = (cy - (e.y - ly) / (bmp.height * s)).coerceIn(0f, 1f)
                    lx = e.x; ly = e.y; redraw()
                }
            }
            true
        }
        box.addView(frame, Ui.lp(dp(512), dp(320)))
        val zrow = Ui.row(this).apply { setPadding(0, dp(12), 0, 0) }
        zrow.addView(Ui.text(this, "Zoom", 14f, pal.text), Ui.lp(dp(60), WRAP))
        val bar = android.widget.SeekBar(this).apply {
            max = 250; progress = ((zoom - 0.5f) * 100).toInt()
            setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: android.widget.SeekBar, p: Int, u: Boolean) { zoom = 0.5f + p / 100f; redraw() }
                override fun onStartTrackingTouch(sb: android.widget.SeekBar) {}
                override fun onStopTrackingTouch(sb: android.widget.SeekBar) {}
            })
        }
        zrow.addView(bar, Ui.lp(0, WRAP, 1f))
        box.addView(zrow)
        val acts = Ui.row(this, Gravity.END or Gravity.CENTER_VERTICAL).apply { setPadding(0, dp(14), 0, 0) }
        acts.addView(button("Centralizar", false) { zoom = 1f; cx = .5f; cy = .5f; bar.progress = 50; redraw() }, Ui.lp(WRAP, WRAP).apply { rightMargin = dp(8) })
        acts.addView(button("Cancelar", false) { d.dismiss() }, Ui.lp(WRAP, WRAP).apply { rightMargin = dp(8) })
        acts.addView(button("Salvar") { prefs.photoZoom = zoom; prefs.photoX = cx; prefs.photoY = cy; toast("Enquadramento salvo"); d.dismiss() })
        box.addView(acts, Ui.lp(MATCH, WRAP))
        d.setContentView(box, LinearLayout.LayoutParams(dp(560), WRAP))
        d.window?.setBackgroundDrawable(ColorDrawable(0))
        d.show()
    }

    // ---------- foto pelo celular

    private fun photoDialog() {
        val d = Dialog(this)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val box = Ui.col(this).apply { background = Ui.round(pal.panel, dp(20).toFloat(), dp(1), pal.line); setPadding(dp(28), dp(24), dp(28), dp(22)) }
        lateinit var rx: PhotoReceiver
        val status = Ui.text(this, "Aguardando a foto…", 14f, pal.muted)
        rx = PhotoReceiver(this) { ok, msg ->
            status.text = msg; status.setTextColor(if (ok) pal.accent else pal.muted)
            if (ok) { prefs.photoZoom = 1f; prefs.photoX = .5f; prefs.photoY = .5f; h.postDelayed({ d.dismiss() }, 1200) }
        }
        val addr = rx.address()
        box.addView(Ui.text(this, "Trocar foto pelo celular", 22f, pal.text, Fonts.light))
        if (addr == null) {
            box.addView(Ui.text(this, "Conecte a central num Wi-Fi (pode ser o roteador do celular) e tente de novo.", 14f, pal.muted), Ui.lp(WRAP, WRAP).apply { topMargin = dp(10) })
        } else {
            box.addView(Ui.text(this, "1. Ligue o celular no mesmo Wi-Fi da central.\n2. No navegador do celular, abra o endereço abaixo.\n3. Escolha a foto e digite o código.", 14f, pal.muted).apply { setLineSpacing(0f, 1.3f) }, Ui.lp(WRAP, WRAP).apply { topMargin = dp(10) })
            val big = Ui.row(this).apply { setPadding(0, dp(18), 0, dp(6)) }
            big.addView(Ui.col(this).apply {
                addView(Ui.label(context, "Endereço", pal))
                addView(Ui.text(context, addr, 26f, pal.text, Fonts.regular), Ui.lp(WRAP, WRAP).apply { topMargin = dp(4) })
            }, Ui.lp(0, WRAP, 1f))
            big.addView(Ui.col(this).apply {
                addView(Ui.label(context, "Código", pal))
                addView(Ui.text(context, rx.code, 34f, pal.accent, Fonts.light, 0.2f), Ui.lp(WRAP, WRAP).apply { topMargin = dp(2) })
            })
            box.addView(big)
            box.addView(status, Ui.lp(WRAP, WRAP).apply { topMargin = dp(8) })
            rx.start()
        }
        val acts = Ui.row(this, Gravity.END or Gravity.CENTER_VERTICAL)
        acts.addView(button("Fechar", false) { d.dismiss() })
        box.addView(acts, Ui.lp(MATCH, WRAP).apply { topMargin = dp(18) })
        d.setOnDismissListener { rx.stop(); if (section == "tela") show("tela") }
        d.setContentView(box, LinearLayout.LayoutParams(dp(560), WRAP))
        d.window?.setBackgroundDrawable(ColorDrawable(0))
        d.show()
    }

    private fun inicio() {
        title("Início e apps")
        setting("App de navegação", "Abre direto pelo botão Navegação",
            seg(listOf("maps" to "Google Maps", "waze" to "Waze"), prefs.nav) { prefs.nav = it; show("inicio") })
        setting("Mapas offline", "Baixe a região no Google Maps para usar sem internet",
            button("Abrir Maps", false) { Apps.open(this, Apps.MAPS, name = "Google Maps") })
        setting("App de vídeo", "NewPipe funciona no Android 7 e não tem propaganda",
            seg(listOf("newpipe" to "NewPipe", "youtube" to "YouTube"), prefs.video) { prefs.video = it; show("inicio") })
        val mediaOk = MediaWatch.allowed(this)
        setting("Música de outros apps no início",
            if (mediaOk) "Ativado: o card Música mostra e controla o NewPipe, Spotify e outros"
            else "Mostra no início o que toca no NewPipe/Spotify, com pausar e próxima. Ative \"Fiesta Launcher\" na lista que vai abrir.",
            if (mediaOk) null else button("Permitir") { MediaWatch.openPermission(this) })
        setting("Temperatura da região", "Usa a posição aproximada (1 km) e precisa de internet",
            toggle(prefs.weather) { prefs.weather = it })
        setting("Play Store", "Para instalar apps quando precisar", button("Abrir", false) { Apps.open(this, Apps.PLAY, name = "Play Store") })
    }

    // ---------- Wi-Fi

    private fun wifiSec() {
        title("Wi-Fi", "Rede para mapas, temperatura e vídeos.")
        val info = wifi.connectionInfo
        val ssid = info?.ssid?.trim('"')?.takeIf { it.isNotEmpty() && it != "<unknown ssid>" }
        setting("Wi-Fi", if (!wifi.isWifiEnabled) "Desligado" else if (ssid != null) "Conectado em $ssid" else "Ligado, sem conexão",
            toggle(wifi.isWifiEnabled) { on ->
                @Suppress("DEPRECATION") wifi.isWifiEnabled = on
                h.postDelayed({ if (section == "wifi") show("wifi") }, 1500)
            })
        if (!wifi.isWifiEnabled) return
        val head = Ui.row(this).apply { setPadding(0, dp(16), 0, dp(6)) }
        head.addView(Ui.label(this, "Redes disponíveis", pal), Ui.lp(0, WRAP, 1f))
        head.addView(button("Procurar", false) { @Suppress("DEPRECATION") wifi.startScan(); toast("Procurando redes") })
        pane.addView(head)
        wifiList = Ui.col(this)
        pane.addView(wifiList)
        fillWifi()
        @Suppress("DEPRECATION") wifi.startScan()
    }

    private fun fillWifi() {
        val list = wifiList ?: return
        list.removeAllViews()
        val current = wifi.connectionInfo?.ssid?.trim('"')
        val nets = wifi.scanResults.orEmpty().filter { it.SSID.isNotEmpty() }
            .groupBy { it.SSID }.map { g -> g.value.maxByOrNull { it.level }!! }.sortedByDescending { it.level }
        if (nets.isEmpty()) { list.addView(Ui.text(this, "Nenhuma rede encontrada ainda.", 14f, pal.muted).apply { setPadding(0, dp(12), 0, dp(12)) }); return }
        for (n in nets.take(15)) {
            val secured = n.capabilities.contains("WPA") || n.capabilities.contains("WEP")
            val bars = WifiManager.calculateSignalLevel(n.level, 4)
            val r = Ui.row(this).apply {
                setPadding(dp(4), dp(12), dp(4), dp(12))
                addView(IconView(context, "wifi", if (n.SSID == current) pal.accent else pal.text), Ui.lp(dp(20), dp(20)).apply { rightMargin = dp(14) })
                val t = Ui.col(context)
                t.addView(Ui.text(context, n.SSID, 15f, pal.text))
                t.addView(Ui.text(context, (if (n.SSID == current) "Conectada · " else "") + arrayOf("Sinal fraco", "Sinal regular", "Sinal bom", "Sinal forte")[bars], 12f, pal.muted), Ui.lp(WRAP, WRAP).apply { topMargin = dp(2) })
                addView(t, Ui.lp(0, WRAP, 1f))
                if (secured) addView(IconView(context, "lock", pal.muted), Ui.lp(dp(16), dp(16)))
                setOnClickListener { if (n.SSID != current) connectWifi(n, secured) }
            }
            list.addView(r)
            list.addView(View(this).apply { setBackgroundColor(pal.line) }, Ui.lp(MATCH, dp(1)))
        }
    }

    private fun connectWifi(n: ScanResult, secured: Boolean) {
        @Suppress("DEPRECATION")
        val saved = wifi.configuredNetworks?.firstOrNull { it.SSID == "\"${n.SSID}\"" }
        if (saved != null) { joinNetwork(saved.networkId, n.SSID); return }
        if (!secured) { addAndJoin(n.SSID, null, n.capabilities); return }
        passwordDialog(n.SSID) { pass -> addAndJoin(n.SSID, pass, n.capabilities) }
    }

    @Suppress("DEPRECATION")
    private fun addAndJoin(ssid: String, pass: String?, caps: String) {
        val c = WifiConfiguration().apply {
            SSID = "\"$ssid\""
            when {
                pass == null -> allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE)
                caps.contains("WEP") -> { wepKeys[0] = "\"$pass\""; wepTxKeyIndex = 0; allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE) }
                else -> preSharedKey = "\"$pass\""
            }
        }
        val id = wifi.addNetwork(c)
        if (id < 0) { toast("Não foi possível salvar a rede"); return }
        joinNetwork(id, ssid)
    }

    @Suppress("DEPRECATION")
    private fun joinNetwork(id: Int, ssid: String) {
        wifi.disconnect(); wifi.enableNetwork(id, true); wifi.reconnect()
        toast("Conectando em $ssid")
    }

    private fun passwordDialog(ssid: String, ok: (String) -> Unit) {
        val d = Dialog(this)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val box = Ui.col(this).apply { background = Ui.round(pal.panel, dp(20).toFloat(), dp(1), pal.line); setPadding(dp(28), dp(24), dp(28), dp(22)) }
        box.addView(Ui.text(this, "Conectar em $ssid", 20f, pal.text, Fonts.light))
        val input = EditText(this).apply {
            hint = "Senha do Wi-Fi"; setHintTextColor(pal.muted); setTextColor(pal.text); textSize = 16f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            background = Ui.round(pal.panel2, dp(12).toFloat(), dp(1), pal.line); setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        box.addView(input, Ui.lp(MATCH, WRAP).apply { topMargin = dp(16) })
        val acts = Ui.row(this, Gravity.END or Gravity.CENTER_VERTICAL)
        acts.addView(button("Cancelar", false) { d.dismiss() }, Ui.lp(WRAP, WRAP).apply { rightMargin = dp(10) })
        acts.addView(button("Conectar") { val p = input.text.toString(); if (p.length >= 8 || p.length == 5 || p.length == 13) { d.dismiss(); ok(p) } else toast("Senha muito curta") })
        box.addView(acts, Ui.lp(MATCH, WRAP).apply { topMargin = dp(18) })
        d.setContentView(box, LinearLayout.LayoutParams(dp(460), WRAP))
        d.window?.setBackgroundDrawable(ColorDrawable(0))
        d.show()
    }

    // ---------- Bluetooth

    private fun btSec() {
        title("Bluetooth", "Aparelhos como adaptador OBD2 e fones. Para ligações e música do celular, use o pareamento do Telefone.")
        val a = bt
        if (a == null) { setting("Bluetooth", "Não encontrado nesta central", null); return }
        // Ligar demora uns segundos: "ligando" já conta como ligado, senão a chave volta e parece que precisa de 2 toques.
        val st = a.state
        val busy = st == BluetoothAdapter.STATE_TURNING_ON || st == BluetoothAdapter.STATE_TURNING_OFF
        setting("Bluetooth", when (st) {
                BluetoothAdapter.STATE_ON -> "Ligado · ${a.name ?: "central"}"
                BluetoothAdapter.STATE_TURNING_ON -> "Ligando…"
                BluetoothAdapter.STATE_TURNING_OFF -> "Desligando…"
                else -> "Desligado"
            },
            toggle(st == BluetoothAdapter.STATE_ON || st == BluetoothAdapter.STATE_TURNING_ON) { on ->
                if (busy) return@toggle
                if (on) btEnable(a) else a.disable()
            })
        setting("Celular para ligações", "Abre o pareamento do Telefone da central", button("Abrir", false) { Apps.open(this, Apps.PHONE, name = "Telefone") })
        if (!a.isEnabled) return

        val bonded = a.bondedDevices.orEmpty()
        val ph = Ui.row(this).apply { setPadding(0, dp(16), 0, dp(6)) }
        ph.addView(Ui.label(this, "Pareados", pal), Ui.lp(0, WRAP, 1f))
        // Nesta central os pareamentos ficam no módulo do Telefone: apagar é por lá (versão própria em breve).
        if (bonded.isNotEmpty()) ph.addView(button("Esquecer no Telefone", false) { Apps.open(this, Apps.PHONE, name = "Telefone") })
        pane.addView(ph)
        if (bonded.isEmpty()) pane.addView(Ui.text(this, "Nenhum aparelho pareado.", 14f, pal.muted).apply { setPadding(0, dp(8), 0, dp(8)) })
        for (d in bonded) deviceRow(pane, d, "Pareado")

        val head = Ui.row(this).apply { setPadding(0, dp(16), 0, dp(6)) }
        head.addView(Ui.label(this, "Aparelhos próximos", pal), Ui.lp(0, WRAP, 1f))
        head.addView(button("Procurar", false) { found.clear(); fillFound(); a.cancelDiscovery(); a.startDiscovery(); toast("Procurando por 12 segundos") })
        pane.addView(head)
        btFound = Ui.col(this)
        pane.addView(btFound)
        fillFound()
    }

    private fun fillFound() {
        val list = btFound ?: return
        list.removeAllViews()
        if (found.isEmpty()) { list.addView(Ui.text(this, "Toque em Procurar para achar aparelhos.", 14f, pal.muted).apply { setPadding(0, dp(8), 0, dp(8)) }); return }
        for (d in found.values) deviceRow(list, d, "Toque para parear") { bt?.cancelDiscovery(); d.createBond(); toast("Pareando com ${d.name ?: d.address}") }
    }

    /** Liga o Bluetooth e, se a central ignorar o primeiro pedido, tenta de novo sozinho. */
    private fun btEnable(a: BluetoothAdapter) {
        a.enable()
        h.postDelayed({ if (a.state == BluetoothAdapter.STATE_OFF) a.enable() }, 4000)
        h.postDelayed({ if (section == "bt") show("bt") }, 8000)
    }

    /** Desfaz o pareamento (função interna do Android, acessada com cuidado). */
    private fun forget(d: BluetoothDevice) {
        try { d.javaClass.getMethod("removeBond").invoke(d) } catch (_: Exception) { toast("Não foi possível esquecer ${d.name ?: d.address}") }
    }

    private fun confirm(t: String, msg: String, okLabel: String = "Confirmar", ok: () -> Unit) {
        val d = Dialog(this)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val box = Ui.col(this).apply { background = Ui.round(pal.panel, dp(20).toFloat(), dp(1), pal.line); setPadding(dp(28), dp(24), dp(28), dp(22)) }
        box.addView(Ui.text(this, t, 20f, pal.text, Fonts.light))
        box.addView(Ui.text(this, msg, 14f, pal.muted), Ui.lp(WRAP, WRAP).apply { topMargin = dp(8) })
        val acts = Ui.row(this, Gravity.END or Gravity.CENTER_VERTICAL)
        acts.addView(button("Cancelar", false) { d.dismiss() }, Ui.lp(WRAP, WRAP).apply { rightMargin = dp(10) })
        acts.addView(button(okLabel) { d.dismiss(); ok() })
        box.addView(acts, Ui.lp(MATCH, WRAP).apply { topMargin = dp(18) })
        d.setContentView(box, LinearLayout.LayoutParams(dp(460), WRAP))
        d.window?.setBackgroundDrawable(ColorDrawable(0))
        d.show()
    }

    private fun deviceRow(parent: LinearLayout, d: BluetoothDevice, sub: String, click: (() -> Unit)? = null) {
        val r = Ui.row(this).apply {
            setPadding(dp(4), dp(12), dp(4), dp(12))
            addView(IconView(context, "bt", pal.text), Ui.lp(dp(20), dp(20)).apply { rightMargin = dp(14) })
            val t = Ui.col(context)
            t.addView(Ui.text(context, d.name ?: d.address, 15f, pal.text))
            t.addView(Ui.text(context, sub, 12f, pal.muted), Ui.lp(WRAP, WRAP).apply { topMargin = dp(2) })
            addView(t, Ui.lp(0, WRAP, 1f))
            if (click != null) setOnClickListener { click() }
        }
        parent.addView(r)
        parent.addView(View(this).apply { setBackgroundColor(pal.line) }, Ui.lp(MATCH, dp(1)))
    }

    // ---------- Som

    private fun som() {
        title("Som")
        setting("Equalizador", "5 faixas e predefinições (Grave, Rock, Pop, Voz…)",
            button("Abrir") { startActivity(Intent(this, EqActivity::class.java)) })
        setting("Balanço, subwoofer e chip de som", "Ajustes avançados na tela de fábrica",
            button("Abrir", false) { Apps.open(this, Apps.AUDIO, name = "Ajuste de áudio") })
    }

    // ---------- Sistema

    private fun sistema() {
        title("Sistema")
        val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val free = mi.availMem / 1024.0 / 1024 / 1024
        setting("Memória", String.format("%.1f GB livres de %.0f GB", free, Math.ceil(mi.totalMem / 1024.0 / 1024 / 1024)).replace('.', ','),
            button("Liberar memória") {
                val mb = Apps.cleanMemory(this)
                h.postDelayed({ show("sistema") }, 800); toast(if (mb > 0) "Apps fechados · $mb MB liberados" else "Apps em segundo plano fechados")
            })
        setting("Usar o Fiesta como tela inicial", "Desligue para o botão Home abrir o layout de fábrica. Para voltar, abra o app Fiesta Launcher.",
            toggle(!prefs.factoryHome) { on ->
                prefs.factoryHome = !on
                if (on) { toast("Fiesta Launcher ativado"); Apps.goHome(this) }
                else { toast("Voltando ao layout de fábrica"); Apps.goHome(this); finishAffinity() }
            })
        setting("Configurações do Android", "Data e hora, idioma, armazenamento", button("Abrir", false) { Apps.open(this, Apps.SETTINGS, name = "Configurações") })
        val upd = button("Procurar", false) {}
        val updRow = setting("Atualização", "Busca a versão mais nova do Fiesta Launcher", upd)
        val updDesc = (updRow.getChildAt(0) as LinearLayout).getChildAt(1) as TextView
        upd.setOnClickListener {
            updDesc.text = "Procurando…"
            Updater.check(this) { rel, err ->
                when {
                    err != null -> updDesc.text = err
                    rel == null -> updDesc.text = "Você já está na versão mais nova"
                    else -> {
                        updDesc.text = "Versão ${rel.versionName} disponível" + if (rel.notes.isNotBlank()) " · ${rel.notes.lines().first().take(60)}" else ""
                        upd.text = "Baixar e instalar"; upd.background = Ui.round(pal.accent, dp(999).toFloat()); upd.setTextColor(pal.onAccent)
                        upd.setOnClickListener {
                            upd.isEnabled = false
                            Updater.downloadAndInstall(this, rel, { p -> updDesc.text = "Baixando… $p%" }) { e ->
                                upd.isEnabled = true
                                updDesc.text = e ?: "Toque em Instalar na tela do Android"
                            }
                        }
                    }
                }
            }
        }
        val v = try { packageManager.getPackageInfo(packageName, 0).versionName } catch (_: Exception) { "" }
        setting("Sobre", "Fiesta Launcher $v · CSK Smart · Allwinner T3 · Android 7.1", null)
    }
}
