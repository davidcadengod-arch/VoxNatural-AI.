package com.voxnatural.app

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

internal data class BookPalette(
 val background: Int, val surface: Int, val accent: Int, val ink: Int,
 val muted: Int, val border: Int, val success: Int, val onAccent: Int
) {
 companion object {
  fun forMode(dark: Boolean, ambience:String="classic"): BookPalette {
   fun color(hex: String) = Color.parseColor("#$hex")
   val base=if (dark) BookPalette(color("211A17"), color("302521"), color("E3A697"),
    color("F8F2E7"), color("D3BBAF"), color("56443C"), color("A8C9A0"), color("33201A"))
   else BookPalette(color("F8F2E7"), color("FFFBF4"), color("985347"),
    color("50372E"), color("73594C"), color("E8DBCC"), color("3E6546"), Color.WHITE)
   return when(ambience) {
    "oxford" -> if(dark) base.copy(accent=color("B8CDB8"),border=color("59634E"))
     else base.copy(background=color("F5EFE3"),accent=color("29483D"),ink=color("382A24"),border=color("CEBE99"))
    "night" -> base.copy(background=color("201914"),surface=color("302520"),accent=color("D9B981"),
     muted=color("D3BBAF"),border=color("695239"),onAccent=color("382A24"))
    "parchment" -> if(dark) base.copy(accent=color("DFBC81"),border=color("6A5340"))
     else base.copy(background=color("EDE0C4"),surface=color("F9EFDB"),accent=color("895044"),
      ink=color("382A24"),border=color("CDB68A"))
    else -> base
   }
  }
 }
}

internal fun View.rounded(color: Int, radius: Float, stroke: Int? = null) = GradientDrawable().apply {
 setColor(color)
 cornerRadius = radius * resources.displayMetrics.density
 stroke?.let { setStroke(resources.displayMetrics.density.toInt().coerceAtLeast(1), it) }
}

internal fun Activity.applyBookInsets(root: View, dark: Boolean) {
 WindowCompat.setDecorFitsSystemWindows(window, false)
 if (android.os.Build.VERSION.SDK_INT < 35) {
  @Suppress("DEPRECATION")
  window.statusBarColor = Color.TRANSPARENT
  @Suppress("DEPRECATION")
  window.navigationBarColor = Color.TRANSPARENT
 }
 if (android.os.Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
 WindowInsetsControllerCompat(window, root).apply {
  isAppearanceLightStatusBars = !dark
  isAppearanceLightNavigationBars = !dark
 }
 val left = root.paddingLeft
 val right = root.paddingRight
 val top = root.paddingTop
 val bottom = root.paddingBottom
 val navigation = WindowInsetsCompat.Type.navigationBars() or
  WindowInsetsCompat.Type.mandatorySystemGestures() or WindowInsetsCompat.Type.tappableElement()
 val visibleAreas = WindowInsetsCompat.Type.systemBars() or navigation or
  WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime()
 ViewCompat.setOnApplyWindowInsetsListener(root) { view, windowInsets ->
  val visible = windowInsets.getInsets(visibleAreas)
  val reserved = windowInsets.getInsetsIgnoringVisibility(navigation)
  view.setPadding(left + maxOf(visible.left,reserved.left),top + maxOf(visible.top,reserved.top),
   right + maxOf(visible.right,reserved.right),bottom + maxOf(visible.bottom,reserved.bottom))
  windowInsets
 }
 ViewCompat.requestApplyInsets(root)
}
