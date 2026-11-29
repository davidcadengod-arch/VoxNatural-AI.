package com.voxnatural.app

internal enum class PocketMode(val label:String,val threads:Int) {
 ORIGINAL("Original · 4 hilos",4), BALANCED("Equilibrado · 2 hilos",2), FAST("Rápido experimental · 1 hilo",1);

 companion object {
  fun read(value:String?)=entries.find { it.name==value } ?: ORIGINAL
 }
}

internal enum class NarrationProfile(val label:String) {
 NEUTRAL("Neutra"), LITERARY("Literaria"), MEDICAL("Médica"), ACADEMIC("Académica"), EXPRESSIVE("Expresiva");

 fun speed(text:String):Float {
  val reflective=text.contains('…') || text.contains("...")
  val exclamation=text.any { it=='!' || it=='¡' }
  val question=text.trimEnd(' ','»','”','"').endsWith('?')
  val ordinary=when {
   reflective -> .92f
   exclamation -> 1.02f
   text.endsWith("?") -> .98f
   else -> .97f
  }
  return when(this) {
   NEUTRAL -> ordinary
   LITERARY -> if(question) .96f else ordinary
   MEDICAL -> .92f
   ACADEMIC -> .95f
   EXPRESSIVE -> when {
    reflective -> .90f
    exclamation -> 1.04f
    question -> .96f
    else -> ordinary
   }
  }
 }

 fun pauses(chunks:List<String>, base:List<Int>):List<Int> =
  narrationPauses(chunks,base).mapIndexed { index, pause ->
   if(pause==0 || index==base.lastIndex) pause else when(this) {
    NEUTRAL -> pause
    LITERARY -> if(chunks[index + 1].startsWith('—')) maxOf(pause,250) else pause
    MEDICAL, ACADEMIC -> if(pause>=100) pause+55 else pause
    EXPRESSIVE -> if(chunks[index].trimEnd(' ','»','”','"').endsWith('?')) pause+65 else pause
   }
  }

 companion object {
  fun read(value:String?)=entries.find { it.name==value } ?: NEUTRAL
 }
}
