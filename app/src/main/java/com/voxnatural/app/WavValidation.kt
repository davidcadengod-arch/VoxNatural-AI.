package com.voxnatural.app

import java.io.File
import java.io.RandomAccessFile

// Validate cached PCM before reuse; reject truncated or empty data chunks.
internal fun validNeuralWav(file:File):Boolean = neuralWavDuration(file)!=null

internal fun neuralWavDuration(file:File):Int? = readNeuralWav(file) { _, wave ->
 (wave.bytes*1000/(wave.rate*2)).coerceAtLeast(1).toInt()
}

internal fun neuralEdgeSilenceMs(file:File, limitMs:Int, trailing:Boolean):Int = readNeuralWav(file) { src, wave ->
 val edge=if(trailing) wave.last else wave.first
 val frames=minOf(edge.bytes/2, wave.rate.toLong()*limitMs/1000).toInt()
 val bytes=ByteArray(frames*2)
 src.seek(if(trailing) edge.offset+edge.bytes-bytes.size else edge.offset)
 src.readFully(bytes)
 var quiet=0
 while(quiet<frames) {
  val index=2*(if(trailing) frames-quiet-1 else quiet)
  val sample=(bytes[index+1].toInt() shl 8) or (bytes[index].toInt() and 255)
  if(kotlin.math.abs(sample)>64) break
  quiet++
 }
 quiet*1000/wave.rate
} ?: 0

private data class PcmSpan(val offset:Long,val bytes:Long)
private data class NeuralWave(val rate:Int,val bytes:Long,val spans:List<PcmSpan>) {
 val first get()=spans.first()
 val last get()=spans.last()
}

internal data class NeuralSignal(val durationMs:Long,val deviation:Double,val longestQuietMs:Long)

internal fun neuralSignal(file:File):NeuralSignal? = readNeuralWav(file) { src,wave ->
 val buffer=ByteArray(64*1024)
 var sum=0L
 var squares=0L
 var quiet=0L
 var longestQuiet=0L
 for(span in wave.spans) {
  src.seek(span.offset)
  var remaining=span.bytes
  while(remaining>0) {
   val count=minOf(remaining,buffer.size.toLong()).toInt()
   src.readFully(buffer,0,count)
   for(index in 0 until count step 2) {
    val sample=(buffer[index+1].toInt() shl 8) or (buffer[index].toInt() and 255)
    sum+=sample
    squares+=sample.toLong()*sample
    quiet=if(kotlin.math.abs(sample)<=64) quiet+1 else 0
    longestQuiet=maxOf(longestQuiet,quiet)
   }
   remaining-=count
  }
 }
 val frames=wave.bytes/2
 val mean=sum.toDouble()/frames
 val deviation=kotlin.math.sqrt((squares.toDouble()/frames-mean*mean).coerceAtLeast(0.0))
 NeuralSignal(frames*1000/wave.rate,deviation,longestQuiet*1000/wave.rate)
}

private fun <T> readNeuralWav(file:File, read:(RandomAccessFile,NeuralWave)->T):T? = try {
 RandomAccessFile(file,"r").use { src ->
   fun tag():String { val a=ByteArray(4);src.readFully(a);return String(a,Charsets.US_ASCII) }
   fun uint():Long = Integer.reverseBytes(src.readInt()).toLong() and 0xffffffffL
   require(tag()=="RIFF")
   val end=uint()+8
   require(end==src.length() && tag()=="WAVE")
   var rate=0
   var align=0
   var data=0L
   val spans=mutableListOf<PcmSpan>()
   while(src.filePointer+8<=end){
    val type=tag();val n=uint();val next=src.filePointer+n+(n%2)
    require(next<=end)
    if(type=="fmt "){
     require(n>=16)
     val a=ByteArray(16);src.readFully(a)
     val fmt=java.nio.ByteBuffer.wrap(a).order(java.nio.ByteOrder.LITTLE_ENDIAN)
     require(fmt.getShort(0).toInt()==1 && fmt.getShort(2).toInt()==1 && fmt.getShort(14).toInt()==16)
     rate=fmt.getInt(4)
     require(rate in 8000..192000)
     align=fmt.getShort(12).toInt()
     require(align==2)
    }else if(type=="data"){
     require(align>0 && n>0 && n%align==0L)
     spans.add(PcmSpan(src.filePointer,n))
     data+=n
    }
    src.seek(next)
   }
   require(src.filePointer==end && data>0 && align==2)
   read(src,NeuralWave(rate,data,spans))
  }
 }catch(e:Exception){null}
