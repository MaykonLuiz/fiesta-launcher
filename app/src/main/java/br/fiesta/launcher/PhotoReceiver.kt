package br.fiesta.launcher

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.SecureRandom
import java.util.Locale

/**
 * Recebe uma foto enviada pelo celular, na mesma rede Wi-Fi.
 * Só fica ligado enquanto a tela "Trocar foto" estiver aberta, pede um código de 4 números
 * mostrado na central e aceita uma única foto (até 15 MB).
 */
class PhotoReceiver(private val ctx: Context, private val onResult: (Boolean, String) -> Unit) {
    val code = String.format(Locale.US, "%04d", SecureRandom().nextInt(10000))
    val port = 8085
    private var server: ServerSocket? = null
    @Volatile private var running = false
    private val main = Handler(Looper.getMainLooper())

    fun address(): String? {
        val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        @Suppress("DEPRECATION") val ip = wm.connectionInfo?.ipAddress ?: 0
        if (ip == 0) return null
        return "${ip and 0xff}.${ip shr 8 and 0xff}.${ip shr 16 and 0xff}.${ip shr 24 and 0xff}:$port"
    }

    fun start() {
        if (running) return
        running = true
        Thread {
            try {
                server = ServerSocket(port).apply { soTimeout = 1000 }
                while (running) {
                    val s = try { server!!.accept() } catch (_: SocketTimeoutException) { continue }
                    try { handle(s) } catch (_: Exception) { } finally { try { s.close() } catch (_: Exception) { } }
                }
            } catch (_: Exception) { main.post { onResult(false, "Não foi possível abrir o recebimento") } }
            finally { try { server?.close() } catch (_: Exception) { } }
        }.start()
    }

    fun stop() { running = false; try { server?.close() } catch (_: Exception) { } }

    private fun handle(s: Socket) {
        s.soTimeout = 20000
        val input = s.getInputStream()
        val head = readHead(input) ?: return
        val lines = head.split("\r\n")
        val req = lines.first().split(" ")
        if (req.size < 2) return
        val method = req[0]; val path = req[1]
        val headers = lines.drop(1).mapNotNull { l -> l.indexOf(':').takeIf { it > 0 }?.let { l.substring(0, it).trim().lowercase() to l.substring(it + 1).trim() } }.toMap()

        if (method == "GET") { reply(s, 200, page(null)); return }
        if (method != "POST" || !path.startsWith("/enviar")) { reply(s, 404, page("Endereço inválido.")); return }

        val len = headers["content-length"]?.toIntOrNull() ?: 0
        if (len <= 0 || len > 15 * 1024 * 1024) { reply(s, 413, page("Foto muito grande (máximo 15 MB).")); return }
        val body = ByteArray(len); var off = 0
        while (off < len) { val n = input.read(body, off, len - off); if (n < 0) break; off += n }

        val boundary = headers["content-type"]?.substringAfter("boundary=", "")?.trim('"') ?: ""
        val parts = parseMultipart(body, boundary)
        if (parts["codigo"]?.toString(Charsets.UTF_8)?.trim() != code) { reply(s, 403, page("Código errado. Confira o número na tela da central.")); return }
        val img = parts["foto"]
        if (img == null || img.isEmpty() || !Photo.save(ctx, img)) { reply(s, 400, page("Não reconheci a imagem. Tente outra foto.")); return }

        reply(s, 200, page("Foto recebida! Já está na central.", ok = true))
        running = false
        main.post { onResult(true, "Foto atualizada") }
    }

    private fun readHead(input: InputStream): String? {
        val buf = ByteArrayOutputStream(); var last4 = 0
        while (buf.size() < 16384) {
            val b = input.read(); if (b < 0) return null
            buf.write(b); last4 = (last4 shl 8) or b
            if (last4 == 0x0D0A0D0A) return buf.toString("ISO-8859-1")
        }
        return null
    }

    /** Separa os campos do formulário (nome → bytes). */
    private fun parseMultipart(body: ByteArray, boundary: String): Map<String, ByteArray> {
        val out = HashMap<String, ByteArray>()
        if (boundary.isEmpty()) return out
        val delim = ("--$boundary").toByteArray(Charsets.ISO_8859_1)
        var pos = indexOf(body, delim, 0)
        while (pos >= 0) {
            val start = pos + delim.size
            if (start + 2 > body.size || (body[start] == '-'.code.toByte() && body[start + 1] == '-'.code.toByte())) break
            val headEnd = indexOf(body, "\r\n\r\n".toByteArray(), start)
            if (headEnd < 0) break
            val head = String(body, start, headEnd - start, Charsets.ISO_8859_1)
            val next = indexOf(body, ("\r\n--$boundary").toByteArray(Charsets.ISO_8859_1), headEnd + 4)
            if (next < 0) break
            val name = Regex("name=\"([^\"]+)\"").find(head)?.groupValues?.get(1)
            if (name != null) out[name] = body.copyOfRange(headEnd + 4, next)
            pos = next + 2
        }
        return out
    }

    private fun indexOf(a: ByteArray, p: ByteArray, from: Int): Int {
        outer@ for (i in from..a.size - p.size) { for (j in p.indices) if (a[i + j] != p[j]) continue@outer; return i }
        return -1
    }

    private fun reply(s: Socket, status: Int, html: String) {
        val b = html.toByteArray(Charsets.UTF_8)
        val o = s.getOutputStream()
        o.write("HTTP/1.1 $status OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${b.size}\r\nConnection: close\r\n\r\n".toByteArray())
        o.write(b); o.flush()
    }

    private fun page(msg: String?, ok: Boolean = false): String = """
<!doctype html><html lang="pt-BR"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Fiesta · Trocar foto</title><style>
body{margin:0;font-family:system-ui,sans-serif;background:#0a0b0f;color:#eef0f4;padding:24px 18px}
h1{font-weight:300;font-size:26px;margin:0 0 6px} p{color:#a0a5b0;margin:0 0 20px;line-height:1.5}
label{display:block;font-size:14px;margin:18px 0 8px} input{width:100%;box-sizing:border-box;font-size:18px;padding:14px;border-radius:12px;border:1px solid #2a2e38;background:#12141a;color:#eef0f4}
button{margin-top:24px;width:100%;padding:16px;border:0;border-radius:999px;background:#2f6fe0;color:#fff;font-size:17px;font-weight:600}
.m{padding:14px;border-radius:12px;background:${if (ok) "#123a24" else "#3a1820"};color:#fff;margin-bottom:18px}
</style></head><body>
<h1>Trocar foto do carro</h1><p>Escolha uma foto da galeria e digite o código que aparece na tela da central.</p>
${if (msg != null) "<div class=\"m\">$msg</div>" else ""}
${if (ok) "" else """<form method="post" action="/enviar" enctype="multipart/form-data">
<label for="foto">Foto</label><input id="foto" name="foto" type="file" accept="image/*" required>
<label for="codigo">Código da central</label><input id="codigo" name="codigo" inputmode="numeric" maxlength="4" required>
<button type="submit">Enviar para a central</button></form>"""}
</body></html>"""
}
