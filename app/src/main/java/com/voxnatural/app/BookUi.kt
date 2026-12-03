package com.voxnatural.app

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.Window
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

internal data class BookPalette(
 val background: Int, val surface: Int, val accent: Int, val ink: Int,
 val muted: Int, val border: Int, val success: Int, val onAccent: Int
) {
 companion object {
  fun forMode(dark: Boolean, ambience:String="contemporary"): BookPalette {
   fun color(hex: String) = Color.parseColor("#$hex")
   val base=if (dark) BookPalette(color("211A17"), color("302521"), color("E3A697"),
    color("F8F2E7"), color("D3BBAF"), color("56443C"), color("A8C9A0"), color("33201A"))
   else BookPalette(color("F8F2E7"), color("FFFBF4"), color("985347"),
    color("50372E"), color("73594C"), color("E8DBCC"), color("3E6546"), Color.WHITE)
   return when(ambience) {
    "contemporary" -> if(dark) BookPalette(color("142720"), color("20382E"), color("B9D5BE"),
     color("F7F2E8"), color("BDD0C1"), color("3F5849"), color("BADEBD"), color("183B32"))
     else BookPalette(color("F7F2E8"), color("FFFCF5"), color("183B32"),
      color("352720"), color("66564A"), color("E2D5C3"), color("31584A"), color("F7F2E8"))
    "oxford" -> if(dark) base.copy(background=color("231D22"),surface=color("34282F"),
     accent=color("E4ADB9"),muted=color("DBC0C8"),border=color("644653"),onAccent=color("341D28"))
     else base.copy(background=color("F4ECE9"),surface=color("FBF5F2"),accent=color("713D50"),
      ink=color("382833"),border=color("E0CCD0"),muted=color("6C4F5C"))
    "night" -> base.copy(background=color("201914"),surface=color("302520"),accent=color("D9B981"),
     muted=color("D3BBAF"),border=color("695239"),onAccent=color("382A24"))
    "parchment" -> if(dark) base.copy(background=color("2E2416"),surface=color("3D301E"),
     accent=color("DFBC81"),muted=color("D8C09D"),border=color("6A5340"))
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

internal fun Activity.applyBookInsets(root: View, dark: Boolean) = window.applyBookInsets(root,dark)

internal fun Window.applyBookInsets(root: View, dark: Boolean) {
 WindowCompat.setDecorFitsSystemWindows(this, false)
 if (android.os.Build.VERSION.SDK_INT < 35) {
  @Suppress("DEPRECATION")
  statusBarColor = Color.TRANSPARENT
  @Suppress("DEPRECATION")
  navigationBarColor = Color.TRANSPARENT
 }
 if (android.os.Build.VERSION.SDK_INT >= 29) isNavigationBarContrastEnforced = false
 WindowInsetsControllerCompat(this, root).apply {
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
