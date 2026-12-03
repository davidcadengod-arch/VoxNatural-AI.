package com.voxnatural.app
import java.security.MessageDigest
import java.nio.ByteBuffer
object ConversionIdentity {
 fun key(text:String,reference:Pair<FloatArray,Int>?):String {
  val digest=MessageDigest.getInstance("SHA-256")
  val bytes=text.toByteArray(Charsets.UTF_8)
  digest.update(ByteBuffer.allocate(4).putInt(bytes.size).array())
  digest.update(bytes)
  if(reference!=null){
   val buffer=ByteBuffer.allocate(8192)
   buffer.putInt(reference.second)
   for(sample in reference.first) {
    if(!buffer.hasRemaining()) {
     digest.update(buffer.array())
     buffer.clear()
    }
    buffer.putFloat(sample)
   }
   digest.update(buffer.array(),0,buffer.position())
  }
  return digest.digest().joinToString(""){"%02x".format(it.toInt() and 255)}
 }
}
