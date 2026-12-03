package com.voxnatural.app

import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ZonosRecoveryTest {
 @get:Rule val folder=TemporaryFolder()

 private fun wav(file:File, amplitude:Int) {
  val rate=8000
  val bytes=rate*2
  val pcm=ByteBuffer.allocate(44+bytes).order(ByteOrder.LITTLE_ENDIAN)
  pcm.put("RIFF".toByteArray()).putInt(36+bytes).put("WAVEfmt ".toByteArray()).putInt(16)
  pcm.putShort(1).putShort(1).putInt(rate).putInt(rate*2).putShort(2).putShort(16)
  pcm.put("data".toByteArray()).putInt(bytes)
  repeat(rate) { pcm.putShort((if(it%2==0) amplitude else -amplitude).toShort()) }
  file.writeBytes(pcm.array())
 }

 @Test fun fallsBackToIntactSentencesAfterSilenceTruncationAndCorruption() {
  val out=File(folder.root,"fragment.wav")
  val first="¿Llegará mañana?"
  val second="La dosis fue de cinco miligramos."
  val full="$first $second"
  val calls=mutableListOf<Pair<String,Int>>()
  recoverZonosSegment(full,out,{}) { passage,file,seed ->
   calls.add(passage to seed)
   when {
    passage!=full -> wav(file,600)
    seed==724 -> wav(file,0)
    seed==1724 -> file.writeText("RIFF incompleto")
    else -> throw ZonosInvalidAudio("Sin fin de frase")
   }
  }
  assertEquals(listOf(full to 724,full to 1724,full to 2724,first to 724,second to 725),calls)
  assertEquals(2175,neuralWavDuration(out))
  assertEquals(175L,neuralSignal(out)?.longestQuietMs)
  assertEquals(listOf(out),folder.root.listFiles()?.toList())
 }

 @Test fun leavesPreviouslyPublishedAudioIntactWhenOneSentenceNeverSucceeds() {
  val out=File(folder.root,"fragment.wav")
  wav(out,500)
  val original=fragmentDigest(out)
  val first="Primera oración."
  val second="Segunda oración."
  var calls=0
  assertThrows(ZonosInvalidAudio::class.java) {
   recoverZonosSegment("$first $second",out,{}) { passage,file,_ ->
    calls++
    wav(file,if(passage==first) 600 else 0)
   }
  }
  assertEquals(7,calls)
  assertEquals(original,fragmentDigest(out))
  assertEquals(listOf(out),folder.root.listFiles()?.toList())
 }

 @Test fun doesNotRetryDiskErrorsOrPublishAfterCancellation() {
  val out=File(folder.root,"fragment.wav")
  var calls=0
  assertThrows(IOException::class.java) {
   recoverZonosSegment("Oración.",out,{}) { _,_,_ -> calls++;throw IOException("Disco lleno") }
  }
  assertEquals(1,calls)
  assertThrows(InterruptedException::class.java) {
   recoverZonosSegment("Oración.",out,{ if(calls>1) throw InterruptedException() }) { _,file,_ ->
    calls++
    wav(file,600)
   }
  }
  assertEquals(2,calls)
  assertFalse(out.exists())
  assertTrue(folder.root.listFiles().orEmpty().isEmpty())
 }
}
