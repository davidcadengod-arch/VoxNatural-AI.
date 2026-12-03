package com.voxnatural.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import java.io.File
import java.util.concurrent.Executors
import kotlin.concurrent.withLock

internal class VoicePreview(context: Context, private val canPlay: () -> Boolean, private val changed: () -> Unit) {
 private val app = context.applicationContext
 private val main = Handler(Looper.getMainLooper())
 private val audio=app.getSystemService(AudioManager::class.java)
 private val attributes=AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
  .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
 private val focus=AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
  .setAudioAttributes(attributes).setOnAudioFocusChangeListener { if(it<0) stop("Muestra interrumpida") }.build()
 private var player: MediaPlayer? = null
 private var output: File? = null
 @Volatile private var generation = 0
 internal var voice: Int? = null
  private set
 internal var state = ""
  private set

 fun request(narrator: Narrator, sample: String) {
  stop()
  voice = narrator.id
  if (!canPlay()) {
   setState("Pausa el audiolibro para escuchar una muestra")
   return
  }
  val token = generation
  setState("Preparando motor")
  executor.execute {
   if (token != generation) return@execute
   var target: File? = null
   try {
    synthesisLock.withLock {
     if (token != generation) return@execute
     val folder = File(app.cacheDir,"voice-preview").apply { mkdirs() }
     val file = File.createTempFile("sample-",".wav",folder)
     target = file
     openNeuralVoice(app,narrator.id).use {
      main.post { if(token==generation) setState("Generando muestra") }
      if (token != generation) return@withLock
      it.generateSegment(Pronunciation(app).apply(sample),file,null,0,narrator.id,DeliveryCue.NEUTRAL)
     }
     if (token == generation) require(validNeuralWav(file)) { "Audio de muestra inválido" }
    }
    val ready = target ?: return@execute
    main.post {
     if(token != generation || !canPlay()) {
      ready.delete()
      if (token == generation) setState("Audiolibro en reproducción")
     } else play(ready)
    }
   } catch(e: Exception) {
    target?.delete()
    main.post { if(token==generation) setState("Error: ${e.message ?: "muestra no disponible"}") }
   } catch(e:LinkageError) {
    target?.delete()
    main.post { if(token==generation) setState("No se pudo cargar el motor") }
   }
  }
 }

 fun playExisting(file:File) {
  stop()
  if(!canPlay()) { setState("Pausa el audiolibro para escuchar la comparación");return }
  if(!validNeuralWav(file)) { setState("La muestra no está disponible");return }
  play(file,temporary=false)
 }

 private fun play(file:File,temporary:Boolean=true) {
  output=file.takeIf { temporary }
  try {
   val current=MediaPlayer()
   player=current
   current.setAudioAttributes(attributes)
   current.setDataSource(file.absolutePath)
   current.setOnPreparedListener {
    if(player===it && canPlay() && audio.requestAudioFocus(focus)==AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
     it.start();setState("Reproduciendo")
    }
    else if(player===it) stop("Muestra detenida")
   }
   current.setOnCompletionListener { if(player===it) stop("Muestra terminada") }
   current.setOnErrorListener { mp,_,_-> if(player===mp) stop("Error al reproducir muestra");true }
   current.prepareAsync()
  } catch(e:Exception) { stop("Error al abrir muestra") }
 }

 fun pause() {
  val current=player ?: return
  if(current.isPlaying) {
   current.pause();audio.abandonAudioFocusRequest(focus);setState("Pausado")
  }
 }
 fun stop(message: String = "") {
  generation++
  audio.abandonAudioFocusRequest(focus)
  player?.release()
  player=null
  output?.delete()
  output=null
  setState(message)
 }
 private fun setState(text:String) {
  state=text
  changed()
 }

 companion object { private val executor=Executors.newSingleThreadExecutor() }
}
