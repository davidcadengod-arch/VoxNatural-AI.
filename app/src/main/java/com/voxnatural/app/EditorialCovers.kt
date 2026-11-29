package com.voxnatural.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.view.View
import androidx.core.graphics.ColorUtils
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.roundToInt

internal data class CoverArtwork(val bitmap: Bitmap?, val tone: Int) {
 companion object {
  private val colors = intArrayOf(0xff31584a.toInt(), 0xff805143.toInt(), 0xff344767.toInt(),
   0xff725431.toInt(), 0xff5d3e56.toInt(), 0xff2b5557.toInt())
  fun tone(version: Int): Int = colors[Math.floorMod(version, colors.size)]
 }
}

internal class EditorialCoverStore : AutoCloseable {
 private data class Request(val file: File, val changed: Long, val bytes: Long, val size: Int)
 private val main = Handler(Looper.getMainLooper())
 private val worker = Executors.newSingleThreadExecutor()
 private val cache = object : LruCache<Request, CoverArtwork>(5 * 1024 * 1024) {
  override fun sizeOf(key: Request, value: CoverArtwork) = value.bitmap?.allocationByteCount ?: 128
 }
 private val pending = mutableMapOf<Request, MutableList<(CoverArtwork) -> Unit>>()
 private var closed = false

 fun load(book: LibraryBook, pixels: Int, apply: (CoverArtwork) -> Unit) {
  val file = File(book.folder, "custom-cover.jpg").takeIf(File::isFile)
   ?: File(book.folder, "cover.png").takeIf(File::isFile) ?: return
  val request = Request(file, file.lastModified(), file.length(), if (pixels <= 320) 320 else 680)
  cache.get(request)?.let { apply(it); return }
  pending[request]?.let { it.add(apply); return }
  if (closed) return
  pending[request] = mutableListOf(apply)
  val fallback = CoverArtwork.tone(book.id.hashCode())
  worker.execute {
   val artwork = runCatching { decode(request, fallback) }.getOrElse { CoverArtwork(null,fallback) }
   main.post {
    if (!closed) {
     cache.put(request, artwork)
     pending.remove(request)?.forEach { it(artwork) }
    }
   }
  }
 }

 private fun decode(key: Request, fallback: Int): CoverArtwork {
  val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
  BitmapFactory.decodeFile(key.file.path, bounds)
  val edge = maxOf(bounds.outWidth, bounds.outHeight)
  var sample = 1
  while (edge > key.size.toLong() * sample) sample *= 2
  val bitmap = BitmapFactory.decodeFile(key.file.path, BitmapFactory.Options().apply { inSampleSize = sample })
   ?: return CoverArtwork(null, fallback)
  var red = 0
  var green = 0
  var blue = 0
  var weight = 0
  val hsv = FloatArray(3)
  for (y in 1..7) for (x in 1..7) {
   val color = bitmap.getPixel(x * (bitmap.width - 1) / 8, y * (bitmap.height - 1) / 8)
   Color.colorToHSV(color, hsv)
   if (hsv[1] < .13f || hsv[2] < .2f || Color.alpha(color) < 200) continue
   val emphasis = (hsv[1] * 10).roundToInt().coerceAtLeast(1)
   red += Color.red(color) * emphasis
   green += Color.green(color) * emphasis
   blue += Color.blue(color) * emphasis
   weight += emphasis
  }
  return CoverArtwork(bitmap, if(weight == 0) fallback else Color.rgb(red/weight,green/weight,blue/weight))
 }

 override fun close() {
  closed = true
  pending.clear()
  cache.evictAll()
  worker.shutdownNow()
 }
}

internal class CoverOrnament(context: Context, private val style: Int) : View(context) {
 private val pen = Paint(Paint.ANTI_ALIAS_FLAG)
 override fun onDraw(canvas: Canvas) {
  val w = width.toFloat()
  val h = height.toFloat()
  val saved = canvas.save()
  canvas.scale(w / 100f,h / 142f)
  pen.style = Paint.Style.FILL
  pen.color = 0x22000000
  canvas.drawRect(0f,0f,6f,142f,pen)
  pen.style = Paint.Style.STROKE
  pen.color = 0x88efd398.toInt()
  pen.strokeWidth = .5f
  canvas.drawRoundRect(RectF(9f,6f,94f,136f),3f,3f,pen)
  canvas.drawLine(16f,32f,87f,32f,pen)
  canvas.drawLine(16f,112f,87f,112f,pen)
  pen.color = 0xbbe4c483.toInt()
  for (i in 0 until 5) {
   val shift = i * 2.1f
   when (Math.floorMod(style,4)) {
    0 -> canvas.drawArc(32f+shift,11f+shift,71f-shift,34f-shift,197f,146f,false,pen)
    1 -> canvas.drawOval(39f+shift,9f+shift,64f-shift,29f-shift,pen)
    2 -> canvas.drawLine(34f+shift*3.5f,26f,44f+shift*3.5f,13f,pen)
    else -> canvas.drawRoundRect(RectF(36f+shift,11f+shift,67f-shift,29f-shift),3f,3f,pen)
   }
  }
  canvas.restoreToCount(saved)
 }
}

internal fun editorialShade(tone: Int) =
 ColorUtils.blendARGB(tone, 0xff142820.toInt(), .68f)

internal class EmptyShelfArt(context: Context) : View(context) {
 private val pen=Paint(Paint.ANTI_ALIAS_FLAG)
 override fun onDraw(canvas:Canvas) {
  val saved=canvas.save()
  canvas.translate(width/2f,height/2f)
  val scale=minOf(width/230f,height/148f)
  canvas.scale(scale,scale)
  pen.color=0xffe5d8b9.toInt()
  canvas.drawOval(-91f,-65f,91f,68f,pen)
  pen.color=0xff8a6546.toInt()
  canvas.drawRoundRect(-94f,47f,92f,56f,4f,4f,pen)
  val colors=intArrayOf(0xff7d4b42.toInt(),0xff244d40.toInt(),0xff866732.toInt(),0xff51607e.toInt())
  val edges=floatArrayOf(-64f,-33f,-4f,27f)
  val tops=floatArrayOf(-35f,-56f,-26f,-45f)
  for(i in edges.indices) {
   val x=edges[i]
   val top=tops[i]
   if(i==3) {
    canvas.save()
    canvas.rotate(-13f,x+12f,49f)
   }
   pen.color=colors[i]
   canvas.drawRoundRect(x,top,x+24f,47f,4f,4f,pen)
   pen.color=0xffead3a8.toInt()
   canvas.drawRect(x,top+8f,x+24f,top+10f,pen)
   canvas.drawRect(x+7f,top+20f,x+17f,top+22f,pen)
   canvas.drawRect(x+7f,top+26f,x+16f,top+28f,pen)
   canvas.drawRect(x,36f,x+24f,38f,pen)
   if(i==3) canvas.restore()
  }
  pen.color=0xffad8654.toInt()
  canvas.drawCircle(74f,-42f,3f,pen)
  canvas.drawCircle(-78f,-30f,2f,pen)
  canvas.drawCircle(82f,-27f,2f,pen)
  canvas.restoreToCount(saved)
 }
}
