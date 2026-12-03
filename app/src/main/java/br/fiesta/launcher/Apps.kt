package br.fiesta.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.SystemClock
import android.view.KeyEvent
import android.widget.Toast

/** Apps da central (nomes confirmados no diagnóstico de 29/11/2026). */
object Apps {
    const val MAPS = "com.google.android.apps.maps"
    const val WAZE = "com.waze"
    const val NEWPIPE = "org.schabi.newpipe"
    const val YOUTUBE = "com.google.android.youtube"
    const val BT_MUSIC = "com.nwd.bt.music"
    const val USB_MUSIC = "com.nwd.android.music.ui"
    const val SPOTIFY = "com.spotify.music"
    const val RADIO = "com.nwd.radio"
    const val PHONE = "com.nwd.android.phone"
    const val ZLINK = "com.zjinnova.zlink"
    const val BACKCAR = "com.nwd.backcar"
    const val AUDIO = "com.nwd.audioset"
    const val FACTORY_LAUNCHER = "com.android.launcher"
    const val SETTINGS = "com.android.settings"
    const val PLAY = "com.android.vending"

    fun installed(ctx: Context, pkg: String) = try { ctx.packageManager.getPackageInfo(pkg, 0); true } catch (e: PackageManager.NameNotFoundException) { false }

    /** Abre o app; se não houver, tenta o próximo da lista. */
    fun open(ctx: Context, vararg pkgs: String, name: String = ""): Boolean {
        for (p in pkgs) {
            val i = ctx.packageManager.getLaunchIntentForPackage(p) ?: continue
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            try { ctx.startActivity(i); return true } catch (_: Exception) {}
        }
        Toast.makeText(ctx, if (name.isNotEmpty()) "$name não está instalado" else "App não encontrado", Toast.LENGTH_SHORT).show()
        return false
    }

    /**
     * Antes de abrir o mapa, fecha o que está parado em segundo plano (menos o próprio mapa):
     * o Maps é o app mais pesado da central e sofre quando falta memória.
     */
    fun openNav(ctx: Context) {
        val p = Prefs(ctx)
        val nav = if (p.nav == "waze") WAZE else MAPS
        val app = ctx.applicationContext
        Thread { try { cleanMemory(app, spare = setOf(nav)) } catch (_: Exception) { } }.start()
        if (p.nav == "waze") open(ctx, WAZE, MAPS, name = "Waze") else open(ctx, MAPS, WAZE, name = "Google Maps")
    }

    fun openVideo(ctx: Context) {
        val p = Prefs(ctx)
        if (p.video == "youtube") open(ctx, YOUTUBE, NEWPIPE, name = "YouTube") else open(ctx, NEWPIPE, YOUTUBE, name = "NewPipe")
    }

    /** Envia tecla de mídia (tocar, pausar, próxima) para o app que estiver tocando. */
    fun mediaKey(ctx: Context, code: Int) {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val t = SystemClock.uptimeMillis()
        am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0))
        am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0))
    }

    /** Liga ou desliga a função "tela inicial" do Fiesta Launcher. */
    fun setHomeEnabled(ctx: Context, enabled: Boolean) {
        ctx.packageManager.setComponentEnabledSetting(
            ComponentName(ctx, "br.fiesta.launcher.HomeAlias"),
            if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP
        )
    }

    fun isHomeEnabled(ctx: Context) = ctx.packageManager.getComponentEnabledSetting(
        ComponentName(ctx, "br.fiesta.launcher.HomeAlias")
    ) != PackageManager.COMPONENT_ENABLED_STATE_DISABLED

    /**
     * "Limpar": fecha os apps parados em segundo plano para a central ficar leve.
     * Não mexe no sistema da central (NWD, Bluetooth, Android), no Android Auto, no teclado
     * nem no app que está tocando. Música e vídeo tocando seguem (o Android não fecha quem está em uso).
     * Devolve quantos MB foram liberados.
     */
    fun cleanMemory(ctx: Context, spare: Set<String> = emptySet()): Long {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        val before = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }.availMem
        val keep = setOf(ctx.packageName, ZLINK, MediaWatch.pkg,
            android.provider.Settings.Secure.getString(ctx.contentResolver, "default_input_method").orEmpty().substringBefore('/'))
        val extra = setOf(PLAY, MAPS, YOUTUBE, WAZE, SPOTIFY, NEWPIPE, "com.android.chrome", "com.google.android.apps.photos",
            "com.google.android.gm", "com.google.android.music", "com.google.android.videos", "com.google.android.apps.docs")
        for (ai in ctx.packageManager.getInstalledApplications(0)) {
            val p = ai.packageName
            if (p in keep || p in spare) continue
            val user = ai.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM == 0
            if (!user && p !in extra) continue
            try { am.killBackgroundProcesses(p) } catch (_: Exception) { }
        }
        val after = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }.availMem
        return maxOf(0L, (after - before) / 1024 / 1024)
    }

    fun freeMemoryText(ctx: Context): String {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        val mi = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        return String.format(java.util.Locale("pt", "BR"), "%.1f GB livres", mi.availMem / 1024.0 / 1024 / 1024)
    }

    fun goHome(ctx: Context) {
        ctx.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
