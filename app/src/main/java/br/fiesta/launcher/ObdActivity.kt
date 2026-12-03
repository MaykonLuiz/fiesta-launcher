package br.fiesta.launcher

import android.annotation.SuppressLint
import android.app.Dialog
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.view.Window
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

/** Painel do carro pelo OBD2: dados do motor ao vivo, luz de injeção e códigos de falha. */
@SuppressLint("MissingPermission")
class ObdActivity : Screen() {
    override val screenTitle = "Carro"
    override val icon = "car"
    override val tint = 0xFF34C3D6.toInt() to 0xFF1E5BD6.toInt()

    private lateinit var tvState: TextView
    private lateinit var dot: View
    private lateinit var btnConn: TextView
    private lateinit var btnBt: TextView
    private lateinit var tvMil: TextView
    private lateinit var tvMilSub: TextView
    private lateinit var tvBat: TextView
    private lateinit var codeList: LinearLayout
    private val tiles = LinkedHashMap<String, TextView>()
    private var codes: Obd.Codes? = null
    private var reading = false
    private val listener: () -> Unit = { render() }

    // ------------------------------------------------------------------ montagem
    override fun headerExtra(row: LinearLayout) {
        dot = View(this).apply { background = Ui.round(pal.muted, dp(999).toFloat()) }
        row.addView(dot, Ui.lp(dp(10), dp(10)).apply { rightMargin = dp(8) })
        tvState = Ui.text(this, "", 13f, pal.muted).apply { maxLines = 1 }
        row.addView(tvState, Ui.lp(WRAP, WRAP).apply { rightMargin = dp(12) })
        btnConn = chip("Conectar") { onConnClick() }
        btnConn.setOnLongClickListener { Obd.disconnect(); chooseAdapter(); true }   // segurar: trocar de adaptador
        btnBt = chip("Ligar Bluetooth") { toggleBt() }
        row.addView(chip("Relatório") { reportDialog() }, Ui.lp(WRAP, WRAP).apply { rightMargin = dp(8) })
        row.addView(btnConn)
    }

    override fun content(): View {
        val row = Ui.row(this, Gravity.TOP)

        // esquerda: dados ao vivo
        val left = Ui.col(this).apply { background = Ui.card(this@ObdActivity, pal); setPadding(dp(18), dp(14), dp(18), dp(14)) }
        left.addView(Ui.label(this, "Motor agora", pal))
        val g = GridLayout(this).apply { columnCount = 3; rowCount = 3 }
        val items = listOf("rpm" to "Rotação", "speed" to "Velocidade", "coolant" to "Temp. do motor",
            "volts" to "Bateria", "load" to "Carga do motor", "throttle" to "Acelerador",
            "intake" to "Temp. do ar", "fuel" to "Combustível", "trim" to "Correção mistura")
        items.forEachIndexed { i, (key, label) ->
            val t = Ui.col(this).apply { background = Ui.round(pal.panel2, dp(14).toFloat(), dp(1), pal.line); setPadding(dp(14), dp(10), dp(10), dp(10)) }
            t.addView(Ui.text(this, label, 11f, pal.muted, Fonts.medium, 0.04f).apply { maxLines = 1 })
            t.addView(View(this), Ui.lp(1, 0, 1f))
            val v = Ui.text(this, "--", if (key == "rpm") 40f else 32f, pal.text, Fonts.thin).apply { maxLines = 1 }
            t.addView(v, Ui.lp(WRAP, WRAP))
            tiles[key] = v
            g.addView(t, GridLayout.LayoutParams(GridLayout.spec(i / 3, 1f), GridLayout.spec(i % 3, 1f)).apply {
                width = 0; height = 0; setMargins(dp(4), dp(4), dp(4), dp(4))
            })
        }
        left.addView(g, Ui.lp(MATCH, 0, 1f).apply { topMargin = dp(8) })
        row.addView(left, Ui.lp(0, MATCH, 1.35f))

        // direita: luz de injeção e códigos
        // direita, em cima: a viagem (estrada com o Fiesta, velocidade e km do GPS)
        val side = Ui.col(this)
        val drive = FrameLayout(this).apply { background = Ui.card(this@ObdActivity, pal); setPadding(dp(1), dp(1), dp(1), dp(1)) }
        drive.addView(DriveView(this, pal.night, corner = dp(17).toFloat(), hud = true), FrameLayout.LayoutParams(MATCH, MATCH))
        side.addView(drive, Ui.lp(MATCH, 0, 1.05f))
        val right = Ui.col(this).apply { background = Ui.card(this@ObdActivity, pal); setPadding(dp(18), dp(12), dp(18), dp(12)) }
        right.addView(Ui.label(this, "Luz de injeção", pal))
        tvMil = Ui.text(this, "--", 22f, pal.text, Fonts.light)
        right.addView(tvMil, Ui.lp(WRAP, WRAP).apply { topMargin = dp(6) })
        tvMilSub = Ui.text(this, "", 12f, pal.muted)
        right.addView(tvMilSub, Ui.lp(MATCH, WRAP).apply { topMargin = dp(2) })
        tvBat = Ui.text(this, "", 12f, pal.muted)
        right.addView(tvBat, Ui.lp(MATCH, WRAP).apply { topMargin = dp(2) })
        val acts = Ui.row(this)
        acts.addView(chip("Ler códigos", true) { readCodes() }, Ui.lp(0, WRAP, 1f).apply { rightMargin = dp(6) })
        acts.addView(chip("Histórico") { history() }, Ui.lp(0, WRAP, 1f).apply { rightMargin = dp(6) })
        acts.addView(dangerChip("Apagar") { askClear() }, Ui.lp(0, WRAP, 1f))
        right.addView(acts, Ui.lp(MATCH, WRAP).apply { topMargin = dp(12) })
        val sc = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        codeList = Ui.col(this)
        sc.addView(codeList, FrameLayout.LayoutParams(MATCH, WRAP))
        right.addView(sc, Ui.lp(MATCH, 0, 1f).apply { topMargin = dp(8) })
        side.addView(right, Ui.lp(MATCH, 0, 1f).apply { topMargin = dp(10) })
        row.addView(side, Ui.lp(0, MATCH, 1f).apply { leftMargin = dp(12) })
        return row
    }

