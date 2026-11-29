package com.voxnatural.app

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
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
 private enum class Page(val title: String, val icon: String) {
  LIBRARY("Biblioteca", "▤"), PLAYER("Reproductor", "▷"), VOICES("Voces", "◉"), SETTINGS("Ajustes", "⚙")
 }
 private enum class Filter(val label: String) {
  ALL("Todos"), DOCUMENTS("Documentos"), AUDIO("Audiolibros"), PENDING("Pendientes"), FAVORITES("Favoritos")
 }
 private val prefs by lazy { getSharedPreferences(PLAYBACK_PREFS,MODE_PRIVATE) }
 private val docs by lazy { File(filesDir, "library").apply { mkdirs() } }
 private val jobs by lazy { ConversionJobs(this) }
 private val refresh = Handler(Looper.getMainLooper())
 private val work = Executors.newSingleThreadExecutor()
 private lateinit var palette: BookPalette
 private lateinit var root: LinearLayout
 private lateinit var nav: LinearLayout
 private lateinit var scroll: ScrollView
 private lateinit var mini: LinearLayout
 private lateinit var miniTitle: TextView
 private lateinit var miniTime: TextView
 private lateinit var miniProgress: ProgressBar
 private lateinit var miniToggle: Button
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
 private val translationPrefs by lazy { getSharedPreferences("translations",MODE_PRIVATE) }
 private val translationLabels=mutableMapOf<String,TextView>()
 private val observeTranslation=SharedPreferences.OnSharedPreferenceChangeListener { _,key ->
  val notice=key?.let { translationPrefs.getString(it,null) }
  if(notice!=null && page==Page.LIBRARY) {
   if(notice=="Traducción lista") render() else translationLabels[key]?.let { it.text=notice;it.visibility=View.VISIBLE }
  }
 }
 private var search = ""
 private var libraryScroll = 0
 private var voiceStatus: TextView? = null
 private var selectorStatus: TextView? = null
 private var playerBinding: PlayerBinding? = null
 private val durationCache = mutableMapOf<String, Pair<Long, Int>>()
 private val durationLoading = mutableSetOf<String>()
 private data class JobBinding(val stage: ConversionStage, val label: TextView, val progress: ProgressBar?)
 private val jobLabels = mutableMapOf<String, JobBinding>()
 private val jobPrefs by lazy { getSharedPreferences("jobs",MODE_PRIVATE) }
 private val observeJobs=SharedPreferences.OnSharedPreferenceChangeListener { _,key ->
  if(key!=null && key.startsWith("book:") && page==Page.LIBRARY) {
   val id=key.substringAfter(':')
   if(jobs.read(id)?.stage != jobLabels[id]?.stage) render()
   else updateJobLabels()
  }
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
   if(page==Page.LIBRARY) updateJobLabels()
   refresh.postDelayed(this, 1000)
  }
 }

 override fun onCreate(savedInstanceState: Bundle?) {
  super.onCreate(savedInstanceState)
  PDFBoxResourceLoader.init(applicationContext)
  val ambience=prefs.getString("libraryAmbience","classic").orEmpty()
  val dark = ambience=="night" || when (prefs.getString("appearance", if (prefs.contains("dark")) {
   if (prefs.getBoolean("dark", false)) "dark" else "light"
  } else "system")) {
   "dark" -> true
   "light" -> false
   else -> resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
  }
  setTheme(if (dark) android.R.style.Theme_Material_NoActionBar else android.R.style.Theme_Material_Light_NoActionBar)
  palette = BookPalette.forMode(dark,ambience)
  wide = resources.configuration.screenWidthDp >= 680 &&
   resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
  selected = (savedInstanceState?.getString("selectedId") ?: prefs.getString("selectedBook", null))
   ?.let { File(docs, it) }?.takeIf { File(it, "name").isFile }
  exportFile = savedInstanceState?.getString("exportPath")?.let(::File)
  page = savedInstanceState?.getString("page")?.let(Page::valueOf) ?: Page.LIBRARY
  returnPage = savedInstanceState?.getString("returnPage")?.let(Page::valueOf) ?: Page.LIBRARY
  libraryScroll = savedInstanceState?.getInt("libraryScroll") ?: 0
  search = savedInstanceState?.getString("search").orEmpty()
  activeCollection=savedInstanceState?.getString("collection")
  coverTarget=savedInstanceState?.getString("coverTarget")
  filter = savedInstanceState?.getString("filter")?.let(Filter::valueOf) ?: Filter.ALL

  val outer = row().apply { orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL; setBackgroundColor(paper()) }
  nav = if (wide) column() else row()
  nav.tag="vox.navigation"
  nav.setBackgroundColor(sand())
  outer.isFocusableInTouchMode=true
  nav.setPadding(dp(if (wide) 12 else 6), dp(4), dp(if (wide) 12 else 6), dp(4))
  if (wide) outer.addView(nav, LinearLayout.LayoutParams(dp(142), -1))
  val content = column()
  outer.addView(content, if (wide) LinearLayout.LayoutParams(0, -1, 1f) else LinearLayout.LayoutParams(-1, 0, 1f))
  root = column().apply { setPadding(dp(22), dp(14), dp(22), dp(20)) }
  scroll = ScrollView(this).apply { isFillViewport = true; addView(root); clipToPadding = false }
  content.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
  createMini(content)
  if (!wide) outer.addView(nav, LinearLayout.LayoutParams(-1, -2))
  for (section in Page.entries) {
   val tab = TextView(this).apply {
    minHeight = dp(54)
    gravity = Gravity.CENTER
    textSize = 12f
    text = "${section.icon}\n${section.title}"
    isClickable = true
    isFocusable = true
    setOnClickListener { if (section != page) showPage(section) }
   }
   nav.addView(tab, if (wide) LinearLayout.LayoutParams(-1, -2) else LinearLayout.LayoutParams(0,-2,1f))
  }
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
  translationPrefs.registerOnSharedPreferenceChangeListener(observeTranslation)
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
  translationPrefs.unregisterOnSharedPreferenceChangeListener(observeTranslation)
  if (bound) unbindService(connection)
  bound = false
  playback = null
  super.onStop()
 }
 override fun onDestroy() {
  work.shutdown()
  super.onDestroy()
 }
 @Deprecated("Preserves navigation for Android versions below 33")
 override fun onBackPressed() {
  if (page == Page.PLAYER) showPage(returnPage)
  else if (page != Page.LIBRARY) showPage(Page.LIBRARY)
  else super.onBackPressed()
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
  Page.entries.forEachIndexed { index, item ->
   (nav.getChildAt(index) as TextView).apply {
    isSelected = item == page
    setTextColor(if (isSelected) palette.accent else palette.muted)
    background = if (isSelected) rounded(palette.background, 16f) else null
   }
  }
  when (page) {
   Page.LIBRARY -> libraryPage()
   Page.PLAYER -> playerPage()
   Page.VOICES -> voicesPage()
   Page.SETTINGS -> settingsPage()
  }
  val targetScroll = if (page == Page.LIBRARY) libraryScroll else 0
  scroll.post { if (page == target) scroll.scrollTo(0,targetScroll) }
  if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
   root.animate().cancel()
   root.alpha=.90f
   root.animate().alpha(1f).setDuration(150).start()
  }
  updatePlayback()
 }

 private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()
 private fun ink() = palette.ink
 private fun paper() = palette.background
 private fun sand() = palette.surface
 private fun row() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; orientation = LinearLayout.HORIZONTAL }
 private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
 private fun section(parent: LinearLayout): LinearLayout = column().apply {
  background = rounded(sand(), 20f, palette.border)
  setPadding(dp(16),dp(13),dp(16),dp(13))
  parent.addView(this, LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(12) })
 }
 private fun heading(parent: LinearLayout, text: String, subtitle: String? = null) {
  ViewCompat.setAccessibilityHeading(label(parent,text,36),true)
  subtitle?.let { label(parent,it,15) }
 }
 private fun label(parent: LinearLayout, text: String, size: Int) = TextView(this).apply {
  this.text = text
  textSize = size.toFloat()
  setTextColor(if(size<16) palette.muted else ink())
  if(size>=23) typeface=Typeface.create("serif", Typeface.NORMAL)
  setPadding(0,dp(if(size>=23) 4 else 2),0,dp(if(size>=23) 7 else 3))
  parent.addView(this)
 }
 private fun button(parent: LinearLayout, text: String, action: () -> Unit): Button =
  actionButton(parent,text,true,action)
 private fun actionButton(parent: LinearLayout, text: String, filled: Boolean = false,
                          action: () -> Unit): Button = Button(this).apply {
  this.text = text
  isAllCaps = false
  textSize = 14f
  minHeight = dp(48)
  minimumHeight = dp(48)
  minWidth = dp(48)
  minimumWidth = dp(48)
  stateListAnimator = null
  setPadding(dp(10),dp(5),dp(10),dp(5))
  backgroundTintList = null
  background = android.graphics.drawable.RippleDrawable(
   ColorStateList.valueOf((palette.accent and 0x00ffffff) or 0x22000000),
   rounded(if(filled) palette.accent else palette.surface,14f, if(filled) null else palette.border),null)
  setTextColor(if(filled) palette.onAccent else palette.ink)
  setOnClickListener { action() }
  val horizontal = parent.orientation == LinearLayout.HORIZONTAL
  parent.addView(this, LinearLayout.LayoutParams(if(horizontal) 0 else -1,-2,if(horizontal) 1f else 0f)
   .apply { if(horizontal) marginEnd=dp(4) else topMargin=dp(4) })
 }
 private fun progress(parent: LinearLayout, max: Int = 100) = ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply {
  this.max=max
  progressTintList=ColorStateList.valueOf(palette.accent)
  progressBackgroundTintList=ColorStateList.valueOf(palette.border)
  parent.addView(this,LinearLayout.LayoutParams(-1,dp(9)))
 }
 private fun toast(text: String) { Toast.makeText(this,text,Toast.LENGTH_LONG).show() }
 private fun titleOf(folder: File) = libraryBook(folder)?.title ?: "Documento"
 private fun authorOf(folder: File) = libraryBook(folder)?.author ?: "Autor desconocido"
 private fun selectBook(folder: File) {
  selected = folder
  prefs.edit().putString("selectedBook",folder.name).apply()
 }

 private fun cover(book: LibraryBook, width: Int, height: Int): View {
  val file = File(book.folder,"custom-cover.jpg").takeIf(File::isFile) ?: File(book.folder,"cover.png")
  val bitmap = if (file.isFile) android.graphics.BitmapFactory.decodeFile(file.path) else null
  val bg = root.rounded(palette.accent, 13f).apply {
   if(bitmap==null) {
    val shade=when((book.id.hashCode() and Int.MAX_VALUE)%4) {
     0 -> Color.parseColor("#29483D")
     1 -> Color.parseColor("#745333")
     2 -> Color.parseColor("#50372E")
     else -> Color.parseColor("#925246")
    }
    colors=intArrayOf(shade,Color.parseColor("#382A24"))
    orientation=android.graphics.drawable.GradientDrawable.Orientation.TL_BR
   }
  }
  return if(bitmap!=null) ImageView(this).apply {
   background = bg; clipToOutline=true; scaleType=ImageView.ScaleType.CENTER_CROP
   setImageBitmap(bitmap)
   layoutParams=LinearLayout.LayoutParams(dp(width),dp(height))
   importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
  } else TextView(this).apply {
   text=book.title.take(72)
   maxLines=4
   ellipsize=TextUtils.TruncateAt.END
   textSize=if(width<72) 11f else if(width<120) 15f else 24f
   gravity=Gravity.CENTER
   typeface=Typeface.SERIF
   setTextColor(Color.parseColor("#FFFBF4"))
   background=bg
   setPadding(dp(6),dp(5),dp(6),dp(5))
   layoutParams=LinearLayout.LayoutParams(dp(width),dp(height))
   importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
  }
 }

 private fun libraryPage() {
  heading(root,"Mi biblioteca","VoxNatural AI")
  val commands=row().also(root::addView)
  button(commands,"＋ Importar",::pickDocument)
  actionButton(commands,if(prefs.getBoolean("grid",false)) "Vista de lista" else "Vista de cuadrícula") {
   prefs.edit().putBoolean("grid",!prefs.getBoolean("grid",false)).apply();showPage(Page.LIBRARY)
  }
  val query=EditText(this).apply {
   hint="Buscar por título o autor"
   setSingleLine()
   setTextColor(ink());setHintTextColor(palette.muted)
   background=rounded(sand(),14f,palette.border)
   setPadding(dp(14),dp(10),dp(14),dp(10))
   minHeight=dp(48)
   setText(search)
  }
  root.addView(query,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(12);bottomMargin=dp(6) })
  query.addTextChangedListener(object : TextWatcher {
   override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int) {}
   override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int) { search=s.toString();render() }
   override fun afterTextChanged(s:Editable?) {}
  })
  val options=row().also(root::addView)
  actionButton(options,"Filtro · ${filter.label}") {
   AlertDialog.Builder(this).setTitle("Filtrar biblioteca")
    .setItems(Filter.entries.map { it.label }.toTypedArray()) { _, n -> filter=Filter.entries[n];showPage(Page.LIBRARY) }.show()
  }
  val orders=arrayOf("Más recientes","Título","Autor")
  val order=prefs.getInt("bookOrder",0).coerceIn(0,orders.lastIndex)
  actionButton(options,orders[order]) {
   AlertDialog.Builder(this).setTitle("Ordenar por").setSingleChoiceItems(orders,order) { dialog,n ->
    prefs.edit().putInt("bookOrder",n).apply();dialog.dismiss();showPage(Page.LIBRARY)
   }.show()
  }
  actionButton(root,activeCollection ?: "Colecciones",false,::chooseCollection)
  library=column().apply { setPadding(0,dp(10),0,0) }
  root.addView(library)
  render()
 }
 private fun pickDocument() {
  startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
   type="*/*";addCategory(Intent.CATEGORY_OPENABLE)
   putExtra(Intent.EXTRA_MIME_TYPES,arrayOf("application/pdf",
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document","text/plain"))
  },10)
 }
 private fun favorite(book: LibraryBook) = prefs.getBoolean("favorite:${book.id}",false)
 private fun render() {
  if(page!=Page.LIBRARY || !::library.isInitialized) return
  jobLabels.clear()
  library.removeAllViews()
  translationLabels.clear()
  val all=booksIn(docs)
  val books=all.filter { book ->
   val matches=search.isBlank() || book.title.contains(search.trim(),true) ||
    book.author.contains(search.trim(),true) || book.filename.contains(search.trim(),true)
   val category=when(filter) {
    Filter.ALL -> true
    Filter.DOCUMENTS -> book.format in setOf("PDF","DOCX","TXT")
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
  if(books.isEmpty()) {
   section(library).also {
    heading(it,if(all.isEmpty()) "Tu biblioteca está vacía" else "Sin coincidencias",
     if(all.isEmpty()) "Importa un PDF, DOCX o TXT para empezar a leer o crear un audiolibro." else "Prueba otro título o filtro.")
   }
  }
  if(search.isBlank() && filter==Filter.ALL && activeCollection==null) {
   val resume=prefs.getString("lastAudioPath",null)?.let(::File)?.takeIf { it.isFile && playbackPosition(it)>0 }
   resume?.parentFile?.let(::libraryBook)?.let { book ->
    val next=section(library)
    label(next,"Continuar escuchando",24)
    label(next,book.title,16)
    actionButton(next,"Continuar · ${time(playbackPosition(resume))}") { playAudio(resume) }
   }
   if(books.isNotEmpty() && prefs.getInt("bookOrder",0)==0) label(library,"Documentos recientes",23)
  }
  val grid=prefs.getBoolean("grid",false) && resources.configuration.screenWidthDp >= 540
  if(grid) {
   for(pair in books.chunked(2)) {
    val tiles=row().apply { gravity=Gravity.TOP }.also(library::addView)
    for(book in pair) {
     val slot=column()
     tiles.addView(slot,LinearLayout.LayoutParams(0,-2,1f).apply { marginEnd=dp(6) })
     bookCard(slot,book)
    }
    if(pair.size==1) tiles.addView(View(this),LinearLayout.LayoutParams(0,1,1f))
   }
  } else books.forEach { bookCard(library,it) }
  updateJobLabels()
 }
 private fun bookCard(parent: LinearLayout, book: LibraryBook) {
  val card=section(parent)
  if(selected==book.folder) card.background=card.rounded(sand(),20f,palette.accent)
  card.elevation=dp(1).toFloat()
  val head=row().apply { gravity=Gravity.TOP }.also(card::addView)
  head.addView(cover(book,73,103))
  val info=column()
  head.addView(info,LinearLayout.LayoutParams(0,-2,1f).apply { marginStart=dp(12) })
  label(info,book.title,24).apply { maxLines=2;ellipsize=TextUtils.TruncateAt.END }
  label(info,book.author,14)
  val date=DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(book.importedAt))
  val pages=prefs.getInt("pages:${book.id}",0).takeIf { it>0 }?.let { " · $it páginas" }.orEmpty()
  label(info,"${book.format}$pages · $date",12)
  if(selected==book.folder || favorite(book)) label(info,
   listOfNotNull("Seleccionado".takeIf { selected==book.folder },"Favorito".takeIf { favorite(book) }).joinToString(" · "),12)
  val menu=TextView(this).apply {
   text="⋮";textSize=25f;gravity=Gravity.CENTER;setTextColor(ink())
   contentDescription="Opciones de ${book.title}";isFocusable=true;setOnClickListener { bookMenu(book) }
  }
  head.addView(menu,LinearLayout.LayoutParams(dp(48),dp(48)))
  val recording=book.recordings.firstOrNull()
  val job=jobs.read(book.id)
  val listening=recording?.let(::preferredFile)
  if(recording!=null && listening!=null) {
   val duration=durationFor(listening)
   val position=playbackPosition(listening)
   label(card,"Audiolibro listo",14).setTextColor(palette.success)
   label(card,listOfNotNull(recording.label,duration.takeIf { it>0 }?.let(::time),
    recording.files.joinToString(" / ") { it.extension.uppercase(Locale.ROOT) }).joinToString(" · "),13)
   if(duration>0 && position>0) {
    progress(card,duration).progress=position.coerceAtMost(duration)
    label(card,"${time(position)} de ${time(duration)}",13)
   }
  } else if(job==null) label(card,"Documento disponible",14)
  label(card,readingProgress(book.folder),13)
  collectionOf(book)?.let { label(card,it,13) }
  translationLabels[book.id]=label(card,translationPrefs.getString(book.id,"").orEmpty(),13).apply {
   visibility=if(text.isBlank()) View.GONE else View.VISIBLE
  }
  if(job!=null && (job.stage!=ConversionStage.DONE || job.detail!=null)) {
   val title=label(card,"",13)
   val jobProgress=if(job.stage.active) progress(card).apply {
    visibility=if(job.percent==null) View.GONE else View.VISIBLE
   } else null
   jobLabels[book.id]=JobBinding(job.stage,title,jobProgress)
  }
  val controls=row().also(card::addView)
  val streamVoice=job?.voice?.takeIf { it>=0 && job.stage in setOf(
   ConversionStage.GENERATING,ConversionStage.JOINING,ConversionStage.ENCODING,ConversionStage.INTERRUPTED,ConversionStage.PAUSED) }
  if(streamVoice!=null && ProgressiveAudio.open(book.folder,streamVoice)!=null) {
   actionButton(card,"Escuchar durante la conversión") {
    preview.stop()
    startForegroundService(Intent(this,PlaybackService::class.java).setAction(PlaybackService.STREAM)
     .putExtra("id",book.id).putExtra("voice",streamVoice))
    showPage(Page.PLAYER)
   }
  }
  actionButton(controls,"Leer") { selectBook(book.folder);readBook(book.folder) }
  if(job?.stage in setOf(ConversionStage.STARTING,ConversionStage.GENERATING,ConversionStage.JOINING)) {
   actionButton(controls,"Pausar") {
    startService(Intent(this,ConvertService::class.java).setAction(ConvertService.PAUSE).putExtra("id",book.id))
   }
  }
  when {
   job?.stage?.active==true -> actionButton(controls,if(job.stage==ConversionStage.ENCODING) "Finalizando" else "Cancelar") {
    if(job.stage!=ConversionStage.ENCODING) confirmCancel(book)
   }.isEnabled=job.stage !in setOf(ConversionStage.ENCODING,ConversionStage.STOPPING)
   job!=null && job.stage in setOf(ConversionStage.PAUSED,ConversionStage.INTERRUPTED) -> button(controls,"Reanudar conversión") { startConversion(book,job.voice,job.fragment,job) }
   job?.stage==ConversionStage.ERROR -> button(controls,"Reintentar") { startConversion(book,job.voice,job.fragment,job) }
   listening!=null -> button(controls,if(playbackPosition(listening)>0) "Continuar escuchando" else "Escuchar") { playAudio(listening) }
   else -> button(controls,"Convertir") { selectBook(book.folder);chooseVoice(book) }
  }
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
   binding.label.text=listOfNotNull(job.stage.label,narrator(job.voice)?.label,
    job.percent?.let { "$it% · ${job.completed}/${job.total} fragmentos" },
    time(elapsed).takeIf { job.stage.active },
    job.remainingSeconds?.let { "Estimado ${time(it*1000)}" },
    job.detail).joinToString(" · ")
  }
 }
 private fun confirmCancel(book: LibraryBook) {
  AlertDialog.Builder(this).setTitle("¿Interrumpir la conversión?")
   .setMessage("Podrás reanudar con los fragmentos ya verificados. El motor puede necesitar terminar el fragmento actual.")
   .setPositiveButton("Interrumpir") { _,_ ->
    startService(Intent(this,ConvertService::class.java).setAction(ConvertService.CANCEL).putExtra("id",book.id))
   }.setNegativeButton("Seguir",null).show()
 }
 private fun bookMenu(book: LibraryBook) {
  val actions=linkedMapOf<String,()->Unit>(
   "Seleccionar" to { selectBook(book.folder);render() },
   "Editar título y autor" to { editBook(book.folder) },
   "Cambiar portada" to { chooseCustomCover(book) },
   "Guardar en colección" to { editCollection(book) },
   "Traducción offline" to { translationMenu(book) },
   (if(favorite(book)) "Quitar de favoritos" else "Añadir a favoritos") to {
    prefs.edit().putBoolean("favorite:${book.id}",!favorite(book)).apply();render()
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
  AlertDialog.Builder(this).setTitle(book.title).setItems(entries.map { it.key }.toTypedArray()) { _, index ->
   entries[index].value()
  }.show()
 }
 private fun confirmDelete(book: LibraryBook) {
  if(ConversionJobs.activeBook==book.id || TranslationService.activeBook==book.id) { toast("Interrumpe primero la conversión");return }
  AlertDialog.Builder(this).setTitle("¿Eliminar «${book.title}»?")
   .setMessage("Se eliminarán el documento, los audios y los fragmentos guardados de este libro.")
   .setPositiveButton("Eliminar") { _,_ ->
    if(ConversionJobs.activeBook==book.id || TranslationService.activeBook==book.id) { toast("Conversión en curso");return@setPositiveButton }
    if(playback?.file?.parentFile==book.folder) playback?.closeBook()
    if(selected==book.folder) {
     selected=null;prefs.edit().remove("selectedBook").apply()
    }
    val tombstone=File(cacheDir,"removed-${book.id}")
    if(book.folder.renameTo(tombstone)) {
     render()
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
    if(!isDestroyed) render()
   }
  }
  return 0
 }
 private fun chooseRecording(book: LibraryBook) {
  val options=book.recordings.flatMap { audio -> audio.files.map { "${audio.label} · ${it.extension.uppercase()}" to it } }
  AlertDialog.Builder(this).setTitle("Grabaciones").setItems(options.map { it.first }.toTypedArray()) { _,index ->
   playAudio(options[index].second)
  }.show()
 }
 private fun exportChoices(book: LibraryBook) {
  val options=book.recordings.flatMap { audio -> audio.files.map { "${audio.label} · ${it.extension.uppercase()}" to it } }
  AlertDialog.Builder(this).setTitle("Exportar audio").setItems(options.map { it.first }.toTypedArray()) { _,index ->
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
   background=rounded(sand(),16f,palette.border)
   setPadding(dp(8),dp(5),dp(6),dp(5))
   visibility=View.GONE
  }
  parent.addView(mini,LinearLayout.LayoutParams(-1,-2).apply { setMargins(dp(10),dp(3),dp(10),dp(3)) })
  miniCover=FrameLayout(this)
  mini.addView(miniCover,LinearLayout.LayoutParams(dp(34),dp(45)))
  val body=column().apply {
   setPadding(dp(8),0,dp(5),0)
   minimumHeight=dp(48)
   gravity=Gravity.CENTER_VERTICAL
   isFocusable=true
   setOnClickListener { showPage(Page.PLAYER) }
  }
  mini.addView(body,LinearLayout.LayoutParams(0,-2,1f))
  miniTitle=label(body,"",15).apply { maxLines=1;ellipsize=TextUtils.TruncateAt.END }
  miniTime=label(body,"",12)
  miniProgress=progress(body)
  miniToggle=button(mini,"▶",::toggleAudio)
  miniToggle.layoutParams=LinearLayout.LayoutParams(dp(52),dp(48))
  actionButton(mini,"⌃") { showPage(Page.PLAYER) }.apply {
   contentDescription="Expandir reproductor";layoutParams=LinearLayout.LayoutParams(dp(48),dp(48))
  }
 }
 private data class PlayerBinding(
  val file: File, val times: TextView, val seek: SeekBar, val main: Button,
  val rate: Button, val issue: TextView, val chapter:TextView, var dragging: Boolean=false
 )

 private fun playerPage() {
  actionButton(root,"⌄  Minimizar reproductor") { showPage(returnPage) }
  val file=playback?.file
  val book=file?.parentFile?.let(::libraryBook)
  if(file==null || book==null) {
   heading(root,"Reproductor","Elige un audiolibro de tu biblioteca.")
   button(root,"Ir a la biblioteca") { showPage(Page.LIBRARY) }
   return
  }
  val display=section(root).apply { gravity=Gravity.CENTER_HORIZONTAL }
  display.addView(cover(book,if(wide) 144 else 172,if(wide) 178 else 200))
  label(display,book.title,30).gravity=Gravity.CENTER
  label(display,book.author,15).gravity=Gravity.CENTER
  val recording=book.recordings.find { file in it.files }
  label(display,narrator(playback?.streamVoice)?.label ?: recording?.label ?: "Grabación anterior",14).gravity=Gravity.CENTER
  val chapter=label(display,"",14).apply { gravity=Gravity.CENTER }
  val controls=section(root)
  val times=label(controls,"",15).apply { gravity=Gravity.CENTER }
  val seek=SeekBar(this).apply {
   contentDescription="Posición de reproducción"
   progressTintList=ColorStateList.valueOf(palette.accent)
   thumbTintList=ColorStateList.valueOf(palette.accent)
   minimumHeight=dp(48)
  }
  controls.addView(seek,LinearLayout.LayoutParams(-1,-2))
  val transport=row().also(controls::addView)
  actionButton(transport,"↶ 15 s") { playback?.let { it.seek(it.position-15000) };updatePlayback() }
   .contentDescription="Retroceder 15 segundos"
  val main=button(transport,"Reproducir",::toggleAudio)
  actionButton(transport,"30 s ↷") { playback?.let { it.seek(it.position+30000) };updatePlayback() }
   .contentDescription="Avanzar 30 segundos"
  val tools=row().also(controls::addView)
  val rate=actionButton(tools,"Velocidad",false,::playbackSpeed)
  actionButton(tools,"Temporizador",false,::playbackTimer)
  val actions=row().also(controls::addView)
  actionButton(actions,"Marcadores") { bookmarks(file) }
  if(book.recordings.isNotEmpty()) actionButton(actions,"Exportar") { exportChoices(book) }
  val issue=label(controls,"",14)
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
   folder?.let(::libraryBook)?.let { book -> miniCover.addView(cover(book,34,45)) }
  }
  val duration=service?.duration ?: 0
  val position=service?.position ?: 0
  val playing=service?.playing==true
  val loading=service?.loading==true
  if((playing || loading) && preview.state in setOf("Preparando motor","Generando muestra","Reproduciendo","Pausado")) preview.stop()
  miniTitle.text=folder?.let(::titleOf).orEmpty()
  miniTime.text=if(duration>0) "${time(position)} / ${time(duration)}" else service?.error ?: "Abriendo audio…"
  miniProgress.max=duration.coerceAtLeast(1)
  miniProgress.progress=position
  miniToggle.text=if(playing || loading) "Ⅱ" else "▶"
  miniToggle.contentDescription=if(playing || loading) "Pausar audiolibro" else "Reproducir audiolibro"
  if(page==Page.PLAYER && file!=null && playerBinding?.file!=file) {
   showPage(Page.PLAYER)
   return
  }
  playerBinding?.let { controls ->
   controls.main.text=if(playing || loading) "Pausar" else "Reproducir"
   controls.rate.text="${speedText(service?.speed ?: 1f)} · Velocidad"
   controls.issue.text=service?.error ?: service?.streamMessage ?: if(duration==0) "Abriendo audio…" else ""
   controls.chapter.text=service?.chapter.orEmpty()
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
  AlertDialog.Builder(this).setTitle("Velocidad de reproducción")
   .setSingleChoiceItems(rates.map(::speedText).toTypedArray(),rates.asList().indexOf(prefs.getFloat("playbackSpeed",1f))) { dialog,index ->
    prefs.edit().putFloat("playbackSpeed",rates[index]).apply()
    playback?.changeSpeed(rates[index]);updatePlayback();dialog.dismiss()
   }.show()
 }
 private fun playbackTimer() {
  val minutes=intArrayOf(0,15,30,45,60)
  AlertDialog.Builder(this).setTitle("Temporizador de apagado")
   .setItems(minutes.map { if(it==0) "Desactivar" else "$it minutos" }.toTypedArray()) { _,index ->
    playback?.timer(minutes[index])
    toast(if(minutes[index]==0) "Temporizador desactivado" else "Pausa en ${minutes[index]} minutos")
   }.show()
 }
 private fun bookmarks(file:File) {
  val key="audioMarks:${file.absolutePath}"
  val marks=prefs.getStringSet(key,emptySet()).orEmpty().mapNotNull(String::toIntOrNull).sorted()
  val items=(listOf("Guardar posición actual")+marks.map(::time)).toTypedArray()
  AlertDialog.Builder(this).setTitle("Marcadores del audiolibro").setItems(items) { _,index ->
   if(index==0) {
    val at=playback?.position ?: 0
    prefs.edit().putStringSet(key,(marks+at).map(Int::toString).toSet()).apply()
    toast("Marcador guardado · ${time(at)}")
   } else playback?.seek(marks[index-1])
  }.show()
 }

 private fun defaultVoice()=narrator(prefs.getInt("defaultNarrator",DEFAULT_NARRATOR)) ?: narrators.first { it.id==DEFAULT_NARRATOR }
 private fun chooseVoice(book: LibraryBook) {
  var voice=defaultVoice()
  val panel=column().apply { setPadding(dp(16),dp(8),dp(16),dp(12)) }
  label(panel,book.title,24)
  val confirmation=label(panel,"",15)
  val group=RadioGroup(this).apply { orientation=RadioGroup.VERTICAL }
  panel.addView(group)
  fun update() {
   confirmation.text="${voice.label}\n${currentNarration().label} · ${if(voice.id==300) currentPocketMode().label else "Español"}\nSalida WAV y MP3\n" +
    "Espacio libre: ${android.text.format.Formatter.formatFileSize(this,filesDir.usableSpace)}"
  }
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
  val dialog=AlertDialog.Builder(this).setTitle("Voz para la conversión")
   .setView(dialogScroll(panel)).setNegativeButton("Cancelar",null)
   .setPositiveButton("Convertir") { _,_->startConversion(book,voice.id) }.create()
  dialog.setOnDismissListener { selectorStatus=null;preview.stop() }
  dialog.show()
 }
 private fun currentNarration()=NarrationProfile.read(prefs.getString("narrationProfile",null))
 private fun currentPocketMode()=PocketMode.read(prefs.getString("pocketMode",null))

 private fun startConversion(book:LibraryBook,id:Int,fragment:Int=-1,previous:BookConversion?=null) {
  if(ConversionJobs.activeBook!=null || TranslationService.activeBook!=null) { toast("Ya hay un trabajo de voz o traducción en curso");return }
  preview.stop()
  selectBook(book.folder)
  startForegroundService(Intent(this,ConvertService::class.java).putExtra("id",book.id)
   .putExtra("sid",id).putExtra("fragment",fragment)
   .putExtra("pocketMode",(previous?.pocketMode ?: currentPocketMode()).name)
   .putExtra("narration",(previous?.narration ?: currentNarration()).name))
  render()
 }
 private fun chooseRegeneration(book:LibraryBook) {
  val eligible=neuralNarrators.filter { File(latestNeuralParts(book.folder,it.id),"chunks.json").isFile }
  if(eligible.isEmpty()) { toast("Convierte primero con esta versión para guardar los fragmentos");return }
  AlertDialog.Builder(this).setTitle("Grabación que quieres reparar")
   .setItems(eligible.map { it.label }.toTypedArray()) { _,index ->
    val voice=eligible[index]
    try {
     val chunks=org.json.JSONArray(File(latestNeuralParts(book.folder,voice.id),"chunks.json").readText())
     val labels=Array(chunks.length()) { n -> "${n+1}. ${chunks.getString(n)}" }
     AlertDialog.Builder(this).setTitle("Regenerar fragmento").setItems(labels) { _,n ->
      startConversion(book,voice.id,n)
     }.setNegativeButton("Cancelar",null).show()
    } catch(e:Exception) { toast(e.message ?: "No se pudieron abrir los fragmentos") }
   }.show()
 }

 private fun voicesPage() {
  heading(root,"Voces","Siete voces neuronales disponibles sin conexión")
  val sampleBox=section(root)
  val sample=EditText(this).apply {
   hint="Texto de muestra"
   setText(prefs.getString("sampleText",PREVIEW_TEXT))
   maxLines=4
  }
  sampleBox.addView(sample)
  voiceStatus=label(sampleBox,"",14)
  val previewControls=row().also(sampleBox::addView)
  actionButton(previewControls,"Pausar muestra") { preview.pause() }
  actionButton(previewControls,"Detener muestra") { preview.stop("Muestra detenida") }
  for(voice in neuralNarrators) {
   val card=section(root)
   label(card,voice.name,24)
   label(card,"${voice.engine} · ${voice.details}",14)
   val actions=row().also(card::addView)
   button(actions,"Muestra") {
    val text=sample.text.toString().trim()
    if(text.length !in 1..260) toast("Escribe entre 1 y 260 caracteres")
    else {
     prefs.edit().putString("sampleText",text).apply()
     preview.request(voice,text)
    }
   }
   actionButton(actions,if(voice==defaultVoice()) "Predeterminada" else "Elegir") {
    prefs.edit().putInt("defaultNarrator",voice.id).apply()
    showPage(Page.VOICES)
   }.isEnabled=voice!=defaultVoice()
  }
  updatePreview()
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
   refresh.post { if(!isDestroyed) { result.exceptionOrNull()?.let { toast(it.message ?: "Portada no disponible") };render() } }
  }
 }

 private fun translationMenu(book:LibraryBook) {
  val actions=linkedMapOf<String,()->Unit>()
  val current=TranslationService.activeBook
  if(current==book.id) actions["Interrumpir traducción"]={
   startService(Intent(this,TranslationService::class.java).setAction(TranslationService.CANCEL).putExtra("id",book.id))
  } else {
   val settings=File(book.folder,"translation-settings").takeIf(File::isFile)?.readText()
   if(settings!=null) actions["Reanudar con el mismo glosario"]={
    launchTranslation(book,SourceLanguage.entries.find { it.name==settings.substringBefore('\n') } ?: SourceLanguage.AUTO,
     settings.substringAfter('\n',""))
   }
   actions["Configurar traducción a español"]={ configureTranslation(book) }
  }
  linkedBook(book.folder,"translation-child")?.let { translated ->
   actions["Leer en español"]={ readBook(translated.folder) }
   actions["Comparar original y traducción"]={ compareText(book,translated) }
   actions["Exportar texto traducido"]={ exportText(translated) }
   actions["Convertir traducción a audio"]={ selectBook(translated.folder);chooseVoice(translated) }
  }
  linkedBook(book.folder,"translation-parent")?.let { original ->
   actions["Leer original"]={ readBook(original.folder) }
   actions["Comparar original y traducción"]={ compareText(original,book) }
   actions["Exportar texto traducido"]={ exportText(book) }
  }
  val entries=actions.entries.toList()
  val status=translationPrefs.getString(book.id,null)
  AlertDialog.Builder(this).setTitle(status ?: "Traducción offline").setItems(entries.map { it.key }.toTypedArray()) { _,index ->
   entries[index].value()
  }.show()
 }

 private fun linkedBook(folder:File,key:String):LibraryBook?=runCatching {
  val id=File(folder,key).readText()
  if(!TranslationService.BOOK_ID.matches(id)) null else libraryBook(File(docs,id))
 }.getOrNull()

 private fun configureTranslation(book:LibraryBook) {
  if(TranslationModel.file(this).length()!=TranslationModel.SIZE) {
   AlertDialog.Builder(this).setTitle("Modelo de traducción offline")
    .setMessage("Instala el archivo GGUF oficial (1,12 GB). Sirve para los cuatro idiomas. Después de importarlo, la aplicación traduce sin conexión.")
    .setPositiveButton("Importar archivo") { _,_->pickTranslationModel() }
    .setNeutralButton("Abrir descarga oficial") { _,_->openTranslationDownload() }
    .setNegativeButton("Cancelar",null).show()
   return
  }
  val panel=column().apply { setPadding(dp(16),dp(10),dp(16),dp(10)) }
  label(panel,"Idioma del original",16)
  val choices=Spinner(this).apply { adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,
   SourceLanguage.entries.map { it.label }) }
  panel.addView(choices)
  val glossary=EditText(this).apply { hint="Glosario opcional: término original = español";maxLines=5 }
  panel.addView(glossary)
  AlertDialog.Builder(this).setTitle("Traducir «${book.title}»").setView(dialogScroll(panel))
   .setMessage("El resultado es un borrador. Comprueba las referencias horarias, las cifras y la terminología en la comparación con el original.")
   .setPositiveButton("Traducir") { _,_-> launchTranslation(book,SourceLanguage.entries[choices.selectedItemPosition],glossary.text.toString()) }
   .setNegativeButton("Cancelar",null).show()
 }
 private fun launchTranslation(book:LibraryBook,language:SourceLanguage,glossary:String) {
  if(glossary.length>650) { toast("El glosario de este trabajo admite 650 caracteres");return }
  if(TranslationService.activeBook!=null || ConversionJobs.activeBook!=null) {
   toast("Espera a que termine el trabajo actual de traducción o síntesis");return
  }
  preview.stop()
  startForegroundService(Intent(this,TranslationService::class.java).putExtra("id",book.id)
   .putExtra("source",language.name).putExtra("glossary",glossary))
 }

 private fun openTranslationDownload() {
  runCatching { startActivity(Intent(Intent.ACTION_VIEW,android.net.Uri.parse(TranslationModel.URL))) }
   .onFailure { toast("No hay un navegador disponible") }
 }
 private fun pickTranslationModel() {
  if(TranslationService.activeBook!=null) { toast("Espera a que termine la traducción");return }
  startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
   .addCategory(Intent.CATEGORY_OPENABLE),14)
 }
 private fun importTranslationModel(uri:android.net.Uri) {
  work.execute {
   val result=runCatching {
    val input=contentResolver.openInputStream(uri) ?: error("No se pudo abrir el modelo")
    input.use { TranslationModel.install(applicationContext,it) }
   }
   refresh.post { if(!isDestroyed) {
    toast(result.exceptionOrNull()?.message ?: "Modelo instalado y verificado")
    if(page==Page.SETTINGS) showPage(page)
   } }
  }
 }
 private fun exportText(book:LibraryBook) {
  exportFile=File(book.folder,"text")
  startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).setType("text/plain")
   .putExtra(Intent.EXTRA_TITLE,"${book.title}.txt").addCategory(Intent.CATEGORY_OPENABLE),13)
 }
 private fun compareText(original:LibraryBook,translated:LibraryBook) {
  val signature=runCatching { File(translated.folder,"translation-checkpoint").readText() }.getOrNull()
  if(signature==null || !signature.matches(Regex("[0-9a-f]{64}"))) { toast("Comparación no disponible");return }
  val checkpoint=File(original.folder,"translation/$signature")
  val source=runCatching { splitForTranslation(File(original.folder,"text").readText()) }.getOrNull()
  if(source.isNullOrEmpty()) { toast("No se encontró el texto original");return }
  var index=0
  val panel=column().apply { setPadding(dp(14),dp(10),dp(14),dp(10)) }
  val count=label(panel,"",14)
  label(panel,"Original",20)
  val left=label(panel,"",16).apply { setTextIsSelectable(true) }
  label(panel,"Borrador en español",20)
  val right=label(panel,"",16).apply { setTextIsSelectable(true) }
  fun show() {
   count.text="Segmento ${index+1} de ${source.size}"
   left.text=source[index].output(source[index].content)
   right.text=runCatching { File(checkpoint,"$index.txt").readText() }.getOrDefault("Segmento no disponible")
  }
  val buttons=row().also(panel::addView)
  actionButton(buttons,"Anterior") { if(index>0) { index--;show() } }
  actionButton(buttons,"Siguiente") { if(index<source.lastIndex) { index++;show() } }
  show()
  AlertDialog.Builder(this).setTitle("Comparar documentos").setView(dialogScroll(panel))
   .setNeutralButton("Leer original") { _,_->readBook(original.folder) }
   .setPositiveButton("Leer traducción") { _,_->readBook(translated.folder) }.setNegativeButton("Cerrar",null).show()
 }

 private fun collectionOf(book:LibraryBook)=prefs.getString("collection:${book.id}",null)
 private fun chooseCollection() {
  val names=booksIn(docs).mapNotNull(::collectionOf).distinct().sorted()
  val labels=listOf("Todas las colecciones")+names
  AlertDialog.Builder(this).setTitle("Colecciones").setItems(labels.toTypedArray()) { _,n ->
   activeCollection=names.getOrNull(n-1);showPage(Page.LIBRARY)
  }.show()
 }
 private fun editCollection(book:LibraryBook) {
  val values=booksIn(docs).mapNotNull(::collectionOf).distinct().sorted()
  val input=AutoCompleteTextView(this).apply {
   setAdapter(ArrayAdapter(this@MainActivity,android.R.layout.simple_dropdown_item_1line,values))
   threshold=0
   hint="Nombre de la colección"
   setText(collectionOf(book).orEmpty())
  }
  AlertDialog.Builder(this).setTitle("Guardar en colección").setView(input)
   .setPositiveButton("Guardar") { _,_->
    val name=input.text.toString().trim().take(80)
    val edit=prefs.edit()
    if(name.isEmpty()) edit.remove("collection:${book.id}") else edit.putString("collection:${book.id}",name)
    edit.apply();render()
   }.setNegativeButton("Cancelar",null).show()
 }

 private fun settingsPage() {
  heading(root,"Ajustes")
  section(root).also { block ->
   label(block,"Apariencia",23)
   actionButton(block,"Ambiente de biblioteca") {
    val choices=arrayOf("Biblioteca clásica","Oxford","Biblioteca nocturna","Pergamino")
    val keys=arrayOf("classic","oxford","night","parchment")
    val current=keys.indexOf(prefs.getString("libraryAmbience","classic"))
    AlertDialog.Builder(this).setTitle("Ambiente de biblioteca")
     .setSingleChoiceItems(choices,current) { dialog,index ->
      prefs.edit().putString("libraryAmbience",keys[index]).apply();dialog.dismiss();recreate()
     }.show()
   }
   actionButton(block,"Tema claro, oscuro o automático") {
    val modes=arrayOf("Claro","Oscuro","Automático")
    val keys=arrayOf("light","dark","system")
    AlertDialog.Builder(this).setTitle("Apariencia").setItems(modes) { _,index ->
     prefs.edit().putString("appearance",keys[index]).apply();recreate()
    }.show()
   }
  }
  section(root).also { block ->
   label(block,"Traducción offline",23)
   label(block,if(TranslationModel.file(this).length()==TranslationModel.SIZE) "Modelo multilingüe instalado"
    else "Modelo opcional · 1,12 GB · inglés, japonés, chino y coreano",14)
   actionButton(block,"Abrir descarga oficial",false,::openTranslationDownload)
   actionButton(block,"Importar modelo GGUF verificado",false,::pickTranslationModel)
  }
  section(root).also { block ->
   label(block,"Voz y narración",23)
   actionButton(block,"Predeterminada · ${defaultVoice().label}") {
    AlertDialog.Builder(this).setTitle("Voz predeterminada")
     .setItems(narrators.map { it.label }.toTypedArray()) { _,index ->
      prefs.edit().putInt("defaultNarrator",narrators[index].id).apply();showPage(Page.SETTINGS)
     }.show()
   }
   actionButton(block,"Narración · ${currentNarration().label}") {
    AlertDialog.Builder(this).setTitle("Perfil de narración")
     .setSingleChoiceItems(NarrationProfile.entries.map { it.label }.toTypedArray(),currentNarration().ordinal) { dialog,index ->
      prefs.edit().putString("narrationProfile",NarrationProfile.entries[index].name).apply()
      dialog.dismiss();showPage(Page.SETTINGS)
     }.show()
   }
   actionButton(block,"PocketTTS · ${currentPocketMode().label}") {
    AlertDialog.Builder(this).setTitle("Hilos de PocketTTS")
     .setSingleChoiceItems(PocketMode.entries.map { it.label }.toTypedArray(),currentPocketMode().ordinal) { dialog,index ->
      prefs.edit().putString("pocketMode",PocketMode.entries[index].name).apply()
      dialog.dismiss();showPage(Page.SETTINGS)
     }.show()
   }
   actionButton(block,"Diccionario de pronunciación",false,::dictionary)
  }
  section(root).also { block ->
   label(block,"Reproducción",23)
   actionButton(block,"Velocidad",false,::playbackSpeed)
   actionButton(block,"Temporizador",false,::playbackTimer)
  }
  section(root).also { block ->
   label(block,"Referencias vocales",23)
   actionButton(block,"Importar WAV para PocketTTS",false,::importReference)
   val reference=File(filesDir,"pocket-reference.wav")
   actionButton(block,"Restaurar referencia predeterminada") {
    AlertDialog.Builder(this).setTitle("¿Restaurar la referencia Alex?")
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
  section(root).also { block ->
   label(block,"Almacenamiento y rendimiento",23)
   label(block,"Espacio libre · ${android.text.format.Formatter.formatFileSize(this,filesDir.usableSpace)}",14)
   actionButton(block,"Limpiar archivos temporales") {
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
       }
      } finally { synthesisLock.unlock() }
     }
     refresh.post {
      if(!isDestroyed) toast(if(removed>0) "Liberado: ${android.text.format.Formatter.formatFileSize(this,removed)}"
       else "Sin archivos temporales antiguos disponibles para limpiar")
     }
    }
   }
  }
  section(root).also { block ->
   label(block,"Licencias e información",23)
   label(block,"VoxNatural AI · 3.0-beta4 · ${if(USES_ESPEAK_DATA) "Sherpa 1.13.8" else "Sherpa 2.0.1 con UNAM-G2P"}",14)
   actionButton(block,"Licencias y atribuciones",false,::showLicenses)
  }
 }
 private fun importReference() {
  AlertDialog.Builder(this).setTitle("Referencia autorizada")
   .setMessage("Usa tu propia voz o una grabación con permiso explícito para síntesis. WAV PCM mono de 3 a 20 segundos.")
   .setPositiveButton("Tengo autorización") { _,_->
    startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("audio/*").addCategory(Intent.CATEGORY_OPENABLE),12)
   }.setNegativeButton("Cancelar",null).show()
 }
 private fun showLicenses() {
  val bundled=assets.list("licenses").orEmpty().map { "licenses/$it" }
  val models=listOf("kokoro/LICENSE","piper/MODEL_CARD","pocket/LICENSE","pocket/VOICE-NOTICE.txt","supertonic/LICENSE")
  val paths=bundled+models
  AlertDialog.Builder(this).setTitle("Licencias y atribuciones").setItems(paths.toTypedArray()) { _,index ->
   val path=paths[index]
   val text=runCatching { assets.open(path).bufferedReader().use { it.readText() } }.getOrElse { "No disponible" }
   val panel=column().apply { setPadding(dp(16),dp(8),dp(16),dp(8)) }
   label(panel,text,14).setTextIsSelectable(true)
   AlertDialog.Builder(this).setTitle(path.substringAfterLast('/')).setView(dialogScroll(panel)).setPositiveButton("Cerrar",null).show()
  }.show()
 }
 private fun dialogScroll(panel: View)=ScrollView(this).apply { setBackgroundColor(sand());addView(panel) }

 companion object {
  private const val PREVIEW_TEXT="La mañana llegó lentamente. —¿Qué encontraremos al otro lado? —preguntó Ana. Hizo una pausa y sonrió."
 }

 private fun readPdf(f:File){
  try{
   val renderer=android.graphics.pdf.PdfRenderer(android.os.ParcelFileDescriptor.open(File(f,"original"),android.os.ParcelFileDescriptor.MODE_READ_ONLY))
   val prefs=this.prefs;var page=prefs.getInt("read:"+f.name,0).coerceIn(0,renderer.pageCount-1)
   var dual=false
   val panel=LinearLayout(this).apply{orientation=1;setBackgroundColor(paper())}
   val stats=label(panel,"",16)
   val spread=LinearLayout(this).apply{orientation=0};panel.addView(spread,LinearLayout.LayoutParams(-1,0,1f))
   val images=List(2){ImageView(this).apply{adjustViewBounds=true;scaleType=ImageView.ScaleType.FIT_CENTER;spread.addView(this,LinearLayout.LayoutParams(0,-1,1f))}}
   fun update(){
    for(i in images.indices){val v=images[i];v.setImageDrawable(null);val n=page+i;v.visibility=if((i==0||dual)&&n<renderer.pageCount)android.view.View.VISIBLE else android.view.View.GONE
     if(v.visibility==android.view.View.VISIBLE)renderer.openPage(n).use{p->val scale=minOf(2f,1600f/maxOf(p.width,p.height));val bmp=android.graphics.Bitmap.createBitmap((p.width*scale).toInt().coerceAtLeast(1),(p.height*scale).toInt().coerceAtLeast(1),android.graphics.Bitmap.Config.ARGB_8888);bmp.eraseColor(Color.WHITE);p.render(bmp,null,null,android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);v.setImageBitmap(bmp)}
    }
    stats.text="Página ${page+1} de ${renderer.pageCount}";prefs.edit().putInt("read:"+f.name,page).putInt("pages:"+f.name,renderer.pageCount).apply()
   }
   val controls=LinearLayout(this).apply{orientation=0};panel.addView(controls)
   button(controls,"Anterior"){page=(page-if(dual)2 else 1).coerceAtLeast(0);update()}
   button(controls,"Siguiente"){page=(page+if(dual)2 else 1).coerceAtMost(renderer.pageCount-1);update()}
   button(panel,"Una / dos páginas"){dual=!dual;update()}
   button(panel,"Guardar marcador"){prefs.edit().putInt("mark:"+f.name,page).apply();toast("Marcador guardado")}
   button(panel,"Ir al marcador"){page=prefs.getInt("mark:"+f.name,page).coerceIn(0,renderer.pageCount-1);update()}
   val dialog=android.app.Dialog(this);dialog.setContentView(panel);dialog.setOnDismissListener{renderer.close();render()};update();dialog.show();dialog.window?.setLayout(-1,-1)
  }catch(e:Exception){toast(e.message?:"No se pudo abrir PDF")}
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
   val stats=label(panel,"",16)
   val bar=ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply{max=pages.size};panel.addView(bar)
   val spread=LinearLayout(this).apply{orientation=0};panel.addView(spread,LinearLayout.LayoutParams(-1,0,1f))
   fun pageView():TextView=TextView(this).apply{typeface=android.graphics.Typeface.SERIF;setPadding(dp(10),dp(10),dp(10),dp(10));setTextIsSelectable(true)}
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
    AlertDialog.Builder(this).setTitle("Visualización").setItems(options) { _,option ->
     when(option) {
      0 -> {doublePage=!doublePage;update()}
      1 -> AlertDialog.Builder(this).setTitle("Tema del lector").setItems(arrayOf("Usar tema de la app","Claro","Sepia","Oscuro")) { _,n ->
       prefs.edit().putString("readerTheme",arrayOf("default","light","sepia","dark")[n]).apply();styleReader()
      }.show()
      2 -> AlertDialog.Builder(this).setTitle("Tamaño de letra").setItems(arrayOf("16 sp","18 sp","22 sp","26 sp","32 sp")) { _,n ->
       prefs.edit().putFloat("readerSize",floatArrayOf(16f,18f,22f,26f,32f)[n]).apply();styleReader()
      }.show()
      3 -> AlertDialog.Builder(this).setTitle("Interlineado").setItems(arrayOf("Compacto","Cómodo","Amplio")) { _,n ->
       prefs.edit().putFloat("readerLineHeight",floatArrayOf(1.1f,1.25f,1.5f)[n]).apply();styleReader()
      }.show()
     }
    }.show()
   }
   actionButton(tools,"Buscar"){val q=EditText(this).apply{hint="Palabra o frase"};android.app.AlertDialog.Builder(this).setTitle("Buscar en libro").setView(q).setPositiveButton("Buscar"){_,_->val term=q.text.toString().trim();val found=if(term.isEmpty())-1 else pages.indices.firstOrNull{pages[it].contains(term,true)}?:-1;if(found>=0){index=found;update()}else toast("Sin coincidencias")}.setNegativeButton("Cancelar",null).show()}
   val annotations=row().also(panel::addView)
   actionButton(annotations,"Nota"){val key="note:"+f.name+":"+index;val note=EditText(this).apply{setText(prefs.getString(key,""))};android.app.AlertDialog.Builder(this).setTitle("Anotación").setView(note).setPositiveButton("Guardar"){_,_->prefs.edit().putString(key,note.text.toString()).apply()}.setNegativeButton("Cancelar",null).show()}
   actionButton(annotations,"Marcador") {
    AlertDialog.Builder(this).setTitle("Marcador de lectura").setItems(arrayOf("Guardar posición","Ir al marcador")) { _,choice ->
     if(choice==0) {prefs.edit().putInt("mark:"+f.name,index).apply();toast("Marcador guardado")}
     else {index=prefs.getInt("mark:"+f.name,index).coerceIn(0,pages.lastIndex);update()}
    }.show()
   }
   update()
   val dialog=android.app.Dialog(this);dialog.setContentView(panel);dialog.setOnDismissListener{render()};dialog.show();dialog.window?.setLayout(-1,-1)
  }catch(e:Exception){toast(e.message?:"No se pudo abrir el libro")}
 }

 private fun dictionary(){
  val dict=Pronunciation(this);val panel=LinearLayout(this).apply{orientation=1;setPadding(dp(16),dp(8),dp(16),dp(8))}
  val word=EditText(this).apply{hint="Palabra original"};panel.addView(word)
  val spoken=EditText(this).apply{hint="Cómo debe sonar (vacío para eliminar)"};panel.addView(spoken)
  val j=dict.entries();val entries=j.keys().asSequence().sorted().joinToString("\n"){it+" → "+j.optString(it)}
  label(panel,entries.ifBlank{"Sin reglas personalizadas"},14)
  android.app.AlertDialog.Builder(this).setTitle("Diccionario de pronunciación").setView(ScrollView(this).apply{addView(panel)}).setPositiveButton("Guardar"){_,_->if(word.text.toString().trim().isNotEmpty()){dict.save(word.text.toString().trim(),spoken.text.toString().trim());toast("Regla guardada")}else toast("Escribe una palabra")}.setNegativeButton("Cerrar",null).show()
 }
 private fun editBook(f:File){
  val fields=LinearLayout(this).apply{orientation=1}
  val title=EditText(this).apply{setText(titleOf(f));hint="Título"};fields.addView(title)
  val author=EditText(this).apply{setText(authorOf(f));hint="Autor"};fields.addView(author)
  android.app.AlertDialog.Builder(this).setTitle("Editar libro").setView(fields).setPositiveButton("Guardar"){_,_->File(f,"title").writeText(title.text.toString());File(f,"author").writeText(author.text.toString());render()}.setNegativeButton("Cancelar",null).show()
 }

 override fun onActivityResult(request:Int,result:Int,data:Intent?){
  super.onActivityResult(request,result,data)
  if(result!=RESULT_OK) return
  val uri=data?.data?:return
  if(request==14){importTranslationModel(uri);return}
  if(request==15) {
   coverTarget?.takeIf(TranslationService.BOOK_ID::matches)?.let { libraryBook(File(docs,it)) }?.let { storeCover(it,uri) }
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
      if(page==Page.SETTINGS) showPage(page)
     }
    }
   }
   return
  }
  if(request!=10)return
  Thread {
   var folder:File?=null
   try{
    val name=contentResolver.query(uri,null,null,null,null)?.use { c -> if(c.moveToFirst()) c.getString(c.getColumnIndexOrThrow(android.provider.OpenableColumns.DISPLAY_NAME)) else null } ?: "Documento.txt"
    val f=File(docs,UUID.randomUUID().toString()).apply{mkdirs()}; folder=f
    val original=File(f,"original"); contentResolver.openInputStream(uri)!!.use { i->original.outputStream().use{i.copyTo(it)} }
    val text=DocumentText.read(original,name)
    File(f,"text").writeText(text)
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
