package br.fiesta.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.NotificationListenerService

/**
 * Música e vídeo tocando em outros apps (NewPipe, Spotify, YouTube…), lida pelo "controle de mídia" do Android.
 * O Android só libera isso para quem tem "acesso a notificações" (o usuário ativa uma vez em Ajustes).
 * O rádio e o Bluetooth de fábrica não aparecem aqui (eles não usam esse controle); para eles há o NowPlaying.
 */
object MediaWatch {
    var title = ""; private set
    var artist = ""; private set
    var pkg = ""; private set
    var playing = false; private set
    val has get() = pkg.isNotEmpty() && title.isNotEmpty()

    private val main = Handler(Looper.getMainLooper())
    private val listeners = ArrayList<() -> Unit>()
    fun listen(f: () -> Unit) { if (f !in listeners) listeners.add(f) }
    fun unlisten(f: () -> Unit) { listeners.remove(f) }
    private fun emit() = main.post { listeners.toList().forEach { it() } }

    private var msm: MediaSessionManager? = null
    private var current: MediaController? = null
    private var started = false

    fun allowed(ctx: Context): Boolean {
        val s = Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners").orEmpty()
        return s.contains(ctx.packageName)
    }

    fun openPermission(ctx: Context) {
        try { ctx.startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (_: Exception) { Apps.open(ctx, Apps.SETTINGS, name = "Configurações") }
    }

    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { list -> pick(list.orEmpty()) }

    private val cb = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) { read() }
        override fun onMetadataChanged(metadata: MediaMetadata?) { read() }
        override fun onSessionDestroyed() { current = null; pkg = ""; title = ""; playing = false; emit() }
    }

    /** Começa a acompanhar (só funciona depois que o acesso a notificações foi liberado). */
    fun start(ctx: Context) {
        if (started || !allowed(ctx)) return
        try {
            val m = ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            val comp = ComponentName(ctx, MediaListener::class.java)
            m.addOnActiveSessionsChangedListener(sessionsChanged, comp, main)
            msm = m; started = true
            pick(m.getActiveSessions(comp).orEmpty())
        } catch (_: Throwable) { }
    }

    /** Prefere o que está tocando; senão o mais recente. Ignora o próprio launcher. */
    private fun pick(list: List<MediaController>) {
        val ok = list.filter { it.packageName != "br.fiesta.launcher" }
        val best = ok.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: ok.firstOrNull()
        if (best?.sessionToken != current?.sessionToken) {
            try { current?.unregisterCallback(cb) } catch (_: Throwable) { }
            current = best
            try { best?.registerCallback(cb, main) } catch (_: Throwable) { }
        }
        if (best == null) { pkg = ""; title = ""; artist = ""; playing = false; emit() } else read()
    }

    private fun read() {
        val c = current ?: return
        val md = c.metadata
        pkg = c.packageName
        title = md?.getString(MediaMetadata.METADATA_KEY_TITLE)?.trim().orEmpty()
            .ifEmpty { md?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)?.trim().orEmpty() }
        artist = (md?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: md?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)).orEmpty().trim()
        playing = c.playbackState?.state == PlaybackState.STATE_PLAYING
        emit()
    }

    fun playPause(): Boolean {
        val c = current ?: return false
        if (playing) c.transportControls.pause() else c.transportControls.play()
        return true
    }
    fun next(): Boolean { val c = current ?: return false; c.transportControls.skipToNext(); return true }
    fun prev(): Boolean { val c = current ?: return false; c.transportControls.skipToPrevious(); return true }

    /** Volta para o app que está tocando (ex.: o vídeo do NewPipe). */
    fun openApp(ctx: Context): Boolean {
        val c = current ?: return false
        c.sessionActivity?.let { try { it.send(); return true } catch (_: Exception) { } }
        return Apps.open(ctx, c.packageName)
    }

    fun appName(ctx: Context): String = try {
        ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) { "" }
}

/** Só existe para o Android liberar a leitura do controle de mídia. Não lê nem guarda notificações. */
class MediaListener : NotificationListenerService() {
    override fun onListenerConnected() { MediaWatch.start(this) }
}
