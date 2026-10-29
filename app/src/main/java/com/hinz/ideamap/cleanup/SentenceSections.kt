package com.hinz.ideamap.cleanup

/** Experimental punctuation-based sentences; long/unpunctuated speech keeps a cap. */
object SentenceSections {
    const val mode="Sentence trial (200-character cap)"
    fun split(text:String):List<String> {
        require(text.isNotBlank())
        val sections=mutableListOf<String>();var start=0
        fun add(part:String){
            if(part.isBlank()) { if(sections.isNotEmpty())sections[sections.lastIndex]+=part }
            else sections+=CleanupRules.chunks(part,200)
        }
        for(boundary in Regex("[.!?][\\\"’”']?\\s+").findAll(text)){
            val end=boundary.range.last+1
            add(text.substring(start,end));start=end
        }
        if(start<text.length)add(text.substring(start))
        return sections
    }
}
