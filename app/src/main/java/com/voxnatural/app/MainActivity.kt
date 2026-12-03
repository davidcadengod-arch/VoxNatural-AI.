package com.voxnatural.app

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.view.inputmethod.InputMethodManager
import androidx.core.graphics.ColorUtils
import android.media.MediaMetadataRetriever
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.Window
import android.widget.*
import androidx.core.view.ViewCompat
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors

class MainActivity : Activity() {
 private enum class Page(val title: String, val icon: EditorialIcon? = null) {
  LIBRARY("Biblioteca", EditorialIcon.LIBRARY), PLAYER("Reproductor", EditorialIcon.HEADPHONES),
  VOICES("Voces", EditorialIcon.WAVE), SETTINGS("Ajustes", EditorialIcon.SETTINGS),
  BOOK("Libro"), COLLECTIONS("Colecciones"), QUEUE("Cola de conversión")
 }
 private enum class Filter(val label: String) {
  ALL("Todos"), DOCUMENTS("Documentos"), AUDIO("Audiolibros"), PENDING("Pendientes"), FAVORITES("Favoritos")
 }
 private val prefs by lazy { getSharedPreferences(PLAYBACK_PREFS,MODE_PRIVATE) }
 private val docs by lazy { File(filesDir, "library").apply { mkdirs() } }
 private val jobs by lazy { ConversionJobs(this) }
 private val queue by lazy { ConversionQueue(this) }
 private val refresh = Handler(Looper.getMainLooper())
 private val work = Executors.newSingleThreadExecutor()
 private lateinit var palette: BookPalette
 private val type by lazy { EditorialTypography(this) }
 private val covers by lazy { EditorialCoverStore() }
 private val viewportCovers=mutableSetOf<() -> Unit>()
 private var coverSweepPending=false
 private fun updateVisibleCovers() {
  if(coverSweepPending) return
  coverSweepPending=true
  refresh.post {
   coverSweepPending=false
   if(!isDestroyed) viewportCovers.forEach { it() }
  }
 }
 private val shelves by lazy { EditorialShelves(prefs) }
 private val tabs = mutableMapOf<Page, Pair<LinearLayout,TextView>>()
 private var activeReader:Dialog?=null
 private var appearance = "contemporary"
 private var darkTheme = false
 private lateinit var root: LinearLayout
 private lateinit var nav: LinearLayout
 private lateinit var scroll: ScrollView
 private lateinit var mini: LinearLayout
 private lateinit var miniTitle: TextView
 private lateinit var miniTime: TextView
 private lateinit var miniProgress: ProgressBar
 private lateinit var miniToggle: ImageButton
 private lateinit var miniCover: FrameLayout
 private var miniBook: File? = null
 private lateinit var library: LinearLayout
 private var playback: PlaybackService? = null
 private var bound = false
 private var page = Page.LIBRARY
 private var returnPage = Page.LIBRARY
 private var wide = false
 private var selected: File? = null
 private var exportFile: File? = null
 private var filter = Filter.ALL
 private var activeCollection:String?=null
 private var coverTarget:String?=null
 private var search = ""
 private var libraryScroll = 0
 private var voiceStatus: TextView? = null
 private var selectorStatus: TextView? = null
 private var playerBinding: PlayerBinding? = null
 private val durationCache = mutableMapOf<String, Pair<Long, Int>>()
 private val durationLoading = mutableSetOf<String>()
 private data class JobBinding(
  val stage: ConversionStage,
  val label: TextView,
  val progress: ProgressBar?,
  val compact:Boolean=false,
  val chapterBadge:TextView?=null,
  val chapterStarts:List<Int> = emptyList()
 )
 private val jobLabels = mutableMapOf<String, JobBinding>()
 private val jobPrefs by lazy { getSharedPreferences("jobs",MODE_PRIVATE) }
 private val observeJobs=SharedPreferences.OnSharedPreferenceChangeListener { _,key ->
  if(key!=null && key.startsWith("book:") && page in setOf(Page.LIBRARY,Page.BOOK,Page.QUEUE)) {
   val id=key.substringAfter(':')
   if(jobs.read(id)?.stage != jobLabels[id]?.stage) refreshContent()
   else updateJobLabels()
  }
 }
 private val queuePrefs by lazy { getSharedPreferences("conversion-queue",MODE_PRIVATE) }
 private val observeQueue=SharedPreferences.OnSharedPreferenceChangeListener { _,_ ->
  if(page==Page.QUEUE) refreshContent()
 }
 private val preview by lazy { VoicePreview(this, { playback?.playing != true && playback?.loading != true }, ::updatePreview) }
 private val connection = object : ServiceConnection {
  override fun onServiceConnected(name: ComponentName, binder: IBinder) {
   playback = (binder as PlaybackService.Connection).playback
   playback?.restore()
   if (page == Page.PLAYER) showPage(Page.PLAYER)
   updatePlayback()
  }
  override fun onServiceDisconnected(name: ComponentName) { playback = null; updatePlayback() }
 }
 private val ticker = object : Runnable {
  override fun run() {
   updatePlayback()
   if(page in setOf(Page.LIBRARY,Page.BOOK,Page.QUEUE)) updateJobLabels()
   refresh.postDelayed(this, 1000)
  }
 }

