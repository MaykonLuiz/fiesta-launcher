package br.fiesta.launcher

import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.SystemClock
import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream

/**
 * Canal SPP do módulo Bluetooth de fábrica desta central (gocsdk no chip XR829).
 * O Bluetooth do Android fica parado aqui, então o adaptador OBD2 só é alcançado por este canal:
 * um socket local aberto a qualquer app, /dev/socket/goc_spp.
 *
 * Protocolo (visto no registro do módulo, 03/12/2026): o primeiro texto escrito é o endereço do aparelho
 * em 12 dígitos hexadecimais sem separadores; o módulo conecta o SPP nele (pareando se preciso, com a senha
 * do módulo) e manda um "\r" quando a conexão abre. Daí em diante tudo o que passa é a conversa com o ELM327.
 * Se a conexão cai ou falha, o módulo fecha o socket.
 */
class GocSpp private constructor(private val sock: LocalSocket) : Closeable {
    val input: InputStream = sock.inputStream
    val output: OutputStream = sock.outputStream

    override fun close() {
        try { sock.shutdownInput() } catch (_: Exception) { }
        try { sock.close() } catch (_: Exception) { }
    }

    companion object {
        const val PATH = "/dev/socket/goc_spp"

        fun available() = java.io.File(PATH).exists()

        /** Endereço no formato do módulo: 12 dígitos hexadecimais, maiúsculos, sem ":". */
        fun moduleAddress(a: String) = a.replace(":", "").replace("-", "").trim().uppercase()

        /** Abre o canal e pede a conexão. Devolve null se o módulo não conectou em [timeoutMs]. */
        fun open(address: String, timeoutMs: Long = 15_000, alreadyConnected: Boolean = false, note: (String) -> Unit = {}): GocSpp? {
            val addr = moduleAddress(address)
            if (!Regex("^[0-9A-F]{12}$").matches(addr)) { note("Endereço inválido para o módulo: $address"); return null }
            val s = LocalSocket()
            try {
                s.connect(LocalSocketAddress(PATH, LocalSocketAddress.Namespace.FILESYSTEM))
            } catch (e: Exception) {
                note("Canal SPP do módulo indisponível: ${e.message}")
                try { s.close() } catch (_: Exception) { }
                return null
            }
            val link = GocSpp(s)
            try {
                link.output.write(addr.toByteArray()); link.output.flush()
                note("Módulo de fábrica: pedindo conexão SPP com $addr")
                // se o SPP já estava aberto, o módulo não manda aviso: o canal já pode ser usado
                if (alreadyConnected) { SystemClock.sleep(300); note("Módulo de fábrica: SPP já estava conectado"); return link }
                val end = SystemClock.uptimeMillis() + timeoutMs
                while (SystemClock.uptimeMillis() < end) {
                    if (link.input.available() > 0) {
                        val c = link.input.read()
                        if (c < 0) break
                        note("Módulo de fábrica: conexão aberta")
                        while (link.input.available() > 0) link.input.read()   // limpa o aviso de conexão
                        return link
                    }
                    SystemClock.sleep(50)
                }
                // sem aviso: confere perguntando a versão do adaptador
                link.output.write("ATI\r".toByteArray()); link.output.flush()
                val end2 = SystemClock.uptimeMillis() + 3000
                val sb = StringBuilder()
                while (SystemClock.uptimeMillis() < end2) {
                    while (link.input.available() > 0) sb.append(link.input.read().toChar())
                    if (sb.contains('>')) { note("Módulo de fábrica: adaptador respondeu (${sb.toString().trim().take(20)})"); return link }
                    SystemClock.sleep(50)
                }
                note("Módulo de fábrica não conectou (adaptador desligado, longe, ou senha recusada)")
            } catch (e: Exception) {
                note("Módulo de fábrica fechou a conexão: ${e.message ?: e.javaClass.simpleName}")
            }
            link.close()
            return null
        }
    }
}