    private fun dangerChip(text: String, action: () -> Unit): TextView =
        Ui.text(this, text, 14f, 0xFFE5484D.toInt(), Fonts.medium).apply {
            background = Ui.round(pal.panel2, dp(999).toFloat(), dp(1), Ui.withAlpha(0xFFE5484D.toInt(), 0x99))
            setPadding(dp(12), dp(9), dp(12), dp(9)); gravity = Gravity.CENTER
            setOnClickListener { action() }; Ui.press(this)
        }

    // ------------------------------------------------------------------ ciclo de vida
    override fun onResume() {
        registerReceiver(btState, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED))
        super.onResume()
        Obd.listen(listener)
        Obd.fast = true
        if (Obd.state == Obd.State.OFF && Obd.savedAddress(this).isNotEmpty()) Obd.connect(this, Obd.savedAddress(this))
        render()
        if (Obd.state == Obd.State.OFF && Obd.savedAddress(this).isEmpty()) chooseAdapter()
    }

    override fun onPause() {
        super.onPause(); Obd.fast = false; Obd.unlisten(listener)
        try { unregisterReceiver(btState) } catch (_: Exception) { }
    }

    // ------------------------------------------------------------------ atalho do Bluetooth do Android
    /**
     * Os apps de diagnóstico (Car Scanner, Torque) só enxergam o adaptador pelo Bluetooth do próprio Android.
     * Nesta central ele pode ficar desligado (as ligações usam o módulo de fábrica), então o atalho liga aqui mesmo.
     */
    private var openPickerWhenOn = false
    private val btState = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val st = i.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)
            Obd.note("Bluetooth do Android: " + when (st) {
                BluetoothAdapter.STATE_ON -> "ligou"; BluetoothAdapter.STATE_TURNING_ON -> "ligando…"
                BluetoothAdapter.STATE_OFF -> "desligou"; else -> "desligando…" })
            renderBt()
            if (st == BluetoothAdapter.STATE_ON && openPickerWhenOn) { openPickerWhenOn = false; chooseAdapter() }
        }
    }

    private fun renderBt() {
        val bt = BluetoothAdapter.getDefaultAdapter()
        btnBt.text = when (bt?.state) {
            BluetoothAdapter.STATE_ON -> "Bluetooth ligado"
            BluetoothAdapter.STATE_TURNING_ON -> "Ligando…"
            else -> "Ligar Bluetooth"
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun toggleBt() {
        val bt = BluetoothAdapter.getDefaultAdapter() ?: return
        if (bt.isEnabled) { toast("Bluetooth do Android já está ligado"); return }
        enableBt(bt)
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun enableBt(bt: BluetoothAdapter) {
        val ok = try { bt.enable() } catch (_: Exception) { false }
        Obd.note(if (ok) "Pedi para ligar o Bluetooth do Android" else "A central recusou ligar o Bluetooth direto; abrindo a janela do Android")
        if (!ok) try { startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) } catch (_: Exception) { toast("Não consegui ligar o Bluetooth") }
        renderBt()
    }

    private fun render() {
        renderBt()
        tvBat.text = BatteryWatch.summary(this)
        val st = Obd.state
        tvState.text = when {
            st == Obd.State.OFF && Obd.savedAddress(this).isEmpty() -> "Nenhum adaptador escolhido"
            else -> Obd.status
        }
        dot.background = Ui.round(when (st) { Obd.State.ON -> 0xFF22B35A.toInt(); Obd.State.CONNECTING -> 0xFFF5A524.toInt(); else -> pal.muted }, dp(999).toFloat())
        btnConn.text = when (st) { Obd.State.OFF -> if (Obd.savedAddress(this).isEmpty()) "Escolher adaptador" else "Conectar"; else -> "Desconectar" }

        fun set(k: String, v: Any?, unit: String) { tiles[k]?.text = if (v == null) "--" else "$v$unit" }
        set("rpm", Obd.rpm, "")
        set("speed", Obd.speed, " km/h")
        set("coolant", Obd.coolant, " °C")
        set("volts", Obd.volts?.let { String.format(Locale("pt", "BR"), "%.1f", it) }, " V")
        set("load", Obd.load, "%")
        set("throttle", Obd.throttle, "%")
        set("intake", Obd.intake, " °C")
        set("fuel", Obd.fuel, "%")
        tiles["trim"]?.text = if (Obd.stft == null && Obd.ltft == null) "--" else "${sign(Obd.stft)} / ${sign(Obd.ltft)}%"
        // alerta visual simples
        tiles["coolant"]?.setTextColor(if ((Obd.coolant ?: 0) >= 105) 0xFFE5484D.toInt() else pal.text)
        tiles["volts"]?.setTextColor(Obd.volts.let { if (it != null && (it < 11.8 || it > 15.0)) 0xFFE5484D.toInt() else pal.text })

        if (st != Obd.State.ON) { tvMil.text = "--"; tvMilSub.text = "Conecte o adaptador com a ignição ligada." }
        else {
            tvMil.text = if (Obd.mil) "Acesa" else "Apagada"
            tvMil.setTextColor(if (Obd.mil) 0xFFF5A524.toInt() else pal.text)
            val n = maxOf(Obd.dtcCount, codes?.stored?.size ?: 0)
            tvMilSub.text = when {
                codes != null && n > 0 -> "O carro tem $n código(s) guardado(s), listados abaixo."
                n > 0 -> "O carro informa $n código(s) guardado(s). Toque em Ler códigos."
                Obd.mil -> "A luz está acesa. Toque em Ler códigos para ver o motivo."
                else -> "Nenhum código guardado informado pelo carro."
            }
        }
        if (codes == null && !reading) {
            codeList.removeAllViews()
            codeList.addView(Ui.text(this, "Toque em Ler códigos para ver as falhas.", 13f, pal.muted))
        }
    }

    private fun sign(v: Int?) = when { v == null -> "--"; v > 0 -> "+$v"; else -> "$v" }

    // ------------------------------------------------------------------ códigos
    private fun readCodes() {
        if (Obd.state != Obd.State.ON) { toast("Conecte o adaptador primeiro"); return }
        reading = true
        codeList.removeAllViews()
        codeList.addView(Ui.text(this, "Lendo códigos…", 13f, pal.muted))
        Obd.readCodes { c ->
            reading = false; codes = c
            showCodes(c)
        }
    }

    private fun showCodes(c: Obd.Codes?) {
        codeList.removeAllViews()
        if (c == null) { codeList.addView(Ui.text(this, "Não consegui ler. Confira a conexão.", 13f, pal.muted)); return }
        val all = c.stored.map { it to "Guardado" } + c.pending.filter { it !in c.stored }.map { it to "Pendente" } +
            c.permanent.filter { it !in c.stored }.map { it to "Permanente" }
        if (all.isEmpty()) {
            codeList.addView(Ui.text(this, "Nenhum código de falha. Tudo certo.", 15f, 0xFF22B35A.toInt(), Fonts.medium))
            return
        }
        for ((code, kind) in all) codeList.addView(codeRow(code, kind), Ui.lp(MATCH, WRAP).apply { bottomMargin = dp(6) })
        codeList.addView(Ui.text(this, "Pendente: o carro desconfia, mas ainda não acendeu a luz. Permanente: só some sozinho depois que o carro confirmar o conserto.", 11f, pal.muted),
            Ui.lp(MATCH, WRAP).apply { topMargin = dp(4) })
    }

    private fun codeRow(code: String, kind: String): View {
        val r = Ui.row(this, Gravity.TOP).apply { background = Ui.round(pal.panel2, dp(12).toFloat(), dp(1), pal.line); setPadding(dp(12), dp(10), dp(12), dp(10)) }
        val color = if (kind == "Guardado") 0xFFF5A524.toInt() else pal.muted
        r.addView(Ui.text(this, code, 16f, color, Fonts.medium), Ui.lp(dp(66), WRAP))
        val t = Ui.col(this)
        t.addView(Ui.text(this, Dtc.describe(code), 13f, pal.text))
        t.addView(Ui.text(this, kind, 11f, pal.muted), Ui.lp(WRAP, WRAP).apply { topMargin = dp(2) })
        r.addView(t, Ui.lp(0, WRAP, 1f))
        return r
    }

    private fun askClear() {
        if (Obd.state != Obd.State.ON) { toast("Conecte o adaptador primeiro"); return }
        val c = codes
        if (c == null) { toast("Leia os códigos antes de apagar"); return }
        dialog("Apagar códigos de falha?",
            "Antes de apagar:\n" +
            "• Motor DESLIGADO, só a ignição ligada, carro parado.\n" +
            "• Apagar não conserta nada. Se a falha continuar, a luz acende de novo.\n" +
            "• Os testes de emissões do carro zeram e levam alguns dias rodando para refazer (importante antes de vistoria).\n" +
            "• Os códigos lidos ficam guardados no Histórico.",
            "Apagar agora", danger = true) { doClear() }
    }

    private fun doClear() {
        codeList.removeAllViews()
        codeList.addView(Ui.text(this, "Conferindo se o motor está desligado…", 13f, pal.muted))
        Obd.clearCodes { ok, msg ->
            dialog(if (ok) "Pronto" else "Nada foi apagado", msg, "Ok", danger = false) { }
            if (ok) readCodes() else showCodes(codes)
        }
    }

    private fun history() {
        val h = DtcHistory.list(this)
        val fmt = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale("pt", "BR"))
        val msg = if (h.isEmpty()) "Nenhum código registrado ainda." else h.take(12).joinToString("\n\n") { (t, cs) ->
            fmt.format(Date(t)) + "\n" + cs.joinToString("\n") { "$it  ${Dtc.describe(it)}" }
        }
        dialog("Histórico de códigos", msg, "Fechar", danger = false, scroll = true) { }
    }

    // ------------------------------------------------------------------ adaptador
    private fun onConnClick() {
        when {
            Obd.state != Obd.State.OFF -> Obd.disconnect()
            Obd.savedAddress(this).isEmpty() -> chooseAdapter()
            else -> Obd.connect(this, Obd.savedAddress(this))
        }
    }

    private var picker: Dialog? = null
    private var pickerList: LinearLayout? = null
    private val found = LinkedHashMap<String, BluetoothDevice>()
    private val scanReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                BluetoothDevice.ACTION_FOUND -> {
                    @Suppress("DEPRECATION") val d = i.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE) ?: return
                    if (found.put(d.address, d) == null) Obd.note("Busca do Android achou: ${d.name ?: "(sem nome)"} ${d.address}")
                    fillPicker()
                }
                // busca do módulo de fábrica (a mesma que Ferramentas > Parear OBD usa)
                "com.bt.ACTION_BT_DEVICE_FOUND" -> {
                    val addr = i.getStringExtra("extra_bt_device_address")?.uppercase() ?: return
                    val nm = i.getStringExtra("extra_bt_device_name").orEmpty()
                    if (nm.isNotEmpty()) names[addr] = nm
                    val d = try { BluetoothAdapter.getDefaultAdapter()?.getRemoteDevice(addr) } catch (_: Exception) { null } ?: return
                    if (found.put(addr, d) == null) Obd.note("Busca do módulo achou: ${nm.ifEmpty { "(sem nome)" }} $addr")
                    fillPicker()
                }
                // adaptador "dormindo" às vezes só aparece depois de algumas rodadas de busca
                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> {
                    if (--scanRounds > 0 && picker?.isShowing == true) try { BluetoothAdapter.getDefaultAdapter()?.startDiscovery() } catch (_: Exception) { }
                    else { classicDone = true; if (bleDone) endSearch() }
                }
                BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                    @Suppress("DEPRECATION") val d = i.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE) ?: return
                    if (d.bondState == BluetoothDevice.BOND_BONDED && Obd.looksLikeObd(d)) { use(d); return }
                    fillPicker()
                }
            }
        }
    }

    // ------------------------------------------------------------------ escolha pelo módulo de fábrica
    private val moduleFound = LinkedHashMap<String, String>()     // endereço -> nome
    private var moduleList: LinearLayout? = null
    private var moduleLine: TextView? = null
    private val moduleReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                "com.bt.ACTION_BT_DEVICE_FOUND" -> {
                    val a = i.getStringExtra("extra_bt_device_address")?.let { GocSpp.moduleAddress(it) } ?: return
                    val n = i.getStringExtra("extra_bt_device_name").orEmpty()
                    if (moduleFound.put(a, n.ifEmpty { a }) == null) Obd.note("Busca do módulo achou: ${n.ifEmpty { "(sem nome)" }}")
                    fillModule()
                }
                "com.bt.ACTION_BT_DISCOVER_FINISH" -> { moduleLine?.text = "Busca terminou · ${moduleFound.size} aparelho(s)"; fillModule(false) }
            }
        }
    }

    /**
     * Nesta central o Bluetooth do Android fica parado: a busca e a conexão vão pelo módulo de fábrica,
     * do mesmo jeito que Ferramentas > Parear OBD, e os dados pelo canal SPP dele (GocSpp).
     */
    private fun chooseModule() {
        val d = Dialog(this); d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val box = Ui.col(this).apply { background = Ui.round(pal.panel, dp(20).toFloat(), dp(1), pal.line); setPadding(dp(24), dp(20), dp(24), dp(18)) }
        box.addView(Ui.text(this, "Escolher o adaptador OBD2", 20f, pal.text, Fonts.light))
        box.addView(Ui.text(this, "Ignição ligada e adaptador encaixado. A busca usa o Bluetooth de fábrica da central; " +
            "toque no adaptador (OBDII) quando ele aparecer. A senha 1234 é usada sozinha só durante a conexão.", 13f, pal.muted),
            Ui.lp(MATCH, WRAP).apply { topMargin = dp(6) })
        moduleLine = Ui.text(this, "Procurando…", 13f, pal.accent, Fonts.medium)
        box.addView(moduleLine, Ui.lp(MATCH, WRAP).apply { topMargin = dp(8) })
        val sc = ScrollView(this)
        moduleList = Ui.col(this)
        sc.addView(moduleList, FrameLayout.LayoutParams(MATCH, WRAP))
        box.addView(sc, Ui.lp(MATCH, dp(260)).apply { topMargin = dp(10) })
        val acts = Ui.row(this, Gravity.END or Gravity.CENTER_VERTICAL)
        acts.addView(chip("Fechar") { d.dismiss() }, Ui.lp(WRAP, WRAP).apply { rightMargin = dp(10) })
        acts.addView(chip("Relatório") { reportDialog() }, Ui.lp(WRAP, WRAP).apply { rightMargin = dp(10) })
        acts.addView(chip("Procurar de novo", true) { searchModule() })
        box.addView(acts, Ui.lp(MATCH, WRAP).apply { topMargin = dp(12) })
        d.setContentView(box, LinearLayout.LayoutParams(dp(560), WRAP))
        d.window?.setBackgroundDrawable(ColorDrawable(0))
        registerReceiver(moduleReceiver, IntentFilter().apply { addAction("com.bt.ACTION_BT_DEVICE_FOUND"); addAction("com.bt.ACTION_BT_DISCOVER_FINISH") })
        d.setOnDismissListener { try { unregisterReceiver(moduleReceiver) } catch (_: Exception) { }; BtLink.stopSearch(); moduleList = null }
        d.show()
        picker = d
        // o salvo aparece logo, sem esperar a busca
        Obd.savedAddress(this).takeIf { it.isNotEmpty() }?.let { moduleFound.putIfAbsent(GocSpp.moduleAddress(it), Obd.savedName(this).ifEmpty { it }) }
        fillModule()
        searchModule()
    }

    private fun searchModule() {
        BtLink.connect(this)
        moduleLine?.text = "Procurando… (leva uns 15 segundos)"
        window.decorView.postDelayed({
            if (BtLink.isReady) { BtLink.startSearch(); Obd.note("Busca pelo módulo de fábrica iniciada") }
            else { moduleLine?.text = "O Bluetooth de fábrica não respondeu. Tente de novo."; Obd.note("Módulo de fábrica não ligou para a busca") }
        }, if (BtLink.isReady) 0L else 800L)
    }

    private fun fillModule(searching: Boolean = true) {
        val list = moduleList ?: return
        list.removeAllViews()
        if (moduleFound.isEmpty()) list.addView(Ui.text(this, if (searching) "Procurando… nada ainda." else
            "Nada encontrado. Confira: ignição ligada e luz do adaptador acesa.", 13f, pal.muted).apply { setPadding(0, dp(6), 0, dp(6)) })
        val sorted = moduleFound.entries.sortedByDescending { it.value.uppercase().let { n -> n.startsWith("OBD") || n.contains("ELM") || n.startsWith("V-LINK") } }
        for ((a, n) in sorted) {
            val obd = n.uppercase().let { it.contains("OBD") || it.contains("ELM") || it.contains("LINK") }
            val r = Ui.row(this).apply { setPadding(dp(4), dp(10), dp(4), dp(10)) }
            r.addView(IconView(this, if (obd) "car" else "bt", if (obd) pal.accent else pal.muted), Ui.lp(dp(22), dp(22)).apply { rightMargin = dp(12) })
            val t = Ui.col(this)
            t.addView(Ui.text(this, n, 15f, pal.text))
            t.addView(Ui.text(this, if (obd) "Parece um OBD2 · toque para usar" else "Toque para usar", 11f, pal.muted))
            r.addView(t, Ui.lp(0, WRAP, 1f))
            r.setOnClickListener {
                picker?.dismiss()
                Obd.disconnect()
                Obd.connectModule(this, a, n)
                toast("Conectando em $n")
            }
            Ui.press(r, 0.98f)
            list.addView(r)
        }
    }

    private fun chooseAdapter() {
        if (Obd.useModule()) { if (picker?.isShowing != true) chooseModule(); return }
        val bt = BluetoothAdapter.getDefaultAdapter()
        if (bt == null) { Obd.note("Escolher adaptador: o Android não tem Bluetooth próprio nesta central"); reportDialog(); return }
        if (!bt.isEnabled) {
            // Não liga sozinho: nesta central o Bluetooth é do módulo de fábrica (chip XR829 + gocsdk).
            Obd.note("Escolher adaptador: Bluetooth do Android parado (o Bluetooth desta central é o módulo de fábrica)")
            reportDialog(); return
        }
        if (picker?.isShowing == true) return
        val d = Dialog(this); d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val box = Ui.col(this).apply { background = Ui.round(pal.panel, dp(20).toFloat(), dp(1), pal.line); setPadding(dp(24), dp(20), dp(24), dp(18)) }
        box.addView(Ui.text(this, "Escolher o adaptador OBD2", 20f, pal.text, Fonts.light))
        box.addView(Ui.text(this, "Ignição ligada e adaptador encaixado. A busca começa sozinha; toque no adaptador quando ele aparecer " +
            "(a senha 1234/0000 é respondida automaticamente).\n" +
            "Importante: o adaptador só aceita UM aparelho por vez. Toque em DESCONECTAR no Car Scanner (ou desligue o Bluetooth do celular) antes.", 13f, pal.muted),
            Ui.lp(MATCH, WRAP).apply { topMargin = dp(6) })
        searchLine = Ui.text(this, "", 13f, pal.accent, Fonts.medium)
        box.addView(searchLine, Ui.lp(MATCH, WRAP).apply { topMargin = dp(8) })
        val sc = ScrollView(this)
        pickerList = Ui.col(this)
        sc.addView(pickerList, FrameLayout.LayoutParams(MATCH, WRAP))
        box.addView(sc, Ui.lp(MATCH, dp(280)).apply { topMargin = dp(12) })
        val acts = Ui.row(this, Gravity.END or Gravity.CENTER_VERTICAL)
        acts.addView(chip("Fechar") { d.dismiss() }, Ui.lp(WRAP, WRAP).apply { rightMargin = dp(10) })
        acts.addView(chip("Digitar endereço") { addressDialog() }, Ui.lp(WRAP, WRAP).apply { rightMargin = dp(10) })
        acts.addView(chip("Relatório") { reportDialog() }, Ui.lp(WRAP, WRAP).apply { rightMargin = dp(10) })
        acts.addView(chip("Procurar de novo", true) { startSearch(bt) })
        box.addView(acts, Ui.lp(MATCH, WRAP).apply { topMargin = dp(12) })
        d.setContentView(box, LinearLayout.LayoutParams(dp(560), WRAP))
        d.window?.setBackgroundDrawable(ColorDrawable(0))
        d.setOnDismissListener { try { unregisterReceiver(scanReceiver) } catch (_: Exception) { }; try { bt.cancelDiscovery() } catch (_: Exception) { }; stopBleScan(bt); BtLink.stopSearch(); picker = null }
        registerReceiver(scanReceiver, IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_FOUND); addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED); addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
            addAction("com.bt.ACTION_BT_DEVICE_FOUND")
        })
        picker = d
        fillPicker()
        d.show()
        startSearch(bt)
    }

    // ------------------------------------------------------------------ busca com diagnóstico
    private var searchLine: TextView? = null
    private var searching = false
    private var searched = false
    private var classicDone = true
    private var bleDone = true
    private var searchNote = ""

    private fun hasLocation() = checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
    private fun locationOn() = try {
        android.provider.Settings.Secure.getInt(contentResolver, android.provider.Settings.Secure.LOCATION_MODE) != 0
    } catch (_: Exception) { true }

    /**
     * Procura clássico + BLE e mostra o que está acontecendo. Desde o Android 6 a busca Bluetooth só devolve
     * resultados com a permissão de localização: sem ela, a busca "funciona" mas volta vazia, sem aviso.
     */
    private fun startSearch(bt: BluetoothAdapter) {
        if (!hasLocation()) {
            searchLine?.text = "Falta permitir \"localização\": o Android exige isso para procurar aparelhos Bluetooth. Toque em Permitir na janela."
            requestPermissions(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION), 7)
            return
        }
        found.clear(); scanRounds = 3
        try { bt.cancelDiscovery() } catch (_: Exception) { }
        val classicOk = try { bt.startDiscovery() } catch (_: Exception) { false }
        val bleOk = startBleScan(bt)
        // também pede ao módulo de fábrica: é a busca que achou o "OBDII" em Ferramentas
        BtLink.connect(this)
        if (BtLink.isReady) BtLink.startSearch()
        Obd.note("Busca: Android ${if (classicOk) "ok" else "recusada"} · LE ${if (bleOk) "ok" else "indisponível"} · módulo ${if (BtLink.isReady) "ok" else "não ligado"} · " +
            "localização ${if (locationOn()) "ligada" else "desligada"} · pareados: ${bt.bondedDevices.orEmpty().joinToString { (it.name ?: "?") + " " + it.address }.ifEmpty { "nenhum" }}")
        classicDone = !classicOk; bleDone = !bleOk
        searching = classicOk || bleOk; searched = true
        searchNote = when {
            !classicOk && !bleOk -> "A central recusou a busca Bluetooth. Desligue e ligue o Bluetooth em Ajustes e tente de novo."
            !classicOk -> "Busca comum recusada pela central; procurando só Bluetooth LE."
            !bleOk -> "Busca Bluetooth LE indisponível; procurando só a comum."
            !locationOn() -> "Localização da central desligada: adaptadores Bluetooth LE podem não aparecer."
            else -> ""
        }
        fillPicker()
    }

    private fun endSearch() { searching = false; if (picker?.isShowing == true) fillPicker() }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != 7) return
        val bt = BluetoothAdapter.getDefaultAdapter() ?: return
        if (hasLocation()) startSearch(bt)
        else searchLine?.text = "Sem a permissão de localização o Android não deixa procurar. Ative em Configurações > Apps > Fiesta Launcher > Permissões."
    }

    private fun fillPicker() {
        val list = pickerList ?: return
        list.removeAllViews()
        val bt = BluetoothAdapter.getDefaultAdapter() ?: return
        val bonded = bt.bondedDevices.orEmpty().sortedByDescending { Obd.looksLikeObd(it) }
        val near = found.values.filter { f -> bonded.none { it.address == f.address } }.sortedByDescending { Obd.looksLikeObd(it) }
        list.addView(Ui.label(this, "Pareados", pal))
        for (d in bonded) list.addView(deviceRow(d, if (Obd.looksLikeObd(d)) "Parece um OBD2 · toque para usar" else "Toque para usar") { use(d) })
        list.addView(Ui.label(this, "Por perto", pal), Ui.lp(WRAP, WRAP).apply { topMargin = dp(12) })
        if (near.isEmpty()) list.addView(Ui.text(this, when {
            searching -> "Procurando… nada ainda."
            searched -> "Nada encontrado. Confira: ignição ligada, luz do adaptador acesa e o celular DESCONECTADO do adaptador (Car Scanner > Desconectar)."
            else -> "Toque em Procurar."
        }, 13f, pal.muted).apply { setPadding(0, dp(6), 0, dp(6)) })
        // Bluetooth comum: toque conecta direto; se precisar parear, a senha é respondida sozinha (Obd.kt)
        for (d in near) list.addView(deviceRow(d,
            if (d.type == BluetoothDevice.DEVICE_TYPE_LE) "Bluetooth LE · toque para usar" else "Toque para usar") {
            try { bt.cancelDiscovery() } catch (_: Exception) { }; stopBleScan(bt); use(d)
        })
        searchLine?.text = (if (searching) "Procurando… ${found.size} aparelho(s) encontrado(s)" else if (searched) "Busca terminou · ${found.size} aparelho(s)" else "") +
            (if (searchNote.isNotEmpty()) "\n$searchNote" else "")
        searchLine?.setTextColor(if (searchNote.isNotEmpty()) 0xFFF5A524.toInt() else pal.accent)
    }

    private fun deviceRow(d: BluetoothDevice, sub: String, click: () -> Unit): View {
        val r = Ui.row(this).apply { setPadding(dp(4), dp(10), dp(4), dp(10)) }
        val obd = Obd.looksLikeObd(d)
        r.addView(IconView(this, if (obd) "car" else "bt", if (obd) pal.accent else pal.muted), Ui.lp(dp(22), dp(22)).apply { rightMargin = dp(12) })
        val t = Ui.col(this)
        t.addView(Ui.text(this, d.name ?: names[d.address.uppercase()] ?: d.address, 15f, pal.text))
        t.addView(Ui.text(this, "$sub · ${d.address}", 11f, pal.muted))
        r.addView(t, Ui.lp(0, WRAP, 1f))
        r.setOnClickListener { click() }
        Ui.press(r, 0.98f)
        return r
    }

    private var scanRounds = 0
    private val names = HashMap<String, String>()

    /** Mostra o relatório das tentativas, para fotografar e mandar quando algo não conecta. */
    private fun reportDialog() {
        BtLink.connect(this)
        Thread {
            val env = environment()
            runOnUiThread { if (!isFinishing) showReport(env) }
        }.start()
    }

    /** Retrato do Bluetooth desta central: qual caminho de fábrica ela usa e o estado de cada lado. */
    @android.annotation.SuppressLint("MissingPermission")
    private fun environment(): String {
        val out = ArrayList<String>()
        val base = try {
            Class.forName("android.os.SystemProperties").getMethod("get", String::class.java, String::class.java)
                .invoke(null, "ro.nwd.config.path", "/config") as String
        } catch (_: Exception) { "/config" }
        val mod = try {
            java.io.File("$base/app/UartConfig.ini").readLines().firstOrNull { it.trim().startsWith("bt_module") }
                ?.substringAfter('=')?.trim()
        } catch (e: Exception) { "não li (${e.javaClass.simpleName})" }
        out += "config de fábrica bt_module = ${mod ?: "ausente"}" + when (mod) {
            "0" -> " → módulo Bluetooth separado (comandos AT#), fora do Android"
            "1" -> " → Bluetooth do próprio Android"
            else -> ""
        }
        val bt = BluetoothAdapter.getDefaultAdapter()
        out += if (bt == null) "Android: sem Bluetooth" else try {
            "Android: Bluetooth ${if (bt.isEnabled) "ligado" else "DESLIGADO"} · nome \"${bt.name}\" · " +
                "pareados: ${bt.bondedDevices.orEmpty().joinToString { (it.name ?: "?") + " " + it.address }.ifEmpty { "nenhum" }}"
        } catch (e: Exception) { "Android: erro ao ler (${e.message})" }
        out += "permissão de localização: ${if (hasLocation()) "sim" else "NÃO"} · localização ${if (locationOn()) "ligada" else "desligada"}"
        for (i in 0 until 20) { if (BtLink.isReady) break; android.os.SystemClock.sleep(100) }
        out += BtLink.describe()
        out += "adaptador salvo: ${Obd.savedName(this).ifEmpty { "nenhum" }} ${Obd.savedAddress(this)}"
        return out.joinToString("\n")
    }

    private fun showReport(env: String) {
        val d = Dialog(this); d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val box = Ui.col(this).apply { background = Ui.round(pal.panel, dp(20).toFloat(), dp(1), pal.line); setPadding(dp(24), dp(20), dp(24), dp(18)) }
        box.addView(Ui.text(this, "Relatório do OBD2", 20f, pal.text, Fonts.light))
        box.addView(Ui.text(this, "Tire uma foto desta tela se não conectar.", 13f, pal.muted), Ui.lp(MATCH, WRAP).apply { topMargin = dp(4) })
        val sc = ScrollView(this)
        sc.addView(Ui.text(this, env + "\n\n" + Obd.report(), 12f, pal.text).apply { setTextIsSelectable(true); typeface = android.graphics.Typeface.MONOSPACE }, FrameLayout.LayoutParams(MATCH, WRAP))
        box.addView(sc, Ui.lp(MATCH, dp(320)).apply { topMargin = dp(10) })
        val acts = Ui.row(this, Gravity.END or Gravity.CENTER_VERTICAL)
        acts.addView(chip("Fechar", true) { d.dismiss() })
        box.addView(acts, Ui.lp(MATCH, WRAP).apply { topMargin = dp(12) })
        d.setContentView(box, LinearLayout.LayoutParams(dp(700), WRAP))
        d.window?.setBackgroundDrawable(ColorDrawable(0))
        d.show()
    }

    /**
     * Busca de adaptadores BLE ("Bluetooth 4.0"). Eles não aparecem na busca comum e não pedem senha:
     * é assim que o Car Scanner do celular conecta sem digitar nada.
     */
    private val bleCb = object : android.bluetooth.le.ScanCallback() {
        override fun onScanResult(callbackType: Int, r: android.bluetooth.le.ScanResult) {
            val dev = r.device ?: return
            val named = !dev.name.isNullOrBlank() || !r.scanRecord?.deviceName.isNullOrBlank()
            if (!named) return                       // BLE tem muita coisa sem nome por perto (relógios, sensores)
            if (found.put(dev.address, dev) == null) runOnUiThread { fillPicker() }
        }
    }
    private val bleStop = Runnable { stopBleScan(BluetoothAdapter.getDefaultAdapter()); bleDone = true; if (classicDone) endSearch() }

    private fun startBleScan(bt: BluetoothAdapter): Boolean {
        val s = bt.bluetoothLeScanner ?: return false
        try { s.startScan(bleCb) } catch (_: Exception) { return false }
        window.decorView.removeCallbacks(bleStop)
        window.decorView.postDelayed(bleStop, 40_000)
        return true
    }

    private fun stopBleScan(bt: BluetoothAdapter?) {
        try { bt?.bluetoothLeScanner?.stopScan(bleCb) } catch (_: Exception) { }
    }

    /**
     * Conectar direto pelo endereço, sem precisar achar na busca. É assim que o Car Scanner "acorda" o adaptador:
     * muitos ELM327 dormem e param de aparecer na busca, mas atendem quem chama direto pelo endereço.
     * Na primeira vez o Android pede a senha (1234 ou 0000).
     */
    private fun addressDialog() {
        val d = Dialog(this); d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val box = Ui.col(this).apply { background = Ui.round(pal.panel, dp(20).toFloat(), dp(1), pal.line); setPadding(dp(26), dp(22), dp(26), dp(20)) }
        box.addView(Ui.text(this, "Endereço do adaptador", 20f, pal.text, Fonts.light))
        box.addView(Ui.text(this, "No celular: Configurações > Bluetooth > engrenagem do adaptador (OBDII) mostra o endereço, " +
            "algo como 00:1D:A5:68:98:8B. Desconecte o Car Scanner antes.", 13f, pal.muted), Ui.lp(MATCH, WRAP).apply { topMargin = dp(6) })
        val input = android.widget.EditText(this).apply {
            hint = "00:00:00:00:00:00"; setHintTextColor(pal.muted); setTextColor(pal.text); textSize = 20f
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            background = Ui.round(pal.panel2, dp(12).toFloat(), dp(1), pal.line); setPadding(dp(14), dp(12), dp(14), dp(12))
            setText(Obd.savedAddress(this@ObdActivity))
        }
        box.addView(input, Ui.lp(MATCH, WRAP).apply { topMargin = dp(14) })
        val acts = Ui.row(this, Gravity.END or Gravity.CENTER_VERTICAL)
        acts.addView(chip("Cancelar") { d.dismiss() }, Ui.lp(WRAP, WRAP).apply { rightMargin = dp(10) })
        acts.addView(chip("Conectar", true) {
            // aceita com ou sem ":" e em minúsculas
            val hex = input.text.toString().uppercase().filter { it in "0123456789ABCDEF" }
            if (hex.length != 12) { toast("O endereço tem 12 letras/números (ex.: 00:1D:A5:68:98:8B)"); return@chip }
            val addr = hex.chunked(2).joinToString(":")
            if (!BluetoothAdapter.checkBluetoothAddress(addr)) { toast("Endereço inválido"); return@chip }
            d.dismiss(); picker?.dismiss()
            Obd.connect(this, addr)
            toast("Chamando o adaptador $addr")
        })
        box.addView(acts, Ui.lp(MATCH, WRAP).apply { topMargin = dp(18) })
        d.setContentView(box, LinearLayout.LayoutParams(dp(560), WRAP))
        d.window?.setBackgroundDrawable(ColorDrawable(0))
        d.show()
    }

    private fun use(d: BluetoothDevice) {
        picker?.dismiss()
        Obd.connect(this, d.address)
        toast("Conectando em ${d.name ?: d.address}")
    }

    // ------------------------------------------------------------------ diálogo
    private fun dialog(title: String, msg: String, okLabel: String, danger: Boolean, scroll: Boolean = false, ok: () -> Unit) {
        val d = Dialog(this); d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val box = Ui.col(this).apply { background = Ui.round(pal.panel, dp(20).toFloat(), dp(1), pal.line); setPadding(dp(26), dp(22), dp(26), dp(20)) }
        box.addView(Ui.text(this, title, 20f, pal.text, Fonts.light))
        val body = Ui.text(this, msg, 14f, pal.muted).apply { setLineSpacing(0f, 1.2f) }
        if (scroll) {
            val sc = ScrollView(this); sc.addView(body)
            box.addView(sc, Ui.lp(MATCH, dp(300)).apply { topMargin = dp(10) })
        } else box.addView(body, Ui.lp(MATCH, WRAP).apply { topMargin = dp(10) })
        val acts = Ui.row(this, Gravity.END or Gravity.CENTER_VERTICAL)
        if (danger) acts.addView(chip("Cancelar") { d.dismiss() }, Ui.lp(WRAP, WRAP).apply { rightMargin = dp(10) })
        acts.addView(if (danger) holdChip(okLabel) { d.dismiss(); ok() } else chip(okLabel, true) { d.dismiss(); ok() })
        box.addView(acts, Ui.lp(MATCH, WRAP).apply { topMargin = dp(18) })
        d.setContentView(box, LinearLayout.LayoutParams(dp(560), WRAP))
        d.window?.setBackgroundDrawable(ColorDrawable(0))
        d.show()
    }

    /**
     * Botão de ação perigosa: só dispara se for SEGURADO por 3 segundos (mostra a contagem).
     * Um toque rápido ou acidental nunca apaga nada.
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun holdChip(label: String, action: () -> Unit): TextView {
        val idle = "Segure 3 s: $label"
        val t = dangerChip(idle) { }
        t.setOnClickListener(null)
        val h = android.os.Handler(android.os.Looper.getMainLooper())
        var left = 3
        val tick = object : Runnable {
            override fun run() {
                if (left <= 0) { t.text = idle; action(); return }
                t.text = "Continue segurando… $left"
                left--
                h.postDelayed(this, 1000)
            }
        }
        t.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> { left = 3; h.removeCallbacks(tick); h.post(tick) }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    if (left > 0) { h.removeCallbacks(tick); t.text = idle }
                }
            }
            true
        }
        return t
    }
}
