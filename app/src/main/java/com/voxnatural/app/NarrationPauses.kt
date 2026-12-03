package com.voxnatural.app

import java.io.File

internal const val ADAPTIVE_PAUSE_MARKER = "adaptive-pauses-v1"

internal fun joinPauseMs(planned:Int, previous:File, next:File, adaptive:Boolean):Int {
 if(!adaptive || planned<=0) return planned
 val remaining=planned-neuralEdgeSilenceMs(previous,planned,trailing=true)
 return if(remaining>0) remaining-neuralEdgeSilenceMs(next,remaining,trailing=false) else 0
}

internal fun effectivePauses(files:List<File>, planned:List<Int>, adaptive:Boolean):List<Int> =
 planned.mapIndexed { index, pause ->
  if(index<files.lastIndex) joinPauseMs(pause,files[index],files[index+1],adaptive) else pause
 }

/**
 * Adjust the joins while retaining the original text, phonemization and cached audio.
 * A paragraph break keeps its existing priority over punctuation.
 */
internal fun narrationPauses(chunks: List<String>, original: List<Int>): List<Int> =
 original.mapIndexed { index, pause ->
  if (index >= chunks.lastIndex || pause >= 240 || pause == 0)
   pause
  else {
   val end = chunks[index].trimEnd(' ', '»', '”', '"', '’')
   when {
    chunks[index + 1].startsWith('—') || chunks[index + 1].startsWith('«') -> maxOf(pause, 210)
    end.endsWith('?') || end.endsWith('!') -> maxOf(pause, 175)
    end.endsWith('…') || end.endsWith("...") -> maxOf(pause, 195)
    else -> pause
   }
  }
 }
