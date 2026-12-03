package br.fiesta.launcher

import android.Manifest
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import br.fiesta.launcher.Ui.MATCH
import br.fiesta.launcher.Ui.WRAP
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class MainActivity : Activity() {

    companion object { private var bootShown = false }

    private lateinit var pal: Palette
    private lateinit var prefs: Prefs
    private val h = Handler(Looper.getMainLooper())
    private var nightNow = true
    private var photoStamp = ""

    private lateinit var tvTime: TextView
    private lateinit var tvStTime: TextView
    private lateinit var tvDate: TextView
    private lateinit var tvGreet: TextView
    private lateinit var tvWx: TextView
    private lateinit var wxRow: View
    private lateinit var modeIcon: IconView
    private lateinit var modeTxt: TextView
    private lateinit var tvSpeed: TextView
    private lateinit var tvDist: TextView
    private lateinit var tvTripTime: TextView
    private lateinit var tvAvg: TextView
    private lateinit var route: DriveView
    private lateinit var ppIcon: IconView
    private lateinit var tvSong: TextView
    private lateinit var tvArtist: TextView

    private lateinit var tvRadio: TextView
    private lateinit var tvRadioUnit: TextView
    private lateinit var tvRadioSub: TextView
    private lateinit var callBanner: View
    private lateinit var tvCallName: TextView
    private lateinit var tvCallState: TextView

    /** Música, rádio e ligação vêm da ponte com os serviços de fábrica (Nwd.kt). */
    private val musicListener: () -> Unit = { renderMusic() }
    private val radioListener: () -> Unit = { renderRadio() }
    private val callListener: () -> Unit = { renderCallBanner() }
    /** Aviso que o rádio de fábrica manda para a tela inicial quando a estação muda. */
    private val radioReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val f = i.getIntExtra("extra_frequence", 0)
            if (f > 0) { tvRadio.text = RadioLink.number(f); tvRadioUnit.text = RadioLink.unit(f) }
        }
    }
    private val cards = ArrayList<View>()

    private val tripListener: () -> Unit = { h.post { updateTrip() } }
    private val ticker = object : Runnable {
        override fun run() {
            tick()
            if (Palette.isNight(prefs) != nightNow) { recreate(); return }
            h.postDelayed(this, 10_000)
        }
    }

    /** Se o usuário escolheu o layout de fábrica, o botão Home é repassado para ele. */
    private fun forwardToFactory(i: Intent?): Boolean {
        if (!Prefs(this).factoryHome) return false
        if (i?.hasCategory(Intent.CATEGORY_HOME) != true) return false
        val f = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            .setClassName(Apps.FACTORY_LAUNCHER, "com.android.launcher2.Launcher")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try { startActivity(f); true } catch (_: Exception) { false }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (forwardToFactory(intent)) { finish(); return }
        createdAt = android.os.SystemClock.uptimeMillis()
        prefs = Prefs(this)
        Foreground.register(application)
        photoStamp = Photo.signature(this, prefs)
        pal = Palette.current(this)
        nightNow = pal.night
        immersive()
        setContentView(build())
        askLocation()
        Trip.start(this)
        // mesmo aviso que o launcher de fábrica manda ao abrir: acorda o módulo Bluetooth
        sendBroadcast(Intent("com.nwd.ACTION_LAUNCHER_CREATE"))
        BtLink.connect(this)
        Obd.autoConnect(this)
        ButtonLight.restore(this)
        Eq.restore(this)
        Clock.check(this)
    }

    // ------------------------------------------------------------------ aviso de bateria (OBD2)
    private val batteryListener: () -> Unit = { showBatteryAlert() }
    private var batteryDialog: android.app.Dialog? = null
    private var createdAt = 0L

    /** Bateria fraca com o motor parado: lembra de tirar o adaptador OBD2 se o carro for ficar parado. */
    private fun showBatteryAlert() {
        val msg = BatteryWatch.alert ?: return
        if (batteryDialog?.isShowing == true || isFinishing) return
        // espera a abertura terminar
        val since = android.os.SystemClock.uptimeMillis() - createdAt
        if (since < 14_000) { h.postDelayed({ showBatteryAlert() }, 14_000 - since); return }
        val d = android.app.Dialog(this); d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        val box = Ui.col(this).apply { background = Ui.round(pal.panel, dp(20).toFloat(), dp(1), 0xFFF5A524.toInt()); setPadding(dp(26), dp(22), dp(26), dp(20)) }
        box.addView(Ui.text(this, "Bateria", 22f, 0xFFF5A524.toInt(), Fonts.light))
        box.addView(Ui.text(this, msg, 15f, pal.text).apply { setLineSpacing(0f, 1.25f) }, Ui.lp(MATCH, WRAP).apply { topMargin = dp(8) })
        box.addView(Ui.text(this, BatteryWatch.summary(this), 12f, pal.muted), Ui.lp(MATCH, WRAP).apply { topMargin = dp(10) })
        val ok = Ui.text(this, "Entendi", 15f, 0xFFFFFFFF.toInt(), Fonts.medium).apply {
            gravity = Gravity.CENTER; background = Ui.round(pal.accent, dp(999).toFloat()); setPadding(dp(22), dp(10), dp(22), dp(10))
            setOnClickListener { BatteryWatch.dismiss(); d.dismiss() }
        }
        val row = Ui.row(this, Gravity.END); row.addView(ok)
        box.addView(row, Ui.lp(MATCH, WRAP).apply { topMargin = dp(16) })
        d.setContentView(box, android.widget.LinearLayout.LayoutParams(dp(520), WRAP))
        d.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0))
        d.setOnDismissListener { BatteryWatch.dismiss() }
        batteryDialog = d
        d.show()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // com outro app na frente e pouca memória: solta as imagens e desenhos guardados (são refeitos quando voltar)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) { Blueprint.release(); ManualCar.release() }
    }

    override fun onResume() {
        super.onResume()
        immersive()
        val fresh = Palette.current(this)
        if (fresh != pal || Photo.signature(this, prefs) != photoStamp) { recreate(); return }
        BatteryWatch.listen(batteryListener); showBatteryAlert()
        NowPlaying.listen(musicListener); NowPlaying.ask(this)
        MediaWatch.start(this); MediaWatch.listen(musicListener); renderMusic()
        RadioLink.listen(radioListener); RadioLink.connect(this); renderRadio()
        Call.listen(callListener); renderCallBanner()
        registerReceiver(radioReceiver, android.content.IntentFilter("com.nwd.action.ACTION_SEND_RADIO_FREQUENCE_NEW"))
        Trip.listen(tripListener)
        h.post(ticker)
        updateTrip()
        Weather.refresh(this) { s -> setWeather(s) }
    }

    override fun onPause() {
        super.onPause()
        Trip.unlisten(tripListener)
        NowPlaying.unlisten(musicListener); MediaWatch.unlisten(musicListener); RadioLink.unlisten(radioListener); Call.unlisten(callListener)
        try { unregisterReceiver(radioReceiver) } catch (_: Exception) { }
        h.removeCallbacks(ticker)
    }

    override fun onNewIntent(intent: Intent?) { super.onNewIntent(intent); forwardToFactory(intent) }
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { }                                               // tela inicial não "volta"

    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) immersive() }

    private fun immersive() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            or View.SYSTEM_UI_FLAG_LAYOUT_STABLE)
    }

    private fun askLocation() {
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION), 1)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) Trip.start(this)
    }

    // ------------------------------------------------------------------ tela

    private fun build(): View {
        val root = FrameLayout(this)
        root.background = GradientDrawable().apply {
            gradientType = GradientDrawable.RADIAL_GRADIENT
            colors = intArrayOf(pal.bgHi, pal.ink)
            gradientRadius = dp(900).toFloat()
            setGradientCenter(0.2f, 0f)
        }

        val content = Ui.col(this).apply { setPadding(dp(22), 0, dp(22), dp(16)) }
        content.addView(statusBar(), Ui.lp(MATCH, dp(38)))

        val main = Ui.row(this, Gravity.TOP)
        main.addView(hero(), Ui.lp(dp(330), MATCH))
        val center = Ui.col(this)
        center.addView(music(), Ui.lp(MATCH, dp(220)))
        center.addView(radio(), Ui.lp(MATCH, 0, 1f).apply { topMargin = dp(14) })
        main.addView(center, Ui.lp(0, MATCH, 1f).apply { leftMargin = dp(14); rightMargin = dp(14) })
        main.addView(trip(), Ui.lp(dp(236), MATCH))
        content.addView(main, Ui.lp(MATCH, 0, 1f).apply { topMargin = dp(8) })

        content.addView(dock(), Ui.lp(MATCH, dp(92)).apply { topMargin = dp(14) })
        root.addView(content, Ui.flp(MATCH, MATCH))
        callBanner = callBannerView()
        root.addView(callBanner, Ui.flp(dp(520), dp(64), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(8) })

        if (!bootShown && prefs.bootAnim) {
            bootShown = true
            root.addView(bootOverlay(root), Ui.flp(MATCH, MATCH))
        } else bootShown = true
        tick()
        return root
    }

    private fun statusBar(): View {
        val bar = Ui.row(this)
        val brand = Ui.text(this, SpannableString("FIESTA  ·").apply {
            setSpan(ForegroundColorSpan(pal.accent), 8, 9, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }, 13f, pal.text, Fonts.medium, 0.32f)
        bar.addView(brand)
        bar.addView(View(this), Ui.lp(0, 1, 1f))

        val mode = Ui.row(this).apply { setPadding(dp(8), dp(6), dp(8), dp(6)) }
        modeIcon = IconView(this, if (pal.night) "moon" else "sun", pal.muted)
        modeTxt = Ui.text(this, modeLabel(), 13f, pal.muted, Fonts.regular)
        mode.addView(modeIcon, Ui.lp(dp(16), dp(16)).apply { rightMargin = dp(6) })
        mode.addView(modeTxt)
        mode.setOnClickListener {
            prefs.theme = when (prefs.theme) { "auto" -> "dia"; "dia" -> "noite"; else -> "auto" }
            recreate()
        }
        bar.addView(mode, Ui.lp(WRAP, WRAP).apply { rightMargin = dp(10) })
        // Limpar: fecha apps parados em segundo plano (Android Auto e o que está tocando ficam)
        val clean = Ui.row(this).apply {
            background = Ui.round(pal.panel2, dp(999).toFloat(), dp(1), pal.line)
            setPadding(dp(10), dp(5), dp(12), dp(5))
        }
        clean.addView(IconView(this, "chip", pal.muted), Ui.lp(dp(15), dp(15)).apply { rightMargin = dp(6) })
        val cleanTxt = Ui.text(this, "Limpar", 13f, pal.muted, Fonts.regular)
        clean.addView(cleanTxt)
        clean.setOnClickListener {
            cleanTxt.text = "Limpando…"
            h.postDelayed({
                val mb = Apps.cleanMemory(this)
                cleanTxt.text = Apps.freeMemoryText(this)
                android.widget.Toast.makeText(this, if (mb > 0) "Pronto · $mb MB liberados" else "Pronto · apps em segundo plano fechados", android.widget.Toast.LENGTH_SHORT).show()
                h.postDelayed({ cleanTxt.text = "Limpar" }, 4000)
            }, 50)
        }
        Ui.press(clean)
        bar.addView(clean, Ui.lp(WRAP, WRAP).apply { rightMargin = dp(14) })
        bar.addView(IconView(this, "bt", pal.muted), Ui.lp(dp(16), dp(16)).apply { rightMargin = dp(14) })
        bar.addView(IconView(this, "wifi", pal.muted), Ui.lp(dp(16), dp(16)).apply { rightMargin = dp(14) })
        tvStTime = Ui.text(this, "", 14f, pal.muted, Fonts.regular)
        bar.addView(tvStTime)
        return bar
    }

    private fun modeLabel() = when (prefs.theme) { "dia" -> "Dia"; "noite" -> "Noite"; else -> "Auto" }

    private fun card(): FrameLayout = FrameLayout(this).apply {
        background = Ui.card(this@MainActivity, pal)
        clipToOutline = true
        elevation = if (pal.night) 0f else dp(2).toFloat()
        cards += this
    }

    private fun hero(): View {
        val c = card()
        val photo = Photo.load(this)
        if (photo != null) {
            val car = ImageView(this).apply { Photo.frame(this, photo, prefs) }
            c.addView(car, Ui.flp(MATCH, dp(206)))
        } else {
            // sem foto ainda: convite discreto para enviar pelo celular
            val ph = Ui.col(this).apply {
                gravity = Gravity.CENTER
                background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Ui.withAlpha(pal.accent, 0x40), Ui.CLEAR))
                setOnClickListener { startActivity(Intent(this@MainActivity, SettingsActivity::class.java).putExtra("sec", "tela")) }
            }
            ph.addView(IconView(this, "car", pal.text, 1.3f), Ui.lp(dp(56), dp(56)))
            ph.addView(Ui.text(this, "Toque para colocar a foto do seu carro", 13f, pal.muted), Ui.lp(WRAP, WRAP).apply { topMargin = dp(8) })
            c.addView(ph, Ui.flp(MATCH, dp(206)))
        }
        // degradê para o carro "sumir" no card
        c.addView(View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Ui.CLEAR, Ui.CLEAR, pal.panel2))
        }, Ui.flp(MATCH, dp(207)))
        c.addView(GlowView(this, pal.glow, if (pal.night) 0x70 else 0x2A), Ui.flp(MATCH, dp(40)).apply { topMargin = dp(176) })

        val clock = Ui.col(this).apply { setPadding(dp(24), dp(10), dp(24), dp(16)) }
        tvTime = Ui.text(this, "", 84f, pal.text, Fonts.thin)
        tvDate = Ui.text(this, "", 16f, pal.muted, Fonts.light, 0.02f)
        clock.addView(tvTime)
        clock.addView(tvDate, Ui.lp(WRAP, WRAP).apply { topMargin = dp(8) })
        val wx = Ui.row(this)
        wx.addView(IconView(this, "cloud", pal.accent), Ui.lp(dp(18), dp(18)).apply { rightMargin = dp(6) })
        tvWx = Ui.text(this, prefs.lastTemp, 14f, pal.text, Fonts.regular)
        wx.addView(tvWx)
        wxRow = wx
        wx.visibility = if (prefs.weather && prefs.lastTemp.isNotEmpty()) View.VISIBLE else View.GONE
        clock.addView(wx, Ui.lp(WRAP, WRAP).apply { topMargin = dp(10) })
        tvGreet = Ui.text(this, "", 14f, pal.text, Fonts.regular)
        clock.addView(tvGreet, Ui.lp(WRAP, WRAP).apply { topMargin = dp(12) })
        c.addView(clock, Ui.flp(MATCH, WRAP).apply { topMargin = dp(196) })
        return c
    }

    private fun setWeather(s: String) {
        tvWx.text = s
        wxRow.visibility = if (prefs.weather && s.isNotEmpty()) View.VISIBLE else View.GONE
    }

    private fun music(): View {
        val c = card()
        // brilho da cor de destaque no fundo, discreto
        c.addView(View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Ui.withAlpha(pal.accent, if (pal.night) 0x38 else 0x22), Ui.CLEAR))
        }, Ui.flp(MATCH, MATCH))
        val col = Ui.col(this).apply { setPadding(dp(20), dp(18), dp(20), dp(16)) }

        val top = Ui.row(this)
        val cover = FrameLayout(this).apply {
            background = Ui.diag(pal.accent, Ui.withAlpha(pal.accent, 0x55), dp(12).toFloat())
            elevation = dp(6).toFloat()
        }
        cover.addView(IconView(this, "music", 0xFFFFFFFF.toInt(), 1.5f), Ui.flp(dp(44), dp(44), Gravity.CENTER))
        top.addView(cover, Ui.lp(dp(96), dp(96)))
        val info = Ui.col(this)
        info.addView(Ui.label(this, "Música", pal))
        tvSong = Ui.text(this, "Bluetooth", 24f, pal.text, Fonts.light).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        tvArtist = Ui.text(this, "Toque para abrir o player", 14f, pal.muted).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        info.addView(tvSong, Ui.lp(MATCH, WRAP).apply { topMargin = dp(6) })
        info.addView(tvArtist, Ui.lp(MATCH, WRAP).apply { topMargin = dp(4) })
        top.addView(info, Ui.lp(0, WRAP, 1f).apply { leftMargin = dp(18) })
        col.addView(top)
        col.addView(View(this), Ui.lp(1, 0, 1f))

        val bottom = Ui.row(this)
        val sources = Ui.row(this)
        for ((label, pkg) in listOf("Bluetooth" to Apps.BT_MUSIC, "Spotify" to Apps.SPOTIFY, "USB" to Apps.USB_MUSIC)) {
            val chip = Ui.text(this, label, 13f, pal.text, Fonts.regular).apply {
                background = Ui.round(pal.panel2, dp(999).toFloat(), dp(1), pal.line)
                setPadding(dp(10), dp(7), dp(10), dp(7)); maxLines = 1; textSize = 12f
                setOnClickListener { if (pkg == Apps.BT_MUSIC) open(MusicActivity::class.java) else Apps.open(this@MainActivity, pkg, name = label) }
            }
            Ui.press(chip)
            sources.addView(chip, Ui.lp(WRAP, WRAP).apply { rightMargin = dp(6) })
        }
        bottom.addView(sources, Ui.lp(0, WRAP, 1f))
        // Se um app (NewPipe, Spotify…) estiver tocando, os botões controlam ele; senão vão para o Bluetooth.
        bottom.addView(ctrlButton("prev") { if (!(appMedia() && MediaWatch.prev())) Apps.mediaKey(this, KeyEvent.KEYCODE_MEDIA_PREVIOUS) })
        val pp = FrameLayout(this).apply { background = Ui.round(pal.accent, dp(999).toFloat()) }
        ppIcon = IconView(this, "play", pal.onAccent)
        pp.addView(ppIcon, Ui.flp(dp(22), dp(22), Gravity.CENTER))
        pp.setOnClickListener {
            if (appMedia() && MediaWatch.playPause()) return@setOnClickListener
            NowPlaying.playing = !NowPlaying.playing; ppIcon.set(if (NowPlaying.playing) "pause" else "play")
            Apps.mediaKey(this, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        }
        Ui.press(pp, 0.9f)
        bottom.addView(pp, Ui.lp(dp(48), dp(48)).apply { leftMargin = dp(6); rightMargin = dp(6) })
        bottom.addView(ctrlButton("next") { if (!(appMedia() && MediaWatch.next())) Apps.mediaKey(this, KeyEvent.KEYCODE_MEDIA_NEXT) })
        col.addView(bottom)
        c.addView(col, Ui.flp(MATCH, MATCH))
        // tocar no card volta para onde está tocando (ex.: o vídeo no NewPipe)
        c.setOnClickListener { if (!(appMedia() && MediaWatch.openApp(this))) open(MusicActivity::class.java) }
        return c
    }

    /** O card mostra o app de mídia quando ele está tocando, ou quando o Bluetooth está parado. */
    private fun appMedia() = MediaWatch.has && (MediaWatch.playing || !NowPlaying.playing)

    private fun ctrlButton(icon: String, action: () -> Unit): View {
        val f = FrameLayout(this)
        f.addView(IconView(this, icon, pal.text), Ui.flp(dp(22), dp(22), Gravity.CENTER))
        f.setOnClickListener { action() }
        Ui.press(f, 0.88f)
        return f.also { it.layoutParams = Ui.lp(dp(40), dp(40)) }
    }

    private fun radio(): View {
        val c = card()
        val row = Ui.row(this).apply { setPadding(dp(20), dp(14), dp(20), dp(14)) }
        val tile = FrameLayout(this).apply { background = Ui.diag(0xFFFFB347.toInt(), 0xFFE0602A.toInt(), dp(14).toFloat()) }
        tile.addView(IconView(this, "radio", 0xFFFFFFFF.toInt(), 1.6f), Ui.flp(dp(30), dp(30), Gravity.CENTER))
        row.addView(tile, Ui.lp(dp(64), dp(64)))
        val info = Ui.col(this)
        info.addView(Ui.label(this, "Rádio", pal))
        val big = Ui.row(this, Gravity.BOTTOM)
        tvRadio = Ui.text(this, "FM · AM", 34f, pal.text, Fonts.thin)
        big.addView(tvRadio)
        tvRadioUnit = Ui.text(this, "", 14f, pal.muted)
        big.addView(tvRadioUnit, Ui.lp(WRAP, WRAP).apply { leftMargin = dp(6); bottomMargin = dp(6) })
        info.addView(big, Ui.lp(WRAP, WRAP).apply { topMargin = dp(6) })
        tvRadioSub = Ui.text(this, "Toque para abrir as estações", 13f, pal.muted).apply { maxLines = 1 }
        info.addView(tvRadioSub, Ui.lp(WRAP, WRAP).apply { topMargin = dp(4) })
        row.addView(info, Ui.lp(0, WRAP, 1f).apply { leftMargin = dp(18) })
        row.addView(IconView(this, "next", pal.muted), Ui.lp(dp(18), dp(18)))
        c.addView(row, Ui.flp(MATCH, MATCH))
        c.setOnClickListener { open(RadioActivity::class.java) }
        Ui.press(c, 0.98f)
        return c
    }

    private fun trip(): View {
        val c = card()
        val col = Ui.col(this).apply { setPadding(dp(18), dp(16), dp(18), dp(16)) }
        val head = Ui.row(this)
        head.addView(Ui.label(this, "Viagem", pal), Ui.lp(0, WRAP, 1f))
        head.addView(Ui.text(this, "Carro ›", 12f, pal.accent, Fonts.medium))
        col.addView(head, Ui.lp(MATCH, WRAP))
        route = DriveView(this, pal.night, corner = dp(14).toFloat())
        col.addView(route, Ui.lp(MATCH, 0, 1f).apply { topMargin = dp(6) })
        val sp = Ui.row(this, Gravity.BOTTOM)
        tvSpeed = Ui.text(this, "0", 58f, pal.text, Fonts.thin)
        sp.addView(tvSpeed)
        sp.addView(Ui.text(this, "KM/H", 12f, pal.muted, Fonts.medium, 0.18f), Ui.lp(WRAP, WRAP).apply { leftMargin = dp(8); bottomMargin = dp(8) })
        col.addView(sp)
        col.addView(View(this).apply { setBackgroundColor(pal.line) }, Ui.lp(MATCH, dp(1)).apply { topMargin = dp(10); bottomMargin = dp(10) })
        val stats = Ui.row(this, Gravity.TOP)
        tvDist = stat(stats, "Percorrido", 1.25f)
        tvTripTime = stat(stats, "Tempo", 1f)
        tvAvg = stat(stats, "Média", 1f)
        col.addView(stats)
        c.addView(col, Ui.flp(MATCH, MATCH))
        c.setOnClickListener { open(ObdActivity::class.java) }
        Ui.press(c, 0.98f)
        return c
    }

    private fun stat(parent: LinearLayout, label: String, w: Float): TextView {
        val col = Ui.col(this)
        col.addView(Ui.text(this, label, 11f, pal.muted, Fonts.regular, 0.04f))
        val v = Ui.text(this, "--", 16f, pal.text, Fonts.regular).apply { maxLines = 1 }
        col.addView(v, Ui.lp(WRAP, WRAP).apply { topMargin = dp(3) })
        parent.addView(col, Ui.lp(0, WRAP, w))
        return v
    }

    private fun updateTrip() {
        if (!::tvSpeed.isInitialized) return
        tvSpeed.text = Trip.speedKmh.toString()
        tvDist.text = String.format(Locale("pt", "BR"), "%.1f km", Trip.meters / 1000.0)
        val s = Trip.seconds
        tvTripTime.text = String.format(Locale.US, "%d:%02d", s / 3600, (s / 60) % 60)
        tvAvg.text = if (Trip.avgKmh > 0) "${Trip.avgKmh}" else "--"
        route.invalidate()
        if (prefs.weather) Weather.refresh(this) { setWeather(it) }
    }

    private data class Dock(val label: String, val icon: String, val a: Long, val b: Long, val action: () -> Unit)

    private fun dock(): View {
        val bar = Ui.row(this).apply {
            background = Ui.round(if (pal.night) 0x08FFFFFF else 0xC0FFFFFF.toInt(), dp(22).toFloat(), dp(1), pal.line)
            setPadding(dp(14), 0, dp(14), 0)
        }
        cards += bar
        val items = listOf(
            Dock("Navegação", "nav", 0xFF34C38F, 0xFF127A6A) { Apps.openNav(this) },
            Dock("Vídeo", "video", 0xFFFF5A5F, 0xFFB3122B) { Apps.openVideo(this) },
            Dock("Música", "music", 0xFFFF6FAE, 0xFF8A2BE2) { open(MusicActivity::class.java) },
            Dock("Rádio", "radio", 0xFFFFB347, 0xFFE0602A) { open(RadioActivity::class.java) },
            Dock("Telefone", "phone", 0xFF4CD964, 0xFF1E9B4A) { open(PhoneActivity::class.java) },
            Dock("Android Auto", "car", 0xFF5AA2FF, 0xFF2B4FD6) { Apps.open(this, Apps.ZLINK, name = "Android Auto") },
            Dock("Apps", "apps", 0xFF8E9BB0, 0xFF4A5568) { startActivity(Intent(this, AppsActivity::class.java)) },
            Dock("Ajustes", "settings", 0xFF6F7787, 0xFF2D323D) { startActivity(Intent(this, SettingsActivity::class.java)) },
        )
        for (it in items) {
            val b = Ui.col(this).apply { gravity = Gravity.CENTER }
            val tile = FrameLayout(this).apply {
                background = Ui.diag(it.a.toInt(), it.b.toInt(), dp(14).toFloat())
                elevation = dp(4).toFloat()
            }
            // reflexo de vidro no topo do ícone
            tile.addView(View(this).apply {
                background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x38FFFFFF, Ui.CLEAR)).apply { cornerRadius = dp(14).toFloat() }
            }, Ui.flp(MATCH, dp(24)))
            tile.addView(IconView(this, it.icon, 0xFFFFFFFF.toInt()), Ui.flp(dp(22), dp(22), Gravity.CENTER))
            b.addView(tile, Ui.lp(dp(46), dp(46)))
            b.addView(Ui.text(this, it.label, 12f, Ui.withAlpha(pal.text, 0xCC)), Ui.lp(WRAP, WRAP).apply { topMargin = dp(7) })
            val action = it.action
            b.setOnClickListener { tile.animate().scaleX(.86f).scaleY(.86f).setDuration(90).withEndAction { tile.animate().scaleX(1f).scaleY(1f).setDuration(160).start() }.start(); h.postDelayed({ action() }, 110) }
            bar.addView(b, Ui.lp(0, MATCH, 1f))
        }
        return bar
    }

    private fun open(c: Class<*>) = startActivity(Intent(this, c))

    private fun renderMusic() {
        if (appMedia()) {
            tvSong.text = MediaWatch.title
            val app = MediaWatch.appName(this)
            tvArtist.text = listOf(MediaWatch.artist, app).filter { it.isNotBlank() }.joinToString(" · ")
            ppIcon.set(if (MediaWatch.playing) "pause" else "play")
            return
        }
        if (NowPlaying.title.isNotEmpty()) { tvSong.text = NowPlaying.title; tvArtist.text = NowPlaying.artist.ifEmpty { "Bluetooth" } }
        else { tvSong.text = "Bluetooth"; tvArtist.text = "Toque para abrir o player" }
        ppIcon.set(if (NowPlaying.playing) "pause" else "play")
    }

    private fun renderRadio() {
        val f = RadioLink.freq
        if (f <= 0) return
        tvRadio.text = RadioLink.number(f); tvRadioUnit.text = RadioLink.unit(f)
        tvRadioSub.text = listOf(RadioLink.bandName(RadioLink.band, f), RadioLink.ps).filter { it.isNotBlank() }.joinToString(" · ")
    }

    /** Faixa discreta no topo quando há ligação (toque para abrir o Telefone). */
    private lateinit var callSound: FrameLayout

    private fun callBannerView(): View {
        val b = Ui.row(this).apply {
            background = Ui.round(if (pal.night) 0xF0181B23.toInt() else 0xF8FFFFFF.toInt(), dp(999).toFloat(), dp(1), Ui.withAlpha(0xFF22B35A.toInt(), 0x99))
            elevation = dp(12).toFloat(); setPadding(dp(10), 0, dp(10), 0); visibility = View.GONE
        }
        val ic = FrameLayout(this).apply { background = Ui.round(0xFF22B35A.toInt(), dp(999).toFloat()) }
        ic.addView(IconView(this, "phone", 0xFFFFFFFF.toInt(), 2f), Ui.flp(dp(20), dp(20), Gravity.CENTER))
        b.addView(ic, Ui.lp(dp(44), dp(44)))
        val t = Ui.col(this)
        tvCallName = Ui.text(this, "", 16f, pal.text, Fonts.medium).apply { maxLines = 1 }
        tvCallState = Ui.text(this, "", 12f, pal.muted)
        t.addView(tvCallName); t.addView(tvCallState)
        b.addView(t, Ui.lp(0, WRAP, 1f).apply { leftMargin = dp(12) })
        callSound = FrameLayout(this).apply { background = Ui.round(0xFF22B35A.toInt(), dp(999).toFloat()); visibility = View.GONE }
        callSound.addView(IconView(this, "sound", 0xFFFFFFFF.toInt(), 2f), Ui.flp(dp(20), dp(20), Gravity.CENTER))
        callSound.setOnClickListener { BtLink.switchAudio(); android.widget.Toast.makeText(this, "Som da ligação trocado entre o carro e o celular", android.widget.Toast.LENGTH_SHORT).show() }
        b.addView(callSound, Ui.lp(dp(44), dp(44)).apply { rightMargin = dp(8) })
        val end = FrameLayout(this).apply { background = Ui.round(0xFFE5484D.toInt(), dp(999).toFloat()) }
        end.addView(IconView(this, "phone", 0xFFFFFFFF.toInt(), 2f), Ui.flp(dp(20), dp(20), Gravity.CENTER))
        end.setOnClickListener { BtLink.hangup() }
        b.addView(end, Ui.lp(dp(44), dp(44)))
        b.setOnClickListener { open(PhoneActivity::class.java) }
        return b
    }

    private fun renderCallBanner() {
        if (Call.state == Call.State.IDLE) { callBanner.visibility = View.GONE; return }
        tvCallName.text = Call.name.ifEmpty { Call.number.ifEmpty { "Ligação" } }
        tvCallState.text = when (Call.state) {
            Call.State.RINGING -> "Chamada recebida · toque para atender"
            Call.State.DIALING -> "Chamando…"
            else -> "Em chamada"
        }
        callSound.visibility = if (Call.state == Call.State.ACTIVE) View.VISIBLE else View.GONE
        callBanner.visibility = View.VISIBLE
    }

    // ------------------------------------------------------------------ relógio

    private val dias = arrayOf("domingo", "segunda-feira", "terça-feira", "quarta-feira", "quinta-feira", "sexta-feira", "sábado")
    private val meses = arrayOf("janeiro", "fevereiro", "março", "abril", "maio", "junho", "julho", "agosto", "setembro", "outubro", "novembro", "dezembro")

    private fun tick() {
        Clock.tick(this)
        val c = Calendar.getInstance().apply { timeInMillis = Clock.now() }
        val hm = SimpleDateFormat("HH:mm", Locale.US).format(c.time)
        tvTime.text = SpannableString(hm).apply { setSpan(ForegroundColorSpan(pal.accent), 2, 3, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
        tvStTime.text = hm
        tvDate.text = "${dias[c.get(Calendar.DAY_OF_WEEK) - 1]}, ${c.get(Calendar.DAY_OF_MONTH)} de ${meses[c.get(Calendar.MONTH)]}"
        if (Clock.suspect) {
            tvGreet.text = "Hora pode estar errada · toque para acertar"
            tvGreet.setTextColor(0xFFF5A524.toInt())
            tvGreet.setOnClickListener { openDateSettings() }
        } else {
            tvGreet.text = "${greeting()}. Tudo pronto para sair."
            tvGreet.setTextColor(pal.text)
            tvGreet.setOnClickListener(null); tvGreet.isClickable = false
        }
    }

    private fun openDateSettings() {
        try { startActivity(Intent(android.provider.Settings.ACTION_DATE_SETTINGS)) }
        catch (_: Exception) { Apps.open(this, Apps.SETTINGS, name = "Configurações") }
    }

    private fun greeting(): String {
        val hr = Calendar.getInstance().apply { timeInMillis = Clock.now() }.get(Calendar.HOUR_OF_DAY)
        return if (hr < 12) "Bom dia" else if (hr < 18) "Boa tarde" else "Boa noite"
    }

    // ------------------------------------------------------------------ entrada

    private fun bootOverlay(root: FrameLayout): View {
        val o = FrameLayout(this).apply { setBackgroundColor(0xFF000000.toInt()); isClickable = true }
        val ease = DecelerateInterpolator(2f)
        cards.forEach { it.alpha = 0f; it.translationY = dp(14).toFloat() }
        var gone = false
        val sound = if (prefs.bootSound) IntroSound(this) else null
        val finish = {
            if (!gone) {
                gone = true
                sound?.fadeOut()
                o.animate().alpha(0f).setDuration(600).withEndAction { root.removeView(o); Blueprint.release() }.start()
                cards.forEachIndexed { i, v -> v.animate().alpha(1f).translationY(0f).setStartDelay(150L + i * 70L).setDuration(600).setInterpolator(ease).start() }
            }
        }
        val intro = IntroView(this, Blueprint.load(this), greeting(), pal.glow, { h.post { finish() } }, { sound?.start() })
        o.addView(intro, Ui.flp(MATCH, MATCH))
        o.setOnClickListener { intro.skip() }       // toque para pular
        return o
    }
}

/** Brilho oval suave (lembra o neon embaixo do carro). Desenhado uma vez, sem desfoque em tempo real. */
class GlowView(ctx: Context, private val color: Int, private val alphaMax: Int) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        p.shader = RadialGradient(w / 2f, h / 2f, w / 2f, Ui.withAlpha(color, alphaMax), Ui.withAlpha(color, 0), Shader.TileMode.CLAMP)
    }
    override fun onDraw(c: Canvas) {
        c.save(); c.scale(1f, height.toFloat() / width, width / 2f, height / 2f)
        c.drawCircle(width / 2f, height / 2f, width / 2f, p); c.restore()
    }
}

