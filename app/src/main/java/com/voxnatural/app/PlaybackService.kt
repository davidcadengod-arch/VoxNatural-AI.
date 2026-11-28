package com.voxnatural.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.content.ContextCompat
import java.io.File

internal const val PLAYBACK_PREFS = "MainActivity"

class PlaybackService : Service() {
 internal inner class Connection : Binder() { val playback get() = this@PlaybackService }
 private val binder = Connection()
 private val handler = Handler(Looper.getMainLooper())
 private val prefs by lazy { getSharedPreferences(PLAYBACK_PREFS, MODE_PRIVATE) }
 private val audioManager by lazy { getSystemService(AudioManager::class.java) }
 private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
  .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
 private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
  .setAudioAttributes(attributes).setWillPauseWhenDucked(true)
  .setOnAudioFocusChangeListener { change ->
   if (change < 0) pause()
  }.build()
 private lateinit var session: MediaSession
 private var player: MediaPlayer? = null
 private var prepared = false
 private var startWhenReady = false
 private var foreground = false
 private var metadata: LibraryBook? = null
 private val periodicSave = object : Runnable {
  override fun run() {
   if (playing) {
    save()
    handler.postDelayed(this, 3000)
   }
  }
 }
 private val sleep = Runnable { pause() }
 private val noisy = object : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) { pause() }
 }

 internal var file: File? = null
  private set
 internal var error: String? = null
  private set
 internal val loading get() = startWhenReady && !prepared
 internal val playing get() = prepared && player?.isPlaying == true
 internal val duration get() = if (prepared) player?.duration?.coerceAtLeast(0) ?: 0 else 0
 internal val position get() = if (prepared) player?.currentPosition ?: 0 else 0
 internal val speed get() = prefs.getFloat("playbackSpeed", 1f).coerceIn(.75f, 2f)

 override fun onCreate() {
  super.onCreate()
  session = MediaSession(this, "VoxNatural").apply {
   setSessionActivity(openApp())
   setCallback(object : MediaSession.Callback() {
    override fun onPlay() { play() }
    override fun onPause() { pause() }
    override fun onStop() { closeBook() }
    override fun onSeekTo(pos: Long) { seek(pos.coerceIn(0, duration.toLong()).toInt()) }
    override fun onSkipToPrevious() { seek(position - 15000) }
    override fun onSkipToNext() { seek(position + 30000) }
   })
  }
  val manager = getSystemService(NotificationManager::class.java)
  manager.createNotificationChannel(NotificationChannel(CHANNEL, "Audiolibros", NotificationManager.IMPORTANCE_LOW))
  ContextCompat.registerReceiver(this, noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
   ContextCompat.RECEIVER_NOT_EXPORTED)
 }
 override fun onBind(intent: Intent?): IBinder = binder
 override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
  when (intent?.action) {
   OPEN -> {
    val path = intent.getStringExtra("path")
    if (path != null && allowed(File(path))) {
     open(File(path), true)
    } else if (!foreground) stopSelf()
   }
   PLAY -> {
    val source=file ?: prefs.getString("lastAudioPath",null)?.let(::File)
    if(source!=null && allowed(source)) {
     if(player==null) open(source,true) else play()
    } else stopSelf()
   }
   PAUSE -> pause()
   BACK -> seek(position - 15000)
   FORWARD -> seek(position + 30000)
   STOP -> closeBook()
  }
  return START_NOT_STICKY
 }

 internal fun restore() {
  if (file != null) return
  prefs.getString("lastAudioPath", null)?.let(::File)?.takeIf(::allowed)?.let { open(it, false) }
 }
 private fun allowed(candidate: File): Boolean = runCatching {
  candidate.isFile && candidate.canonicalFile.parentFile?.parentFile == File(filesDir, "library").canonicalFile &&
   candidate.name.matches(Regex("audio(?:-[-]?[0-9]+)?\\.(?:mp3|wav)"))
 }.getOrDefault(false)

 private fun open(source: File, autoplay: Boolean) {
  if (source == file && player != null) {
   if (autoplay) play()
   return
  }
  save()
  player?.release()
  player = null
  prepared = false
  error = null
  file = source
  metadata = source.parentFile?.let(::libraryBook)
  startWhenReady = autoplay
  prefs.edit().putString("lastAudioPath", source.absolutePath).apply()
  session.isActive = autoplay
  if (autoplay) promote()
  try {
   val next = MediaPlayer()
   player = next
   next.setAudioAttributes(attributes)
   next.setWakeMode(this, android.os.PowerManager.PARTIAL_WAKE_LOCK)
   next.setDataSource(source.absolutePath)
   next.setOnPreparedListener { ready ->
    if (player === ready) {
     prepared = true
     val saved = prefs.getInt(positionKey(source), 0)
     if (saved in 1 until duration) ready.seekTo(saved)
     if (startWhenReady) play() else publish()
    }
   }
   next.setOnCompletionListener { finished ->
    if (player === finished) {
     handler.removeCallbacks(periodicSave)
     finished.seekTo(0)
     prefs.edit().putInt(positionKey(source), 0).apply()
     audioManager.abandonAudioFocusRequest(focus)
     publish()
     demote()
    }
   }
   next.setOnErrorListener { failed, _, _ ->
    if (player === failed) playbackFailed()
    true
   }
   next.prepareAsync()
  } catch (_: Exception) { playbackFailed() }
 }

 internal fun toggle() {
  when {
   playing || startWhenReady -> pause()
   player == null -> file?.let { open(it, true) }
   else -> play()
  }
 }
 private fun play() {
  if (player == null) return
  startWhenReady = true
  session.isActive = true
  promote()
  if (!prepared) return
  startWhenReady = false
  if (audioManager.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
   error = "El audio está ocupado por otra aplicación"
   publish()
   demote()
   return
  }
  error = null
  try {
   player?.start()
   player?.playbackParams = PlaybackParams().setSpeed(speed).setPitch(1f)
   handler.removeCallbacks(periodicSave)
   handler.post(periodicSave)
   publish()
  } catch (_: Exception) { playbackFailed() }
 }

 internal fun pause() {
  startWhenReady = false
  if (playing) player?.pause()
  save()
  handler.removeCallbacks(periodicSave)
  audioManager.abandonAudioFocusRequest(focus)
  publish()
  demote()
 }

 internal fun seek(requested: Int) {
  if (!prepared) return
  val target = requested.coerceIn(0, duration)
  player?.seekTo(target)
  file?.let { prefs.edit().putInt(positionKey(it), target).apply() }
  publish()
 }

 internal fun changeSpeed(rate: Float) {
  prefs.edit().putFloat("playbackSpeed", rate.coerceIn(.75f, 2f)).apply()
  if (playing) runCatching { player?.playbackParams = PlaybackParams().setSpeed(speed).setPitch(1f) }
  publish()
 }

 internal fun timer(minutes: Int) {
  handler.removeCallbacks(sleep)
  if (minutes > 0) handler.postDelayed(sleep, minutes * 60000L)
 }

 internal fun save() {
  if (prepared) file?.let { prefs.edit().putInt(positionKey(it), position).apply() }
 }

 private fun playbackFailed() {
  save()
  player?.release()
  player = null
  prepared = false
  startWhenReady = false
  error = "No se pudo reproducir este archivo"
  handler.removeCallbacks(periodicSave)
  audioManager.abandonAudioFocusRequest(focus)
  publish()
  demote()
 }

 internal fun closeBook() {
  pause()
  player?.release()
  player = null
  prepared = false
  file = null
  metadata = null
  error = null
  handler.removeCallbacks(sleep)
  prefs.edit().remove("lastAudioPath").apply()
  session.isActive = false
  getSystemService(NotificationManager::class.java).cancel(NOTIFICATION)
  stopSelf()
 }

 private fun promote() {
  startForeground(NOTIFICATION, notification())
  foreground = true
 }

 private fun demote() {
  if (foreground) {
   stopForeground(STOP_FOREGROUND_DETACH)
   foreground = false
  }
 }

 private fun publish() {
  session.setMetadata(MediaMetadata.Builder()
   .putString(MediaMetadata.METADATA_KEY_TITLE, metadata?.title)
   .putString(MediaMetadata.METADATA_KEY_ARTIST, metadata?.author)
   .putLong(MediaMetadata.METADATA_KEY_DURATION, duration.toLong()).build())
  val state = when {
   playing -> PlaybackState.STATE_PLAYING
   startWhenReady -> PlaybackState.STATE_BUFFERING
   error != null -> PlaybackState.STATE_ERROR
   else -> PlaybackState.STATE_PAUSED
  }
  session.setPlaybackState(PlaybackState.Builder()
   .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
    PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_SKIP_TO_PREVIOUS or
    PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_STOP)
   .setState(state, position.toLong(), if (playing) speed else 0f).build())
  if (foreground || session.isActive && file != null)
   getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification())
 }

 private fun openApp() = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java)
  .putExtra("openPlayer", true).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
  PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

 private fun notification(): Notification {
  fun action(icon: Int, title: String, command: String): Notification.Action {
   val intent = Intent(this, PlaybackService::class.java).setAction(command)
   return Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, icon), title,
    PendingIntent.getService(this, command.hashCode(), intent, PendingIntent.FLAG_IMMUTABLE)).build()
  }
  val audible = playing || startWhenReady
  return Notification.Builder(this, CHANNEL)
   .setContentTitle(metadata?.title ?: "VoxNatural AI").setContentText(metadata?.author)
   .setSmallIcon(android.R.drawable.ic_media_play).setContentIntent(openApp()).setOnlyAlertOnce(true)
   .setVisibility(Notification.VISIBILITY_PUBLIC)
   .addAction(action(android.R.drawable.ic_media_rew, "Retroceder 15 segundos", BACK))
   .addAction(if (audible) action(android.R.drawable.ic_media_pause, "Pausar", PAUSE)
    else action(android.R.drawable.ic_media_play, "Reproducir", PLAY))
   .addAction(action(android.R.drawable.ic_media_ff, "Avanzar 30 segundos", FORWARD))
   .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2))
   .build()
 }

 override fun onDestroy() {
  save()
  handler.removeCallbacksAndMessages(null)
  audioManager.abandonAudioFocusRequest(focus)
  unregisterReceiver(noisy)
  player?.release()
  session.release()
  super.onDestroy()
 }

 companion object {
  internal const val OPEN = "com.voxnatural.app.playback.OPEN"
  internal fun positionKey(file: File) = "audio:" + file.absolutePath
  internal const val PLAY = "com.voxnatural.app.playback.PLAY"
  private const val PAUSE = "com.voxnatural.app.playback.PAUSE"
  private const val BACK = "com.voxnatural.app.playback.BACK"
  private const val FORWARD = "com.voxnatural.app.playback.FORWARD"
  internal const val STOP = "com.voxnatural.app.playback.STOP"
  private const val CHANNEL = "audiobooks"
  private const val NOTIFICATION = 2
 }
}
