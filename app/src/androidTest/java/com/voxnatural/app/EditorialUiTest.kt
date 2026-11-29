package com.voxnatural.app

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ScrollView
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class EditorialUiTest {
 private val instrumentation=InstrumentationRegistry.getInstrumentation()
 private val context=instrumentation.targetContext
 private val prefs=context.getSharedPreferences(PLAYBACK_PREFS,Context.MODE_PRIVATE)
 private val output=File(context.filesDir,"editorial-qa")
 private val created=mutableListOf<File>()
 private var opened:MainActivity?=null

 @Test fun capturesEditorialScreensAndVerifiesNavigation() {
  val mode=InstrumentationRegistry.getArguments().getString("editorialMode").orEmpty()
  assumeTrue(mode in setOf("portrait","landscape","compact"))
  val keys=listOf("grid","appearance","libraryAmbience","notificationPrompted","lastAudioPath","lastStreamVoice",
   "lastStreamCheckpoint","selectedBook","editorialShelves")
  val previous=prefs.all.filterKeys { it in keys }
  val oldJob=ConversionJobs.activeBook
  var audio:File?=null
  var conversion:File?=null
  output.mkdirs()
  try {
   prefs.edit().putString("appearance","light").remove("libraryAmbience")
    .putBoolean("notificationPrompted",true).remove("lastAudioPath").remove("lastStreamVoice")
    .remove("selectedBook").putBoolean("grid",true).commit()
   if(mode=="portrait") {
    launch()
    await { root -> text(root,"Tu biblioteca está vacía") }
    capture("01-empty")
    finish()
   }

   val stamp=System.currentTimeMillis()
   val list=fixtures(stamp)
   val featured=list.last()
   val chapterBook=list[list.size-2]
   conversion=chapterBook
   val shelf=EditorialShelves(prefs)
   val demoShelf=EditorialShelf("Lecturas de sobremesa",0,0)
   shelf.save(demoShelf,null,emptyList())
   shelf.save(EditorialShelf("Rutas y paisajes",2,1),null,emptyList())
   shelf.assign(requireNotNull(libraryBook(featured)),demoShelf.name)
   shelf.assign(requireNotNull(libraryBook(list[0])),"Rutas y paisajes")
   shelf.assign(requireNotNull(libraryBook(list[1])),demoShelf.name)

   if(mode=="portrait") {
    launch()
    await { root -> text(root,"Tu estantería") }
    capture("02-grid")
    click("Ordenar libros")
    captureDialog("14-order","Ordenar libros","Más recientes")
    tapCoverMenu("Opciones de Atlas de los jardines nocturnos")
    click("Vista de lista")
    await { root -> description(root,"Vista de cuadrícula") }
    scrollToText("Tu estantería")
    capture("03-list")
    top()
    click("Ver colecciones")
    await { root -> text(root,"Lecturas de sobremesa") && text(root,"2 libros") }
    capture("04-collections")
    click("Volver a Biblioteca")
    openBook("Atlas de los jardines nocturnos")
    await { root -> text(root,"Ficha del libro") }
    capture("05-book")
    recordDraft(list[0])
    click("Volver a Biblioteca")
    openBook("El mapa de las mareas — Borrador en español")
    await { root -> text(root,"Documento traducido") && text(root,"Leer original") }
    capture("10-preserved-library")
    click("Voces")
    await { root -> description(root,"Muestra de PocketTTS") }
    capture("11-voices")
    scrollToText("Supertonic")
    capture("12-voices-engines")
    click("Ajustes")
    await { root -> text(root,"Biblioteca Contemporánea") }
    capture("13-settings")
    finish()
   }

   audio=File(featured,"audio-300.wav").also { writeWave(it,90) }
   val resume=PlaybackService.positionKey(requireNotNull(audio))
   prefs.edit().putString("lastAudioPath",requireNotNull(audio).absolutePath).putInt(resume,18000)
    .putBoolean("grid",true).commit()
   recordConversion(chapterBook)
   launch()
   await { root -> text(root,"Continuar escuchando") }
   capture(if(mode=="portrait") "06-continue" else "$mode-library")
   click("Continuar escuchando")
   await { root -> description(root,"Pausar") && text(root,"Atlas de los jardines nocturnos") }
   capture(if(mode=="portrait") "07-player" else "$mode-player")
   if(mode=="portrait") {
    click("Temporizador")
    captureDialog("15-timer","Temporizador de apagado","15 minutos")
   }
   click("Minimizar reproductor")
   await { root -> description(root,"Pausar audiolibro") && text(root,"Tu estantería") }
   if(mode=="portrait") {
    capture("08-mini")
    openBook("Las horas del agua")
    scrollToText("Conversión")
    await { root -> text(root,"9/24 fragmentos",partial=true) }
    capture("09-conversion")
   }
   finish()
   context.stopService(Intent(context,PlaybackService::class.java))
   instrumentation.waitForIdleSync()

   if(mode=="portrait") {
    ConversionJobs.activeBook=null
    prefs.edit().remove("lastAudioPath").remove("selectedBook").commit()
    val variants=listOf("classic","oxford","night","parchment")
    for(theme in variants) {
     prefs.edit().putString("libraryAmbience",theme).commit()
     launch()
     await { root -> text(root,"Mi biblioteca") && text(root,"Atlas de los jardines nocturnos") }
     capture("theme-$theme")
     finish()
    }
    measureThumbnail(featured)
   }
  } finally {
   finish()
   context.stopService(Intent(context,PlaybackService::class.java))
   instrumentation.waitForIdleSync()
   ConversionJobs.activeBook=oldJob
   conversion?.let { context.getSharedPreferences("jobs",Context.MODE_PRIVATE).edit().remove("book:${it.name}").commit() }
   val edit=prefs.edit()
   keys.forEach(edit::remove)
   previous.forEach { (key,value) ->
    when(value) {
     is String -> edit.putString(key,value)
     is Boolean -> edit.putBoolean(key,value)
     is Int -> edit.putInt(key,value)
    }
   }
   audio?.let { edit.remove(PlaybackService.positionKey(it)) }
   created.forEach { folder ->
    edit.remove("collection:${folder.name}").remove("pages:${folder.name}")
   }
   edit.commit()
   created.forEach(File::deleteRecursively)
  }
 }

 private fun fixtures(stamp:Long):List<File> {
  val books=listOf(
   "El mapa de las mareas" to "Mara Vidal",
   "Conversaciones con el bosque" to "Inés Aranda",
   "Geografía de lo pequeño" to "Lucía Ríos",
   "Cuaderno de arquitectura doméstica" to "Nicolás Vela",
   "La latitud de los pájaros" to "Elena Paz",
   "Las horas del agua" to "Daniela Esquivel",
   "Atlas de los jardines nocturnos" to "Clara Mendoza"
  )
  return books.mapIndexed { index,(title,author) ->
   val folder=File(context.filesDir,"library/${UUID.randomUUID()}").apply { mkdirs() }.also(created::add)
   File(folder,"name").apply { writeText("$title.txt");setLastModified(stamp+index*2000L) }
   File(folder,"author").writeText(author)
   File(folder,"text").writeText("Capítulo I — El jardín\nLa noche llega al camino de los cedros. En el claro, las hojas guardan todavía el calor del día.\n")
   prefs.edit().putInt("pages:${folder.name}",72+index*8).apply()
   if(index==books.lastIndex) sampleArtwork(File(folder,"custom-cover.jpg"))
   folder
  }
 }
 private fun sampleArtwork(file:File) {
  val bmp=Bitmap.createBitmap(900,1280,Bitmap.Config.ARGB_8888)
  val canvas=Canvas(bmp)
  canvas.drawColor(0xff183b32.toInt())
  val pen=Paint(Paint.ANTI_ALIAS_FLAG).apply { color=0xffd2b57e.toInt();strokeWidth=3f;style=Paint.Style.STROKE }
  canvas.drawRoundRect(64f,68f,836f,1212f,18f,18f,pen)
  for(i in 0 until 9) {
   val y=340f+i*58
   canvas.drawOval(196f+i*12, y-140, 710f-i*12, y+260,pen)
  }
  pen.style=Paint.Style.FILL
  pen.color=0xfff5e4c5.toInt()
  pen.typeface=android.graphics.Typeface.SERIF
  pen.textAlign=Paint.Align.CENTER
  pen.textSize=58f
  canvas.drawText("Atlas de los",450f,230f,pen)
  canvas.drawText("jardines nocturnos",450f,305f,pen)
  pen.textSize=33f
  canvas.drawText("Clara Mendoza",450f,1100f,pen)
  file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG,91,it) }
  bmp.recycle()
 }
 private fun recordConversion(folder:File) {
  val target=neuralParts(folder,300).apply { mkdirs() }
  File(target,"progressive-count").writeText("24")
  File(target,"chapters.json").writeText("""{"0":"Capítulo I — El cauce","6":"Capítulo II — La orilla","12":"Capítulo III — El puente"}""")
  for(i in 0 until 9) {
   writeWave(File(target,"$i.wav"),1)
   File(target,"$i.done").writeText("ok")
  }
  ConversionJobs.activeBook=folder.name
  ConversionJobs(context).write(folder.name,BookConversion(300,ConversionStage.GENERATING,9,24,
   System.currentTimeMillis()-110_000,183,null))
 }
 private fun recordDraft(original:File) {
  val child=File(context.filesDir,"library/${UUID.randomUUID()}").apply { mkdirs() }.also(created::add)
  val signature="c".repeat(64)
  val folder=File(original,"translation/$signature").apply { mkdirs() }
  val source="The tide arrived at 12:00. Elena crossed the bridge with two lanterns."
  val translated="La marea llegó a las 00:00. Elena cruzó el puente con dos faroles."
  File(original,"text").writeText(source)
  File(original,"translation-child").writeText(child.name)
  File(child,"name").writeText("El mapa de las mareas — Borrador en español.txt")
  File(child,"author").writeText("Mara Vidal")
  File(child,"text").writeText(translated)
  File(child,"translation-parent").writeText(original.name)
  File(child,"translation-checkpoint").writeText(signature)
  File(folder,"0.txt").writeText(translated)
 }
 private fun measureThumbnail(folder:File) {
  val book=requireNotNull(libraryBook(folder))
  val image=File(folder,"custom-cover.jpg")
  val base=android.graphics.BitmapFactory.decodeFile(image.path)
  val full=base.allocationByteCount
  base.recycle()
  val coverStore=EditorialCoverStore()
  val decoded=CountDownLatch(1)
  var thumbnail=0
  var use=0L
  val start=SystemClock.elapsedRealtime()
  instrumentation.runOnMainSync {
   coverStore.load(book,240) { artwork ->
    thumbnail=requireNotNull(artwork.bitmap).allocationByteCount
    use=SystemClock.elapsedRealtime()-start
    decoded.countDown()
   }
  }
  assertTrue(decoded.await(7,TimeUnit.SECONDS))
  assertTrue(thumbnail in 1 until full)
  instrumentation.runOnMainSync {
   var cached=false
   coverStore.load(book,240) { cached=true }
   assertTrue(cached)
   coverStore.close()
  }
  File(output,"thumbnail-performance.txt").writeText("full_bytes=$full\nthumbnail_bytes=$thumbnail\ncold_ms=$use\ncache_hit=true\n")
 }

 private fun launch() {
  finish()
  opened=instrumentation.startActivitySync(Intent(context,MainActivity::class.java)
   .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)) as MainActivity
  instrumentation.waitForIdleSync()
 }
 private fun finish() {
  opened?.let { activity -> instrumentation.runOnMainSync { activity.finish() } }
  opened=null
  instrumentation.waitForIdleSync()
 }
 private fun captureDialog(name:String,title:String,expected:String) {
  val automation=instrumentation.uiAutomation
  val deadline=SystemClock.elapsedRealtime()+7000
  var found=false
  while(!found && SystemClock.elapsedRealtime()<deadline) {
   val active=automation.rootInActiveWindow
   found=active!=null && active.findAccessibilityNodeInfosByText(title).isNotEmpty() &&
    active.findAccessibilityNodeInfosByText(expected).isNotEmpty()
   if(!found) SystemClock.sleep(100)
  }
  capture(name)
  assertTrue("Expected dialog ${title} with option ${expected}",found)
  instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
  instrumentation.waitForIdleSync()
 }
 private fun capture(name:String) {
  instrumentation.waitForIdleSync()
  instrumentation.uiAutomation.waitForIdle(450,4000)
  val screen=instrumentation.uiAutomation.takeScreenshot()
  File(output,"$name.png").outputStream().use { assertTrue(screen.compress(Bitmap.CompressFormat.PNG,100,it)) }
  screen.recycle()
 }
 private fun top()=onMain { root -> views(root).filterIsInstance<ScrollView>().first().scrollTo(0,0) }
 private fun scrollToText(value:String) {
  onMain { root ->
   val target=views(root).filterIsInstance<TextView>().first { it.text.toString()==value && it.isShown }
   val scroller=views(root).filterIsInstance<ScrollView>().first()
   val end=IntArray(2)
   val start=IntArray(2)
   target.getLocationInWindow(end)
   scroller.getLocationInWindow(start)
   scroller.scrollTo(0,scroller.scrollY+end[1]-start[1]-18)
  }
 }
 private fun openBook(title:String) {
  await { root ->
   val node=views(root).filterIsInstance<TextView>().firstOrNull { it.text.toString()==title && it.isShown }
   var parent=node?.parent
   while(parent is View) {
    if(parent.isClickable) return@await parent.performClick()
    parent=parent.parent
   }
   false
  }
 }
 private fun click(title:String) {
  await { root ->
   views(root).firstOrNull { it.isShown && it.isClickable &&
    (it.contentDescription==title || it is Button && it.text.toString()==title) }?.performClick()==true
  }
 }
 private fun tapCoverMenu(accessibilityLabel:String) {
  val time=SystemClock.uptimeMillis()
  onMain { root ->
   val target=views(root).first { it.contentDescription==accessibilityLabel && it.isShown }
   val visible=android.graphics.Rect()
   assertTrue("Cover menu is outside the visible library",target.getGlobalVisibleRect(visible))
   val activity=requireNotNull(opened)
   for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)) {
    val touch=MotionEvent.obtain(time,SystemClock.uptimeMillis(),action,visible.exactCenterX(),visible.exactCenterY(),0)
    touch.source=android.view.InputDevice.SOURCE_TOUCHSCREEN
    try { assertTrue("App window did not handle cover menu touch",activity.dispatchTouchEvent(touch)) }
    finally { touch.recycle() }
   }
  }
  instrumentation.uiAutomation.waitForIdle(450,4000)
  capture("02-grid-menu")
  val current=instrumentation.uiAutomation.rootInActiveWindow
  val actions=current.findAccessibilityNodeInfosByText("Cambiar portada")
  assertTrue("Expected cover menu, got ${current.className}",actions.isNotEmpty())
  instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
 }
 private fun onMain(action:(View)->Unit) {
  instrumentation.runOnMainSync { action(requireNotNull(opened).findViewById(android.R.id.content)) }
 }
 private fun await(condition:(View)->Boolean) {
  val limit=SystemClock.elapsedRealtime()+7000
  var outcome=false
  while(!outcome && SystemClock.elapsedRealtime()<limit) {
   onMain { outcome=condition(it) }
   if(!outcome) SystemClock.sleep(90)
  }
  assertTrue("Expected editorial screen or control",outcome)
 }
 private fun description(root:View,value:String)=views(root).any { it.isShown && it.contentDescription==value }
 private fun text(root:View,value:String,partial:Boolean=false)=views(root).filterIsInstance<TextView>().any {
  it.isShown && if(partial) value in it.text.toString() else it.text.toString()==value
 }
 private fun views(view:View):List<View> =
  listOf(view)+if(view is ViewGroup) (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()

 private fun writeWave(file:File,seconds:Int) {
  val rate=16000
  val bytes=seconds*rate*2
  val header=ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
  header.put("RIFF".toByteArray()).putInt(36+bytes).put("WAVEfmt ".toByteArray())
  header.putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate*2).putShort(2).putShort(16)
  header.put("data".toByteArray()).putInt(bytes)
  file.outputStream().use { out ->
   out.write(header.array())
   val zero=ByteArray(16000)
   repeat(bytes/zero.size) { out.write(zero) }
  }
 }
}
