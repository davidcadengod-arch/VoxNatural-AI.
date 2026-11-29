package com.voxnatural.app

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

class WavValidationTest {
 private fun wav(frames: Int = 4, channels: Int = 1): ByteArray {
  val bytes = frames * channels * 2
  return ByteBuffer.allocate(44 + bytes).order(ByteOrder.LITTLE_ENDIAN).apply {
   put("RIFF".toByteArray())
   putInt(36 + bytes)
   put("WAVEfmt ".toByteArray())
   putInt(16)
   putShort(1)
   putShort(channels.toShort())
   putInt(24000)
   putInt(24000 * channels * 2)
   putShort((channels * 2).toShort())
   putShort(16)
   put("data".toByteArray())
   putInt(bytes)
  }.array()
 }

 private fun validate(bytes: ByteArray): Boolean {
  val file = File.createTempFile("fragment-", ".wav")
  return try {
   file.writeBytes(bytes)
   validNeuralWav(file)
  } finally {
   file.delete()
  }
 }

 @Test fun validMonoPcmCanBeReused() = assertTrue(validate(wav()))

 @Test fun corruptFragmentsMustBeSynthesizedAgain() {
  val valid = wav()
  assertFalse(validate(valid.copyOf(valid.size - 1)))
  assertFalse(validate(valid.copyOf(valid.size + 1)))
  assertFalse(validate(wav(frames = 0)))
  assertFalse(validate(wav(channels = 2)))
 }

 @Test fun checksumsCatchChangesToPcmAndFailedReplacementPreservesValidAudio() {
  val folder=kotlin.io.path.createTempDirectory("vox-wav-test").toFile()
  try {
   val staged=File(folder,"stage.wav").apply { writeBytes(wav()) }
   val target=File(folder,"0.wav")
   val marker=File(folder,"0.done")
   publishFragment(staged,target,marker)
   assertTrue(reusableFragment(target,marker))
   staged.writeText("corrupt")
   assertThrows(IllegalArgumentException::class.java) { publishFragment(staged,target,marker) }
   assertTrue(reusableFragment(target,marker))
   val changed=target.readBytes()
   changed[changed.lastIndex]=1
   target.writeBytes(changed)
   assertTrue(validNeuralWav(target))
   assertFalse(reusableFragment(target,marker))
   marker.writeText("ok")
   assertTrue(reusableFragment(target,marker))
  } finally { folder.deleteRecursively() }
 }

 @Test fun reuseDoesNotChangePriorAudioWhenTheNewFragmentIsReplaced() {
  val folder=kotlin.io.path.createTempDirectory("vox-reuse-test").toFile()
  try {
   val staged=File(folder,"stage.wav").apply { writeBytes(wav()) }
   val original=File(folder,"original.wav")
   val originalMarker=File(folder,"original.done")
   publishFragment(staged,original,originalMarker)
   val next=File(folder,"next.wav")
   val nextMarker=File(folder,"next.done")
   assertTrue(reuseFragment(original,originalMarker,next,nextMarker))
   assertEquals(fragmentDigest(original),fragmentDigest(next))
   staged.writeBytes(wav(frames=12))
   publishFragment(staged,next,nextMarker)
   assertNotEquals(fragmentDigest(original),fragmentDigest(next))
   assertTrue(reusableFragment(original,originalMarker))
   assertTrue(reusableFragment(next,nextMarker))
  } finally { folder.deleteRecursively() }
 }
}
