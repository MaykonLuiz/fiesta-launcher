package br.fiesta.launcher

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

/**
 * Adaptador OBD2 ELM327 pelo Bluetooth (perfil serial SPP).
 *
 * Segurança: o app só consegue mandar os comandos da lista ALLOWED (leitura de dados do motor,
 * leitura de códigos de falha e configuração do próprio adaptador). Nada que grave na central do carro.
 * A única exceção é o "04" (apagar códigos), que só sai por clearCodes(), com motor desligado.
 */
object Obd {
    enum class State { OFF, CONNECTING, ON }

    private val SPP: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    private val ALLOWED = Regex("^(ATZ|ATE0|ATL0|ATS0|ATH0|ATAT1|ATSP0|ATRV|ATDPN|ATI|AT@1|01[0-9A-F]{2}|03|07|0A|0902)$")

    @Volatile var state = State.OFF; private set
    @Volatile var status = "Desconectado"; private set

    /** Relatório das últimas tentativas (busca, pareamento, conexão), para mostrar na tela e achar onde trava. */
    private val log = ArrayDeque<String>()
    fun note(msg: String) = synchronized(log) {
        val hm = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
        log.addLast("$hm  $msg"); while (log.size > 60) log.removeFirst()
    }
    fun report(): String = synchronized(log) { if (log.isEmpty()) "Nada registrado ainda." else log.joinToString("\n") }
    var deviceName = ""; private set
    var protocol = ""; private set
    var elm = ""; private set
    var vin = ""; private set

    // dados ao vivo (null = carro não informa ou ainda não leu)
    @Volatile var rpm: Int? = null; private set
    @Volatile var speed: Int? = null; private set
    @Volatile var coolant: Int? = null; private set
    @Volatile var intake: Int? = null; private set
    @Volatile var load: Int? = null; private set
    @Volatile var throttle: Int? = null; private set
    @Volatile var fuel: Int? = null; private set
    @Volatile var volts: Double? = null; private set
    @Volatile var stft: Int? = null; private set
    @Volatile var ltft: Int? = null; private set
    @Volatile var timing: Int? = null; private set
    @Volatile var mil = false; private set
    @Volatile var dtcCount = 0; private set
    @Volatile var lastUpdate = 0L; private set

    private val supported = HashSet<Int>()
    private val main = Handler(Looper.getMainLooper())
    private val listeners = ArrayList<() -> Unit>()
    private val io = Any()
    /** Conexão aberta: BluetoothSocket (clássico) ou BleLink (BLE). */
    @Volatile private var socket: java.io.Closeable? = null
    /** "Bluetooth" ou "BLE", para mostrar na tela. */
    var transport = ""; private set
    @Volatile private var input: InputStream? = null
    @Volatile private var output: OutputStream? = null
    private var worker: Thread? = null
    @Volatile private var wanted = false
    private var allowClear = false
    private lateinit var app: Context

    fun listen(l: () -> Unit) { listeners += l }
    fun unlisten(l: () -> Unit) { listeners -= l }
    private fun emit() = main.post { listeners.toList().forEach { it() } }
    private fun setStatus(s: State, text: String) { state = s; status = text; emit() }

    // ------------------------------------------------------------------ adaptador salvo
    private fun prefs(c: Context) = c.getSharedPreferences("obd", Context.MODE_PRIVATE)
    fun savedAddress(c: Context): String = prefs(c).getString("addr", "").orEmpty()
    fun savedName(c: Context): String = prefs(c).getString("name", "").orEmpty()
    fun forget(c: Context) { prefs(c).edit().clear().apply(); disconnect() }

    /** Parece um adaptador OBD pelo nome ou pelo endereço conhecido. */
    @SuppressLint("MissingPermission")
    fun looksLikeObd(d: BluetoothDevice): Boolean {
        val n = (try { d.name } catch (_: Exception) { null }).orEmpty().uppercase()
        return listOf("OBD", "ELM", "V-LINK", "VLINK", "VGATE", "KONNWEI", "SCAN", "CAN", "ICAR", "VIECAR", "CARISTA", "VEEPEAK", "BAFX", "KW9", "327", "BLE")
            .any { n.contains(it) }
    }

    /** Liga sozinho no adaptador salvo (chamado ao abrir a tela inicial). */
    fun autoConnect(c: Context) {
        app = c.applicationContext
        val a = savedAddress(c)
        if (a.isNotEmpty() && state == State.OFF) connect(c, a)
    }

