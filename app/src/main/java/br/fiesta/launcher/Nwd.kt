package br.fiesta.launcher

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import java.util.concurrent.Executors

/**
 * Ponte com os serviços de fábrica da central (NWD).
 * Os códigos e formatos foram lidos dos apps de fábrica (ver ESTUDO_APPS_FABRICA.md).
 * Tudo roda numa linha separada para nunca travar a tela.
 */
private val worker = Executors.newSingleThreadExecutor()
private val main = Handler(Looper.getMainLooper())

private fun transact(b: IBinder?, desc: String, code: Int, write: (Parcel) -> Unit = {}, read: (Parcel) -> Unit = {}): Boolean {
    if (b == null) return false
    val d = Parcel.obtain(); val r = Parcel.obtain()
    return try {
        d.writeInterfaceToken(desc); write(d)
        b.transact(code, d, r, 0); r.readException(); read(r); true
    } catch (_: Throwable) { false } finally { d.recycle(); r.recycle() }
}

data class Station(val band: Int, val freq: Int, val name: String = "")

/** Rádio: serviço com.nwd.radio.service (RadioFeature). */
object RadioLink {
    const val PKG = "com.nwd.radio.service"
    private const val DESC = "com.nwd.radio.service.RadioFeature"
    private const val CB = "com.nwd.radio.service.RadioCallback"

    @Volatile private var remote: IBinder? = null
    var connected = false; private set
    var band = 0; private set
    var freq = 0; private set
    var ps = ""; private set
    var rt = ""; private set
    var stereo = false; private set
    var scanning = false; private set
    var presets: List<Station> = emptyList(); private set

    private val listeners = ArrayList<() -> Unit>()
    fun listen(f: () -> Unit) { if (f !in listeners) listeners.add(f) }
    fun unlisten(f: () -> Unit) { listeners.remove(f) }
    private fun emit() = main.post { listeners.toList().forEach { it() } }

