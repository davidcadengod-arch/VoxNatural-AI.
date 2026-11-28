package com.voxnatural.app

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