    /**
     * true quando o OBD2 vai pelo módulo de fábrica (GocSpp): nesta central o Bluetooth do Android fica parado
     * e o chip é do módulo. Fora dela (Bluetooth do Android ligado) segue o caminho normal do Android.
     */
    @SuppressLint("MissingPermission")
    fun useModule(): Boolean {
        val bt = BluetoothAdapter.getDefaultAdapter()
        return (bt == null || !bt.isEnabled) && GocSpp.available()
    }

    /** Conectar pelo módulo de fábrica, com o endereço e o nome vindos da busca do módulo. */
    fun connectModule(c: Context, address: String, name: String) {
        app = c.applicationContext
        val a = GocSpp.moduleAddress(address)
        deviceName = name.ifEmpty { a }
        prefs(c).edit().putString("addr", a).putString("name", deviceName).putBoolean("module", true).apply()
        target = a
        wanted = true
        if (worker?.isAlive == true) return
        worker = Thread({ run(null) }, "obd").apply { isDaemon = true; start() }
    }

    @SuppressLint("MissingPermission")
    fun connect(c: Context, address: String) {
        app = c.applicationContext
        if (useModule()) { connectModule(c, address, savedName(c)); return }
        val bt = BluetoothAdapter.getDefaultAdapter()
        if (bt == null || !bt.isEnabled) { note("Bluetooth do Android desligado ou ausente e sem módulo de fábrica"); setStatus(State.OFF, "Bluetooth da central desligado"); return }
        val dev = try { bt.getRemoteDevice(address) } catch (_: Exception) { setStatus(State.OFF, "Endereço inválido"); return }
        deviceName = (try { dev.name } catch (_: Exception) { null }) ?: address
        prefs(c).edit().putString("addr", address).putString("name", deviceName).apply()
        target = address.uppercase()
        listenPairing()
        wanted = true
        if (worker?.isAlive == true) return
        worker = Thread({ run(dev) }, "obd").apply { isDaemon = true; start() }
    }

    // ------------------------------------------------------------------ senha automática
    /** Senhas de fábrica dos ELM327, tentadas em ordem (como o Car Scanner faz). */
    private val PINS = listOf("1234", "0000", "6789", "1111")
    @Volatile private var target = ""
    @Volatile private var pinTry = 0
    private var pairingOn = false