    /** Avisos que o serviço manda para nós. */
    private val callback = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code == IBinder.INTERFACE_TRANSACTION) { reply?.writeString(CB); return true }
            try {
                data.enforceInterface(CB)
                when (code) {
                    2 -> { band = data.readByte().toInt(); freq = data.readInt(); ps = data.readString().orEmpty().trim(); emit() }
                    4 -> { stereo = data.readInt() != 0; emit() }
                    8 -> { presets = readStations(data); emit() }
                    13 -> { rt = data.readString().orEmpty().trim(); emit() }
                    14 -> { scanning = data.readInt() != 0; emit() }
                }
            } catch (_: Throwable) { }
            reply?.writeNoException()
            return true
        }
    }

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(n: ComponentName?, b: IBinder?) {
            remote = b; connected = true; restarting = false
            try { b?.linkToDeath({ onDied() }, 0) } catch (_: Throwable) { }
            worker.execute {
                transact(remote, DESC, 24, { it.writeStrongBinder(callback) })
                refreshNow()
            }
        }
        override fun onServiceDisconnected(n: ComponentName?) { onDied() }
    }

    /** true enquanto o serviço do rádio (FM_Service) caiu e estamos religando. */
    var restarting = false; private set

    /**
     * O FM_Service de fábrica pode cair ("FM_Service parou"). Antes o launcher ficava falando com o serviço morto
     * e nenhum botão funcionava. Agora: descarta a conexão e religa sozinho depois de 2 s.
     */
    private fun onDied() {
        if (remote == null && restarting) return
        remote = null; connected = false; restarting = true; scanning = false
        emit()
        main.postDelayed({
            val c = appCtx ?: return@postDelayed
            try { c.unbindService(conn) } catch (_: Throwable) { }
            bound = false
            connect(c)
        }, 2000)
    }

    private var bound = false
    private var appCtx: Context? = null
    fun connect(ctx: Context): Boolean {
        appCtx = ctx.applicationContext
        if (bound) { refresh(); return true }
        bound = try {
            ctx.applicationContext.bindService(Intent("com.nwd.radio.service.ACTION_RADIO_SERVICE").setPackage(PKG), conn, Context.BIND_AUTO_CREATE)
        } catch (_: Throwable) { false }
        return bound
    }

    fun refresh() = worker.execute { refreshNow() }
    private fun refreshNow() {
        transact(remote, DESC, 2, read = { r ->
            if (r.readInt() != 0) { band = r.readByte().toInt(); ps = r.readString().orEmpty().trim(); freq = r.readInt() }
        })
        transact(remote, DESC, 21, read = { r -> presets = readStations(r) })
        transact(remote, DESC, 28, read = { r -> rt = r.readString().orEmpty().trim() })
        emit()
    }

    private fun readStations(p: Parcel): List<Station> {
        val n = p.readInt(); if (n <= 0) return emptyList()
        val out = ArrayList<Station>(n)
        repeat(n) {
            if (p.readInt() != 0) { val b = p.readByte().toInt(); val s = p.readString().orEmpty().trim(); val f = p.readInt(); out.add(Station(b, f, s)) }
        }
        return out
    }

    /**
     * Um comando por vez, com intervalo. O serviço chama o chip do rádio (código nativo) e cai se receber
     * comandos encavalados (ex.: trocar estação enquanto ainda está buscando). Por isso:
     *  - espera 350 ms entre comandos;
     *  - não manda nada enquanto o serviço está religando;
     *  - durante uma busca, só aceita parar/buscar de novo (não sintoniza por cima).
     */
    private var lastCmd = 0L
    private fun cmd(code: Int, write: (Parcel) -> Unit = {}): Boolean {
        if (remote == null) return false
        worker.execute {
            val wait = 350 - (android.os.SystemClock.uptimeMillis() - lastCmd)
            if (wait > 0) android.os.SystemClock.sleep(wait)
            transact(remote, DESC, code, write)
            lastCmd = android.os.SystemClock.uptimeMillis()
            android.os.SystemClock.sleep(250)
            refreshNow()
        }
        return true
    }

    val ready get() = remote != null && !restarting

    /** Procura a próxima estação com sinal (true = para frente). */
    fun seek(up: Boolean) = cmd(3) { it.writeInt(if (up) 1 else 0) }

    /** Ajuste fino: junta toques rápidos num comando só (vai direto para a frequência final). */
    private var stepTarget = 0
    private val stepSend = Runnable { val f = stepTarget; stepTarget = 0; if (f > 0) tune(Station(band, f)) }
    fun step(up: Boolean) {
        if (freq <= 0 || scanning) return
        val fm = isFm(freq)
        val base = if (stepTarget > 0) stepTarget else freq
        val (lo, hi) = if (fm) 8750 to 10800 else 530 to 1710
        stepTarget = (base + if (up) 10 else -10).let { if (it > hi) lo else if (it < lo) hi else it }   // FM: 0,1 MHz · AM: 10 kHz
        freq = stepTarget; emit()
        main.removeCallbacks(stepSend); main.postDelayed(stepSend, 450)
    }

    fun tune(st: Station): Boolean {
        if (scanning || st.freq <= 0) return false
        // fora da faixa o chip pode travar
        val ok = if (isFm(st.freq)) st.freq in 8750..10800 else st.freq in 530..1710
        if (!ok) return false
        return cmd(1) { it.writeInt(st.freq); it.writeByte(st.band.toByte()); it.writeInt(0) }
    }
    fun changeBand() = cmd(5)
    /** Busca e grava automaticamente as melhores estações. */
    fun autoStore() = cmd(6)
    fun savePreset(index: Int) = cmd(20) { it.writeByte(index.toByte()) }

    /**
     * Pede ao sistema da central (com.nwd.kernel) para trocar a fonte de som para o rádio, sem abrir a tela de fábrica.
     * É o mesmo aviso que o rádio de fábrica usa (KernelUtils.requestChangeSourceDirect, SOURCE_RADIO = 4).
     */
    fun takeAudio(ctx: Context) {
        try { ctx.sendBroadcast(Intent("com.nwd.action.ACTION_REQUEST_CHANGE_SOURCE").putExtra("extra_source_id", 4.toByte())) } catch (_: Throwable) { }
        on = true; tookAt = android.os.SystemClock.elapsedRealtime()
    }

    /** Desliga o som do rádio: devolve a fonte de som para o Android (SOURCE_ANDROID = 0), pelo mesmo aviso. */
    fun release(ctx: Context) {
        try { ctx.sendBroadcast(Intent("com.nwd.action.ACTION_REQUEST_CHANGE_SOURCE").putExtra("extra_source_id", 0.toByte())) } catch (_: Throwable) { }
        on = false
    }

    /** O launcher pediu o som do rádio (e não desligou depois). */
    var on = false; private set
    private var tookAt = 0L
    /** Já pedimos o som há pouco: não repete a cada vez que a tela abre (repetir pode derrubar o serviço). */
    fun recentlyTaken() = on && android.os.SystemClock.elapsedRealtime() - tookAt < 30 * 60_000L

    fun isFm(f: Int) = f <= 0 || f >= 3000
    /** 9850 → "98,5"; 1000 → "1000". */
    fun number(f: Int): String = when {
        f <= 0 -> "--"
        isFm(f) -> if (f % 10 == 0) "%d,%d".format(f / 100, (f / 10) % 10) else "%d,%02d".format(f / 100, f % 100)
        else -> f.toString()
    }
    fun unit(f: Int) = if (f <= 0) "" else if (isFm(f)) "MHz" else "kHz"
    fun bandName(b: Int, f: Int) = if (isFm(f)) "FM" else "AM"
}

