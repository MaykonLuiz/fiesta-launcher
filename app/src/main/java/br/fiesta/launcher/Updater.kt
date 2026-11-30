package br.fiesta.launcher

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Atualização pelo próprio launcher.
 * Procura a versão mais nova publicada no GitHub, baixa e só abre a instalação se o arquivo
 * tiver a MESMA assinatura deste app (a chave fica só no notebook do dono).
 */
object Updater {
    const val REPO = "MaykonLuiz/fiesta-launcher"
    private val main = Handler(Looper.getMainLooper())

    data class Release(val versionCode: Int, val versionName: String, val url: String, val notes: String)

    fun currentCode(ctx: Context): Int =
        @Suppress("DEPRECATION") ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionCode

    /** Procura a última versão. Resposta: release (ou null se não houver nada novo) ou erro. */
    fun check(ctx: Context, done: (Release?, String?) -> Unit) {
        Thread {
            try {
                val c = URL("https://api.github.com/repos/$REPO/releases/latest").openConnection() as HttpURLConnection
                c.setRequestProperty("Accept", "application/vnd.github+json")
                c.setRequestProperty("User-Agent", "FiestaLauncher")
                c.connectTimeout = 10000; c.readTimeout = 10000
                if (c.responseCode != 200) { main.post { done(null, "Sem versões publicadas ainda") }; return@Thread }
                val j = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                val assets = j.getJSONArray("assets")
                var rel: Release? = null
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    val m = Regex("FiestaLauncher-(\\d+)\\.apk").find(a.getString("name")) ?: continue
                    rel = Release(m.groupValues[1].toInt(), j.optString("tag_name").removePrefix("v"),
                        a.getString("browser_download_url"), j.optString("body"))
                }
                val r = rel
                main.post {
                    when {
                        r == null -> done(null, "Versão publicada sem arquivo de instalação")
                        r.versionCode <= currentCode(ctx) -> done(null, null)
                        else -> done(r, null)
                    }
                }
            } catch (e: Exception) {
                main.post { done(null, "Sem internet ou GitHub fora do ar") }
            }
        }.start()
    }

    /** Baixa, confere a assinatura e abre a tela de instalação do Android. */
    fun downloadAndInstall(ctx: Context, r: Release, progress: (Int) -> Unit, done: (String?) -> Unit) {
        Thread {
            try {
                val dir = File(ctx.cacheDir, "atualizacao").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
                val f = File(dir, "FiestaLauncher-${r.versionCode}.apk")
                var url = r.url
                var c: HttpURLConnection
                var hops = 0
                while (true) {   // GitHub redireciona para o servidor de arquivos
                    c = URL(url).openConnection() as HttpURLConnection
                    c.instanceFollowRedirects = false
                    c.setRequestProperty("User-Agent", "FiestaLauncher")
                    c.connectTimeout = 15000; c.readTimeout = 30000
                    val code = c.responseCode
                    if (code in 300..399 && hops++ < 5) { url = c.getHeaderField("Location"); c.disconnect(); continue }
                    if (code != 200) throw Exception("HTTP $code")
                    break
                }
                val total = c.contentLength
                c.inputStream.use { inp ->
                    FileOutputStream(f).use { out ->
                        val buf = ByteArray(32 * 1024); var sum = 0L; var n: Int
                        while (inp.read(buf).also { n = it } > 0) {
                            out.write(buf, 0, n); sum += n
                            if (total > 0) { val p = (sum * 100 / total).toInt(); main.post { progress(p) } }
                        }
                    }
                }
                if (!sameSignature(ctx, f)) { f.delete(); main.post { done("Arquivo recusado: assinatura diferente") }; return@Thread }
                main.post {
                    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.arquivos", f)
                    val i = Intent(Intent.ACTION_INSTALL_PACKAGE).setData(uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    ctx.startActivity(i)
                    done(null)
                }
            } catch (e: Exception) {
                main.post { done("Falha no download. Tente de novo.") }
            }
        }.start()
    }

    @Suppress("DEPRECATION")
    private fun sameSignature(ctx: Context, apk: File): Boolean {
        val pm = ctx.packageManager
        val mine = pm.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNATURES).signatures
        val other = pm.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNATURES) ?: return false
        if (other.packageName != ctx.packageName) return false
        val theirs = other.signatures ?: return false
        return mine.size == theirs.size && mine.indices.all { mine[it] == theirs[it] }
    }
}
