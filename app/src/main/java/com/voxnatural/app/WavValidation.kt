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
private data class NeuralWave(val rate:Int,val bytes:Long,val first:PcmSpan,val last:PcmSpan)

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
    var first:PcmSpan?=null
    var last:PcmSpan?=null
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
     val span=PcmSpan(src.filePointer,n)
     if(first==null) first=span
     last=span
     data+=n
    }
    src.seek(next)
   }
   require(src.filePointer==end && data>0 && align==2)
   read(src,NeuralWave(rate,data,requireNotNull(first),requireNotNull(last)))
  }
 }catch(e:Exception){null}