/** Bluetooth do telefone e música: serviço com.bt.bc03 (BTFeature). */
object BtLink {
    const val PKG = "com.bt.bc03"
    private const val DESC = "com.bt.BTFeature"
    @Volatile private var remote: IBinder? = null
    private var bound = false
    private val conn = object : ServiceConnection {
        override fun onServiceConnected(n: ComponentName?, b: IBinder?) { remote = b; ready.forEach { it() }; ready.clear() }
        override fun onServiceDisconnected(n: ComponentName?) { remote = null }
    }
    private val ready = ArrayList<() -> Unit>()

    fun connect(ctx: Context) {
        if (bound) return
        bound = try {
            ctx.applicationContext.bindService(Intent("com.bt.ACTION_START_SERVICE").setPackage(PKG), conn, Context.BIND_AUTO_CREATE)
        } catch (_: Throwable) { false }
    }

    private fun run(code: Int, write: (Parcel) -> Unit = {}) = worker.execute { transact(remote, DESC, code, write) }

    val isReady get() = remote != null
    fun dial(number: String) = run(13) { it.writeString(number) }
    fun answer() = run(14)
    fun hangup() = run(15)
    fun dtmf(c: Char) = run(22) { it.writeInt(c.code) }
    fun queryId3() = run(60)
    /**
     * Estado do módulo Bluetooth de fábrica, para o relatório do OBD2 (roda fora da tela principal).
     * Códigos do BTFeature: 3 ligado, 6 aparelho conectado, 10 nome, 12 senha, 35 telefone (HFP), 50 SPP conectado.
     */
    fun describe(): String {
        if (remote == null) return "módulo de fábrica: serviço não ligado"
        fun str(code: Int): String { var v = "?"; transact(remote, DESC, code, read = { v = it.readString() ?: "" }); return v }
        fun yes(code: Int): String { var v = "?"; transact(remote, DESC, code, read = { v = if (it.readInt() != 0) "sim" else "não" }); return v }
        return "módulo de fábrica: nome \"${str(10)}\" · senha ${str(12)} · ligado ${yes(3)} · celular conectado ${yes(35)} · SPP ${yes(50)}"
    }

    /** Senha do módulo (código 12) e troca da senha (código 11). Chamar fora da tela principal. */
    fun pinCode(): String? { var v: String? = null; transact(remote, DESC, 12, read = { v = it.readString() }); return v }
    fun sppConnected(): Boolean { var v = false; transact(remote, DESC, 50, read = { v = it.readInt() != 0 }); return v }
    fun setPinCode(pin: String) { transact(remote, DESC, 11, write = { it.writeString(pin) }) }

    /** Busca de aparelhos feita pelo próprio módulo (resultados chegam em com.bt.ACTION_BT_DEVICE_FOUND). */
    fun startSearch() = run(7)
    fun stopSearch() = run(8)
    /** Troca o som da chamada entre o carro e o celular. */
    fun switchAudio() = run(28)

