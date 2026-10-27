package com.hinz.ideamap.cleanup

/** Conservative checks are not a guarantee of meaning preservation; show both texts for review. */
object CleanupRules {
    const val END = "<END_CLEAN>"
    fun chunks(text:String,limit:Int=500):List<String> {
        require(text.isNotBlank()) { "There is no transcript to clean." }
        val result=mutableListOf<String>(); var start=0
        while(start<text.length) {
            var end=minOf(start+limit,text.length)
            if(end<text.length) {
                val boundary=text.lastIndexOfAny(charArrayOf(' ','\n'),end)
                if(boundary>start) end=boundary+1
                else if(Character.isHighSurrogate(text[end-1])) end--
            }
            result+=text.substring(start,end);start=end
        }
        return result
    }
    private val words=Regex("[\\p{L}\\p{N}]+(?:['’][\\p{L}]+)?")
    private fun tokens(s:String)=words.findAll(s).map { it.value.lowercase().replace('’','\'') }.toList()
    fun validate(raw:String,reply:String):String {
        val s=reply.trim()
        require(s.endsWith(END)) { "Cleanup response was incomplete. Use the raw transcript or retry." }
        val clean=s.removeSuffix(END).trim()
        val input=tokens(raw);val output=tokens(clean)
        require(clean.isNotBlank() && output.size>=input.size/2 && output.size<=input.size) { "Cleanup changed too much text. Use raw transcript." }
        var position=0
        for(word in output) { while(position<input.size && input[position]!=word) position++; require(position<input.size){"Cleanup added or reordered words. Use raw transcript."};position++ }
        fun protected(tokens:List<String>)=tokens.filter { it.any(Char::isDigit) || it in setOf("no","not","never","cannot","can't","don't","won't","without","isn't","wasn't","didn't","shouldn't","wouldn't","couldn't") }
        require(protected(input)==protected(output)) { "Cleanup changed numbers or negation. Use raw transcript." }
        return clean
    }
}
