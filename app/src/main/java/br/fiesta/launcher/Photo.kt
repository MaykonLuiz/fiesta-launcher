package br.fiesta.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream

/**
 * Foto do carro guardada só na central (fora do app publicado).
 * Ao salvar, a imagem é refeita do zero: isso remove localização e outros dados escondidos da foto.
 */
object Photo {
    private fun file(ctx: Context) = File(ctx.filesDir, "carro.jpg")
    private var cache: Bitmap? = null
    private var cacheStamp = 0L

    fun exists(ctx: Context) = file(ctx).exists()
    fun stamp(ctx: Context) = file(ctx).let { if (it.exists()) it.lastModified() else 0L }
    fun signature(ctx: Context, p: Prefs) = "${stamp(ctx)}/${p.photoZoom}/${p.photoX}/${p.photoY}"

    fun load(ctx: Context): Bitmap? {
        val f = file(ctx)
        if (!f.exists()) return null
        if (cache != null && cacheStamp == f.lastModified()) return cache
        val o = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
        cache = BitmapFactory.decodeFile(f.path, o); cacheStamp = f.lastModified()
        return cache
    }

    fun remove(ctx: Context) { file(ctx).delete(); cache = null }

    /** Calcula a matriz para mostrar a foto preenchendo a área, com zoom e centro escolhidos. */
    fun matrix(bw: Int, bh: Int, vw: Int, vh: Int, zoom: Float, cx: Float, cy: Float): Matrix {
        val s = maxOf(vw.toFloat() / bw, vh.toFloat() / bh) * zoom.coerceIn(0.5f, 3f)
        val iw = bw * s; val ih = bh * s
        var tx = vw / 2f - cx * iw; var ty = vh / 2f - cy * ih
        // foto maior que a área: não deixa borda vazia; menor (afastada): fica centralizada
        tx = if (iw >= vw) tx.coerceIn(vw - iw, 0f) else (vw - iw) / 2f
        ty = if (ih >= vh) ty.coerceIn(vh - ih, 0f) else (vh - ih) / 2f
        return Matrix().apply { postScale(s, s); postTranslate(tx, ty) }
    }

    /** Aplica o enquadramento salvo numa ImageView (recalcula quando o tamanho muda). */
    fun frame(iv: android.widget.ImageView, bmp: Bitmap, p: Prefs) {
        iv.setImageBitmap(bmp)
        iv.scaleType = android.widget.ImageView.ScaleType.MATRIX
        val apply = { if (iv.width > 0) iv.imageMatrix = matrix(bmp.width, bmp.height, iv.width, iv.height, p.photoZoom, p.photoX, p.photoY) }
        iv.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> apply() }
        apply()
    }

    /** Recebe os bytes de uma imagem, confere que é imagem mesmo e salva em até 1600 px. */
    fun save(ctx: Context, bytes: ByteArray): Boolean {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 3200) sample *= 2
        var bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return false
        // respeita a rotação do celular
        val rot = try {
            when (ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } catch (_: Exception) { 0f }
        val scale = minOf(1f, 1600f / maxOf(bmp.width, bmp.height))
        if (rot != 0f || scale < 1f) {
            val m = Matrix().apply { postScale(scale, scale); postRotate(rot) }
            bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        }
        val tmp = File(ctx.filesDir, "carro.tmp")
        FileOutputStream(tmp).use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        tmp.renameTo(file(ctx))
        cache = null
        return true
    }
}