    /** Pergunta ao módulo se há celular conectado para ligações. */
    fun phoneConnected(done: (Boolean?) -> Unit) = worker.execute {
        var v: Boolean? = null
        transact(remote, DESC, 35, read = { v = it.readInt() != 0 })
        main.post { done(v) }
    }
}

/** Estado da ligação, montado com os avisos do módulo Bluetooth. */
object Call {
    enum class State { IDLE, RINGING, DIALING, ACTIVE }
    var state = State.IDLE; private set
    var number = ""; private set
    var name = ""; private set
    var since = 0L; private set

    private val listeners = ArrayList<() -> Unit>()
    fun listen(f: () -> Unit) { if (f !in listeners) listeners.add(f) }
    fun unlisten(f: () -> Unit) { listeners.remove(f) }

    val ACTIONS = arrayOf(
        "com.bt.ACTION_BT_INCOMING_CALL", "com.bt.ACTION_BT_OUTGOING_CALL",
        "com.bt.ACTION_BT_BEGIN_CALL_ONLINE", "com.bt.ACTION_BT_END_CALL",
    )

    fun onBroadcast(ctx: Context, i: Intent) {
        val num = (i.getStringExtra("extra_phone_number") ?: i.getStringExtra("extra_hfp_callnum")).orEmpty().trim()
        val nm = (i.getStringExtra("extra_phone_name") ?: i.getStringExtra("extra_bt_name")).orEmpty().trim()
        if (num.isNotEmpty()) number = num
        if (nm.isNotEmpty()) name = nm
        when (i.action) {
            "com.bt.ACTION_BT_INCOMING_CALL" -> { state = State.RINGING; since = System.currentTimeMillis(); Recents.add(ctx, "in", number, name) }
            "com.bt.ACTION_BT_OUTGOING_CALL" -> { state = State.DIALING; since = System.currentTimeMillis(); Recents.add(ctx, "out", number, name) }
            "com.bt.ACTION_BT_BEGIN_CALL_ONLINE" -> { state = State.ACTIVE; since = System.currentTimeMillis() }
            "com.bt.ACTION_BT_END_CALL" -> { state = State.IDLE; number = ""; name = "" }
        }
        if (name.isEmpty() && number.isNotEmpty()) name = Contacts.nameFor(ctx, number)
        main.post { listeners.toList().forEach { it() } }
        if (state != State.IDLE) {
            FactoryCallWindow.keepHidden(ctx)
            // Modo automático: se o Fiesta Launcher está na tela, abre a nossa tela de ligação.
            // Com o Android Auto (ou outro app) na frente, não abre nada: a ligação fica com ele.
            if ((state == State.RINGING || state == State.DIALING) && Foreground.ours && !Foreground.phoneOpen) main.post {
                try { ctx.startActivity(Intent(ctx, PhoneActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { }
            }
        }
    }
}

/**
 * Esconde a janelinha de ligação do app de telefone de fábrica (com.nwd.android.phone), que aparecia
 * por cima do Android Auto. É o mesmo aviso que o próprio app de fábrica usa para fechá-la.
 * Repete algumas vezes porque a fábrica cria a janela com atraso e de novo quando a ligação é atendida.
 */
object FactoryCallWindow {
    private val h = android.os.Handler(android.os.Looper.getMainLooper())
    private var app: Context? = null
    private val again = object : Runnable {
        override fun run() {
            val c = app ?: return
            if (Call.state == Call.State.IDLE) return
            hide(c); h.postDelayed(this, 2500)
        }
    }

    fun hide(c: Context) {
        try { c.sendBroadcast(Intent("com.nwd.android.phone.removeFloat").putExtra("pagename", "phonedialog_horizontal")) } catch (_: Exception) { }
    }

    fun keepHidden(c: Context) {
        val a = c.applicationContext; app = a
        hide(a)
        h.removeCallbacksAndMessages(null)
        for (d in longArrayOf(250, 700, 1500)) h.postDelayed({ hide(a) }, d)
        h.postDelayed(again, 2500)
    }
}

/** Sabe se alguma tela do Fiesta Launcher está aberta na frente (para o modo automático da ligação). */
object Foreground {
    @Volatile private var resumed = 0
    @Volatile var phoneOpen = false; private set
    val ours get() = resumed > 0
    private var on = false

    fun register(app: android.app.Application) {
        if (on) return
        on = true
        app.registerActivityLifecycleCallbacks(object : android.app.Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(a: android.app.Activity) { resumed++; if (a is PhoneActivity) phoneOpen = true }
            override fun onActivityPaused(a: android.app.Activity) { resumed = maxOf(0, resumed - 1); if (a is PhoneActivity) phoneOpen = false }
            override fun onActivityCreated(a: android.app.Activity, b: android.os.Bundle?) {}
            override fun onActivityStarted(a: android.app.Activity) {}
            override fun onActivityStopped(a: android.app.Activity) {}
            override fun onActivitySaveInstanceState(a: android.app.Activity, b: android.os.Bundle) {}
            override fun onActivityDestroyed(a: android.app.Activity) {}
        })
    }
}

/** Fica sempre de ouvido nos avisos de ligação (registrado no manifesto). */
class CallReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) = Call.onBroadcast(c, i)
}