 override fun onCreate(savedInstanceState: Bundle?) {
  super.onCreate(savedInstanceState)
  PDFBoxResourceLoader.init(applicationContext)
  work.execute { retireTranslationAssets(filesDir) }
  val ambience=prefs.getString("libraryAmbience","contemporary") ?: "contemporary"
  appearance=ambience
  val dark = ambience=="night" || when (prefs.getString("appearance", if (prefs.contains("dark")) {
   if (prefs.getBoolean("dark", false)) "dark" else "light"
  } else "system")) {
   "dark" -> true
   "light" -> false
   else -> resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
  }
  setTheme(if (dark) android.R.style.Theme_Material_NoActionBar else android.R.style.Theme_Material_Light_NoActionBar)
  darkTheme=dark
  palette = BookPalette.forMode(dark,ambience)
  wide = resources.configuration.screenWidthDp >= 680 &&
   resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
  selected = (savedInstanceState?.getString("selectedId") ?: prefs.getString("selectedBook", null))
   ?.let { File(docs, it) }?.takeIf { File(it, "name").isFile }
  exportFile = savedInstanceState?.getString("exportPath")?.let(::File)
  page = savedInstanceState?.getString("page")?.let { saved -> Page.entries.find { it.name==saved } } ?: Page.LIBRARY
  returnPage = savedInstanceState?.getString("returnPage")?.let { saved -> Page.entries.find { it.name==saved } } ?: Page.LIBRARY
  libraryScroll = savedInstanceState?.getInt("libraryScroll") ?: 0
  search = savedInstanceState?.getString("search").orEmpty()
  activeCollection=savedInstanceState?.getString("collection")
  coverTarget=savedInstanceState?.getString("coverTarget")
  filter = savedInstanceState?.getString("filter")?.let(Filter::valueOf) ?: Filter.ALL

  val outer = row().apply { orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL; setBackgroundColor(paper()) }
  nav = if (wide) column() else row()
  nav.tag="vox.navigation"
  nav.setBackgroundColor(navColor())
  outer.isFocusableInTouchMode=true
  nav.setPadding(dp(if(wide) 8 else 5),dp(if(wide) 16 else 3),dp(if(wide) 8 else 5),dp(3))
  if (wide) {
   outer.addView(nav,LinearLayout.LayoutParams(dp(94),-1))
   nav.addView(glyph(EditorialIcon.BRAND,palette.accent,34),LinearLayout.LayoutParams(dp(58),dp(58)).apply {
    gravity=Gravity.CENTER_HORIZONTAL;bottomMargin=dp(18)
   })
  }
  val content=column()
  outer.addView(content,if(wide) LinearLayout.LayoutParams(0,-1,1f) else LinearLayout.LayoutParams(-1,0,1f))
  val gutter=if(resources.configuration.screenWidthDp>=620) 30 else 19
  root=column().apply { setPadding(dp(gutter),dp(16),dp(gutter),dp(24)) }
  scroll=ScrollView(this).apply {
   isFillViewport=true;addView(root);clipToPadding=false
   descendantFocusability=android.view.ViewGroup.FOCUS_BEFORE_DESCENDANTS
  }
  content.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
  createMini(content)
  if(!wide) outer.addView(nav,LinearLayout.LayoutParams(-1,-2))
  for(section in Page.entries.filter { it.icon!=null }) {
   val tab=column().apply {
    gravity=Gravity.CENTER
    minimumHeight=dp(if(wide) 65 else 57)
    isFocusable=true
    contentDescription=section.title
    setOnClickListener { if(section!=page) showPage(section) }
   }
   val caption=label(tab,section.title,if(wide) 10 else 11).apply {
    gravity=Gravity.CENTER;typeface=type.bold;importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
   }
   tabs[section]=tab to caption
   tab.addView(glyph(requireNotNull(section.icon),palette.accent,24),0,LinearLayout.LayoutParams(dp(28),dp(27)))
   nav.addView(tab,if(wide) LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(6) }
    else LinearLayout.LayoutParams(0,-2,1f).apply { marginEnd=dp(2) })
  }
  outer.viewTreeObserver.addOnScrollChangedListener(::updateVisibleCovers)
  outer.addOnLayoutChangeListener { _,_,_,_,_,_,_,_,_ -> updateVisibleCovers() }
  setContentView(outer)
  applyBookInsets(outer, dark)
  showPage(if (intent.getBooleanExtra("openPlayer", false)) Page.PLAYER else page)
  if (android.os.Build.VERSION.SDK_INT >= 33 &&
   checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED &&
   !prefs.getBoolean("notificationPrompted", false)) {
   prefs.edit().putBoolean("notificationPrompted", true).apply()
   requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 99)
  }
 }

 override fun onNewIntent(intent: Intent) {
  super.onNewIntent(intent)
  if (intent.getBooleanExtra("openPlayer", false)) showPage(Page.PLAYER)
 }
 override fun onSaveInstanceState(out: Bundle) {
  super.onSaveInstanceState(out)
  out.putString("exportPath", exportFile?.absolutePath)
  out.putString("selectedId", selected?.name)
  out.putString("page", page.name)
  out.putString("returnPage", returnPage.name)
  out.putInt("libraryScroll", if (page == Page.LIBRARY) scroll.scrollY else libraryScroll)
  out.putString("search", search)
  out.putString("filter", filter.name)
  out.putString("collection",activeCollection)
  out.putString("coverTarget",coverTarget)
 }
 override fun onStart() {
  super.onStart()
  jobPrefs.registerOnSharedPreferenceChangeListener(observeJobs)
  queuePrefs.registerOnSharedPreferenceChangeListener(observeQueue)
  bound = bindService(Intent(this, PlaybackService::class.java), connection, Context.BIND_AUTO_CREATE)
 }
 override fun onResume() { super.onResume(); if(page==Page.LIBRARY) render(); refresh.post(ticker) }
 override fun onPause() {
  preview.stop()
  playback?.save()
  refresh.removeCallbacks(ticker)
  super.onPause()
 }
 override fun onStop() {
  jobPrefs.unregisterOnSharedPreferenceChangeListener(observeJobs)
  queuePrefs.unregisterOnSharedPreferenceChangeListener(observeQueue)
  if (bound) unbindService(connection)
  bound = false
  playback = null
  super.onStop()
 }
 override fun onDestroy() {
  activeReader?.dismiss()
  activeReader=null
  covers.close()
  work.shutdown()
  super.onDestroy()
 }
 @Deprecated("Preserves navigation for Android versions below 33")
 override fun onBackPressed() {
  if (page == Page.PLAYER) showPage(returnPage)
  else if (page != Page.LIBRARY) showPage(Page.LIBRARY)
  else super.onBackPressed()
 }

 private fun queuePage() {
  val entries=queue.entries()
  section(root).also { header ->
   heading(header,"Cola de conversión","Los libros se procesan uno a la vez.")
   if(entries.any { !it.paused }) button(header,"Procesar cola") {
    preview.stop()
    startForegroundService(Intent(this,ConvertService::class.java).setAction(ConvertService.RUN_QUEUE))
   }
   if(entries.isEmpty()) label(header,"Al elegir una voz puedes agregar el libro a la cola.",14)
   actionButton(header,"Procesamiento nocturno",false,::configureNightConversion)

  }
  entries.forEachIndexed { index,entry ->
   val book=libraryBook(File(docs,entry.book))
   val active=ConversionJobs.activeBook==entry.book
   section(root).also { panel ->
    label(panel,book?.title ?: "Libro no disponible",22)
    val stage=jobs.read(entry.book)
    val state=if(active) stage?.stage?.label ?: "Iniciando" else if(entry.paused) stage?.stage
     ?.takeIf { it in setOf(ConversionStage.ERROR,ConversionStage.INTERRUPTED,ConversionStage.PAUSED) }
     ?.label ?: "En pausa" else "Pendiente"
    label(panel,"$state · ${narrator(entry.voice)?.label.orEmpty()}",14)
    if(active && stage!=null) {
     val progress=progress(panel)
     val status=label(panel,"",14)
     jobLabels[entry.book]=JobBinding(stage.stage,status,progress)
     updateJobLabels()
    }
    val scroller=HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled=false }
    val actions=row().also(scroller::addView)
    panel.addView(scroller)
    if(active) actionButton(actions,"Pausar") {
     startService(Intent(this,ConvertService::class.java).setAction(ConvertService.PAUSE).putExtra("id",entry.book))
    } else {
     actionButton(actions,if(entry.paused) "Reanudar" else "Pausar") { queue.setPaused(entry.book,!entry.paused) }
     if(index>0) iconButton(actions,EditorialIcon.UP,"Subir prioridad de ${book?.title.orEmpty()}") {
      queue.move(entry.book,-1)
     }
     if(index<entries.lastIndex) iconButton(actions,EditorialIcon.DOWN,"Bajar prioridad de ${book?.title.orEmpty()}") {
      queue.move(entry.book,1)
     }
     actionButton(actions,"Retirar") {
      editorialBuilder().setTitle("¿Retirar de la cola?")
       .setMessage("Los audios y fragmentos guardados se conservan.")
       .setPositiveButton("Retirar") { _,_ -> if(ConversionJobs.activeBook!=entry.book) queue.remove(entry.book) }
       .setNegativeButton("Cancelar",null).show()
     }
    }
   }
  }
 }

 private fun configureNightConversion() {
  val policy=NightConversion.read(this)
  val panel=column().apply { setPadding(dp(16),dp(8),dp(16),dp(12)) }
  label(panel,"El modo nocturno respeta la carga, la temperatura y los límites de Android. Si el sistema cierra el servicio, la cola queda disponible al volver.",14)
  fun hour(label:String,value:Int):NumberPicker {
   val line=row().also(panel::addView)
   label(line,label,16)
   return NumberPicker(android.view.ContextThemeWrapper(this,editorialTheme())).apply {
    minValue=0;maxValue=23;this.value=value
    if(android.os.Build.VERSION.SDK_INT>=29) setTextColor(ink())
    displayedValues=Array(24) { String.format(Locale.ROOT,"%02d:00",it) }
    line.addView(this,LinearLayout.LayoutParams(-2,dp(100)))
   }
  }
  val start=hour("Desde",policy.startHour)
  val end=hour("Hasta",policy.endHour)
  val charging=CheckBox(this).apply {
   text="Solo mientras carga";isChecked=policy.chargeOnly;minHeight=dp(48);setTextColor(ink())
   buttonTintList=ColorStateList.valueOf(palette.accent)
  }
  panel.addView(charging)
  label(panel,"Si desconectas la carga, el modo sin requisito de carga se detiene al bajar del 25 %.",13)
  val builder=editorialBuilder().setTitle("Procesamiento nocturno").setView(dialogScroll(panel))
   .setPositiveButton("Activar",null).setNegativeButton("Cerrar",null)
  if(ConvertService.nightArmed) builder.setNeutralButton("Desactivar") { _,_ ->
   startService(Intent(this,ConvertService::class.java).setAction(ConvertService.STOP_NIGHT))
  }
  val dialog=builder.create()
  dialog.setOnShowListener {
   styleEditorialDialog(dialog)
   dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
    if(start.value==end.value) { toast("Elige horas distintas");return@setOnClickListener }
    if(queue.entries().none { !it.paused }) { toast("Añade un libro pendiente a la cola");return@setOnClickListener }
    NightConversion(start.value,end.value,charging.isChecked).save(this)
    preview.stop()
    startForegroundService(Intent(this,ConvertService::class.java).setAction(ConvertService.RUN_NIGHT))
    dialog.dismiss()
    toast("Procesamiento nocturno activado")
   }
  }
  dialog.show()
 }

 private fun showPage(target: Page) {
  if (page == Page.LIBRARY && target != Page.LIBRARY) libraryScroll = scroll.scrollY
  if (target == Page.PLAYER && page != Page.PLAYER) returnPage = page
  if (page == Page.VOICES && target != Page.VOICES) preview.stop()
  page = target
  playerBinding = null
  voiceStatus = null
  jobLabels.clear()
  root.removeAllViews()
  val tabPage=if(page in setOf(Page.BOOK,Page.COLLECTIONS,Page.QUEUE)) Page.LIBRARY else page
  tabs.forEach { (item,pair) ->
   val (tab,caption)=pair
   val active=item==tabPage
   val tint=if(active) palette.accent else palette.muted
   tab.isSelected=active
   caption.setTextColor(tint)
   (tab.getChildAt(0) as ImageView).setImageDrawable(requireNotNull(item.icon).drawable(tint,dp(23)))
   tab.background=tab.editorialRipple(if(active) ColorUtils.blendARGB(navColor(),palette.accent,.12f)
    else Color.TRANSPARENT,16f,palette.accent)
  }
  when (page) {
   Page.LIBRARY -> libraryPage()
   Page.PLAYER -> playerPage()
   Page.VOICES -> voicesPage()
   Page.SETTINGS -> settingsPage()
   Page.BOOK -> bookPage()
   Page.COLLECTIONS -> collectionsPage()
   Page.QUEUE -> queuePage()
  }
  val targetScroll = if (page == Page.LIBRARY) libraryScroll else 0
  scroll.post { if (page == target) scroll.scrollTo(0,targetScroll) }
  if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
   root.animate().cancel()
   root.alpha=.90f
   root.translationY=dp(5).toFloat()
   root.animate().alpha(1f).translationY(0f).setDuration(185).start()
  }
  updatePlayback()
 }

 private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()
 private fun refreshContent() {
  if(page==Page.LIBRARY) render() else if(page in setOf(Page.BOOK,Page.COLLECTIONS,Page.SETTINGS,Page.QUEUE)) {
   val offset=scroll.scrollY
   showPage(page)
   scroll.post { scroll.scrollTo(0,offset) }
  }
 }
 private fun navColor()=ColorUtils.blendARGB(sand(),palette.accent,if(darkTheme) .08f else .045f)
 private fun ink() = palette.ink
 private fun paper() = palette.background
 private fun sand() = palette.surface
 private fun row() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; orientation = LinearLayout.HORIZONTAL }
 private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
 private fun section(parent: LinearLayout): LinearLayout = column().apply {
  background = rounded(sand(), 24f, palette.border)
  setPadding(dp(19),dp(16),dp(19),dp(16))
  parent.addView(this, LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(14) })
 }
 private fun heading(parent:LinearLayout,text:String,subtitle:String?=null) {
  label(parent,text,if(resources.configuration.screenWidthDp>=600) 40 else 34).apply {
   ViewCompat.setAccessibilityHeading(this,true)
  }
  subtitle?.let { label(parent,it,14) }
 }
 private fun label(parent:LinearLayout,text:String,size:Int)=TextView(this).apply {
  this.text=text
  textSize=size.toFloat()
  setTextColor(if(size<16) palette.muted else ink())
  typeface=if(size>=21) type.serif else type.sans
  includeFontPadding=false
  setPadding(0,dp(if(size>=23) 3 else 2),0,dp(if(size>=23) 6 else 3))
  parent.addView(this)
 }
 private fun glyph(icon:EditorialIcon,color:Int,size:Int)=ImageView(this).apply {
  setImageDrawable(icon.drawable(color,dp(size)))
  scaleType=ImageView.ScaleType.CENTER_INSIDE
  importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
 }
 private fun iconButton(parent:LinearLayout,icon:EditorialIcon,description:String,filled:Boolean=false,
                        size:Int=48,action:()->Unit)=ImageButton(this).apply {
  contentDescription=description
  scaleType=ImageView.ScaleType.CENTER_INSIDE
  setImageDrawable(icon.drawable(if(filled) palette.onAccent else palette.accent,dp(if(size>=62) 30 else 23)))
  background=editorialRipple(if(filled) palette.accent else Color.TRANSPARENT,90f,palette.accent)
  setPadding(0,0,0,0)
  setOnClickListener { action() }
  parent.addView(this,LinearLayout.LayoutParams(dp(size),dp(size)))
 }
 private fun button(parent:LinearLayout,text:String,action:()->Unit):Button =
  actionButton(parent,text,true,action)
 private fun actionButton(parent:LinearLayout,text:String,filled:Boolean=false,action:()->Unit):Button =
  Button(this).apply {
   this.text=text
   isAllCaps=false
   textSize=13f
   typeface=type.bold
   minHeight=dp(48)
   minimumHeight=dp(48)
   minWidth=dp(48)
   minimumWidth=dp(48)
   stateListAnimator=null
   setPadding(dp(15),dp(6),dp(15),dp(6))
   backgroundTintList=null
   background=editorialRipple(if(filled) palette.accent else navColor(),30f,palette.accent)
   setTextColor(if(filled) palette.onAccent else palette.accent)
   setOnClickListener { action() }
   val horizontal=parent.orientation==LinearLayout.HORIZONTAL
   parent.addView(this,LinearLayout.LayoutParams(-2,-2).apply {
    if(horizontal) marginEnd=dp(6) else topMargin=dp(4)
   })
  }
 private fun pill(parent:LinearLayout,text:String,tint:Int=palette.accent)=label(parent,text,11).apply {
  typeface=type.bold
  setTextColor(tint)
  background=rounded(ColorUtils.blendARGB(sand(),tint,.09f),30f)
  setPadding(dp(10),dp(5),dp(10),dp(5))
  layoutParams=LinearLayout.LayoutParams(-2,-2).apply { bottomMargin=dp(4) }
  maxLines=1
  ellipsize=TextUtils.TruncateAt.END
 }
 private fun headingLine(parent:LinearLayout,title:String):LinearLayout=row().also { line ->
  parent.addView(line,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(12);bottomMargin=dp(8) })
  label(line,title,26).apply {
   layoutParams=LinearLayout.LayoutParams(0,-2,1f)
   ViewCompat.setAccessibilityHeading(this,true)
  }
 }
 private fun progress(parent: LinearLayout, max: Int = 100) = ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply {
  this.max=max
  progressTintList=ColorStateList.valueOf(palette.accent)
  progressBackgroundTintList=ColorStateList.valueOf(palette.border)
  parent.addView(this,LinearLayout.LayoutParams(-1,dp(7)))
 }
 private fun toast(text: String) { Toast.makeText(this,text,Toast.LENGTH_LONG).show() }
 private fun titleOf(folder: File) = libraryBook(folder)?.title ?: "Documento"
 private fun authorOf(folder: File) = libraryBook(folder)?.author ?: "Autor desconocido"
 private fun selectBook(folder: File) {
  selected = folder
  prefs.edit().putString("selectedBook",folder.name).apply()
 }

 private val ivory get() = 0xfff7f2e8.toInt()
 private val warmGold get() = 0xffedd6a3.toInt()

 private fun cover(book: LibraryBook,width: Int,height: Int,shade: ((Int)->Unit)? = null):View {
  val seed=book.id.hashCode()
  val tone=CoverArtwork.tone(seed)
  shade?.invoke(tone)
  return FrameLayout(this).apply {
   background=editorialGradient(tone,editorialShade(tone),if(width<=54) 5f else 9f)
   clipToOutline=true
   elevation=dp(if(width<=54) 1 else 5).toFloat()
   importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
   layoutParams=LinearLayout.LayoutParams(dp(width),dp(height))
   addView(CoverOrnament(this@MainActivity,seed),FrameLayout.LayoutParams(-1,-1))
   if(width>=64) {
    val copy=column().apply { gravity=Gravity.CENTER }
    addView(copy,FrameLayout.LayoutParams(-1,-1).apply {
     leftMargin=dp(width/7);rightMargin=dp(width/9)
     topMargin=dp(height*23/100);bottomMargin=dp(height*18/100)
    })
    label(copy,book.title,when { width<82 -> 10; width<120 -> 13; width<175 -> 17; else -> 23 }).apply {
     typeface=type.serif; gravity=Gravity.CENTER;maxLines=4;ellipsize=TextUtils.TruncateAt.END
     textLocale=Locale("es")
     breakStrategy=android.text.Layout.BREAK_STRATEGY_HIGH_QUALITY
     hyphenationFrequency=android.text.Layout.HYPHENATION_FREQUENCY_NORMAL
     setTextColor(ivory);setPadding(0,0,0,0)
    }
    if(width>=105 && book.author!="Autor desconocido") label(copy,book.author,if(width<175) 8 else 10).apply {
     gravity=Gravity.CENTER;maxLines=1;ellipsize=TextUtils.TruncateAt.END
     setTextColor(warmGold);setPadding(0,dp(5),0,0)
    }
   } else {
    addView(glyph(EditorialIcon.BOOK,warmGold,if(width<50) 15 else 19),
     FrameLayout.LayoutParams(-1,-1,Gravity.CENTER))
   }
   val picture=ImageView(context).apply {
    scaleType=ImageView.ScaleType.CENTER_CROP
    visibility=View.GONE
   }
   addView(picture,FrameLayout.LayoutParams(-1,-1))
   val visibleRect=android.graphics.Rect()
   var requested=false
   var revision=0
   fun release() {
    revision++
    requested=false
    picture.setImageDrawable(null)
    picture.visibility=View.GONE
   }
   val update={
    val visible=isAttachedToWindow && isShown && getGlobalVisibleRect(visibleRect)
    if(visible && !requested) {
     requested=true
     val ticket=++revision
     covers.load(book,dp(maxOf(width,height))) { art ->
      if(ticket==revision && art.bitmap!=null) {
       picture.setImageBitmap(art.bitmap)
       picture.visibility=View.VISIBLE
       shade?.invoke(art.tone)
      }
     }
    } else if(!visible && requested) release()
   }
   addOnAttachStateChangeListener(object:View.OnAttachStateChangeListener {
    override fun onViewAttachedToWindow(view:View) {
     viewportCovers.add(update);updateVisibleCovers()
    }
    override fun onViewDetachedFromWindow(view:View) {
     viewportCovers.remove(update);release()
    }
   })
  }
 }
 private fun libraryPage() {
  val masthead=row().also(root::addView)
  masthead.addView(glyph(EditorialIcon.BRAND,palette.accent,27),LinearLayout.LayoutParams(dp(45),dp(45)))
  label(masthead,"VoxNatural AI",18).apply {
   typeface=type.bold;layoutParams=LinearLayout.LayoutParams(0,-2,1f)
  }
  iconButton(masthead,EditorialIcon.SEARCH,"Buscar en la biblioteca") {}
  val focusSearch=masthead.getChildAt(masthead.childCount-1)
  iconButton(masthead,EditorialIcon.SETTINGS,"Abrir ajustes") { showPage(Page.SETTINGS) }
  val intro=headingLine(root,"Mi biblioteca")
  (intro.getChildAt(0) as TextView).textSize=if(resources.configuration.screenWidthDp>=620) 42f else 33f
  val upload=button(intro,"Subir libro",::pickDocument)
  upload.setCompoundDrawablesRelativeWithIntrinsicBounds(EditorialIcon.PLUS.drawable(palette.onAccent,dp(18)),null,null,null)
  upload.compoundDrawablePadding=dp(5)
  upload.layoutParams=(upload.layoutParams as LinearLayout.LayoutParams).apply { marginStart=dp(7) }
  label(root,"Historias para leer y escuchar a tu ritmo.",14)
  val query=EditText(this).apply {
   hint="Buscar por título o autor"
   textSize=14f;typeface=type.sans
   setSingleLine()
   setTextColor(ink());setHintTextColor(palette.muted)
   background=rounded(sand(),22f,palette.border)
   setCompoundDrawablesRelativeWithIntrinsicBounds(EditorialIcon.SEARCH.drawable(palette.muted,dp(18)),null,null,null)
   compoundDrawablePadding=dp(8)
   setPadding(dp(15),dp(8),dp(15),dp(8))
   minHeight=dp(48);setText(search)
  }
  root.addView(query,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(16);bottomMargin=dp(10) })
  focusSearch.setOnClickListener {
   query.requestFocus()
   getSystemService(InputMethodManager::class.java).showSoftInput(query,InputMethodManager.SHOW_IMPLICIT)
  }
  query.addTextChangedListener(object : TextWatcher {
   override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int) {}
   override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int) { search=s.toString();render() }
   override fun afterTextChanged(s:Editable?) {}
  })
  val filters=row()
  val chips=HorizontalScrollView(this).apply {
   isHorizontalScrollBarEnabled=false
   addView(filters)
  }
  root.addView(chips,LinearLayout.LayoutParams(-1,-2))
  val controls=mutableMapOf<Filter, Button>()
  for(item in Filter.entries) {
   controls[item]=actionButton(filters,item.label,filter==item) {
    filter=item
    controls.forEach { (key,chip) ->
     chip.setTextColor(if(key==item) palette.onAccent else palette.accent)
     chip.background=chip.editorialRipple(if(key==item) palette.accent else navColor(),30f,palette.accent)
     chip.isSelected=key==item
    }
    render()
   }.apply { isSelected=filter==item }
  }
  library=column().apply { setPadding(0,dp(16),0,0) }
  root.addView(library,LinearLayout.LayoutParams(-1,-2))
  render()
 }
 private fun pickDocument() {
  startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
   type="*/*";addCategory(Intent.CATEGORY_OPENABLE)
   putExtra(Intent.EXTRA_MIME_TYPES,arrayOf("application/pdf",
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document","application/epub+zip","text/plain"))
  },10)
 }
 private fun favorite(book: LibraryBook)=prefs.getBoolean("favorite:${book.id}",false)

 private fun gridEnabled()=prefs.getBoolean("grid",resources.configuration.screenWidthDp>=600)
 private fun render() {
  if(page!=Page.LIBRARY || !::library.isInitialized) return
  jobLabels.clear()
  library.removeAllViews()
  val all=booksIn(docs)
  val books=all.filter { book ->
   val query=search.trim()
   val matches=query.isEmpty() || book.title.contains(query,true) ||
    book.author.contains(query,true) || book.filename.contains(query,true)
   val category=when(filter) {
    Filter.ALL -> true
    Filter.DOCUMENTS -> book.format in setOf("PDF","DOCX","TXT","EPUB")
    Filter.AUDIO -> book.recordings.isNotEmpty()
    Filter.PENDING -> book.recordings.isEmpty() || jobs.read(book.id)?.stage in
     setOf(ConversionStage.ERROR,ConversionStage.INTERRUPTED,ConversionStage.PAUSED)
    Filter.FAVORITES -> favorite(book)
   }
   matches && category && (activeCollection==null || collectionOf(book)==activeCollection)
  }.let { list -> when(prefs.getInt("bookOrder",0)) {
   1 -> list.sortedBy { it.title.lowercase(Locale.ROOT) }
   2 -> list.sortedBy { it.author.lowercase(Locale.ROOT) }
   else -> list
  } }
  if(all.isEmpty()) {
   emptyLibrary()
   return
  }
  val available=resources.configuration.screenWidthDp-(if(wide) 94 else 0)-
   (if(resources.configuration.screenWidthDp>=620) 60 else 38)
  val browse=search.isBlank() && filter==Filter.ALL && activeCollection==null
  val side=wide && available>=860 && browse
  val sideWidth=if(side) (available*27/100).coerceIn(232,310) else 0
  val shelf=if(side) {
   val columns=row().apply { gravity=Gravity.TOP }
   library.addView(columns,LinearLayout.LayoutParams(-1,-2))
   val central=column()
   columns.addView(central,LinearLayout.LayoutParams(0,-2,1f).apply { marginEnd=dp(20) })
   val rail=column()
   columns.addView(rail,LinearLayout.LayoutParams(dp(sideWidth),-2))
   resumeFeature(all,rail,true)
   shelfStrip(all,rail,true)
   central
  } else {
   if(browse) {
    resumeFeature(all,library)
    shelfStrip(all,library)
   }
   library
  }
  val tools=headingLine(shelf,activeCollection ?: if(filter==Filter.ALL) "Tu estantería" else filter.label)
  if(activeCollection!=null) iconButton(tools,EditorialIcon.BACK,"Ver todos los libros") {
   activeCollection=null;render()
  }
  iconButton(tools,if(gridEnabled()) EditorialIcon.LIST else EditorialIcon.GRID,
   if(gridEnabled()) "Vista de lista" else "Vista de cuadrícula") {
   prefs.edit().putBoolean("grid",!gridEnabled()).apply();render()
  }
  iconButton(tools,EditorialIcon.SORT,"Ordenar libros",action=::sortBooks)
  if(books.isEmpty()) {
   section(shelf).also { heading(it,"Sin coincidencias","Prueba otro título o filtro.") }
   return
  }
  val galleryWidth=available-sideWidth-(if(side) 20 else 0)
  val columns=if(gridEnabled()) (galleryWidth/174).coerceIn(2,6) else if(galleryWidth>=980) 2 else 1
  val tileSize=((galleryWidth-16*(columns-1))/columns-24).coerceIn(86,182)
  for(group in books.chunked(columns)) {
   val tiles=row().apply { gravity=Gravity.TOP }
   shelf.addView(tiles,LinearLayout.LayoutParams(-1,-2))
   for((index,book) in group.withIndex()) {
    val slot=column()
    tiles.addView(slot,LinearLayout.LayoutParams(0,-2,1f).apply { if(index!=columns-1) marginEnd=dp(12) })
    bookCard(slot,book,gridEnabled(),tileSize)
   }
   repeat(columns-group.size) { tiles.addView(View(this),LinearLayout.LayoutParams(0,1,1f)) }
  }
  updateJobLabels()
 }
 private fun sortBooks() {
  val options=arrayOf("Más recientes","Título","Autor")
  val current=prefs.getInt("bookOrder",0).coerceIn(0,options.lastIndex)
  editorialChoices("Ordenar libros",options.toList(),current) { index ->
   prefs.edit().putInt("bookOrder",index).apply()
   render()
  }
 }
 private fun emptyLibrary() {
  val feature=section(library).apply {
   gravity=Gravity.CENTER_HORIZONTAL
   setPadding(dp(16),dp(14),dp(16),dp(23))
   background=editorialGradient(navColor(),sand(),28f)
  }
  feature.addView(EmptyShelfArt(this),LinearLayout.LayoutParams(dp(218),dp(146)))
  label(feature,"Tu biblioteca está vacía",29).gravity=Gravity.CENTER
  label(feature,"Sube un PDF, DOCX, TXT o EPUB para leerlo o escucharlo.",14).gravity=Gravity.CENTER
  button(feature,"Subir mi primer libro",::pickDocument)
 }
 private fun resumeFeature(books:List<LibraryBook>,parent:LinearLayout,narrow:Boolean=false) {
  val last=prefs.getString("lastAudioPath",null)
  val candidate=books.asSequence().flatMap { book -> book.recordings.asSequence().map { book to preferredFile(it) } }
   .filter { (_,audio) -> playbackPosition(audio)>0 }
   .maxByOrNull { (_,audio) -> if(audio.absolutePath==last) Int.MAX_VALUE else playbackPosition(audio) } ?: return
  val (book,file)=candidate
  val at=playbackPosition(file)
  val duration=durationFor(file)
  val feature=(if(narrow) column().apply { gravity=Gravity.CENTER_HORIZONTAL } else row()).apply {
   setPadding(dp(15),dp(17),dp(12),dp(15))
   elevation=dp(2).toFloat()
  }
  parent.addView(feature,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(14) })
  val coverSize=if(narrow) 111 else if(resources.configuration.screenWidthDp>=550) 102 else 72
  feature.addView(cover(book,coverSize,(coverSize*1.42).toInt()) { color ->
   feature.background=feature.editorialGradient(editorialShade(color),0xff12271f.toInt(),26f)
  }.apply {
   if(narrow) layoutParams=(layoutParams as LinearLayout.LayoutParams).apply { bottomMargin=dp(13) }
  })
  val controls=if(narrow) row().also { feature.addView(it,LinearLayout.LayoutParams(-1,-2)) } else feature
  val text=column().apply { gravity=Gravity.CENTER_VERTICAL }
  controls.addView(text,LinearLayout.LayoutParams(0,-2,1f).apply {
   if(!narrow) marginStart=dp(15)
   marginEnd=dp(5)
  })
  label(text,"Continuar escuchando",12).apply { setTextColor(warmGold);typeface=type.bold }
  label(text,book.title,if(narrow) 23 else if(coverSize>80) 29 else 22).apply { setTextColor(ivory);maxLines=2;ellipsize=TextUtils.TruncateAt.END }
  label(text,book.author,13).apply { setTextColor(ivory);maxLines=1;ellipsize=TextUtils.TruncateAt.END }
  val chapter=playback?.takeIf { it.file==file }?.chapter
   ?: chaptersForPlayback(file).lastOrNull { it.first<=at }?.second
  if(!chapter.isNullOrEmpty()) label(text,chapter,12).setTextColor(warmGold)
  if(duration>0) {
   progress(text,duration).apply {
    progress=at.coerceAtMost(duration)
    progressTintList=ColorStateList.valueOf(warmGold)
    progressBackgroundTintList=ColorStateList.valueOf(0x55ffffff)
   }
   label(text,"Quedan ${time((duration-at).coerceAtLeast(0))}",12).setTextColor(ivory)
  }
  iconButton(controls,EditorialIcon.PLAY,"Continuar escuchando",true,52) { playAudio(file) }.apply {
   background=editorialRipple(warmGold,100f,0xff1d3c31.toInt())
   setImageDrawable(EditorialIcon.PLAY.drawable(0xff1d3c31.toInt(),dp(24)))
  }
 }

 private fun bookCard(parent:LinearLayout,book:LibraryBook,grid:Boolean,width:Int) {
  val card=if(grid) column() else row()
  card.background=card.editorialRipple(sand(),19f,palette.accent,palette.border)
  card.setPadding(dp(11),dp(10),dp(9),dp(10))
  card.isFocusable=true
  card.setOnClickListener { openDetails(book) }
  parent.addView(card,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(12) })
  val artWidth=if(grid) width else 69
  val art=cover(book,artWidth,(artWidth*1.42).toInt()).apply {
   layoutParams=(layoutParams as LinearLayout.LayoutParams).apply {
    if(grid) { gravity=Gravity.CENTER_HORIZONTAL;bottomMargin=dp(9) } else marginEnd=dp(12)
   }
  }
  if(grid) {
   val visual=FrameLayout(this)
   card.addView(visual,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(9) })
   visual.addView(art,FrameLayout.LayoutParams(dp(artWidth),dp((artWidth*1.42).toInt()),Gravity.TOP or Gravity.CENTER_HORIZONTAL))
  } else card.addView(art)
  val info=column()
  card.addView(info,if(grid) LinearLayout.LayoutParams(-1,-2) else LinearLayout.LayoutParams(0,-2,1f))
  val job=jobs.read(book.id)
  val playable=book.recordings.firstOrNull()?.let(::preferredFile)
  label(info,book.title,if(grid) 21 else 22).apply {
   maxLines=if(grid) 3 else 2;ellipsize=TextUtils.TruncateAt.END
   if(grid) minLines=3
  }
  label(info,book.author,13).apply { maxLines=1;ellipsize=TextUtils.TruncateAt.END }
  val state=when {
   job?.stage?.active==true -> job.stage.label
   File(book.folder,"translation-parent").isFile -> "Borrador en español"
   playable!=null -> "Audiolibro"
   job?.stage in setOf(ConversionStage.INTERRUPTED,ConversionStage.PAUSED,ConversionStage.ERROR) -> job!!.stage.label
   else -> book.format
  }
  val metadata=if(grid) row().also(info::addView) else info
  pill(metadata,state,if(playable!=null) palette.success else palette.accent).apply {
   if(grid) maxWidth=dp((width-43).coerceAtLeast(50))
  }
  if(grid) {
   metadata.addView(Space(this),LinearLayout.LayoutParams(0,1,1f))
   iconButton(metadata,EditorialIcon.MORE,"Opciones de ${book.title}") { bookMenu(book) }.apply {
    background=android.graphics.drawable.InsetDrawable(editorialRipple(navColor(),90f,palette.accent),dp(8))
   }
  }
  if(!grid) label(info,readingProgress(book.folder),11).apply { maxLines=1 }
  if(playable!=null) {
   val at=playbackPosition(playable)
   if(at>0) {
    val duration=durationFor(playable)
    if(duration>0) progress(info,duration).progress=at.coerceAtMost(duration)
   }
  }
  if(!grid) {
   val actions=column()
   card.addView(actions)
   iconButton(actions,EditorialIcon.MORE,"Opciones de ${book.title}") { bookMenu(book) }
   if(playable!=null || streamVoice(book,job)!=null) {
    iconButton(actions,EditorialIcon.PLAY,if(playable!=null) "Escuchar ${book.title}" else "Escuchar durante la conversión",
     true) {
     if(playable!=null) playAudio(playable) else streamVoice(book,job)?.let { playProgressive(book,it) }
    }
   }
  }
  if(job?.stage?.active==true) {
   val status=label(info,"",11).apply { maxLines=1;ellipsize=TextUtils.TruncateAt.END }
   jobLabels[book.id]=JobBinding(job.stage,status,progress(info),true)
  }
 }
 private fun streamVoice(book:LibraryBook,job:BookConversion?)=job?.voice?.takeIf {
  it>=0 && job.stage in setOf(ConversionStage.GENERATING,ConversionStage.JOINING,ConversionStage.ENCODING,
   ConversionStage.INTERRUPTED,ConversionStage.PAUSED) && ProgressiveAudio.open(book.folder,it)!=null
 }
 private fun playProgressive(book:LibraryBook,voice:Int) {
  preview.stop()
  startForegroundService(Intent(this,PlaybackService::class.java).setAction(PlaybackService.STREAM)
   .putExtra("id",book.id).putExtra("voice",voice))
  showPage(Page.PLAYER)
 }
 private fun openDetails(book:LibraryBook) {
  selectBook(book.folder);showPage(Page.BOOK)
 }
 private fun detailsHeader(title:String,back:Page):LinearLayout {
  val header=row().also(root::addView)
  iconButton(header,EditorialIcon.BACK,"Volver a ${back.title}") { showPage(back) }
  label(header,title,17).apply {
   typeface=type.bold;layoutParams=LinearLayout.LayoutParams(0,-2,1f)
  }
  return header
 }
 private fun selectedBook()=selected?.let(::libraryBook)
 private fun bookPage() {
  val book=selectedBook()
  val header=detailsHeader("Ficha del libro",Page.LIBRARY)
  if(book==null) return
  iconButton(header,EditorialIcon.HEART,if(favorite(book)) "Quitar de favoritos" else "Añadir a favoritos") {
   prefs.edit().putBoolean("favorite:${book.id}",!favorite(book)).apply();refreshContent()
  }.apply { if(favorite(book)) background=editorialRipple(navColor(),30f,palette.accent) }
  iconButton(header,EditorialIcon.MORE,"Opciones de ${book.title}") { bookMenu(book) }
  val featured=if(resources.configuration.screenWidthDp>=620) row() else column().apply { gravity=Gravity.CENTER_HORIZONTAL }
  featured.setPadding(dp(18),dp(22),dp(18),dp(23))
  root.addView(featured,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(10);bottomMargin=dp(18) })
  val horizontal=featured.orientation==LinearLayout.HORIZONTAL
  val artSize=if(horizontal) 146 else 130
  featured.addView(cover(book,artSize,(artSize*1.42).toInt()) { color ->
   featured.background=featured.editorialGradient(editorialShade(color),0xff18241f.toInt(),29f)
  }.apply { layoutParams=(layoutParams as LinearLayout.LayoutParams).apply {
   if(horizontal) marginEnd=dp(24) else bottomMargin=dp(13)
  } })
  val copy=column().apply { if(!horizontal) gravity=Gravity.CENTER_HORIZONTAL }
  featured.addView(copy,if(horizontal) LinearLayout.LayoutParams(0,-2,1f) else LinearLayout.LayoutParams(-1,-2))
  val job=jobs.read(book.id)
  val recording=book.recordings.firstOrNull()
  val audio=recording?.let(::preferredFile)
  val duration=audio?.let(::durationFor) ?: 0
  val original=linkedBook(book.folder,"translation-parent")
  val translated=linkedBook(book.folder,"translation-child")
  val details=listOfNotNull(book.format.ifBlank { null },
   prefs.getInt("pages:${book.id}",0).takeIf { it>0 }?.let { "$it páginas" },
   duration.takeIf { it>0 }?.let(::time)).joinToString("  ·  ")
  fun onCover(text:String,size:Int,accent:Boolean=false)=label(copy,text,size).apply {
   setTextColor(if(accent) warmGold else ivory)
   if(!horizontal) gravity=Gravity.CENTER
  }
  if(original!=null) onCover("Documento traducido",12,true)
  onCover(book.title,if(horizontal) 38 else 31)
  onCover(book.author,15)
  if(details.isNotBlank()) onCover(details,13,true)
  onCover(DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(book.importedAt)),12)
  val body=section(root)
  label(body,"Lectura y escucha",25)
  label(body,readingProgress(book.folder),14)
  val position=audio?.let(::playbackPosition) ?: 0
  if(position>0) {
   label(body,if(duration>0) "${time(position)} de ${time(duration)}" else "${time(position)} escuchado",13)
   if(duration>0) progress(body,duration).progress=position.coerceAtMost(duration)
  }
  if(recording!=null) {
   pill(body,"Audiolibro disponible",palette.success)
   label(body,recording.label,14)
   label(body,recording.files.joinToString(" · ") { it.extension.uppercase(Locale.ROOT) },12)
  }
  collectionOf(book)?.let { label(body,it,14) }
  sourceOf(original ?: book)?.let { label(body,"Idioma original · $it (detección)",13) }
  if(original!=null || translated!=null) label(body,"Traducción · Español",13)
  val primary=row().also(body::addView)
  if(audio!=null) button(primary,if(position>0) "Continuar escuchando" else "Escuchar") { playAudio(audio) }
  else if(job==null || !job.stage.active && job.stage !in setOf(ConversionStage.PAUSED,ConversionStage.INTERRUPTED,ConversionStage.ERROR)) {
   button(primary,"Convertir en audiolibro") { chooseVoice(book) }
  }
  val secondary=HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled=false }
  val actions=row().also(secondary::addView)
  body.addView(secondary)
  actionButton(actions,"Leer") { readBook(book.folder) }
  original?.let { source -> actionButton(actions,"Leer original") { readBook(source.folder) } }
  translated?.let { draft -> actionButton(actions,"Leer traducción guardada") { readBook(draft.folder) } }
  actionButton(actions,"Colección") { editCollection(book) }
  if(job!=null) conversionStatus(book,job)
  val chapters=chaptersForBook(book,job?.voice ?: recording?.narratorId)
  if(chapters.isNotEmpty()) {
   val contents=section(root)
   label(contents,"Capítulos",24)
   for(chapter in chapters) label(contents,chapter,15)
  }
  collectionOf(book)?.let { shelfName ->
   val related=booksIn(docs).filter { it.id!=book.id && collectionOf(it)==shelfName }.take(6)
   if(related.isNotEmpty()) {
    val head=headingLine(root,"En la misma colección")
    iconButton(head,EditorialIcon.NEXT,"Ver $shelfName") {
     activeCollection=shelfName;showPage(Page.LIBRARY)
    }
    val horizontal=HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled=false }
    root.addView(horizontal)
    val shelf=row().apply { gravity=Gravity.TOP }.also(horizontal::addView)
    for(item in related) {
     val tile=column().apply {
      isFocusable=true
      background=editorialRipple(sand(),16f,palette.accent)
      gravity=Gravity.CENTER_HORIZONTAL
      setPadding(dp(8),dp(9),dp(8),dp(7))
      setOnClickListener { openDetails(item) }
     }
     shelf.addView(tile,LinearLayout.LayoutParams(dp(116),-2).apply { marginEnd=dp(10) })
     tile.addView(cover(item,81,115))
     label(tile,item.title,16).apply {
      gravity=Gravity.CENTER;maxLines=2;ellipsize=TextUtils.TruncateAt.END
     }
    }
   }
  }
 }
 private fun conversionStatus(book:LibraryBook,job:BookConversion) {
  val panel=section(root)
  val heading=headingLine(panel,"Conversión")
  heading.setPadding(0,0,0,0)
  heading.addView(glyph(EditorialIcon.WAVE,palette.accent,23),LinearLayout.LayoutParams(dp(32),dp(36)))
  pill(panel,job.stage.label,if(job.stage==ConversionStage.DONE) palette.success else palette.accent)
  label(panel,listOfNotNull(narrator(job.voice)?.label,job.narration.label,
   job.pocketMode.label.takeIf { job.voice==300 }).joinToString(" · "),14)
  val chapterBadge=label(panel,"",13).apply { visibility=View.GONE }
  val chapters=if(job.voice>=0) readChapterTitles(latestNeuralParts(book.folder,job.voice)).map { it.first }
   else emptyList()
  val state=label(panel,"",13).apply { accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE }
  val bar=if(job.total>0 || job.stage.active) progress(panel) else null
  jobLabels[book.id]=JobBinding(job.stage,state,bar,chapterBadge=chapterBadge,chapterStarts=chapters)
  updateJobLabels()
  streamVoice(book,job)?.let { voice ->
   button(panel,"Escuchar durante la conversión") { playProgressive(book,voice) }
  }
  val scroller=HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled=false }
  val actions=row().also(scroller::addView)
  panel.addView(scroller)
  if(job.stage in setOf(ConversionStage.PAUSED,ConversionStage.INTERRUPTED,ConversionStage.ERROR)) {
   button(actions,if(job.stage==ConversionStage.ERROR) "Reintentar" else "Reanudar conversión") {
    startConversion(book,job.voice,job.fragment,job)
   }
  }
  if(job.stage==ConversionStage.REVIEW) button(actions,"Comparar fragmentos") { compareFragment(book,job.voice,job.fragment) }
  if(job.stage in setOf(ConversionStage.STARTING,ConversionStage.GENERATING,ConversionStage.JOINING)) {
   actionButton(actions,"Pausar") {
    startService(Intent(this,ConvertService::class.java).setAction(ConvertService.PAUSE).putExtra("id",book.id))
   }
   actionButton(actions,"Interrumpir") { confirmCancel(book) }
  }
 }
 private fun sourceOf(book:LibraryBook):String? = runCatching {
  File(book.folder,"language").takeIf { it.isFile && it.length()<=4096 }?.readText()?.trim()
   ?.takeIf(String::isNotBlank)?.let { return@runCatching it }
  val language=File(book.folder,"translation-settings").takeIf(File::isFile)
   ?.bufferedReader()?.use { it.readLine() }
  val manual=mapOf("EN" to "Inglés","JA" to "Japonés","ZH" to "Chino","KO" to "Coreano")[language]
  if(manual!=null) return@runCatching manual
  val excerpt=File(book.folder,"text").bufferedReader().use { input ->
   val head=CharArray(12_000)
   val count=input.read(head)
   if(count<=0) "" else String(head,0,count)
  }
  when {
   Regex("[\\p{IsHangul}]").containsMatchIn(excerpt) -> return@runCatching "Coreano"
   Regex("[\\p{IsKatakana}\\p{IsHiragana}]").containsMatchIn(excerpt) -> return@runCatching "Japonés"
   Regex("[\\p{IsHan}]").containsMatchIn(excerpt) -> return@runCatching "Idioma con escritura han"
  }
  val spanish=Regex("\\b(el|la|los|las|una|del|que|para|con|por)\\b",RegexOption.IGNORE_CASE).findAll(excerpt).count()
  val english=Regex("\\b(the|and|with|from|they|this|that|an|were|have)\\b",RegexOption.IGNORE_CASE).findAll(excerpt).count()
  when {
   spanish>=2 && spanish>english -> "Español"
   english>=2 && english>spanish -> "Inglés"
   else -> null
  }
 }.getOrNull()
 private fun chaptersForBook(book:LibraryBook,voice:Int?):List<String> {
  val audio=if(voice==null || voice<0) emptyList() else readChapterTitles(latestNeuralParts(book.folder,voice))
  return if(audio.isNotEmpty()) audio.map { it.second } else preparedChapters(book.folder).map { it.title }
 }
 private fun updateJobLabels() {
  for ((id,binding) in jobLabels) {
   val job=jobs.read(id) ?: continue
   val elapsed=(System.currentTimeMillis()-job.startedAt).coerceAtLeast(0)
   val percent=job.percent
   binding.progress?.let {
    it.visibility=if(percent==null) View.GONE else View.VISIBLE
    it.progress=percent ?: 0
   }
   binding.chapterBadge?.let {
    val count=binding.chapterStarts.count { start -> start<job.completed }
    it.visibility=if(count>0) View.VISIBLE else View.GONE
    it.text=if(count==1) "1 capítulo con audio generado" else "$count capítulos con audio generado"
   }
   if(binding.compact) {
    binding.label.text=job.percent?.let { "$it% · ${job.completed}/${job.total} fragmentos" }.orEmpty()
    binding.label.visibility=if(binding.label.text.isBlank()) View.GONE else View.VISIBLE
    continue
   }
   binding.label.text=listOfNotNull(job.stage.label,narrator(job.voice)?.label,
    job.percent?.let { "$it% · ${job.completed}/${job.total} fragmentos" },
    time(elapsed).takeIf { job.stage.active },
    job.remainingSeconds?.let { "Estimado ${time(it*1000)}" }
     ?: "Calculando tiempo restante".takeIf { job.stage==ConversionStage.GENERATING && job.completed<job.total },
    job.detail).joinToString(" · ")
  }
 }
 private fun confirmCancel(book: LibraryBook) {
  editorialBuilder().setTitle("¿Interrumpir la conversión?")
   .setMessage("Podrás reanudar con los fragmentos ya verificados. El motor puede necesitar terminar el fragmento actual.")
   .setPositiveButton("Interrumpir") { _,_ ->
    startService(Intent(this,ConvertService::class.java).setAction(ConvertService.CANCEL).putExtra("id",book.id))
   }.setNegativeButton("Seguir",null).show()
 }
 private fun bookMenu(book: LibraryBook) {
  val actions=linkedMapOf<String,()->Unit>(
   "Seleccionar" to { openDetails(book) },
   "Leer" to { selectBook(book.folder);readBook(book.folder) },
   "Editar título y autor" to { editBook(book.folder) },
   "Cambiar portada" to { chooseCustomCover(book) },
   "Guardar en colección" to { editCollection(book) },
   "Exportar texto preparado" to { exportText(book) },
   "Pronunciación de este libro" to { dictionary(book) },
   "Preparar texto para narración" to { reviewCleanup(book) },
   "Reparto de personajes" to {
    val choices=neuralNarrators.filter { it.id==28 || it.id==200 }
    editorialChoices("Motor del reparto",choices.map { it.engine }) { characterCasting(book,choices[it].id) }
   },
   (if(favorite(book)) "Quitar de favoritos" else "Añadir a favoritos") to {
    prefs.edit().putBoolean("favorite:${book.id}",!favorite(book)).apply();refreshContent()
   },
   "Convertir con otra voz" to { selectBook(book.folder);chooseVoice(book) },
   "Regenerar fragmento" to { chooseRegeneration(book) }
  )
  if(book.recordings.isNotEmpty()) {
   actions["Escuchar otra grabación"]={ chooseRecording(book) }
   actions["Exportar WAV o MP3"]={ exportChoices(book) }
  }
  actions["Eliminar documento"]={ confirmDelete(book) }
  val entries=actions.entries.toList()
  editorialBuilder().setTitle(book.title).setItems(entries.map { it.key }.toTypedArray()) { _, index ->
   entries[index].value()
  }.show()
 }
 private fun confirmDelete(book: LibraryBook) {
  if(ConversionJobs.activeBook==book.id) { toast("Interrumpe primero la conversión");return }
  editorialBuilder().setTitle("¿Eliminar «${book.title}»?")
   .setMessage("Se eliminarán el documento, los audios y los fragmentos guardados de este libro.")
   .setPositiveButton("Eliminar") { _,_ ->
    if(ConversionJobs.activeBook==book.id) { toast("Conversión en curso");return@setPositiveButton }
    if(playback?.file?.parentFile==book.folder) playback?.closeBook()
    if(selected==book.folder) {
     selected=null;prefs.edit().remove("selectedBook").apply()
    }
    val tombstone=File(cacheDir,"removed-${book.id}")
    if(book.folder.renameTo(tombstone)) {
     queue.remove(book.id)
     showPage(Page.LIBRARY)
     Thread { tombstone.deleteRecursively() }.start()
    } else toast("No se pudo eliminar el documento")
   }.setNegativeButton("Cancelar",null).show()
 }
 private fun preferredFile(recording: BookAudio):File =
  recording.files.maxByOrNull { playbackPosition(it) } ?: recording.playable
 private fun playbackPosition(file: File):Int =
  if(playback?.file==file && (playback?.duration ?: 0)>0) playback?.position ?: 0
  else completedPosition(prefs,file)
 private fun durationFor(file: File): Int {
  val stamp=file.lastModified()
  val key=file.absolutePath
  durationCache[key]?.takeIf { it.first==stamp }?.let { return it.second }
  if(durationLoading.add(key)) work.execute {
   val value=runCatching { val reader=MediaMetadataRetriever()
    try {
     reader.setDataSource(key)
     reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toIntOrNull() ?: 0
    } finally { reader.release() } }.getOrDefault(0)
   refresh.post {
    durationLoading.remove(key)
    durationCache[key]=stamp to value
    if(!isDestroyed && page in setOf(Page.LIBRARY,Page.BOOK)) refreshContent()
   }
  }
  return 0
 }
 private fun chooseRecording(book: LibraryBook) {
  val options=book.recordings.flatMap { audio -> audio.files.map { "${audio.label} · ${it.extension.uppercase()}" to it } }
  editorialBuilder().setTitle("Grabaciones").setItems(options.map { it.first }.toTypedArray()) { _,index ->
   playAudio(options[index].second)
  }.show()
 }
 private fun exportChoices(book: LibraryBook) {
  val options=book.recordings.flatMap { audio -> audio.files.map { "${audio.label} · ${it.extension.uppercase()}" to it } }
  editorialBuilder().setTitle("Exportar audio").setItems(options.map { it.first }.toTypedArray()) { _,index ->
   val (label,file)=options[index]
   exportFile=file
   startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
    type=if(file.extension=="mp3") "audio/mpeg" else "audio/wav"
    addCategory(Intent.CATEGORY_OPENABLE)
    putExtra(Intent.EXTRA_TITLE,"${book.title} · $label.${file.extension}")
   },11)
  }.show()
 }

 private fun playAudio(file: File) {
  preview.stop()
  Intent(this,PlaybackService::class.java).setAction(PlaybackService.OPEN)
   .putExtra("path",file.absolutePath).also(::startForegroundService)
  showPage(Page.PLAYER)
 }
 private fun toggleAudio() {
  preview.stop()
  val service=playback ?: return
  if(service.playing || service.loading) service.pause()
  else if(service.file!=null) startService(Intent(this,PlaybackService::class.java).setAction(PlaybackService.PLAY))
  updatePlayback()
 }
 private fun createMini(parent: LinearLayout) {
  mini=row().apply {
   background=editorialGradient(navColor(),sand(),21f)
   setPadding(dp(8),dp(5),dp(5),dp(5))
   elevation=dp(3).toFloat()
   visibility=View.GONE
  }
  parent.addView(mini,LinearLayout.LayoutParams(-1,-2).apply {
   setMargins(dp(10),dp(4),dp(10),dp(5))
  })
  miniCover=FrameLayout(this)
  mini.addView(miniCover,LinearLayout.LayoutParams(dp(37),dp(52)))
  val body=column().apply {
   setPadding(dp(10),0,dp(5),0)
   minimumHeight=dp(48);gravity=Gravity.CENTER_VERTICAL
   contentDescription="Expandir reproductor";isFocusable=true
   setOnClickListener { showPage(Page.PLAYER) }
  }
  mini.addView(body,LinearLayout.LayoutParams(0,-2,1f))
  miniTitle=label(body,"",15).apply {
   typeface=type.bold;maxLines=1;ellipsize=TextUtils.TruncateAt.END
  }
  miniTime=label(body,"",12)
  miniProgress=progress(body)
  miniToggle=iconButton(mini,EditorialIcon.PLAY,"Reproducir audiolibro",true,48,::toggleAudio)
  iconButton(mini,EditorialIcon.UP,"Expandir reproductor") { showPage(Page.PLAYER) }
 }
 private data class PlayerBinding(
  val file: File, val times: TextView, val seek: SeekBar, val main: ImageButton,
  val rate: Button, val issue: TextView, val chapter:TextView, var dragging:Boolean=false
 )
 private val chapterCache=mutableMapOf<File,List<Pair<Int,String>>>()
 private val chapterLoading=mutableSetOf<File>()

 private fun chaptersForPlayback(file:File):List<Pair<Int,String>> {
  val service=playback
  if(service?.file==file && service.progressive) return service.progressiveChapters()
  chapterCache[file]?.let { return it }
  if(chapterLoading.add(file)) {
   work.execute {
    val chapters=runCatching {
     val voice=file.nameWithoutExtension.removePrefix("audio-").toIntOrNull() ?: return@runCatching emptyList()
     val folder=file.parentFile ?: return@runCatching emptyList()
     val checkpoint=File(folder,"completed-index-$voice").readText()
     if(!checkpoint.matches(Regex("[a-zA-Z0-9-]+"))) return@runCatching emptyList()
     val directory=File(folder,checkpoint)
     if(readChapterTitles(directory).isEmpty()) return@runCatching emptyList()
     val total=File(directory,"progressive-count").readText().toInt()
     require(total in 1..1_000_000)
     ProgressiveAudio(directory,voice,total).apply { refresh() }.chapterPositions(merged=true)
    }.getOrDefault(emptyList())
    refresh.post {
     chapterLoading.remove(file)
     if(!isDestroyed) {
      if(chapterCache.size>=24) chapterCache.clear()
      chapterCache[file]=chapters
      if(page==Page.PLAYER) updatePlayback()
      else if(page==Page.LIBRARY && chapters.isNotEmpty()) render()
     }
    }
   }
  }
  return emptyList()
 }
 private fun showAudioChapters(file:File) {
  val chapters=chaptersForPlayback(file)
  if(chapters.isEmpty()) { toast("Aún no hay capítulos con posición disponible");return }
  editorialBuilder().setTitle("Capítulos")
   .setItems(chapters.map { (ms,title) -> "${time(ms)}  $title" }.toTypedArray()) { _,index ->
    playback?.seek(chapters[index].first)
   }.show()
 }
 private fun playerPage() {
  val header=row().also(root::addView)
  iconButton(header,EditorialIcon.DOWN,"Minimizar reproductor") { showPage(returnPage) }
  label(header,"Reproductor",18).apply {
   typeface=type.bold;gravity=Gravity.CENTER
   layoutParams=LinearLayout.LayoutParams(0,-2,1f)
  }
  val file=playback?.file
  val book=file?.parentFile?.let(::libraryBook)
  if(file==null || book==null) {
   val placeholder=section(root).apply { gravity=Gravity.CENTER_HORIZONTAL }
   placeholder.addView(glyph(EditorialIcon.HEADPHONES,palette.accent,48),LinearLayout.LayoutParams(dp(80),dp(88)))
   label(placeholder,"Tu próxima escucha",29).gravity=Gravity.CENTER
   label(placeholder,"Elige un audiolibro de tu biblioteca.",14).gravity=Gravity.CENTER
   button(placeholder,"Ir a la biblioteca") { showPage(Page.LIBRARY) }
   return
  }
  iconButton(header,EditorialIcon.MORE,"Opciones de reproducción") {
   val options=linkedMapOf<String,()->Unit>(
    "Ver ficha del libro" to { openDetails(book) },
    "Capítulos" to { showAudioChapters(file) },
    "Marcadores" to { bookmarks(file) }
   )
   if(book.recordings.isNotEmpty()) options["Exportar WAV o MP3"]={ exportChoices(book) }
   val list=options.entries.toList()
   editorialBuilder().setTitle(book.title).setItems(list.map { it.key }.toTypedArray()) { _,n -> list[n].value() }.show()
  }
  val twoPanes=wide && resources.configuration.screenWidthDp>=820
  val stage=if(twoPanes) row() else column()
  stage.setPadding(dp(if(twoPanes) 24 else 15),dp(24),dp(if(twoPanes) 24 else 15),dp(22))
  root.addView(stage,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(10);bottomMargin=dp(14) })
  val artSpan=when { twoPanes -> 258; resources.configuration.screenWidthDp>=760 -> 276;
   resources.configuration.screenWidthDp>=530 -> 228; else -> 178 }
  stage.addView(cover(book,artSpan,(artSpan*1.42).toInt()) { tone ->
   stage.background=stage.editorialGradient(editorialShade(tone),0xff122820.toInt(),30f)
  }.apply { layoutParams=(layoutParams as LinearLayout.LayoutParams).apply {
   if(twoPanes) marginEnd=dp(25) else { gravity=Gravity.CENTER_HORIZONTAL;bottomMargin=dp(16) }
  } })
  val display=column().apply { gravity=Gravity.CENTER_HORIZONTAL }
  stage.addView(display,if(twoPanes) LinearLayout.LayoutParams(0,-2,1f) else LinearLayout.LayoutParams(-1,-2))
  val recording=book.recordings.find { file in it.files }
  label(display,narrator(playback?.streamVoice)?.label ?: recording?.label ?: "Grabación anterior",12).apply {
   gravity=Gravity.CENTER;setTextColor(warmGold);typeface=type.bold
  }
  label(display,book.title,if(twoPanes) 36 else 31).apply {
   gravity=Gravity.CENTER;setTextColor(ivory);maxLines=3;ellipsize=TextUtils.TruncateAt.END
  }
  label(display,book.author,15).apply { gravity=Gravity.CENTER;setTextColor(ivory) }
  val chapter=label(display,"",14).apply { gravity=Gravity.CENTER;setTextColor(warmGold) }
  val seek=SeekBar(this).apply {
   contentDescription="Posición de reproducción"
   progressTintList=ColorStateList.valueOf(warmGold)
   progressBackgroundTintList=ColorStateList.valueOf(0x66ffffff)
   thumbTintList=ColorStateList.valueOf(warmGold)
   minimumHeight=dp(48);setPadding(dp(11),0,dp(11),0)
  }
  display.addView(seek,LinearLayout.LayoutParams(-1,dp(48)).apply { topMargin=dp(8) })
  val times=label(display,"",13).apply { gravity=Gravity.CENTER;setTextColor(ivory) }
  val transport=row().apply { gravity=Gravity.CENTER }
  display.addView(transport,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(13) })
  iconButton(transport,EditorialIcon.REWIND,"Retroceder 15 segundos",size=56) {
   playback?.let { it.seek(it.position-15000) };updatePlayback()
  }.apply { setImageDrawable(EditorialIcon.REWIND.drawable(ivory,dp(27))) }
  val main=iconButton(transport,EditorialIcon.PLAY,"Reproducir",true,68,::toggleAudio).apply {
   background=editorialRipple(warmGold,90f,0xff173b31.toInt())
   layoutParams=(layoutParams as LinearLayout.LayoutParams).apply { marginStart=dp(12);marginEnd=dp(12) }
  }
  iconButton(transport,EditorialIcon.FORWARD,"Avanzar 30 segundos",size=56) {
   playback?.let { it.seek(it.position+30000) };updatePlayback()
  }.apply { setImageDrawable(EditorialIcon.FORWARD.drawable(ivory,dp(27))) }
  val issue=label(display,"",13).apply { gravity=Gravity.CENTER;setTextColor(warmGold) }
  val toolScroll=HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled=false;isFillViewport=true }
  root.addView(toolScroll)
  val toolRow=row().apply { gravity=Gravity.CENTER_HORIZONTAL }.also(toolScroll::addView)
  val rate=actionButton(toolRow,"Velocidad",false,::playbackSpeed)
  fun playerTool(name:String,icon:EditorialIcon,action:()->Unit) {
   actionButton(toolRow,name,action=action).apply {
    setCompoundDrawablesRelativeWithIntrinsicBounds(icon.drawable(palette.accent,dp(18)),null,null,null)
    compoundDrawablePadding=dp(6)
   }
  }
  playerTool("Temporizador",EditorialIcon.TIMER,::playbackTimer)
  playerTool("Marcadores",EditorialIcon.MARK) { bookmarks(file) }
  playerTool("Capítulos",EditorialIcon.LIST) { showAudioChapters(file) }
  val binding=PlayerBinding(file,times,seek,main,rate,issue,chapter)
  playerBinding=binding
  seek.setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener {
   override fun onProgressChanged(bar:SeekBar?,value:Int,fromUser:Boolean) {
    if(fromUser) times.text=if(playback?.progressive==true) "${time(value)} · audio disponible"
    else playerTimes(value,playback?.duration ?: 0)
   }
   override fun onStartTrackingTouch(bar:SeekBar?) { binding.dragging=true }
   override fun onStopTrackingTouch(bar:SeekBar?) { binding.dragging=false;playback?.seek(seek.progress) }
  })
 }
 private fun updatePlayback() {
  if(!::mini.isInitialized) return
  val service=playback
  val file=service?.file
  val folder=file?.parentFile
  mini.visibility=if(file!=null && page!=Page.PLAYER) View.VISIBLE else View.GONE
  if(folder!=miniBook) {
   miniBook=folder
   miniCover.removeAllViews()
   folder?.let(::libraryBook)?.let { book -> miniCover.addView(cover(book,36,51)) }
   miniTitle.text=folder?.let(::titleOf).orEmpty()
  }
  val duration=service?.duration ?: 0
  val position=service?.position ?: 0
  val playing=service?.playing==true
  val loading=service?.loading==true
  if((playing || loading) && preview.state in setOf("Preparando motor","Generando muestra","Reproduciendo","Pausado")) preview.stop()
  miniTime.text=if(duration>0) "${time(position)} / ${time(duration)}" else service?.error ?: "Abriendo audio…"
  miniProgress.max=duration.coerceAtLeast(1)
  miniProgress.progress=position
  val paused=playing || loading
  val icon=if(paused) EditorialIcon.PAUSE else EditorialIcon.PLAY
  val miniDescription=if(paused) "Pausar audiolibro" else "Reproducir audiolibro"
  if(miniToggle.contentDescription!=miniDescription) {
   miniToggle.setImageDrawable(icon.drawable(palette.onAccent,dp(23)))
   miniToggle.contentDescription=miniDescription
  }
  if(page==Page.PLAYER && file!=null && playerBinding?.file!=file) {
   showPage(Page.PLAYER)
   return
  }
  playerBinding?.let { controls ->
   val mainDescription=if(paused) "Pausar" else "Reproducir"
   if(controls.main.contentDescription!=mainDescription || controls.main.tag==null) {
    controls.main.setImageDrawable(icon.drawable(0xff173b31.toInt(),dp(31)))
    controls.main.contentDescription=mainDescription
    controls.main.tag="vox.transport"
   }
   controls.rate.text=speedText(service?.speed ?: 1f)
   controls.rate.contentDescription="${controls.rate.text} · Velocidad"
   controls.issue.text=service?.error ?: service?.streamMessage ?: if(duration==0) "Abriendo audio…" else ""
   controls.chapter.text=service?.chapter ?: chaptersForPlayback(controls.file).lastOrNull { it.first<=position }?.second.orEmpty()
   controls.chapter.visibility=if(controls.chapter.text.isBlank()) View.GONE else View.VISIBLE
   controls.issue.visibility=if(controls.issue.text.isBlank()) View.GONE else View.VISIBLE
   controls.seek.isEnabled=duration>0
   if(!controls.dragging) {
    controls.seek.max=duration.coerceAtLeast(1)
    controls.seek.progress=position
    controls.times.text=if(service?.progressive==true) "${time(position)} escuchado · ${time(duration)} disponible"
     else playerTimes(position,duration)
   }
  }
 }
 private fun time(ms: Number): String {
  val seconds=ms.toLong().coerceAtLeast(0)/1000
  return if(seconds>=3600) String.format(Locale.ROOT,"%d:%02d:%02d",seconds/3600,seconds/60%60,seconds%60)
  else String.format(Locale.ROOT,"%02d:%02d",seconds/60,seconds%60)
 }
 private fun playerTimes(position:Int,duration:Int)=if(duration>0)
  "${time(position)} transcurrido · ${time(duration)} total\n${time(duration-position)} restante"
  else "${time(position)} · duración pendiente"
 private fun speedText(speed:Float)=speed.toString().removeSuffix(".0").replace('.',',')+"×"
 private fun playbackSpeed() {
  val rates=floatArrayOf(.75f,1f,1.25f,1.5f,1.75f,2f)
  editorialChoices("Velocidad de reproducción",rates.map(::speedText),rates.asList().indexOf(prefs.getFloat("playbackSpeed",1f))) { index ->
   prefs.edit().putFloat("playbackSpeed",rates[index]).apply()
   playback?.changeSpeed(rates[index])
   updatePlayback()
  }
 }
 private fun playbackTimer() {
  val minutes=intArrayOf(0,15,30,45,60)
  editorialChoices("Temporizador de apagado",minutes.map { if(it==0) "Desactivar" else "$it minutos" }) { index ->
   playback?.timer(minutes[index])
   toast(if(minutes[index]==0) "Temporizador desactivado" else "Pausa en ${minutes[index]} minutos")
  }
 }
 private fun bookmarks(file:File) {
  val key="audioMarks:${file.absolutePath}"
  val marks=prefs.getStringSet(key,emptySet()).orEmpty().mapNotNull(String::toIntOrNull).sorted()
  val items=(listOf("Guardar posición actual")+marks.map(::time)).toTypedArray()
  editorialBuilder().setTitle("Marcadores del audiolibro").setItems(items) { _,index ->
   if(index==0) {
    val at=playback?.position ?: 0
    prefs.edit().putStringSet(key,(marks+at).map(Int::toString).toSet()).apply()
    toast("Marcador guardado · ${time(at)}")
   } else playback?.seek(marks[index-1])
  }.show()
 }

 private fun defaultVoice(voices:List<Narrator> = availableNarrators(this)):Narrator {
  val preferred=prefs.getInt("defaultNarrator",DEFAULT_NARRATOR)
  return voices.firstOrNull { it.id==preferred } ?: voices.first { it.id==DEFAULT_NARRATOR }
 }
 private fun chooseVoice(book: LibraryBook) {
  val narrators=availableNarrators(this)
  var voice=defaultVoice(narrators)
  val panel=column().apply { setPadding(dp(16),dp(8),dp(16),dp(12)) }
  label(panel,book.title,24)
  val confirmation=label(panel,"",15)
  var conversionMode=currentConversionMode()
  val group=RadioGroup(this).apply { orientation=RadioGroup.VERTICAL }
  panel.addView(group)
  fun update() {
   val delivery=when(voice.id) { 300 -> currentPocketMode().label; ZONOS_LAB_ID -> "Cadencia nativa"; else -> "Español" }
   confirmation.text="${voice.label} · ${conversionMode.label}\n${currentNarration().label} · $delivery\nSalida WAV y MP3\n" +
    "Espacio libre: ${android.text.format.Formatter.formatFileSize(this,filesDir.usableSpace)}"
  }
  actionButton(panel,"Modo de conversión") {
   chooseConversionMode(conversionMode) { conversionMode=it;update() }
  }
  actionButton(panel,"Reparto de personajes") { characterCasting(book,voice.id) }
  val ids=narrators.map { View.generateViewId() }
  for((index,item) in narrators.withIndex()) {
   if(item.id<0) label(group,"Alternativa del dispositivo",13)
   group.addView(RadioButton(this).apply {
    id=ids[index];text=item.label
    minHeight=dp(48);setTextColor(ink())
    buttonTintList=ColorStateList.valueOf(palette.accent)
   })
  }
  group.check(ids[narrators.indexOf(voice)])
  group.setOnCheckedChangeListener { _,id ->
   voice=narrators[ids.indexOf(id)];preview.stop();update()
  }
  val sample=row().also(panel::addView)
  actionButton(sample,"Escuchar muestra") {
   if(voice.id>=0) preview.request(voice,PREVIEW_TEXT) else toast("La voz local depende del motor instalado")
  }
  actionButton(sample,"Detener") { preview.stop("Muestra detenida") }
  selectorStatus=label(panel,"",13)
  update()
  val dialog=editorialBuilder().setTitle("Voz para la conversión")
   .setView(dialogScroll(panel)).setNegativeButton("Cancelar",null)
   .setNeutralButton("Añadir a la cola") { _,_ ->
    if(ConversionJobs.activeBook==book.id) toast("Este libro ya se está convirtiendo")
    else if(queue.enqueue(QueuedConversion(book.id,voice.id,currentPocketMode(),currentNarration(),mode=conversionMode))) showPage(Page.QUEUE)
    else toast("Este libro ya está en la cola")
   }.setPositiveButton("Convertir") { _,_->startConversion(book,voice.id,selectedMode=conversionMode) }.create()
  dialog.setOnDismissListener { selectorStatus=null;preview.stop() }
  dialog.show()
  styleEditorialDialog(dialog)
 }
 private fun currentNarration()=NarrationProfile.read(prefs.getString("narrationProfile",null))
 private fun currentPocketMode()=PocketMode.read(prefs.getString("pocketMode",null))

 private fun currentConversionMode()=ConversionMode.read(prefs.getString("conversionMode",ConversionMode.CONTINUOUS.name))

 private fun chooseConversionMode(current:ConversionMode,onSelection:(ConversionMode)->Unit) {
  editorialChoices("Modo de conversión",ConversionMode.entries.map { "${it.label}\n${it.summary}" },current.ordinal) {
   onSelection(ConversionMode.entries[it])
  }
 }

 private fun reviewCleanup(book:LibraryBook) {
  work.execute {
   val suggestion=runCatching { cleanupSuggestion(book) }
   val enabled=File(book.folder,"narration-cleanup.json").isFile
   runOnUiThread {
    if(isDestroyed || isFinishing) return@runOnUiThread
    val proposal=suggestion.getOrElse { toast(it.message ?: "No se pudo revisar el texto");return@runOnUiThread }
    if(proposal.changes.isEmpty() && !enabled) {
     toast("No se encontraron cambios seguros para este libro")
     return@runOnUiThread
    }
    val panel=column().apply { setPadding(dp(16),dp(8),dp(16),dp(12)) }
    label(panel,book.title,21)
    label(panel,"La copia preparada se usa en conversiones futuras. Se conserva el texto de lectura y el archivo original.",14)
    label(panel,"${proposal.changes.size} cambios propuestos",16)
    proposal.changes.take(10).forEach { change ->
     label(panel,change.kind,16)
     label(panel,"Original · ${change.before.take(250)}",14)
     label(panel,if(change.after.isEmpty()) "Propuesta · omitir este margen"
      else "Propuesta · ${change.after.take(250)}",14)
    }
    if(proposal.changes.size>10) label(panel,"Se muestran los diez primeros cambios.",13)
    val builder=editorialBuilder().setTitle("Preparación del texto").setView(dialogScroll(panel))
     .setNegativeButton("Cerrar",null)
    if(proposal.changes.isNotEmpty()) builder.setPositiveButton("Usar en síntesis") { _,_ ->
     if(ConversionJobs.activeBook==book.id) toast("Pausa la conversión para cambiar el texto")
     else work.execute {
      val saved=runCatching { saveCleanup(book.folder,proposal) }
      runOnUiThread { if(!isDestroyed) toast(saved.exceptionOrNull()?.message ?: "Texto preparado guardado") }
     }
    }
    if(enabled) builder.setNeutralButton("Usar texto original") { _,_ ->
     if(ConversionJobs.activeBook==book.id) toast("Pausa la conversión para cambiar el texto")
     else if(File(book.folder,"narration-cleanup.json").delete()) toast("Se usará el texto original")
    }
    builder.show()
   }
  }
 }

 private fun characterCasting(book:LibraryBook,voice:Int) {
  val choices=neuralNarrators.filter { compatibleSpeaker(voice,it.id) }
  if(choices.size<2) {
   toast("Para repartir voces, selecciona Kokoro o Supertonic como narrador")
   return
  }
  work.execute {
   val names=runCatching { detectedSpeakers(File(book.folder,"text").readText()) }.getOrElse { emptyList() }
   runOnUiThread {
    if(isDestroyed || isFinishing) return@runOnUiThread
    if(names.isEmpty()) { toast("No se encontraron personajes con atribuciones claras");return@runOnUiThread }
    val casting=NarrativeCasting(this)
    val assigned=casting.read(book.id,voice)
    editorialChoices("Personajes de ${book.title}",names.map { name ->
     "$name · ${narrator(assigned[speakerKey(name)] ?: voice)?.name.orEmpty()}"
    }) { index ->
     val character=names[index]
     editorialChoices("Voz para $character",choices.map { it.label },
      choices.indexOfFirst { it.id==(assigned[speakerKey(character)] ?: voice) }) { selected ->
      runCatching { casting.assign(book.id,voice,character,choices[selected].id) }
       .onSuccess { toast("Reparto guardado para $character") }
       .onFailure { toast(it.message ?: "No se pudo guardar el reparto") }
     }
    }
   }
  }
 }

 private fun startConversion(book:LibraryBook,id:Int,fragment:Int=-1,previous:BookConversion?=null,
  selectedMode:ConversionMode=previous?.mode ?: currentConversionMode(),acceptFragment:Boolean=false,
  retake:RetakeCadence=previous?.retake ?: RetakeCadence.ORIGINAL) {
  if(ConversionJobs.activeBook!=null) { toast("Ya hay una conversión en curso");return }
  if(fragment<0 && queue.entries().any { it.book==book.id }) { showPage(Page.QUEUE);return }
  preview.stop()
  if(acceptFragment && playback?.file?.parentFile==book.folder) playback?.closeBook()
  selectBook(book.folder)
  startForegroundService(Intent(this,ConvertService::class.java).putExtra("id",book.id)
   .putExtra("sid",id).putExtra("fragment",fragment).putExtra("acceptFragment",acceptFragment)
   .putExtra("pocketMode",(previous?.pocketMode ?: currentPocketMode()).name)
   .putExtra("narration",(previous?.narration ?: currentNarration()).name)
   .putExtra("retakeCadence",retake.name)
   .putExtra("conversionMode",selectedMode.name))
  if(page!=Page.BOOK) showPage(Page.BOOK) else refreshContent()
 }
 private fun chooseRegeneration(book:LibraryBook) {
  val eligible=availableNarrators(this).filter { it.id>=0 && File(book.folder,"audio-${it.id}.wav").isFile &&
   File(completedNeuralParts(book.folder,it.id),"chunks.json").isFile }
  if(eligible.isEmpty()) { toast("Completa una grabación para poder comparar sus fragmentos");return }
  editorialChoices("Grabación que quieres reparar",eligible.map { it.label }) { index ->
   val voice=eligible[index]
   val parts=completedNeuralParts(book.folder,voice.id)
   val chunks=readFragmentTexts(File(parts,"chunks.json"))
   if(chunks==null) { toast("No se pudieron abrir los fragmentos");return@editorialChoices }
   editorialChoices("Regenerar fragmento",chunks.mapIndexed { n,text -> "${n+1}. $text" }) { fragment ->
    if(FragmentReview.at(parts,fragment).candidate.isFile) compareFragment(book,voice.id,fragment)
    else if(voice.id==ZONOS_LAB_ID) startConversion(book,voice.id,fragment)
    else editorialChoices("Ritmo de la propuesta",RetakeCadence.entries.map { it.label },0) { cadence ->
     startConversion(book,voice.id,fragment,retake=RetakeCadence.entries[cadence])
    }
   }
  }
 }

 private fun compareFragment(book:LibraryBook,voice:Int,fragment:Int) {
  if(fragment<0 || ConversionJobs.activeBook==book.id) return
  val review=FragmentReview.at(completedNeuralParts(book.folder,voice),fragment)
  work.execute {
   val okay=review.verify()
   runOnUiThread {
    if(isDestroyed || isFinishing) return@runOnUiThread
    if(!okay) { toast("La comparación ya no coincide con la grabación");return@runOnUiThread }
    val panel=column().apply { setPadding(dp(16),dp(8),dp(16),dp(12)) }
    label(panel,"Fragmento ${fragment+1}",21)
    label(panel,"Escucha ambas versiones antes de aplicar el reemplazo.",14)
    actionButton(panel,"Escuchar original") { preview.playExisting(review.original) }
    actionButton(panel,"Escuchar propuesta") { preview.playExisting(review.candidate) }
    actionButton(panel,"Detener muestra") { preview.stop("Muestra detenida") }
    selectorStatus=label(panel,"",14)
    val dialog=editorialBuilder().setTitle("Comparar fragmentos").setView(dialogScroll(panel))
     .setNegativeButton("Cerrar",null)
     .setNeutralButton("Descartar propuesta") { _,_ ->
      if(ConversionJobs.activeBook!=book.id) {
       review.discard()
       if(jobs.read(book.id)?.let { it.stage==ConversionStage.REVIEW && it.voice==voice && it.fragment==fragment }==true)
        jobs.read(book.id)?.let { jobs.write(book.id,it.copy(stage=ConversionStage.DONE,fragment=-1)) }
       refreshContent()
      }
     }
     .setPositiveButton("Aplicar propuesta") { _,_ -> startConversion(book,voice,fragment,acceptFragment=true) }
     .create()
    dialog.setOnDismissListener { selectorStatus=null;preview.stop() }
    dialog.show()
    styleEditorialDialog(dialog)
   }
  }
 }

 private fun voicesPage() {
  heading(root,"Voces","Explora las voces neuronales disponibles sin conexión.")
  val sampleBox=section(root).apply { background=editorialGradient(navColor(),sand(),26f) }
  label(sampleBox,"Texto de muestra",23)
  val sample=EditText(this).apply {
   hint="Escribe algo para escuchar";typeface=type.sans;textSize=14f
   setText(prefs.getString("sampleText",PREVIEW_TEXT))
   maxLines=4;setTextColor(ink());setHintTextColor(palette.muted)
   background=rounded(sand(),16f,palette.border)
   setPadding(dp(12),dp(10),dp(12),dp(10))
  }
  sampleBox.addView(sample)
  voiceStatus=label(sampleBox,"",13)
  val previewControls=row().also(sampleBox::addView)
  iconButton(previewControls,EditorialIcon.PAUSE,"Pausar muestra") { preview.pause() }
  iconButton(previewControls,EditorialIcon.STOP,"Detener muestra") { preview.stop("Muestra detenida") }
  val groups=availableNarrators(this).filter { it.id>=0 }.sortedBy { it.id!=300 }.groupBy(Narrator::engine)
  val twoColumns=resources.configuration.screenWidthDp>=780
  val lanes=if(twoColumns) {
   val track=row().apply { gravity=Gravity.TOP }.also(root::addView)
   List(2) { index -> column().also { lane ->
    track.addView(lane,LinearLayout.LayoutParams(0,-2,1f).apply { if(index==0) marginEnd=dp(14) })
   } }
  } else listOf(root)
  for((index,group) in groups.entries.withIndex()) {
   val (engine,voices)=group
   val lane=lanes[if(twoColumns && index>=2) 1 else 0]
   val hue=voiceTone(engine)
   val head=headingLine(lane,engine)
   val glyphColor=if(darkTheme) ColorUtils.blendARGB(hue,ink(),.6f) else hue
   head.addView(glyph(EditorialIcon.WAVE,glyphColor,23),LinearLayout.LayoutParams(dp(36),dp(36)))
   for(voice in voices) {
    val card=section(lane)
    val line=row().also(card::addView)
    line.addView(glyph(EditorialIcon.HEADPHONES,ivory,23).apply {
     background=editorialGradient(hue,editorialShade(hue),16f)
    },LinearLayout.LayoutParams(dp(46),dp(46)))
    val copy=column()
    line.addView(copy,LinearLayout.LayoutParams(0,-2,1f).apply { marginStart=dp(11) })
    label(copy,voice.name,23)
    label(copy,voice.details,12)
    val featured=voice==defaultVoice()
    iconButton(line,EditorialIcon.PLAY,"Muestra de ${voice.name}",true) {
     val text=sample.text.toString().trim()
     if(text.length !in 1..260) toast("Escribe entre 1 y 260 caracteres")
     else {
      prefs.edit().putString("sampleText",text).apply()
      preview.request(voice,text)
     }
    }.apply {
     background=editorialRipple(editorialShade(hue),100f,ivory)
     setImageDrawable(EditorialIcon.PLAY.drawable(ivory,dp(22)))
    }
    val choice=row().also(card::addView)
    if(featured) pill(choice,"Voz predeterminada")
    else actionButton(choice,"Elegir voz") {
     prefs.edit().putInt("defaultNarrator",voice.id).apply()
     showPage(Page.VOICES)
    }
   }
  }
  updatePreview()
 }
 private fun voiceTone(engine:String) = when(engine) {
  "PocketTTS" -> 0xff31584a.toInt()
  "Kokoro" -> 0xff8a534b.toInt()
  "Piper" -> 0xff40587b.toInt()
  else -> 0xff75583a.toInt()
 }
 private fun updatePreview() {
  val state=preview.state.takeIf(String::isNotBlank)?.let { text ->
   listOfNotNull(narrator(preview.voice)?.label,text).joinToString(" · ")
  }.orEmpty()
  voiceStatus?.let { it.text=state;it.accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE }
  selectorStatus?.text=state
 }
 private fun extractDocxCover(document:File,output:File) {
  runCatching {
   java.util.zip.ZipFile(document).use { zip ->
    val entry=listOf("docProps/thumbnail.jpeg","docProps/thumbnail.jpg","docProps/thumbnail.png")
     .firstNotNullOfOrNull(zip::getEntry)?.takeIf { it.size in 1..4_000_000 } ?: return
    val bounds=android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds=true }
    zip.getInputStream(entry).use { android.graphics.BitmapFactory.decodeStream(it,null,bounds) }
    if(bounds.outWidth<=0 || bounds.outHeight<=0) return
    var sample=1
    while(maxOf(bounds.outWidth,bounds.outHeight).toLong()>720L*sample) sample*=2
    val bitmap=zip.getInputStream(entry).use {
     android.graphics.BitmapFactory.decodeStream(it,null,android.graphics.BitmapFactory.Options().apply { inSampleSize=sample })
    } ?: return
    try { output.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) } }
    finally { bitmap.recycle() }
   }
  }
 }

 private fun chooseCustomCover(book:LibraryBook) {
  coverTarget=book.id
  startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*")
   .addCategory(Intent.CATEGORY_OPENABLE),15)
 }
 private fun storeCover(book:LibraryBook,uri:android.net.Uri) {
  work.execute {
   val result=runCatching {
    val bounds=android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds=true }
    (contentResolver.openInputStream(uri) ?: error("No se pudo abrir la imagen")).use {
     android.graphics.BitmapFactory.decodeStream(it,null,bounds)
    }
    require(bounds.outWidth>0 && bounds.outHeight>0) { "Formato de portada inválido" }
    var sample=1
    while(maxOf(bounds.outWidth,bounds.outHeight).toLong()>1280L*sample) sample*=2
    val bitmap=(contentResolver.openInputStream(uri) ?: error("No se pudo abrir la imagen")).use {
     android.graphics.BitmapFactory.decodeStream(it,null,android.graphics.BitmapFactory.Options().apply { inSampleSize=sample })
    } ?: error("Imagen dañada")
    var target:File?=null
    try {
     target=File.createTempFile("cover-", ".tmp",book.folder)
     target.outputStream().use { require(bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG,90,it)) }
     require(target.renameTo(File(book.folder,"custom-cover.jpg"))) { "No se pudo guardar la portada" }
    } finally { bitmap.recycle();target?.delete() }
   }
   refresh.post { if(!isDestroyed) { result.exceptionOrNull()?.let { toast(it.message ?: "Portada no disponible") };refreshContent() } }
  }
 }

 private fun linkedBook(folder:File,key:String):LibraryBook?=runCatching {
  val id=File(folder,key).readText()
  if(!bookIdPattern.matches(id)) null else libraryBook(File(docs,id))
 }.getOrNull()

 private fun exportText(book:LibraryBook) {
  exportFile=File(book.folder,"text")
  startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).setType("text/plain")
   .putExtra(Intent.EXTRA_TITLE,"${book.title}.txt").addCategory(Intent.CATEGORY_OPENABLE),13)
 }
 private val shelfColors get()=intArrayOf(0xff31584a.toInt(),0xff784652.toInt(),0xff40587b.toInt(),
  0xff845a37.toInt(),0xff87534b.toInt())
 private val shelfIcons get()=listOf(EditorialIcon.SHELF,EditorialIcon.BOOK,EditorialIcon.HEADPHONES,EditorialIcon.HEART)
 private fun collectionOf(book:LibraryBook)=shelves.assignment(book)
 private fun chooseCollection()=showPage(Page.COLLECTIONS)

 private fun shelfStrip(books:List<LibraryBook>,parent:LinearLayout,vertical:Boolean=false) {
  val head=headingLine(parent,"Colecciones")
  iconButton(head,EditorialIcon.NEXT,"Ver colecciones",action=::chooseCollection)
  val list=if(vertical) column().also(parent::addView) else {
   val horizontal=HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled=false }
   parent.addView(horizontal,LinearLayout.LayoutParams(-1,-2))
   row().also(horizontal::addView)
  }
  val catalog=shelves.list(books)
  if(catalog.isEmpty()) {
   actionButton(list,"Crear colección") { editShelf(null) }
   return
  }
  for(shelf in catalog.take(if(vertical) 4 else 8)) shelfTile(list,shelf,books.count { collectionOf(it)==shelf.name },!vertical)
 }

 private fun shelfTile(parent:LinearLayout,shelf:EditorialShelf,count:Int,strip:Boolean) {
  val tint=shelfColors[Math.floorMod(shelf.color,shelfColors.size)]
  val tile=row().apply {
   background=editorialRipple(ColorUtils.blendARGB(sand(),tint,if(darkTheme) .25f else .11f),20f,palette.accent)
   setPadding(dp(12),dp(10),dp(8),dp(10))
   isFocusable=true
   setOnClickListener { activeCollection=shelf.name;showPage(Page.LIBRARY) }
  }
  parent.addView(tile,LinearLayout.LayoutParams(if(strip) dp(204) else -1,-2).apply {
   if(strip) marginEnd=dp(10) else bottomMargin=dp(11)
  })
  tile.addView(glyph(shelfIcons[Math.floorMod(shelf.icon,shelfIcons.size)],ivory,24).apply {
   background=editorialGradient(tint,editorialShade(tint),13f)
  },LinearLayout.LayoutParams(dp(46),dp(46)))
  val copy=column()
  tile.addView(copy,LinearLayout.LayoutParams(0,-2,1f).apply { marginStart=dp(10) })
  label(copy,shelf.name,if(strip) 17 else 23).apply { maxLines=2;ellipsize=TextUtils.TruncateAt.END }
  label(copy,if(count==1) "1 libro" else "$count libros",12)
  if(!strip) iconButton(tile,EditorialIcon.MORE,"Editar colección ${shelf.name}") { editShelf(shelf) }
 }

 private fun collectionsPage() {
  detailsHeader("Biblioteca",Page.LIBRARY)
  val head=headingLine(root,"Colecciones")
  button(head,"Nueva colección") { editShelf(null) }
  val books=booksIn(docs)
  val collectionList=shelves.list(books)
  if(collectionList.isEmpty()) {
   section(root).also {
    it.addView(glyph(EditorialIcon.SHELF,palette.accent,45),LinearLayout.LayoutParams(dp(60),dp(60)))
    label(it,"Organiza tu estantería",25)
    label(it,"Agrupa los libros por tema, autor o próxima lectura.",14)
   }
  }
  if(activeCollection!=null) actionButton(root,"Ver toda la biblioteca") { activeCollection=null;showPage(Page.LIBRARY) }
  for(shelf in collectionList) shelfTile(root,shelf,books.count { collectionOf(it)==shelf.name },false)
 }

 private fun editShelf(existing:EditorialShelf?,book:LibraryBook?=null) {
  val panel=column().apply { setPadding(dp(20),dp(10),dp(20),dp(12)) }
  val name=formInput("Nombre de la colección",existing?.name.orEmpty())
  panel.addView(name)
  val colors=listOf("Bosque","Borgoña","Tinta azul","Nogal","Terracota")
  val icons=listOf("Estantería","Libro","Auriculares","Corazón")
  var color=(existing?.color ?: 0).coerceIn(colors.indices)
  var icon=(existing?.icon ?: 0).coerceIn(icons.indices)
  lateinit var colorButton:Button
  lateinit var iconButton:Button
  colorButton=actionButton(panel,"Color · ${colors[color]}") {
   editorialChoices("Color de la colección",colors,color) {
    color=it;colorButton.text="Color · ${colors[it]}"
   }
  }
  iconButton=actionButton(panel,"Icono · ${icons[icon]}") {
   editorialChoices("Icono de la colección",icons,icon) {
    icon=it;iconButton.text="Icono · ${icons[it]}"
   }
  }
  val dialog=editorialBuilder().setTitle(if(existing==null) "Nueva colección" else "Editar colección")
   .setView(panel).setPositiveButton("Guardar",null).setNegativeButton("Cancelar",null).create()
  dialog.setOnShowListener {
   styleEditorialDialog(dialog)
   dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
    val value=name.text.toString().trim().take(80)
    val books=booksIn(docs)
    if(value.isBlank()) name.error="Escribe un nombre"
    else if(shelves.list(books).any { it.name.equals(value,true) && it.name!=existing?.name }) name.error="Ya existe una colección con ese nombre"
    else {
     shelves.save(EditorialShelf(value,color,icon),existing?.name,books)
     if(existing!=null && activeCollection==existing.name) activeCollection=value
     book?.let { shelves.assign(it,value) }
     dialog.dismiss();refreshContent()
    }
   }
  }
  dialog.show()
 }

 private fun editCollection(book:LibraryBook) {
  val labels=shelves.list(booksIn(docs)).map(EditorialShelf::name)
  val choices=labels+listOf("Nueva colección","Quitar de colección")
  editorialBuilder().setTitle("Colección de «${book.title}»").setItems(choices.toTypedArray()) { _,index ->
   if(index==labels.size) editShelf(null,book)
   else { shelves.assign(book,labels.getOrNull(index));refreshContent() }
  }.show()
 }
 private fun settingsPage() {
  heading(root,"Ajustes","Personaliza la lectura, las voces y el ambiente.")
  val lanes=if(resources.configuration.screenWidthDp>=840) {
   val track=row().apply { gravity=Gravity.TOP }
   root.addView(track,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(12) })
   List(2) { index ->
    column().also { lane ->
     track.addView(lane,LinearLayout.LayoutParams(0,-2,1f).apply { if(index==0) marginEnd=dp(16) })
    }
   }
  } else listOf(root)
  var nextSection=0
  fun settingsSection()=section(lanes[nextSection++%lanes.size])
  settingsSection().also { block ->
   label(block,"Apariencia",23)
   val choices=arrayOf("Biblioteca Contemporánea","Biblioteca clásica","Oxford","Biblioteca nocturna","Pergamino")
   val keys=arrayOf("contemporary","classic","oxford","night","parchment")
   val current=keys.indexOf(appearance).coerceAtLeast(0)
   pill(block,choices[current])
   actionButton(block,"Ambiente de biblioteca") {
    editorialBuilder().setTitle("Ambiente de biblioteca")
     .setSingleChoiceItems(choices,current) { dialog,index ->
      prefs.edit().putString("libraryAmbience",keys[index]).apply();dialog.dismiss();recreate()
     }.show()
   }
   actionButton(block,"Tema claro, oscuro o automático") {
    val modes=arrayOf("Claro","Oscuro","Automático")
    val keys=arrayOf("light","dark","system")
    editorialBuilder().setTitle("Apariencia").setItems(modes) { _,index ->
     prefs.edit().putString("appearance",keys[index]).apply();recreate()
    }.show()
   }
  }
  settingsSection().also { block ->
   label(block,"Voz y narración",23)
   actionButton(block,"Predeterminada · ${defaultVoice().label}") {
    val narrators=availableNarrators(this)
    editorialBuilder().setTitle("Voz predeterminada")
     .setItems(narrators.map { it.label }.toTypedArray()) { _,index ->
      prefs.edit().putInt("defaultNarrator",narrators[index].id).apply();showPage(Page.SETTINGS)
     }.show()
   }
   actionButton(block,"Narración · ${currentNarration().label}") {
    editorialBuilder().setTitle("Perfil de narración")
     .setSingleChoiceItems(NarrationProfile.entries.map { it.label }.toTypedArray(),currentNarration().ordinal) { dialog,index ->
      prefs.edit().putString("narrationProfile",NarrationProfile.entries[index].name).apply()
      dialog.dismiss();showPage(Page.SETTINGS)
     }.show()
   }
   actionButton(block,"PocketTTS · ${currentPocketMode().label}") {
    editorialBuilder().setTitle("Hilos de PocketTTS")
     .setSingleChoiceItems(PocketMode.entries.map { it.label }.toTypedArray(),currentPocketMode().ordinal) { dialog,index ->
      prefs.edit().putString("pocketMode",PocketMode.entries[index].name).apply()
      dialog.dismiss();showPage(Page.SETTINGS)
     }.show()
   }
   actionButton(block,"Conversión · ${currentConversionMode().label}") {
    chooseConversionMode(currentConversionMode()) { mode ->
     prefs.edit().putString("conversionMode",mode.name).apply()
     refreshContent()
    }
   }
   actionButton(block,"Diccionario de pronunciación") { dictionary() }
  }
  settingsSection().also { block ->
   label(block,"Reproducción",23)
   actionButton(block,"Velocidad",false,::playbackSpeed)
   actionButton(block,"Temporizador",false,::playbackTimer)
  }
  settingsSection().also { block ->
   label(block,"Referencias vocales",23)
   actionButton(block,"Importar WAV para PocketTTS",false,::importReference)
   val reference=File(filesDir,"pocket-reference.wav")
   actionButton(block,"Restaurar referencia predeterminada") {
    editorialBuilder().setTitle("¿Restaurar la referencia Alex?")
     .setMessage("Las grabaciones ya creadas se conservan. Las próximas conversiones usarán la referencia integrada.")
     .setPositiveButton("Restaurar") { _,_->
      if(ConversionJobs.activeBook!=null) toast("Espera a que termine la conversión")
      else {
       preview.stop()
       if(reference.delete() || !reference.exists()) showPage(Page.SETTINGS)
       else toast("No se pudo restaurar la referencia")
      }
     }.setNegativeButton("Cancelar",null).show()
   }.isEnabled=reference.isFile
  }
  settingsSection().also { block ->
   label(block,"Almacenamiento y rendimiento",23)
   actionButton(block,"Cola de conversión") { showPage(Page.QUEUE) }
   actionButton(block,"Uso de almacenamiento",false,::showStorage)
   actionButton(block,"Laboratorio de diagnóstico",false,::showEnduranceLab)
   label(block,"Espacio libre · ${android.text.format.Formatter.formatFileSize(this,filesDir.usableSpace)}",14)
   actionButton(block,"Limpiar archivos temporales") {
    editorialBuilder().setTitle("¿Limpiar archivos temporales?")
     .setMessage("Se revisarán la caché de muestras y los archivos de unión antiguos. Los libros y sus grabaciones se conservan.")
     .setPositiveButton("Limpiar") { _,_ -> cleanTemporaryAudio() }
     .setNegativeButton("Cancelar",null).show()
   }
  }
  settingsSection().also { block ->
   label(block,"Licencias e información",23)
   label(block,"VoxNatural AI · 3.0-beta4 · ${if(USES_ESPEAK_DATA) "Sherpa 1.13.8" else "Sherpa 2.0.1 con UNAM-G2P"}",14)
   actionButton(block,"Licencias y atribuciones",false,::showLicenses)
  }
 }
 private fun cleanTemporaryAudio() {
  preview.stop()
  work.execute {
   val cutoff=System.currentTimeMillis()-60*60*1000
   var removed=0L
   fun remove(file:File) {
    if(file.isFile && file.lastModified()<cutoff) {
     val size=file.length()
     if(file.delete()) removed+=size
    }
   }
   if(synthesisLock.tryLock()) {
    try {
     File(cacheDir,"voice-preview").listFiles()?.filter { it.name.startsWith("sample-") }?.forEach(::remove)
     docs.listFiles()?.filter { it.isDirectory && it.name!=ConversionJobs.activeBook }?.forEach { folder ->
      remove(File(folder,"audio.tmp"))
      remove(File(folder,"audio.mp3.tmp"))
     folder.listFiles()?.filter { it.name.endsWith(".merge.tmp") }?.forEach(::remove)
     }
    } finally { synthesisLock.unlock() }
   }
   refresh.post {
    if(!isDestroyed) toast(if(removed>0) "Liberado: ${android.text.format.Formatter.formatFileSize(this,removed)}"
     else "Sin archivos temporales antiguos disponibles para limpiar")
   }
  }
 }

 private fun showEnduranceLab() {
  val panel=column().apply { setPadding(dp(20),dp(4),dp(20),dp(12)) }
  label(panel,"Piper · DaveFX",18)
  label(panel,"Las duraciones son objetivos. El informe guarda la duración real, el rendimiento y las interrupciones. El material de prueba se guarda aparte de tu biblioteca.",14)
  val labJobs=ConversionJobs(this)
  val rows=EnduranceCase.entries.map { test ->
   val status=label(panel,"${test.minutes} min",15)
   val control=actionButton(panel,"Iniciar") {
    val active=ConversionJobs.activeBook
    when {
     active==test.id -> startService(Intent(this,ConvertService::class.java)
      .setAction(ConvertService.PAUSE).putExtra("id",test.id))
     active!=null -> toast("Hay otra conversión en curso")
     labJobs.read(test.id)?.stage==ConversionStage.DONE -> {
      editorialBuilder().setTitle("¿Repetir la prueba de ${test.minutes} min?")
       .setMessage("Se reemplazarán los fragmentos y el audio de esta prueba. Se conservarán sus informes.")
       .setPositiveButton("Repetir") { _,_->startEndurance(test,repeat=true) }
       .setNegativeButton("Cancelar",null).show()
     }
     else -> startEndurance(test,repeat=false)
    }
   }
   Triple(test,status,control)
  }
  actionButton(panel,"Exportar resultados JSON") {
   startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/json")
    .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"VoxNatural-diagnostico.json"),ENDURANCE_EXPORT_REQUEST)
  }
  val dialog=editorialBuilder().setTitle("Laboratorio de diagnóstico").setView(dialogScroll(panel))
   .setPositiveButton("Cerrar",null).create()
  val update=object:Runnable {
   override fun run() {
    if(isDestroyed || !dialog.isShowing) return
    for((test,status,control) in rows) {
     val job=labJobs.read(test.id)
     val active=ConversionJobs.activeBook
     status.text=listOfNotNull("${test.minutes} min",job?.stage?.label,job?.percent?.let { "$it %" }).joinToString(" · ")
     control.text=when {
      active==test.id -> "Pausar"
      job?.stage==ConversionStage.DONE -> "Repetir"
      job!=null -> "Reanudar"
      else -> "Iniciar"
     }
     control.isEnabled=(active==null || active==test.id) && job?.stage!=ConversionStage.STOPPING
    }
    refresh.postDelayed(this,1000)
   }
  }
  dialog.setOnDismissListener { refresh.removeCallbacks(update) }
  dialog.show()
  update.run()
 }

 private fun startEndurance(test:EnduranceCase,repeat:Boolean) {
  if(ConversionJobs.activeBook!=null) return
  preview.stop()
  try {
   if(repeat) {
    val folder=test.folder(this)
    folder.listFiles().orEmpty().filter { it.name.startsWith("audio-") || it.name.startsWith("neural-parts") ||
     it.name.startsWith("parts-index-") || it.name.startsWith("completed-index-") }.forEach {
     check(it.deleteRecursively()) { "No se pudo limpiar el audio de la prueba" }
    }
   }
   test.prepare(this)
   startForegroundService(Intent(this,ConvertService::class.java).setAction(ConvertService.RUN_ENDURANCE)
    .putExtra("id",test.id))
  } catch(error:Exception) {
   toast(error.message ?: "No se pudo iniciar la prueba")
  }
 }

 private fun showStorage() {
  work.execute {
   val measured=runCatching { StorageInventory.read(this) }
   refresh.post {
    if(isDestroyed || page!=Page.SETTINGS) return@post
    val storage=measured.getOrNull()
    if(storage==null) { toast("No se pudo medir el almacenamiento");return@post }
    fun display(bytes:Long)=android.text.format.Formatter.formatFileSize(this,bytes)
    val panel=column().apply { setPadding(dp(20),dp(8),dp(20),dp(12)) }
    val rows=listOf(
     "Aplicación y dependencias" to storage.apk,
     "Modelos dentro de la aplicación" to storage.embeddedModels,
     "Modelos extraídos para síntesis" to storage.extractedModels,
     "Bibliotecas nativas extraídas" to storage.nativeLibraries,
     "Configuración, referencias y diccionarios" to storage.support,
     "Caché y temporales" to storage.cache,
     "Documentos personales" to storage.documents,
     "Audios y fragmentos" to storage.audio,
     "Espacio disponible" to storage.free
    )
    label(panel,"${display(storage.required)} de ${display(MAX_INSTALLED_BYTES)}",24)
    label(panel,"Los modelos empaquetados están incluidos en el tamaño de la aplicación.",14)
    rows.forEach { (name,bytes) -> label(panel,"$name · ${display(bytes)}",15) }
    editorialBuilder().setTitle("Uso de almacenamiento").setView(dialogScroll(panel))
     .setPositiveButton("Cerrar",null).show()
   }
  }
 }

 private fun importReference() {
  editorialBuilder().setTitle("Referencia autorizada")
   .setMessage("Usa tu propia voz o una grabación con permiso explícito para síntesis. WAV PCM mono de 3 a 20 segundos.")
   .setPositiveButton("Tengo autorización") { _,_->
    startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("audio/*").addCategory(Intent.CATEGORY_OPENABLE),12)
   }.setNegativeButton("Cancelar",null).show()
 }
 private fun showLicenses() {
  val bundled=assets.list("licenses").orEmpty().map { "licenses/$it" }
  val models=listOf("kokoro/LICENSE","piper/MODEL_CARD","pocket/LICENSE","pocket/VOICE-NOTICE.txt","supertonic/LICENSE")
  val paths=bundled+models
  editorialBuilder().setTitle("Licencias y atribuciones").setItems(paths.toTypedArray()) { _,index ->
   val path=paths[index]
   val text=runCatching { assets.open(path).bufferedReader().use { it.readText() } }.getOrElse { "No disponible" }
   val panel=column().apply { setPadding(dp(16),dp(8),dp(16),dp(8)) }
   label(panel,text,14).setTextIsSelectable(true)
   editorialBuilder().setTitle(path.substringAfterLast('/')).setView(dialogScroll(panel)).setPositiveButton("Cerrar",null).show()
  }.show()
 }
 private fun editorialTheme()=if(darkTheme) android.R.style.Theme_Material_Dialog_Alert
  else android.R.style.Theme_Material_Light_Dialog_Alert

 private fun editorialBuilder():AlertDialog.Builder=object:AlertDialog.Builder(this,editorialTheme()) {
  override fun show():AlertDialog=super.show().also(::styleEditorialDialog)
  override fun setItems(items:Array<out CharSequence>?,listener:android.content.DialogInterface.OnClickListener?):AlertDialog.Builder =
   if(items==null) super.setItems(items,listener) else setAdapter(editorialAdapter(items.toList(),-1),listener)

  override fun setSingleChoiceItems(items:Array<out CharSequence>?,selected:Int,
   listener:android.content.DialogInterface.OnClickListener?):AlertDialog.Builder =
   if(items==null) this
   else setSingleChoiceItems(editorialAdapter(items.toList(),selected),selected,listener)
 }

 private fun styleEditorialDialog(dialog:AlertDialog) {
  val window=dialog.window ?: return
  val bounds=if(android.os.Build.VERSION.SDK_INT>=30) {
   val metrics=windowManager.currentWindowMetrics
   val insets=metrics.windowInsets.getInsetsIgnoringVisibility(
    android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
   metrics.bounds.width()-insets.left-insets.right
  } else resources.displayMetrics.widthPixels
  window.setBackgroundDrawable(window.decorView.rounded(sand(),24f,palette.border))
  window.setLayout(minOf(dp(540),(bounds-dp(32)).coerceAtLeast(1)),-2)
  listOf(AlertDialog.BUTTON_POSITIVE,AlertDialog.BUTTON_NEGATIVE,AlertDialog.BUTTON_NEUTRAL).forEach { which ->
   dialog.getButton(which)?.apply {
    isAllCaps=false
    typeface=type.bold
    setTextColor(palette.accent)
    minimumHeight=dp(48)
   }
  }
  val titleId=resources.getIdentifier("alertTitle","id","android")
  if(titleId!=0) dialog.findViewById<TextView>(titleId)?.apply {
   typeface=type.serif
   setTextColor(ink())
   textSize=23f
  }
 }

 private fun editorialAdapter(items:List<CharSequence>,selected:Int):ArrayAdapter<CharSequence> =
  object:ArrayAdapter<CharSequence>(this,android.R.layout.simple_list_item_single_choice,items) {
   override fun getView(position:Int,convertView:View?,parent:android.view.ViewGroup):View {
    val active=position==selected
    return (convertView as? CheckedTextView ?: CheckedTextView(this@MainActivity)).apply {
     id=android.R.id.text1
     text=items[position]
     isChecked=active
     typeface=if(active) type.bold else type.sans
     textSize=15f
     gravity=Gravity.START or Gravity.CENTER_VERTICAL
     minHeight=dp(48)
     setTextColor(if(active) palette.onAccent else ink())
     background=editorialRipple(if(active) palette.accent else sand(),12f,palette.accent)
     setPadding(dp(18),dp(8),dp(18),dp(8))
    }
   }
  }

 private fun editorialChoices(title:String,items:List<String>,selected:Int=-1,choose:(Int)->Unit) {
  editorialBuilder().setTitle(title).setSingleChoiceItems(editorialAdapter(items,selected),selected) { dialog,index ->
   dialog.dismiss()
   choose(index)
  }.setNegativeButton("Cerrar",null).show()
 }

 private fun formInput(prompt:String,initial:String?=null,multiline:Boolean=false)=EditText(this).apply {
  hint=prompt
  setText(initial)
  setSingleLine(!multiline)
  typeface=type.sans
  textSize=15f
  setTextColor(ink())
  setHintTextColor(palette.muted)
  minHeight=dp(48)
  setPadding(dp(12),dp(8),dp(12),dp(8))
  background=rounded(sand(),14f,palette.border)
 }

 private fun formPanel(vararg fields:View)=column().apply {
  setPadding(dp(16),dp(8),dp(16),dp(12))
  fields.forEach { field -> addView(field,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(8) }) }
 }

 private fun dialogScroll(panel: View)=ScrollView(this).apply { setBackgroundColor(sand());addView(panel) }

 companion object {
  private const val PREVIEW_TEXT="La mañana llegó lentamente. —¿Qué encontraremos al otro lado? —preguntó Ana. Hizo una pausa y sonrió."
 }

 private fun readerDialog(book:File,panel:LinearLayout):Dialog {
  val theme=if(darkTheme) android.R.style.Theme_Material_NoActionBar else android.R.style.Theme_Material_Light_NoActionBar
  val dialog=Dialog(this,theme)
  dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
  dialog.setContentView(panel)
  val heading=row().apply { background=rounded(sand(),16f,palette.border) }
  panel.addView(heading)
  iconButton(heading,EditorialIcon.BACK,"Cerrar lector") { dialog.dismiss() }
  val title=libraryBook(book)?.title ?: File(book,"name").readText()
  label(heading,title,21).apply {
   layoutParams=LinearLayout.LayoutParams(0,-2,1f).apply { marginEnd=dp(12) }
   maxLines=2
   ellipsize=TextUtils.TruncateAt.END
   ViewCompat.setAccessibilityHeading(this,true)
  }
  return dialog
 }

 private fun Dialog.presentReader(panel:LinearLayout,onClose:()->Unit={}) {
  setOnDismissListener {
   if(activeReader===this) activeReader=null
   onClose()
   if(!isFinishing && !isDestroyed && !isChangingConfigurations) refreshContent()
  }
  show()
  activeReader=this
  window?.setLayout(-1,-1)
  window?.applyBookInsets(panel,darkTheme)
 }

 private fun readPdf(f:File){
  var opened:android.graphics.pdf.PdfRenderer?=null
  try{
   val descriptor=android.os.ParcelFileDescriptor.open(File(f,"original"),android.os.ParcelFileDescriptor.MODE_READ_ONLY)
   val renderer=try { android.graphics.pdf.PdfRenderer(descriptor) }
    catch(error:Exception) { descriptor.close();throw error }
   opened=renderer
   val prefs=this.prefs;var page=prefs.getInt("read:"+f.name,0).coerceIn(0,renderer.pageCount-1)
   var dual=false
   val panel=column().apply{setBackgroundColor(paper());setPadding(dp(16),dp(8),dp(16),dp(8))}
   val dialog=readerDialog(f,panel)
   val stats=label(panel,"",16)
   val spread=LinearLayout(this).apply{orientation=0};panel.addView(spread,LinearLayout.LayoutParams(-1,0,1f))
   val images=List(2){ImageView(this).apply{adjustViewBounds=true;scaleType=ImageView.ScaleType.FIT_CENTER;spread.addView(this,LinearLayout.LayoutParams(0,-1,1f))}}
   fun update(){
    for(i in images.indices){val v=images[i];v.setImageDrawable(null);val n=page+i;v.visibility=if((i==0||dual)&&n<renderer.pageCount)android.view.View.VISIBLE else android.view.View.GONE
     if(v.visibility==android.view.View.VISIBLE)renderer.openPage(n).use{p->val scale=minOf(2f,1600f/maxOf(p.width,p.height));val bmp=android.graphics.Bitmap.createBitmap((p.width*scale).toInt().coerceAtLeast(1),(p.height*scale).toInt().coerceAtLeast(1),android.graphics.Bitmap.Config.ARGB_8888);bmp.eraseColor(Color.WHITE);p.render(bmp,null,null,android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);v.setImageBitmap(bmp)}
    }
    stats.text="Página ${page+1} de ${renderer.pageCount}";prefs.edit().putInt("read:"+f.name,page).putInt("pages:"+f.name,renderer.pageCount).apply()
   }
   val controls=row().also(panel::addView)
   actionButton(controls,"Anterior"){page=(page-if(dual)2 else 1).coerceAtLeast(0);update()}
   actionButton(controls,"Siguiente",filled=true){page=(page+if(dual)2 else 1).coerceAtMost(renderer.pageCount-1);update()}
   val tools=row().also(panel::addView)
   actionButton(tools,"Vista"){dual=!dual;update()}
   actionButton(tools,"Marcador") {
    editorialChoices("Marcador de lectura",listOf("Guardar posición","Ir al marcador")) { choice ->
     if(choice==0) {prefs.edit().putInt("mark:"+f.name,page).apply();toast("Marcador guardado")}
     else {page=prefs.getInt("mark:"+f.name,page).coerceIn(0,renderer.pageCount-1);update()}
    }
   }
   update()
   dialog.presentReader(panel,renderer::close)
  }catch(e:Exception){opened?.close();toast(e.message?:"No se pudo abrir PDF")}
 }
 private fun readingProgress(f:File):String {
  val total=File(f,"text").length()
  val pos=prefs.getInt("read:"+f.name,0)
  val pages=prefs.getInt("pages:"+f.name,0)
  return if(pages>0)"Página ${pos+1} de $pages · ${((pos+1)*100L/pages).coerceAtMost(100)}%" else if(total>0)"Sin iniciar lectura" else "Sin texto"
 }
 private fun readBook(f:File){
  if(File(f,"name").readText().endsWith(".pdf",true)){readPdf(f);return}
  try{
   val source=File(f,"text").readText()
   val pages=mutableListOf<String>();var start=0
   while(start<source.length){var end=(start+1800).coerceAtMost(source.length);if(end<source.length){val space=source.lastIndexOf(' ',end);if(space>start+900)end=space};pages.add(source.substring(start,end));start=end}
   if(pages.isEmpty()){toast("Sin texto");return}
   val prefs=this.prefs;var index=prefs.getInt("read:"+f.name,0).coerceIn(0,pages.lastIndex)
   var doublePage=false
   val panel=LinearLayout(this).apply{orientation=1;setBackgroundColor(paper());setPadding(dp(16),dp(12),dp(16),dp(12))}
   val dialog=readerDialog(f,panel)
   val stats=label(panel,"",16)
   val bar=ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply{max=pages.size};panel.addView(bar)
   val spread=LinearLayout(this).apply{orientation=0};panel.addView(spread,LinearLayout.LayoutParams(-1,0,1f))
   fun pageView():TextView=TextView(this).apply{typeface=type.serif;setPadding(dp(10),dp(10),dp(10),dp(10));setTextIsSelectable(true)}
   val left=pageView();val right=pageView()
   fun styleReader() {
    val theme=prefs.getString("readerTheme","default")
    val background=when(theme) {"light"->Color.parseColor("#FFFBF4");"sepia"->Color.parseColor("#F1E2C6");"dark"->Color.parseColor("#211A17");else->paper()}
    val foreground=when(theme) {"light","sepia"->Color.parseColor("#50372E");"dark"->Color.parseColor("#F8F2E7");else->ink()}
    panel.setBackgroundColor(background)
    stats.setTextColor(foreground)
    for(view in listOf(left,right)) {
     view.setTextColor(foreground)
     view.textSize=prefs.getFloat("readerSize",18f)
     view.setLineSpacing(0f,prefs.getFloat("readerLineHeight",1.25f))
    }
   }
   styleReader()
   val ls=ScrollView(this).apply{addView(left)};val rs=ScrollView(this).apply{addView(right)}
   spread.addView(ls,LinearLayout.LayoutParams(0,-1,1f));spread.addView(rs,LinearLayout.LayoutParams(0,-1,1f))
   fun update(){left.text=pages[index];right.text=pages.getOrNull(index+1)?:"";rs.visibility=if(doublePage)android.view.View.VISIBLE else android.view.View.GONE;ls.scrollTo(0,0);rs.scrollTo(0,0);stats.text="Página ${index+1} de ${pages.size} · ${pages.size-index-1} restantes";bar.progress=index+1;prefs.edit().putInt("read:"+f.name,index).putInt("pages:"+f.name,pages.size).apply()}
   val controls=LinearLayout(this).apply{orientation=0};panel.addView(controls)
   button(controls,"Anterior"){index=(index-if(doublePage)2 else 1).coerceAtLeast(0);update()}
   button(controls,"Siguiente"){index=(index+if(doublePage)2 else 1).coerceAtMost(pages.lastIndex);update()}
   val tools=row().also(panel::addView)
   actionButton(tools,"Vista") {
    val options=arrayOf("Una / dos páginas","Tema del lector","Tamaño de letra","Interlineado")
    editorialBuilder().setTitle("Visualización").setItems(options) { _,option ->
     when(option) {
      0 -> {doublePage=!doublePage;update()}
      1 -> editorialBuilder().setTitle("Tema del lector").setItems(arrayOf("Usar tema de la app","Claro","Sepia","Oscuro")) { _,n ->
       prefs.edit().putString("readerTheme",arrayOf("default","light","sepia","dark")[n]).apply();styleReader()
      }.show()
      2 -> editorialBuilder().setTitle("Tamaño de letra").setItems(arrayOf("16 sp","18 sp","22 sp","26 sp","32 sp")) { _,n ->
       prefs.edit().putFloat("readerSize",floatArrayOf(16f,18f,22f,26f,32f)[n]).apply();styleReader()
      }.show()
      3 -> editorialBuilder().setTitle("Interlineado").setItems(arrayOf("Compacto","Cómodo","Amplio")) { _,n ->
       prefs.edit().putFloat("readerLineHeight",floatArrayOf(1.1f,1.25f,1.5f)[n]).apply();styleReader()
      }.show()
     }
    }.show()
   }
   actionButton(tools,"Buscar"){val q=formInput("Palabra o frase");editorialBuilder().setTitle("Buscar en libro").setView(formPanel(q)).setPositiveButton("Buscar"){_,_->val term=q.text.toString().trim();val found=if(term.isEmpty())-1 else pages.indices.firstOrNull{pages[it].contains(term,true)}?:-1;if(found>=0){index=found;update()}else toast("Sin coincidencias")}.setNegativeButton("Cancelar",null).show()}
   val annotations=row().also(panel::addView)
   actionButton(annotations,"Nota"){val key="note:"+f.name+":"+index;val note=formInput("Anotación",prefs.getString(key,""),multiline=true);editorialBuilder().setTitle("Anotación").setView(formPanel(note)).setPositiveButton("Guardar"){_,_->prefs.edit().putString(key,note.text.toString()).apply()}.setNegativeButton("Cancelar",null).show()}
   actionButton(annotations,"Marcador") {
    editorialBuilder().setTitle("Marcador de lectura").setItems(arrayOf("Guardar posición","Ir al marcador")) { _,choice ->
     if(choice==0) {prefs.edit().putInt("mark:"+f.name,index).apply();toast("Marcador guardado")}
     else {index=prefs.getInt("mark:"+f.name,index).coerceIn(0,pages.lastIndex);update()}
    }.show()
   }
   update()
   dialog.presentReader(panel)
  }catch(e:Exception){toast(e.message?:"No se pudo abrir el libro")}
 }

 private fun dictionary(book:LibraryBook?=null) {
  val dictionary=Pronunciation(this)
  val panel=column().apply { setPadding(dp(18),dp(6),dp(18),dp(8)) }
  label(panel,book?.title ?: "Reglas para toda la biblioteca",19)
  label(panel,"La regla afecta las conversiones futuras. El documento se conserva.",14)
  val word=formInput("Término original")
  val spoken=formInput("Pronunciación sugerida")
  panel.addView(word)
  panel.addView(spoken)
  val entries=dictionary.entries(book?.id)
  val terms=entries.keys().asSequence().sorted().toList()
  if(terms.isEmpty()) label(panel,"Aún no hay reglas para este ámbito.",14)
  else actionButton(panel,"Editar una regla") {
   editorialChoices("Reglas guardadas",terms) { index ->
    word.setText(terms[index])
    spoken.setText(entries.getString(terms[index]))
   }
  }
  actionButton(panel,"Escuchar muestra") {
   val voice=defaultVoice()
   val sample=spoken.text.toString().trim()
   if(voice.id<0) toast("Selecciona una voz neuronal para la muestra")
   else if(sample.isEmpty()) spoken.error="Escribe cómo debe sonar"
   else preview.request(voice,sample)
  }
  val dialog=editorialBuilder().setTitle("Diccionario de pronunciación").setView(dialogScroll(panel))
   .setPositiveButton("Guardar",null).setNegativeButton("Cerrar",null).create()
  dialog.setOnDismissListener { preview.stop() }
  dialog.setOnShowListener {
   styleEditorialDialog(dialog)
   dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
    val term=word.text.toString().trim()
    val sample=spoken.text.toString().trim()
    if(term.isBlank()) word.error="Escribe el término original"
    else runCatching { dictionary.save(term,sample,book?.id) }.onSuccess {
     dialog.dismiss()
     toast(if(sample.isEmpty()) "Regla retirada" else "Regla guardada")
    }.onFailure { spoken.error=it.message }
   }
  }
  dialog.show()
 }
 private fun editBook(f:File) {
  val title=formInput("Título",titleOf(f))
  val author=formInput("Autor",authorOf(f))
  editorialBuilder().setTitle("Editar libro").setView(formPanel(title,author)).setPositiveButton("Guardar"){_,_->
   File(f,"title").writeText(title.text.toString())
   File(f,"author").writeText(author.text.toString())
   refreshContent()
  }.setNegativeButton("Cancelar",null).show()
 }

 override fun onActivityResult(request:Int,result:Int,data:Intent?){
  super.onActivityResult(request,result,data)
  if(result!=RESULT_OK) return
  val uri=data?.data?:return
  if(request==ENDURANCE_EXPORT_REQUEST) {
   work.execute {
    val result=runCatching {
     val report=exportEndurance(this).toString(2)
     val out=contentResolver.openOutputStream(uri) ?: error("No se pudo abrir el destino")
     out.bufferedWriter().use { it.write(report) }
    }
    refresh.post {
     if(!isDestroyed) toast(result.exceptionOrNull()?.message ?: "Resultados de diagnóstico guardados")
    }
   }
   return
  }
  if(request==15) {
   coverTarget?.takeIf(bookIdPattern::matches)?.let { libraryBook(File(docs,it)) }?.let { storeCover(it,uri) }
   coverTarget=null
   return
  }
  if(request==11 || request==13){ val source=exportFile; if(source==null||!source.isFile){toast("Selecciona nuevamente el audio");return}; Thread{try{contentResolver.openOutputStream(uri)!!.use{out->source.inputStream().use{it.copyTo(out)}};runOnUiThread{toast(if(request==13) "Texto guardado" else "Audio guardado")}}catch(e:Exception){runOnUiThread{toast(e.message?:"Error")}}}.start(); return }
  if(request==12) {
   if(ConversionJobs.activeBook!=null) { toast("Espera a que termine la conversión");return }
   preview.stop()
   work.execute {
    val result=runCatching {
     val tmp=File.createTempFile("reference-", ".tmp",filesDir)
     try {
      val input=contentResolver.openInputStream(uri) ?: error("No se pudo abrir el WAV")
      input.use { source ->
       tmp.outputStream().use { out ->
        val buffer=ByteArray(8192)
        var size=0
        while(true) {
         val count=source.read(buffer)
         if(count<0) break
         size+=count
         require(size<=4_000_000) { "Referencia demasiado grande" }
         out.write(buffer,0,count)
        }
       }
      }
      PocketReference.read(tmp)
      require(tmp.renameTo(File(filesDir,"pocket-reference.wav"))) { "No se pudo guardar la referencia" }
     } finally { tmp.delete() }
    }
    refresh.post {
     if(!isDestroyed) {
      toast(result.exceptionOrNull()?.message ?: "Referencia autorizada guardada")
      if(page==Page.SETTINGS) refreshContent()
     }
    }
   }
   return
  }
  if(request!=10)return
  Thread {
   var folder:File?=null
   try{
    val display=contentResolver.query(uri,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),null,null,null)
     ?.use { c -> if(c.moveToFirst()) c.getString(0) else null }
    val name=when {
     display?.contains('.')==true -> display
     contentResolver.getType(uri)=="application/epub+zip" -> "${display ?: "Libro"}.epub"
     contentResolver.getType(uri)=="application/pdf" -> "${display ?: "Documento"}.pdf"
     else -> "${display ?: "Documento"}.txt"
    }
    val f=File(docs,UUID.randomUUID().toString()).apply{mkdirs()}; folder=f
    val original=File(f,"original")
    val input=contentResolver.openInputStream(uri) ?: error("No se pudo abrir el documento")
    input.use { source ->
     original.outputStream().buffered().use { output ->
      val buffer=ByteArray(64*1024)
      var copied=0L
      while(true) {
       val count=source.read(buffer)
       if(count<0) break
       copied+=count
       require(copied<=DOCUMENT_BYTES) { "El documento supera 128 MiB" }
       output.write(buffer,0,count)
      }
     }
    }
    val prepared=DocumentText.prepare(original,name)
    File(f,"text").writeText(prepared.text)
    prepared.saveMetadata(f)
    if(name.endsWith(".pdf",true))try{
     android.graphics.pdf.PdfRenderer(android.os.ParcelFileDescriptor.open(original,android.os.ParcelFileDescriptor.MODE_READ_ONLY)).use{r->prefs.edit().putInt("pages:"+f.name,r.pageCount).apply();r.openPage(0).use{p->val bmp=android.graphics.Bitmap.createBitmap(240,(240f*p.height/p.width).toInt().coerceIn(1,600),android.graphics.Bitmap.Config.ARGB_8888);bmp.eraseColor(Color.WHITE);p.render(bmp,null,null,android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);File(f,"cover.png").outputStream().use{bmp.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};bmp.recycle()}}
    }catch(_:Exception){}
    if(name.endsWith(".docx",true)) extractDocxCover(original,File(f,"cover.png"))
    File(f,"name").writeText(name)
    runOnUiThread { if(!isDestroyed){selectBook(f); showPage(Page.LIBRARY)} }
   }catch(e:Exception){folder?.deleteRecursively(); runOnUiThread{toast(e.message?:"Error de importación")}}
  }.start()
 }
}
