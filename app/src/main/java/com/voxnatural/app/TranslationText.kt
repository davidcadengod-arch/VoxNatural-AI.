package com.voxnatural.app

internal enum class SourceLanguage(val label:String,val prompt:String) {
 AUTO("Automático","the language of the source"),
 EN("Inglés","English"), JA("Japonés","Japanese"), ZH("Chino","Chinese"), KO("Coreano","Korean");

 companion object {
  fun detect(text:String):SourceLanguage {
   var han=0
   var kana=0
   var hangul=0
   var latin=0
   text.take(12000).codePoints().forEach {
    when(Character.UnicodeScript.of(it)) {
     Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA -> kana++
     Character.UnicodeScript.HANGUL -> hangul++
     Character.UnicodeScript.HAN -> han++
     Character.UnicodeScript.LATIN -> latin++
     else -> Unit
    }
   }
   return when {
    hangul>0 && hangul>kana && (hangul+han)*2>=latin -> KO
    kana>0 && (kana+han)*2>=latin -> JA
    han>0 && han*2>=latin -> ZH
    latin>0 -> EN
    else -> AUTO
   }
  }
 }
}

internal data class TranslationPart(val prefix:String,val content:String,val suffix:String) {
 fun output(translated:String)=prefix+translated+suffix
}

private val chapterLabels=Regex(
 "^(?:(?:chapter|cap[ií]tulo|part|parte)\\s+(?:[0-9]+|[ivxlcdm]+)(?:\\s*[:.\\-–—].*)?|" +
 "第[0-9一二三四五六七八九十百零〇]+[章节章節回].*|제?\\s*[0-9]+\\s*장(?:\\s*[:.\\-–—].*)?)$",
 RegexOption.IGNORE_CASE
)

internal fun translationChapterStarts(parts:List<TranslationPart>):List<Int> =
 parts.mapIndexedNotNull { index,part ->
  index.takeIf { part.content.length in 2..90 && chapterLabels.matches(part.content) }
 }

private val writtenNumbers=Regex("\\p{Nd}+(?:[.:,]\\p{Nd}+)*")

internal fun hasDifferentWrittenNumbers(original:String,draft:String):Boolean {
 fun numbers(text:String)=writtenNumbers.findAll(text).map { match ->
  match.value.map { character ->
   when {
    character==',' -> '.'
    character.isDigit() -> ('0'.code+Character.digit(character,10)).toChar()
    else -> character
   }
  }.joinToString("")
 }.sorted().toList()
 return numbers(original)!=numbers(draft)
}

internal fun splitForTranslation(text:String,limit:Int=480):List<TranslationPart> {
 require(limit>=32)
 val result=mutableListOf<TranslationPart>()
 fun append(line:String,breaks:String) {
  if(line.isBlank()) {
   result.add(TranslationPart("","",line+breaks))
   return
  }
  var start=0
  while(start<line.length) {
   var end=(start+limit).coerceAtMost(line.length)
   if(end<line.length) {
    val sentence=line.lastIndexOfAny(charArrayOf('.','!','?','。','！','？'),end-1)
    val space=line.lastIndexOf(' ',end-1)
    end=when {
     sentence>=start+limit/2 -> sentence+1
     space>=start+limit/2 -> space+1
     !Character.isHighSurrogate(line[end-1]) -> end
     else -> end-1
    }
   }
   val part=line.substring(start,end)
   val leading=part.takeWhile(Char::isWhitespace)
   val tail=part.drop(leading.length)
   val core=tail.trimEnd()
   val suffix=tail.substring(core.length)+(if(end==line.length) breaks else "")
   result.add(TranslationPart(leading,core,suffix))
   start=end
  }
 }
 var start=0
 for(newline in Regex("\\r\\n|[\\r\\n]").findAll(text)) {
  append(text.substring(start,newline.range.first),newline.value)
  start=newline.range.last+1
 }
 if(start<text.length) append(text.substring(start),"")
 return result
}