/** Agenda baixada do celular pelo módulo Bluetooth. */
object Contacts {
    data class Entry(val name: String, val number: String)
    private var cache: List<Entry>? = null
    private var cacheAt = 0L

    fun all(ctx: Context): List<Entry> {
        cache?.let { if (System.currentTimeMillis() - cacheAt < 60_000) return it }
        val out = LinkedHashMap<String, Entry>()
        try {
            ctx.contentResolver.query(android.net.Uri.parse("content://com.nwd.bt.provider/phonebook"),
                arrayOf("phonebook_name", "phonebook_number"), null, null, "phonebook_name")?.use { c ->
                while (c.moveToNext()) {
                    val n = c.getString(0).orEmpty().trim(); val num = c.getString(1).orEmpty().trim()
                    if (num.isNotEmpty()) out.putIfAbsent(n + "|" + digits(num), Entry(if (n.isEmpty()) num else n, num))
                }
            }
        } catch (_: Throwable) { }
        return out.values.sortedBy { it.name.lowercase() }.also { cache = it; cacheAt = System.currentTimeMillis() }
    }

    fun digits(s: String) = s.filter { it.isDigit() }.takeLast(8)
    fun nameFor(ctx: Context, number: String): String {
        val d = digits(number); if (d.length < 6) return ""
        return all(ctx).firstOrNull { digits(it.number) == d }?.name.orEmpty()
    }
}

/** Últimas ligações registradas pelo Fiesta (o módulo não guarda histórico acessível). */
object Recents {
    data class Item(val dir: String, val number: String, val name: String, val at: Long)
    private fun sp(ctx: Context) = ctx.getSharedPreferences("recentes", Context.MODE_PRIVATE)

    fun add(ctx: Context, dir: String, number: String, name: String) {
        if (number.isBlank()) return
        val list = list(ctx).toMutableList()
        list.add(0, Item(dir, number, name, System.currentTimeMillis()))
        val txt = list.take(30).joinToString("\n") { listOf(it.dir, it.number, it.name.replace("\t", " ").replace("\n", " "), it.at.toString()).joinToString("\t") }
        sp(ctx).edit().putString("l", txt).apply()
    }

    fun list(ctx: Context): List<Item> = sp(ctx).getString("l", "")!!.lines().mapNotNull {
        val p = it.split("\t"); if (p.size < 4) null else Item(p[0], p[1], p[2], p[3].toLongOrNull() ?: 0L)
    }
}

/** Música tocando pelo Bluetooth (nome, artista, tocando ou pausado), compartilhada entre as telas. */
object NowPlaying {
    var title = ""; private set
    var artist = ""; private set
    var playing = false
    private val listeners = ArrayList<() -> Unit>()
    fun listen(f: () -> Unit) { if (f !in listeners) listeners.add(f) }
    fun unlisten(f: () -> Unit) { listeners.remove(f) }
    val ACTIONS = arrayOf("com.bt.ACTION_AVRCP_MUSIC_ID3", "com.bt.ACTION_BT_MUSIC_PLAY", "com.bt.ACTION_BT_MUSIC_PAUSE")

