package com.voxnatural.app

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.View
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.PathParser

internal class EditorialTypography(context: Context) {
 val serif = Typeface.createFromAsset(context.assets, "fonts/SourceSerif4.ttf")
 private fun sansAt(context:Context,weight:Int):Typeface =
  Typeface.Builder(context.assets,"fonts/Manrope.ttf")
   .setFontVariationSettings("'wght' $weight").setWeight(weight).build()
 val sans = sansAt(context,450)
 val bold = sansAt(context,700)
}

internal enum class EditorialIcon(val outline: String) {
 BRAND("M2,5 Q7,3 12,7 Q17,3 22,5 V17 Q17,15 12,19 Q7,15 2,17 Z M12,7 V19 M6,10 V12 M9,9 V13 M15,9 V13 M18,10 V12"),
 LIBRARY("M3,20 H21 M5,4 H9 V20 H5 Z M11,7 H15 V20 H11 Z M16,5 L19,4 L23,18 L20,19 Z"),
 PLAYER("M12,3 A9,9 0 1,1 12,21 A9,9 0 1,1 12,3 M10,8 L16,12 L10,16 Z"),
 PLAY("M8,4 L20,12 L8,20 Z"),
 PAUSE("M8,5 V19 M16,5 V19"),
 HEADPHONES("M3,13 V11 A9,9 0 0,1 21,11 V13 M3,12 H7 V20 H5 Q3,20 3,18 Z M21,12 H17 V20 H19 Q21,20 21,18 Z"),
 SETTINGS("M4,6 H20 M4,12 H20 M4,18 H20 M8,4 V8 M16,10 V14 M10,16 V20"),
 PLUS("M12,4 V20 M4,12 H20"),
 SEARCH("M10,4 A6,6 0 1,0 10,16 A6,6 0 1,0 10,4 M15,15 L21,21"),
 GRID("M4,4 H10 V10 H4 Z M14,4 H20 V10 H14 Z M4,14 H10 V20 H4 Z M14,14 H20 V20 H14 Z"),
 LIST("M4,5 H20 M4,12 H20 M4,19 H20"),
 SORT("M8,4 V20 M4,16 L8,20 L12,16 M14,5 H21 M14,10 H19 M14,15 H17"),
 MORE("M5,12 H5.1 M12,12 H12.1 M19,12 H19.1"),
 BACK("M14,5 L7,12 L14,19"),
 DOWN("M5,9 L12,16 L19,9"),
 UP("M5,15 L12,8 L19,15"),
 NEXT("M9,5 L16,12 L9,19"),
 REWIND("M4,8 V3 M4,8 H9 M4,8 A8,8 0 1,1 4,16 M9,12 H11 V17 M15,12 H18 L15,14 H18 V17 H15"),
 FORWARD("M20,8 V3 M20,8 H15 M20,8 A8,8 0 1,0 20,16 M8,12 H11 L9,14 H11 V17 H8 M14,12 H17 V17 H14 Z"),
 BOOK("M3,4 Q8,3 12,6 Q16,3 21,4 V19 Q16,18 12,21 Q8,18 3,19 Z M12,6 V21"),
 SHELF("M4,4 H20 V17 H4 Z M2,20 H22 M7,17 V8 H11 V17 M14,8 L17,7 L19,16 L16,17"),
 HEART("M12,20 L4,12 C0,7 7,2 12,8 C17,2 24,7 20,12 Z"),
 TIMER("M12,6 A8,8 0 1,1 12,22 A8,8 0 1,1 12,6 M10,2 H14 M12,10 V14 L15,16"),
 MARK("M6,3 H18 V21 L12,16 L6,21 Z"),
 GLOBE("M12,3 A9,9 0 1,1 12,21 A9,9 0 1,1 12,3 M12,3 C6,6 6,18 12,21 C18,18 18,6 12,3 M3,12 H21"),
 WAVE("M3,10 V14 M7,7 V17 M12,3 V21 M17,7 V17 M21,10 V14"),
 CHECK("M4,12 L9,17 L20,6"),
 STOP("M6,6 H18 V18 H6 Z");

 fun drawable(color: Int, pixels: Int): Drawable = EditorialGlyph(this, color, pixels)
}

private class EditorialGlyph(icon: EditorialIcon, color: Int, private val pixels: Int) : Drawable() {
 private val path = PathParser.createPathFromPathData(icon.outline)
 private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
  this.color = color
  style = if (icon == EditorialIcon.PLAY) Paint.Style.FILL else Paint.Style.STROKE
  strokeWidth = if (icon == EditorialIcon.MORE) 3f else 1.65f
  strokeCap = Paint.Cap.ROUND
  strokeJoin = Paint.Join.ROUND
 }
 override fun getIntrinsicHeight() = pixels
 override fun getIntrinsicWidth() = pixels
 override fun draw(canvas: Canvas) {
  val save = canvas.save()
  canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
  canvas.scale(bounds.width() / 24f, bounds.height() / 24f)
  canvas.drawPath(path, paint)
  canvas.restoreToCount(save)
 }
 override fun setAlpha(alpha: Int) { paint.alpha = alpha }
 override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter }
 @Deprecated("Drawable opacity")
 override fun getOpacity() = PixelFormat.TRANSLUCENT
}

internal fun View.editorialRipple(color: Int, radius: Float, highlight: Int, stroke: Int? = null) =
 RippleDrawable(ColorStateList.valueOf(ColorUtils.setAlphaComponent(highlight, 38)),
  rounded(color, radius, stroke), rounded(android.graphics.Color.WHITE, radius))

internal fun View.editorialGradient(first: Int, second: Int, radius: Float) =
 GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(first, second)).apply {
  cornerRadius = radius * resources.displayMetrics.density
 }
