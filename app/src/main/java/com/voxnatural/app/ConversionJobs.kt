package com.voxnatural.app

import android.content.Context
import org.json.JSONObject
import java.util.concurrent.locks.ReentrantLock

internal enum class ConversionStage(val label: String) {
 STARTING("Inicializando motor"), GENERATING("Generando audio"), JOINING("Uniendo fragmentos"),
 ENCODING("Codificando MP3"), REVIEW("Muestra lista para comparar"), DONE("Audiolibro listo"), INTERRUPTED("Conversión interrumpida"), PAUSED("Conversión en pausa"),
 STOPPING("Deteniendo al finalizar el fragmento"), ERROR("No se pudo convertir");

 val active get() = this in setOf(STARTING, GENERATING, JOINING, ENCODING, STOPPING)
}

internal data class BookConversion(
 val voice: Int, val stage: ConversionStage, val completed: Int, val total: Int,
 val startedAt: Long, val remainingSeconds: Long?, val detail: String?, val fragment: Int = -1,
 val pocketMode: PocketMode = PocketMode.ORIGINAL, val narration: NarrationProfile = NarrationProfile.NEUTRAL,
 val mode:ConversionMode=ConversionMode.COMPATIBLE, val retake:RetakeCadence=RetakeCadence.ORIGINAL
) {
 val percent get() = if (total > 0) (completed * 100L / total).toInt().coerceIn(0, 100) else null
}

internal class ConversionJobs(context: Context) {
 private val prefs = context.getSharedPreferences("jobs", Context.MODE_PRIVATE)
 fun read(book: String): BookConversion? = runCatching {
  val json = JSONObject(prefs.getString("book:$book", null) ?: return null)
  val stored = ConversionStage.valueOf(json.getString("stage"))
  val stage = if (stored.active && activeBook != book) ConversionStage.INTERRUPTED else stored
  BookConversion(json.getInt("voice"), stage, json.getInt("completed"), json.getInt("total"),
   json.getLong("started"), json.optLong("remaining", -1).takeIf { it >= 0 },
   json.optString("detail").takeIf(String::isNotBlank), json.optInt("fragment", -1), PocketMode.read(json.optString("pocketMode")),
   NarrationProfile.read(json.optString("narration")),ConversionMode.read(json.optString("mode")),
   RetakeCadence.read(json.optString("retake")))
 }.getOrNull()

 fun write(book: String, job: BookConversion) {
  val json = JSONObject().put("voice", job.voice).put("stage", job.stage.name)
   .put("completed", job.completed).put("total", job.total).put("started", job.startedAt)
   .put("remaining", job.remainingSeconds ?: -1).put("detail", job.detail.orEmpty())
   .put("fragment", job.fragment).put("pocketMode",job.pocketMode.name).put("narration",job.narration.name).put("mode",job.mode.name)
   .put("retake",job.retake.name)
  prefs.edit().putString("book:$book", json.toString()).apply()
 }

 companion object {
  @Volatile var activeBook: String? = null
 }
}

internal val synthesisLock = ReentrantLock(true)