    fun onBroadcast(i: Intent) {
        when (i.action) {
            "com.bt.ACTION_AVRCP_MUSIC_ID3" -> {
                val t = i.getStringExtra("extra_avrcp_id3_title")?.trim().orEmpty()
                if (t.isEmpty()) return
                title = t; artist = i.getStringExtra("extra_avrcp_id3_artist")?.trim().orEmpty()
            }
            "com.bt.ACTION_BT_MUSIC_PLAY" -> playing = true
            "com.bt.ACTION_BT_MUSIC_PAUSE" -> playing = false
            else -> return
        }
        main.post { listeners.toList().forEach { it() } }
    }

    fun ask(ctx: Context) { ctx.sendBroadcast(Intent("com.nwd.ACTION_QUERY_A2DP_ID3")); BtLink.queryId3() }
}

class MediaReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) = NowPlaying.onBroadcast(i)
}

/**
 * Balanço, fader e subwoofer: serviço com.nwd.setting.service (SettingFeature), o mesmo que a tela de som de fábrica usa.
 * setAudioParam(tipo, valor) = código 6; getAudioParam(tipo) = código 7. O serviço é quem conversa com o chip de som.
 * Só estes tipos são liberados aqui (lidos do app de fábrica em 01/12/2026): 13 balanço, 12 fader, 7 subwoofer.
 * Valores de 0 a 14, meio = 7 (o máximo vem da central: mcu_max_balance_fader / mcu_max_treble_tenor_bass_volume).
 */
object SoundLink {
    const val PKG = "com.nwd.setting.service"
    private const val DESC = "com.nwd.setting.service.SettingFeature"
    const val BALANCE = 13
    const val FADER = 12
    const val SUB = 7
    private val ALLOWED = setOf(BALANCE, FADER, SUB)

    @Volatile private var remote: IBinder? = null
    private var bound = false
    private val ready = ArrayList<() -> Unit>()
    private val conn = object : ServiceConnection {
        override fun onServiceConnected(n: ComponentName?, b: IBinder?) {
            remote = b
            val todo = synchronized(ready) { ready.toList().also { ready.clear() } }
            main.post { todo.forEach { it() } }
        }
        override fun onServiceDisconnected(n: ComponentName?) { remote = null; bound = false }
    }

    val isReady get() = remote != null

    fun connect(ctx: Context, then: (() -> Unit)? = null) {
        if (remote != null) { then?.let { main.post(it) }; return }
        then?.let { synchronized(ready) { ready.add(it) } }
        if (bound) return
        bound = try {
            ctx.applicationContext.bindService(Intent().setClassName(PKG, "$PKG.SettingService"), conn, Context.BIND_AUTO_CREATE)
        } catch (_: Throwable) { false }
    }

    fun max(ctx: Context, type: Int): Int {
        val key = if (type == SUB) "mcu_max_treble_tenor_bass_volume" else "mcu_max_balance_fader"
        val m = try { android.provider.Settings.System.getInt(ctx.contentResolver, key, 14) } catch (_: Throwable) { 14 }
        return if (m in 2..40) m else 14
    }

    /** Valor atual (lido da central), ou null se o serviço não respondeu. Chamar fora da tela principal. */
    fun get(type: Int): Int? {
        if (type !in ALLOWED) return null
        var v: Int? = null
        transact(remote, DESC, 7, { it.writeInt(type) }, { v = it.readInt() })
        return v
    }

    /** Muda um valor; sempre dentro de 0..máximo. */
    fun set(ctx: Context, type: Int, value: Int) {
        if (type !in ALLOWED) return
        val v = value.coerceIn(0, max(ctx, type))
        worker.execute { transact(remote, DESC, 6, { it.writeInt(type); it.writeInt(v) }) }
    }

    /** Lê os três valores e devolve na tela principal. */
    fun readAll(done: (Map<Int, Int>) -> Unit) = worker.execute {
        val m = HashMap<Int, Int>()
        for (t in ALLOWED) get(t)?.let { m[t] = it }
        main.post { done(m) }
    }
}
