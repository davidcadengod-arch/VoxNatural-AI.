package com.voxnatural.app

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Test

class NarrationPausesTest {
 @Test fun preservesContinuousAndParagraphJoinsAndAccentsDialogueTurns() {
  val chunks=listOf("¿Dónde?", "—Aquí.", "Continuó.", "Y añadió…", "Al final.", "Terminó.")
  assertEquals(listOf(210,0,240,195,100,240),
   narrationPauses(chunks,listOf(100,0,240,100,100,240)))
 }

 @Test fun accountsForExistingQuietSamplesWithoutModifyingEitherFragment() {
  val before=File.createTempFile("wav-before-",".wav")
  val after=File.createTempFile("wav-after-",".wav")
  try {
   val original=pcm(leading=0,trailing=55)
   val next=pcm(leading=35,trailing=0)
   before.writeBytes(original)
   after.writeBytes(next)
   assertEquals(120,joinPauseMs(120,before,after,adaptive=false))
   assertEquals(30,joinPauseMs(120,before,after,adaptive=true))
   assertEquals(0,joinPauseMs(80,before,after,adaptive=true))
   assertEquals(155,neuralWavDuration(before))
   org.junit.Assert.assertArrayEquals(original,before.readBytes())
   org.junit.Assert.assertArrayEquals(next,after.readBytes())
  } finally {
   before.delete()
   after.delete()
  }
 }

 @Test fun retakesMoveBookmarksThroughTheChangedFragmentAndBothJoins() {
  fun adjusted(position:Int)=remapRetakePosition(position,500,300,450,100,60,200,120)
  assertEquals(300,adjusted(300))
  assertEquals(430,adjusted(450))
  assertEquals(685,adjusted(650))
  assertEquals(970,adjusted(900))
  assertEquals(1330,adjusted(1300))
 }

 private fun pcm(leading:Int,trailing:Int):ByteArray {
  val rate=8000
  val frames=(leading+100+trailing)*rate/1000
  val audio=ByteBuffer.allocate(44+2*frames).order(ByteOrder.LITTLE_ENDIAN)
  audio.put("RIFF".toByteArray()).putInt(36+2*frames).put("WAVEfmt ".toByteArray())
   .putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate*2).putShort(2).putShort(16)
   .put("data".toByteArray()).putInt(2*frames)
  repeat(frames) { frame ->
   val audible=frame in (leading*rate/1000) until ((leading+100)*rate/1000)
   audio.putShort(if(audible) -700 else 20)
  }
  return audio.array()
 }
}
