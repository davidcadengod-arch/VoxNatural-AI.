package com.voxnatural.app

import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DocumentNarrationTest {
 @get:Rule val temporary=TemporaryFolder()

 @Test fun usesTheSpineWithoutSpeakingNavigationLabels() {
  val first="Primera parte. Se mantienen 2,5 mg."
  val second="La paciente no tomó 5 mg."
  val source="$first\n\n$second"
  val plan=planNarration(source,listOf(PreparedChapter("Inicio",0),PreparedChapter("Conclusión",first.length+2))) { it }
  assertEquals(listOf(first,second),plan.chunks)
  assertEquals(mapOf(0 to "Inicio",1 to "Conclusión"),plan.chapters)
  assertTrue(plan.pauses.first()>plan.pauses.last())
 }

 @Test fun invalidOffsetsFallBackWithoutDroppingText() {
  val source="La paciente no tomó 5 mg."
  assertEquals(listOf(source),planNarration(source,listOf(PreparedChapter("Sección",3))) { it }.chunks)
 }

 @Test fun retirementOnlyRemovesOwnedFilesAndKeepsBookData() {
  val home=temporary.newFolder("migration")
  val model=File(home,"translation/qwen2.5-q4.gguf").also { it.parentFile!!.mkdirs();it.writeText("model") }
  val oldDownload=File(model.parentFile,"qwen-import-123.tmp").apply { writeText("partial") }
  val custom=File(model.parentFile,"personal.txt").apply { writeText("keep") }
  val draft=File(home,"library/1/text").apply { parentFile!!.mkdirs();writeText("Texto traducido") }
  val audio=File(draft.parentFile,"audio-300.mp3").apply { writeText("audio") }
  repeat(2) { retireTranslationAssets(home) }
  assertFalse(model.exists())
  assertFalse(oldDownload.exists())
  assertEquals("keep",custom.readText())
  assertEquals("Texto traducido",draft.readText())
  assertEquals("audio",audio.readText())
 }
}
