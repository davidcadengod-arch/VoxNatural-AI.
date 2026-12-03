package com.voxnatural.app

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class Beta4AudioTest {
 @get:Rule val directory=TemporaryFolder()

 @Test fun gapOrCorruptionDoesNotExposeLaterAudio() {
  val folder=directory.root
  val audio=ProgressiveAudio(folder,300,3)
  fixture(folder,1)
  audio.refresh()
  assertEquals(0,audio.available)
  fixture(folder,0)
  File(folder,"0.wav").appendText("corrupt")
  audio.refresh()
  assertEquals(0,audio.available)
  fixture(folder,0)
  audio.refresh()
  audio.refresh()
  assertEquals(2,audio.available)
  assertEquals(2000,audio.duration)
  assertTrue(audio.canStart(0))
  assertEquals(1,audio.indexAt(1000))
  assertNull(audio.at(2))
 }
 @Test fun originalSettingsAndConservativeChapterDetection() {
  assertEquals(4,PocketMode.read(null).threads)
  assertEquals(.97f,NarrationProfile.NEUTRAL.speed("Texto."),.001f)
  assertEquals("Capítulo IV — Regreso",chapterHeading("Capítulo IV — Regreso"))
  assertNull(chapterHeading("La parte principal del documento."))
 }
 @Test fun finalRecordingPositionIncludesNarrationPauses() {
  val folder=directory.root
  File(folder,"progressive-pauses").writeText("250\n100\n0")
  val audio=ProgressiveAudio(folder,300,3)
  repeat(3) { fixture(folder,it) }
  audio.refresh()
  assertEquals(900,audio.positionInMergedAudio(900))
  assertEquals(1650,audio.positionInMergedAudio(1400))
  assertEquals(2350,audio.positionInMergedAudio(2000))
  assertEquals(3350,audio.positionInMergedAudio(3000))
 }
 private fun fixture(dir:File,index:Int) {
  val samples=16000
  val data=ByteBuffer.allocate(44+samples*2).order(ByteOrder.LITTLE_ENDIAN)
  data.put("RIFF".toByteArray()).putInt(36+samples*2).put("WAVEfmt ".toByteArray())
  data.putInt(16).putShort(1).putShort(1).putInt(16000).putInt(32000).putShort(2).putShort(16)
  data.put("data".toByteArray()).putInt(samples*2)
  File(dir,"$index.wav").writeBytes(data.array())
  File(dir,"$index.done").writeText("ok")
 }
}
