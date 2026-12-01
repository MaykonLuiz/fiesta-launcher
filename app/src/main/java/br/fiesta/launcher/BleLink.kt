package br.fiesta.launcher

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.content.Context
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Adaptador OBD2 por Bluetooth LE ("Bluetooth 4.0": Vgate iCar Pro, vLinker, OBDII BLE…).
 * Esses adaptadores não pedem pareamento nem senha; o app conecta direto (é o que o Car Scanner faz).
 * Por fora parece igual ao Bluetooth clássico: um fluxo de entrada e um de saída, para o Obd.kt usar do mesmo jeito.
 */
@SuppressLint("MissingPermission")
class BleLink private constructor(private val gatt: BluetoothGatt) : Closeable {
    private val rx = ArrayBlockingQueue<Byte>(8192)
    private var writeChar: BluetoothGattCharacteristic? = null
    @Volatile private var closed = false
    @Volatile private var writeDone: CountDownLatch? = null

    val input: InputStream = object : InputStream() {
        override fun available() = rx.size
        override fun read(): Int {
            while (!closed) { rx.poll(50, TimeUnit.MILLISECONDS)?.let { return it.toInt() and 0xFF } }
            return -1
        }
    }

    val output: OutputStream = object : OutputStream() {
        private val buf = java.io.ByteArrayOutputStream()
        override fun write(b: Int) { buf.write(b) }
        override fun flush() {
            val data = buf.toByteArray(); buf.reset()
            val ch = writeChar ?: throw IOException("sem canal de escrita")
            // BLE manda no máximo 20 bytes por vez
            var i = 0
            while (i < data.size) {
                if (closed) throw IOException("fechado")
                val part = data.copyOfRange(i, minOf(i + 20, data.size))
                val latch = CountDownLatch(1); writeDone = latch
                ch.value = part
                if (!gatt.writeCharacteristic(ch)) throw IOException("falha ao escrever")
                latch.await(1, TimeUnit.SECONDS)
                i += 20
            }
        }
    }

    override fun close() {
        closed = true
        try { gatt.disconnect() } catch (_: Exception) { }
        try { gatt.close() } catch (_: Exception) { }
    }

    companion object {
        private val CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        /** Pares conhecidos (serviço, recebe, envia) dos adaptadores mais comuns. */
        private val KNOWN = listOf(
            Triple("0000fff0", "0000fff1", "0000fff2"),   // a maioria dos ELM327 BLE
            Triple("0000ffe0", "0000ffe1", "0000ffe1"),   // HM-10 e clones
            Triple("000018f0", "00002af0", "00002af1"),   // vLinker / Vgate
            Triple("e7810a71", "bef8d6c9", "bef8d6c9"),   // OBDLink CX
        )

        /** Conecta e prepara o canal. Bloqueia até ~15 s. null se não deu. */
        fun open(ctx: Context, dev: BluetoothDevice): BleLink? {
            val ready = CountDownLatch(1)
            var link: BleLink? = null
            var ok = false
            val cb = object : BluetoothGattCallback() {
                override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
                    if (newState == BluetoothProfile.STATE_CONNECTED) g.discoverServices()
                    else if (newState == BluetoothProfile.STATE_DISCONNECTED) { link?.closed = true; ready.countDown() }
                }
                override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
                    val l = link ?: return ready.countDown()
                    val (notify, write) = pick(g) ?: return ready.countDown()
                    l.writeChar = write
                    write.writeType = if (write.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0)
                        BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT else BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                    g.setCharacteristicNotification(notify, true)
                    val d = notify.getDescriptor(CCCD)
                    if (d == null) { ok = true; ready.countDown(); return }
                    d.value = if (notify.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0)
                        BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE else BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                    if (!g.writeDescriptor(d)) { ok = true; ready.countDown() }
                }
                override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) { ok = true; ready.countDown() }
                override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
                    val l = link ?: return
                    c.value?.forEach { l.rx.offer(it) }
                }
                override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) { link?.writeDone?.countDown() }
            }
            val g = try { dev.connectGatt(ctx.applicationContext, false, cb, BluetoothDevice.TRANSPORT_LE) } catch (_: Exception) { null } ?: return null
            link = BleLink(g)
            if (!ready.await(15, TimeUnit.SECONDS) || !ok) { link.close(); return null }
            return link
        }

        /** Escolhe o canal: primeiro os conhecidos, senão qualquer serviço com um "recebe" e um "envia". */
        private fun pick(g: BluetoothGatt): Pair<BluetoothGattCharacteristic, BluetoothGattCharacteristic>? {
            fun short(u: UUID) = u.toString().substring(0, 8).lowercase()
            for ((s, n, w) in KNOWN) {
                val svc = g.services.firstOrNull { short(it.uuid) == s } ?: continue
                val nc = svc.characteristics.firstOrNull { short(it.uuid) == n }
                val wc = svc.characteristics.firstOrNull { short(it.uuid) == w }
                if (nc != null && wc != null) return nc to wc
            }
            val canNotify = BluetoothGattCharacteristic.PROPERTY_NOTIFY or BluetoothGattCharacteristic.PROPERTY_INDICATE
            val canWrite = BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE
            for (svc in g.services) {
                if (short(svc.uuid).startsWith("000018")) continue          // serviços padrão (aparelho, bateria…)
                val nc = svc.characteristics.firstOrNull { it.properties and canNotify != 0 } ?: continue
                val wc = svc.characteristics.firstOrNull { it.properties and canWrite != 0 } ?: continue
                return nc to wc
            }
            return null
        }
    }
}