    /**
     * Responde sozinho o pedido de senha do adaptador, sem o usuário digitar (nesta central a janela de senha
     * do Android pode nem aparecer). Só responde para o adaptador escolhido, nunca para outro aparelho.
     */
    @SuppressLint("MissingPermission")
    private fun listenPairing() {
        if (pairingOn) return
        pairingOn = true
        val f = android.content.IntentFilter(BluetoothDevice.ACTION_PAIRING_REQUEST).apply { priority = android.content.IntentFilter.SYSTEM_HIGH_PRIORITY - 1 }
        app.registerReceiver(object : android.content.BroadcastReceiver() {
            override fun onReceive(c: Context, i: android.content.Intent) {
                @Suppress("DEPRECATION") val d = i.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE) ?: return
                if (d.address.uppercase() != target || !wanted) return
                val variant = i.getIntExtra(BluetoothDevice.EXTRA_PAIRING_VARIANT, -1)
                if (variant != BluetoothDevice.PAIRING_VARIANT_PIN) return          // outros tipos o Android resolve sem senha
                val pin = PINS[pinTry % PINS.size]
                try { d.setPin(pin.toByteArray()); if (isOrderedBroadcast) abortBroadcast(); note("Pedido de senha respondido com $pin") }
                catch (e: Exception) { note("Não consegui responder a senha: ${e.message}") }
                status = "Pareando com $deviceName (senha $pin)…"; emit()
            }
        }, f)
    }

    fun disconnect() {
        wanted = false
        closeSocket()
        setStatus(State.OFF, "Desconectado")
    }

    // ------------------------------------------------------------------ laço principal
    /**
     * true enquanto a tela Carro está aberta (lê rápido). Fora dela lê devagar: o Bluetooth da central
     * divide o rádio com o Wi-Fi do Android Auto sem fio, e tráfego constante pode picotar o som.
     */
    @Volatile var fast = false

    private fun run(dev: BluetoothDevice?) {
        var wait = 4000L
        var misses = 0
        while (wanted) {
            setStatus(State.CONNECTING, "Conectando em $deviceName…")
            val opened = if (dev == null) openModule(target) else open(dev)
            var carSilent = false
            if (opened) {
                if (init()) {
                    note("Adaptador respondeu · carro: ${protoName(protocol)}")
                    // bateria em repouso: lida logo ao ligar, antes da partida (motor parado)
                    readVolts(); readPid(0x0C)
                    BatteryWatch.restReading(app, volts, rpm)
                    wait = 4000L; misses = 0
                    setStatus(State.ON, "Conectado · ${protoName(protocol)} · $transport")
                    poll()
                } else { carSilent = true; note("Adaptador abriu, mas não respondeu aos comandos ou o carro ficou mudo") }
            }
            closeSocket()
            clearLive()
            if (!wanted) break
            // Não fica tentando para sempre: cada tentativa ocupa o Bluetooth e atrapalha o Android Auto sem fio.
            if (!opened) {
                // se não pareou, a próxima tentativa usa a próxima senha de fábrica
                if (dev != null && dev.bondState != BluetoothDevice.BOND_BONDED) pinTry++
                // pelo módulo de fábrica: 2 tentativas e para (o adaptador costuma ficar fora da tomada; não fica
                // trocando a senha do módulo nem ocupando o Bluetooth à toa). Tocar em Conectar tenta de novo.
                if (++misses >= (if (dev == null) 2 else 4)) {
                    wanted = false
                    setStatus(State.OFF, if (dev == null) "Adaptador não encontrado. Está plugado na tomada OBD2? Toque em Conectar para tentar de novo."
                        else "Adaptador não respondeu. Confira se o celular está DESCONECTADO dele (Car Scanner > Desconectar): ele só aceita um aparelho por vez.")
                    break
                }
            }
            setStatus(State.CONNECTING, if (carSilent) "Adaptador ok, mas o carro não respondeu. Ignição ligada?" else "Adaptador não encontrado. Tentando de novo…")
            SystemClock.sleep(wait)
            wait = minOf(wait * 2, 30_000L)      // não fica martelando o Bluetooth
        }
        if (state != State.OFF) setStatus(State.OFF, "Desconectado")
    }

    @SuppressLint("MissingPermission")
    private fun open(dev: BluetoothDevice): Boolean {
        try { BluetoothAdapter.getDefaultAdapter()?.cancelDiscovery() } catch (_: Exception) { }
        val type = try { dev.type } catch (_: Exception) { BluetoothDevice.DEVICE_TYPE_UNKNOWN }
        // Adaptador BLE (sem senha, como o Car Scanner usa): vai direto pelo BLE.
        // Também quando já conectou por BLE antes (o tipo some da memória do Android depois de reiniciar).
        val ble = type == BluetoothDevice.DEVICE_TYPE_LE || prefs(app).getBoolean("ble", false)
        if (ble && openBle(dev)) { prefs(app).edit().putBoolean("ble", true).apply(); return true }
        if (type == BluetoothDevice.DEVICE_TYPE_LE) return false
        if (openClassic(dev)) { prefs(app).edit().putBoolean("ble", false).apply(); return true }
        // tipo desconhecido ou duplo: tenta BLE também
        if (!ble && wanted && openBle(dev)) { prefs(app).edit().putBoolean("ble", true).apply(); return true }
        return false
    }

    /**
     * Abre pelo módulo de fábrica. Os adaptadores ELM327 usam a senha 1234 e o módulo usa a dele (0000):
     * só durante a tentativa a senha do módulo vira 1234 e depois volta à original (celulares já pareados não mudam).
     */
    private fun openModule(addr: String): Boolean {
        if (!wanted) return false
        BtLink.connect(app)
        for (i in 0 until 30) { if (BtLink.isReady) break; SystemClock.sleep(100) }
        val old = BtLink.pinCode()
        val swap = old != null && old != "1234"
        if (swap) { BtLink.setPinCode("1234"); note("Senha do módulo trocada para 1234 durante a conexão (era $old)") }
        val l = try { GocSpp.open(addr, alreadyConnected = BtLink.sppConnected()) { note(it) } } finally {
            if (swap) { BtLink.setPinCode(old!!); note("Senha do módulo devolvida para $old") }
        } ?: return false
        synchronized(io) { socket = l; input = l.input; output = l.output }
        transport = "módulo de fábrica"
        return true
    }

    private fun openBle(dev: BluetoothDevice): Boolean {
        if (!wanted) return false
        note("Tentando Bluetooth LE em ${dev.address}")
        val l = BleLink.open(app, dev) ?: run { note("Bluetooth LE não respondeu"); return false }
        synchronized(io) { socket = l; input = l.input; output = l.output }
        transport = "BLE"
        return true
    }

    @SuppressLint("MissingPermission")
    private fun openClassic(dev: BluetoothDevice): Boolean {
        note("Conectando (Bluetooth comum) em ${dev.address} · pareado: ${when (dev.bondState) {
            BluetoothDevice.BOND_BONDED -> "sim"; BluetoothDevice.BOND_BONDING -> "pareando"; else -> "não" }}")
        val names = listOf("seguro", "sem segurança", "canal 1")
        val tries = listOf<() -> BluetoothSocket>(
            { dev.createRfcommSocketToServiceRecord(SPP) },
            { dev.createInsecureRfcommSocketToServiceRecord(SPP) },
            // muitos ELM327 baratos só respondem no canal 1
            { dev.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType).invoke(dev, 1) as BluetoothSocket })
        for ((k, t) in tries.withIndex()) {
            if (!wanted) return false
            var sk: BluetoothSocket? = null
            try {
                val s = t(); sk = s; s.connect()
                synchronized(io) { socket = s; input = s.inputStream; output = s.outputStream }
                transport = "Bluetooth"
                note("Conectou (${names[k]})")
                return true
            } catch (e: Exception) {
                note("Falhou (${names[k]}): ${(e.cause ?: e).message ?: e.javaClass.simpleName}")
                try { sk?.close() } catch (_: Exception) { }
                closeSocket()
            }
        }
        return false
    }

    /** Sem trava de propósito: fechar o socket destrava uma leitura em andamento na hora. */
    private fun closeSocket() {
        val s = socket
        socket = null; input = null; output = null
        try { s?.close() } catch (_: Exception) { }
    }

    private fun init(): Boolean {
        cmd("ATZ", 2500) ?: return false
        SystemClock.sleep(300)
        for (c in listOf("ATE0", "ATL0", "ATS0", "ATH0", "ATAT1")) cmd(c, 1500)
        elm = cmd("ATI", 1500)?.lineSequence()?.firstOrNull { it.isNotBlank() }.orEmpty()
        cmd("ATSP0", 1500)
        // primeira consulta: o adaptador procura o protocolo do carro (pode levar uns segundos)
        val r = cmd("0100", 12_000) ?: return false
        if (!readSupported(0x00, r)) return false
        cmd("0120", 3000)?.let { readSupported(0x20, it) }
        cmd("0140", 3000)?.let { readSupported(0x40, it) }
        protocol = cmd("ATDPN", 1500)?.trim().orEmpty()
        return true
    }

    private fun readSupported(base: Int, resp: String): Boolean {
        val b = bytes(resp, 0x41, base) ?: return false
        if (b.size < 4) return false
        for (i in 0 until 32) if ((b[i / 8] shr (7 - i % 8)) and 1 == 1) supported += base + i + 1
        return true
    }

    private fun has(pid: Int) = supported.isEmpty() || pid in supported

    private fun poll() {
        var n = 0
        var fails = 0
        while (wanted && socket != null) {
            val ok = readPid(0x0C) or readPid(0x0D)                    // rotação e velocidade: toda volta
            if (n % 3 == 0) { readPid(0x05); readPid(0x04); readPid(0x11); readPid(0x0E) }
            if (n % 10 == 0) { readPid(0x0F); readPid(0x06); readPid(0x07); readPid(0x2F); readPid(0x01); readVolts() }
            if (ok) { fails = 0; lastUpdate = System.currentTimeMillis(); val s = speed; main.post { Trip.obdSpeed(s) } } else if (++fails >= 5) return
            emit()
            n++
            SystemClock.sleep(if (fast) 200 else 1000)
        }
    }

    private fun readVolts() {
        val r = cmd("ATRV", 1500) ?: return
        volts = Regex("(\\d+[.,]\\d+)").find(r)?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull()
    }

    /** Lê um dado do modo 01 e guarda já convertido. */
    private fun readPid(pid: Int): Boolean {
        if (!has(pid)) return false
        val r = cmd("01%02X".format(pid), 2000) ?: return false
        val d = bytes(r, 0x41, pid) ?: return false
        if (d.isEmpty()) return false
        val a = d[0]; val b = d.getOrElse(1) { 0 }
        when (pid) {
            0x0C -> rpm = ((a * 256) + b) / 4
            0x0D -> speed = a
            0x05 -> coolant = a - 40
            0x0F -> intake = a - 40
            0x04 -> load = a * 100 / 255
            0x11 -> throttle = a * 100 / 255
            0x2F -> fuel = a * 100 / 255
            0x06 -> stft = (a - 128) * 100 / 128
            0x07 -> ltft = (a - 128) * 100 / 128
            0x0E -> timing = a / 2 - 64
            0x01 -> { mil = (a and 0x80) != 0; dtcCount = a and 0x7F }
        }
        return true
    }

    private fun clearLive() {
        rpm = null; speed = null; coolant = null; intake = null; load = null; throttle = null
        fuel = null; volts = null; stft = null; ltft = null; timing = null; supported.clear()
        main.post { Trip.obdSpeed(null) }
    }

    // ------------------------------------------------------------------ códigos de falha
    data class Codes(val stored: List<String>, val pending: List<String>, val permanent: List<String>)

    /** Lê os códigos guardados (03), pendentes (07) e permanentes (0A). Roda fora da tela. */
    fun readCodes(done: (Codes?) -> Unit) {
        if (state != State.ON) { done(null); return }
        Thread {
            val c = Codes(dtcs("03", 0x43), dtcs("07", 0x47), dtcs("0A", 0x4A))
            DtcHistory.add(app, c)
            main.post { done(c) }
        }.start()
    }

    /**
     * Apaga os códigos (modo 04). Só se o motor estiver desligado (rotação 0) e o carro parado.
     * Responde (ok, mensagem).
     */
    fun clearCodes(done: (Boolean, String) -> Unit) {
        if (state != State.ON) { done(false, "O adaptador não está conectado."); return }
        Thread {
            val res: Pair<Boolean, String> = run {
                val r = cmd("010C", 2000)
                val d = r?.let { bytes(it, 0x41, 0x0C) }
                val rp = if (d != null && d.size >= 2) (d[0] * 256 + d[1]) / 4 else null
                if (rp == null) return@run false to "Não consegui confirmar que o motor está desligado. Nada foi apagado."
                if (rp > 0) return@run false to "Desligue o motor e deixe só a ignição ligada. Nada foi apagado."
                if ((speed ?: 0) > 0) return@run false to "O carro precisa estar parado. Nada foi apagado."
                val before = Codes(dtcs("03", 0x43), dtcs("07", 0x47), dtcs("0A", 0x4A))
                DtcHistory.add(app, before)                      // guarda antes de apagar
                val resp = synchronized(io) { allowClear = true; try { cmd("04", 8000) } finally { allowClear = false } }
                val ok = resp != null && clean(resp).any { it.startsWith("44") }
                if (!ok) return@run false to "O carro não confirmou. Pode ter recusado com o motor ligado ou sem ignição."
                SystemClock.sleep(1500)
                val after = dtcs("03", 0x43)
                if (after.isEmpty()) true to "Códigos apagados. Se a falha continuar, a luz volta a acender."
                else true to "O carro apagou, mas ${after.size} código(s) voltaram na hora: a falha ainda está presente."
            }
            main.post { done(res.first, res.second) }
        }.start()
    }

    private fun dtcs(mode: String, ok: Int): List<String> {
        val r = cmd(mode, 5000) ?: return emptyList()
        val can = protocol.trimStart('A').toIntOrNull()?.let { it in 6..9 } ?: true
        val out = LinkedHashSet<String>()
        for (msg in messages(r)) {
            val b = hexBytes(msg)
            if (b.isEmpty() || b[0] != ok) continue
            var i = 1
            var count = Int.MAX_VALUE
            if (can && b.size >= 2) { count = b[1]; i = 2 }
            while (i + 1 < b.size && out.size < 64 && count > 0) {
                val hi = b[i]; val lo = b[i + 1]
                if (hi != 0 || lo != 0) { out += decode(hi, lo); count-- }
                i += 2
            }
        }
        return out.toList()
    }

    private fun decode(hi: Int, lo: Int): String {
        val sys = "PCBU"[(hi shr 6) and 3]
        return "%c%d%X%02X".format(sys, (hi shr 4) and 3, hi and 0xF, lo)
    }

    // ------------------------------------------------------------------ conversa com o ELM327
    /** Manda um comando da lista permitida e devolve a resposta (sem o ">"), ou null. */
    private fun cmd(c: String, timeoutMs: Long): String? = synchronized(io) {
        if (c == "04") { if (!allowClear) return null }
        else if (!ALLOWED.matches(c)) return null
        val o = output ?: return null; val i = input ?: return null
        try {
            while (i.available() > 0) i.read()                 // descarta sobra anterior
            o.write((c + "\r").toByteArray()); o.flush()
            val sb = StringBuilder()
            val end = SystemClock.uptimeMillis() + timeoutMs
            while (SystemClock.uptimeMillis() < end) {
                if (i.available() > 0) {
                    val ch = i.read()
                    if (ch < 0) return null
                    if (ch.toChar() == '>') {
                        val s = sb.toString()
                        val up = s.uppercase()
                        if (up.contains("NO DATA") || up.contains("UNABLE") || up.contains("ERROR") || up.contains("?") ||
                            up.contains("STOPPED") || up.contains("BUS INIT")) return if (c.startsWith("AT")) s else null
                        return s
                    }
                    sb.append(ch.toChar())
                } else SystemClock.sleep(8)
            }
            null
        } catch (_: Exception) {
            try { socket?.close() } catch (_: Exception) { }
            socket = null; input = null; output = null
            null
        }
    }

    /** Linhas úteis da resposta, sem "SEARCHING...", espaços e eco. */
    private fun clean(r: String) = r.split('\r', '\n').map { it.replace(" ", "").uppercase().trim() }
        .filter { it.isNotEmpty() && !it.startsWith("SEARCHING") && Regex("^[0-9A-F:]+$").matches(it) }

    /** Junta respostas em várias partes do CAN ("0:", "1:"...) numa mensagem só. */
    private fun messages(r: String): List<String> {
        val ls = clean(r)
        if (ls.none { Regex("^[0-9A-F]:").containsMatchIn(it) }) return ls
        val sb = StringBuilder()
        for (l in ls) { if (l.length == 3 && !l.contains(':')) continue; sb.append(l.substringAfter(':')) }
        return listOf(sb.toString())
    }

    private fun hexBytes(s: String): List<Int> = s.chunked(2).mapNotNull { if (it.length == 2) it.toIntOrNull(16) else null }

    /** Dados depois de "41 PID" (pega a primeira ECU que responder). */
    private fun bytes(r: String, mode: Int, pid: Int): List<Int>? {
        for (m in messages(r)) {
            val b = hexBytes(m)
            if (b.size >= 2 && b[0] == mode && b[1] == pid) return b.drop(2)
        }
        return null
    }

    fun protoName(p: String) = when (p.trimStart('A')) {
        "1" -> "SAE J1850 PWM"; "2" -> "SAE J1850 VPW"; "3" -> "ISO 9141-2"; "4" -> "KWP 5 baud"; "5" -> "KWP rápido"
        "6" -> "CAN 11 bits 500k"; "7" -> "CAN 29 bits 500k"; "8" -> "CAN 11 bits 250k"; "9" -> "CAN 29 bits 250k"
        else -> "OBD2"
    }
}

/** Guarda os códigos lidos (com data) para nunca perder a informação, mesmo depois de apagar. */
object DtcHistory {
    private fun prefs(c: Context) = c.getSharedPreferences("obd_hist", Context.MODE_PRIVATE)

    fun add(c: Context, codes: Obd.Codes) {
        val all = (codes.stored + codes.pending + codes.permanent).distinct()
        if (all.isEmpty()) return
        val line = "${System.currentTimeMillis()}\t${all.joinToString(",")}"
        val old = list(c).map { "${it.first}\t${it.second.joinToString(",")}" }
        if (old.firstOrNull()?.substringAfter('\t') == all.joinToString(",")) return   // mesma leitura de antes
        prefs(c).edit().putString("h", (listOf(line) + old).take(30).joinToString("\n")).apply()
    }

    fun list(c: Context): List<Pair<Long, List<String>>> = prefs(c).getString("h", "").orEmpty().lines()
        .filter { it.contains('\t') }
        .mapNotNull { l -> l.substringBefore('\t').toLongOrNull()?.let { it to l.substringAfter('\t').split(',').filter { s -> s.isNotBlank() } } }
}
