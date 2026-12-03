package com.voxnatural.app

import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BookCatalogTest {
 @get:Rule val directory = TemporaryFolder()

 @Test fun convertingOlderBookDoesNotChangeImportOrder() {
  val first = directory.newFolder("first")
  val newest = directory.newFolder("newest")
  File(first,"name").writeText("Primero.pdf")
  File(newest,"name").writeText("Segundo.txt")
  File(first,"name").setLastModified(1000)
  File(newest,"name").setLastModified(2000)
  File(first,"audio-300.mp3").writeText("audio")
  assertEquals(listOf("newest","first"), booksIn(directory.root).map { it.id })
 }

 @Test fun discoversLegacyAndPerVoiceRecordingsWithoutMovingThem() {
  val book = directory.newFolder("book")
  val old = File(book,"audio.wav").apply { writeText("legacy") }
  val pocket = File(book,"audio-300.mp3").apply { writeText("pocket") }
  File(book,"audio-300.wav").writeText("wav")
  File(book,"audio--1.mp3").writeText("device")
  File(book,"audio.mp3.tmp").writeText("temporary")
  File(book,"audio-205.wav").createNewFile()
  val recordings=bookRecordings(book).associateBy { it.narratorId }
  assertEquals(setOf(null,300,-1),recordings.keys)
  assertEquals(old,recordings[null]?.playable)
  assertEquals(pocket,recordings[300]?.playable)
  assertEquals(2,recordings[300]?.files?.size)
 }

 @Test fun differentReferenceKeepsExistingCheckpointFiles() {
  val base=directory.newFolder("base")
  File(base,"signature").writeText("old")
  val segment=File(base,"0.wav").apply { writeText("finished") }
  assertEquals(base,checkpointFor(base,"old"))
  assertNotEquals(base,checkpointFor(base,"new"))
  assertEquals("finished",segment.readText())
 }
}