/**
 * Som da abertura (res/raw/intro_som.ogg, gerado por ferramentas/abertura/som.py).
 * Pede o áudio só por instantes, deixando a música abaixar e voltar sozinha depois.
 */
class IntroSound(ctx: Context) {
    private val am = ctx.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
    private var mp: android.media.MediaPlayer? = runCatching {
        val attrs = android.media.AudioAttributes.Builder()
            .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        android.media.MediaPlayer.create(ctx, R.raw.intro_som, attrs, am.generateAudioSessionId())
    }.getOrNull()
    private val focus = android.media.AudioManager.OnAudioFocusChangeListener { }
    private val h = android.os.Handler(android.os.Looper.getMainLooper())

    fun start() {
        val p = mp ?: return
        @Suppress("DEPRECATION")
        am.requestAudioFocus(focus, android.media.AudioManager.STREAM_MUSIC, android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        p.setVolume(.85f, .85f)
        p.setOnCompletionListener { release() }
        runCatching { p.start() }.onFailure { release() }
    }

    /** Ao pular ou terminar: abaixa em ~0,5 s e solta o áudio. */
    fun fadeOut() {
        val p = mp ?: return
        if (!runCatching { p.isPlaying }.getOrDefault(false)) return
        var v = .85f
        val step = object : Runnable {
            override fun run() {
                v -= .085f
                if (v <= 0f || mp == null) { release(); return }
                runCatching { p.setVolume(v, v) }
                h.postDelayed(this, 50)
            }
        }
        h.postDelayed(step, 50)
    }

    private fun release() {
        mp?.let { runCatching { it.release() } }
        mp = null
        @Suppress("DEPRECATION")
        am.abandonAudioFocus(focus)
    }
}
