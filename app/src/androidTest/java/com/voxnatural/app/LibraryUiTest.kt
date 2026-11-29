package com.voxnatural.app

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class LibraryUiTest {
 private val instrumentation=InstrumentationRegistry.getInstrumentation()
 private val context=instrumentation.targetContext

 @Test fun libraryPreservesImportOrderAndInsetsIncludeTaskbarAndIme() {
  val folder=File(context.filesDir,"library").apply { mkdirs() }
  val stamp=System.currentTimeMillis()
  val old=fixture(folder,"Primer libro de prueba",stamp+1000)
  val newer=fixture(folder,"Segundo libro de prueba",stamp+2000)
  val prefs=context.getSharedPreferences(PLAYBACK_PREFS,Context.MODE_PRIVATE)
  val before=prefs.getBoolean("notificationPrompted",false)
  val oldOrder=prefs.getInt("bookOrder",0)
  prefs.edit().putBoolean("notificationPrompted",true).putInt("bookOrder",0).commit()
  var launch:MainActivity?=null
  try {
   val activity=instrumentation.startActivitySync(Intent(context,MainActivity::class.java)
    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)) as MainActivity
   launch=activity
   instrumentation.waitForIdleSync()
   if(InstrumentationRegistry.getArguments().getString("screenshots")=="true") {
    instrumentation.uiAutomation.waitForIdle(600,4500)
    val screenshot=instrumentation.uiAutomation.takeScreenshot()
    File(context.filesDir,"qa-library.png").outputStream().use { out ->
     assertTrue(screenshot.compress(Bitmap.CompressFormat.PNG,100,out))
    }
    screenshot.recycle()
   }
   instrumentation.runOnMainSync {
    val content=activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as ViewGroup
    val views=flatten(content)
    val texts=views.filterIsInstance<TextView>().map { it.text.toString() }
    assertTrue(texts.contains("Mi biblioteca"))
    assertTrue(texts.indexOf("Segundo libro de prueba") in 0 until texts.indexOf("Primer libro de prueba"))
    val navigation=views.first { it.tag=="vox.navigation" }
    val actual=requireNotNull(ViewCompat.getRootWindowInsets(content))
    val reserved=WindowInsetsCompat.Type.navigationBars() or WindowInsetsCompat.Type.tappableElement() or
     WindowInsetsCompat.Type.mandatorySystemGestures()
    assertTrue(content.paddingBottom>=actual.getInsetsIgnoringVisibility(reserved).bottom)
    assertTrue(navigation.bottom<=content.height-content.paddingBottom)
    val bars=WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
    val ime=WindowInsetsCompat.Type.ime()
    val tappable=WindowInsetsCompat.Type.tappableElement()
    ViewCompat.dispatchApplyWindowInsets(content,WindowInsetsCompat.Builder()
     .setInsets(bars,Insets.of(7,21,9,64)).setVisible(bars,true)
     .setInsetsIgnoringVisibility(tappable,Insets.of(0,0,0,92)).build())
    assertEquals(92,content.paddingBottom)
    assertEquals(7,content.paddingLeft)
    ViewCompat.dispatchApplyWindowInsets(content,WindowInsetsCompat.Builder()
     .setInsets(bars,Insets.of(7,21,9,64)).setVisible(bars,true)
     .setInsets(ime,Insets.of(0,0,0,180)).setVisible(ime,true).build())
    assertEquals(180,content.paddingBottom)
    ViewCompat.requestApplyInsets(content)
   }
  } finally {
   launch?.let { instrumentation.runOnMainSync { it.finish() } }
   old.deleteRecursively()
   newer.deleteRecursively()
   prefs.edit().putBoolean("notificationPrompted",before).putInt("bookOrder",oldOrder).apply()
  }
 }

 private fun flatten(view:View):List<View> =
  listOf(view)+if(view is ViewGroup) (0 until view.childCount).flatMap { flatten(view.getChildAt(it)) } else emptyList()

 private fun fixture(parent:File,title:String,stamp:Long):File =
  File(parent,UUID.randomUUID().toString()).apply {
   mkdir()
   File(this,"name").apply { writeText("$title.txt");setLastModified(stamp) }
   File(this,"text").writeText("Contenido para verificar la biblioteca local.")
  }
}
