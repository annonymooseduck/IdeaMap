package com.hinz.ideamap.cleanup

class CleanupRejected(val candidate: String, reason: String) : IllegalArgumentException(reason)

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
        val s=CleanupResponseFormat.normalize(reply)
        val clean=s.removeSuffix(END).trim()
        val input=tokens(raw);val output=tokens(clean)
        fun reject(reason:String):Nothing=throw CleanupRejected(clean,"$reason Input: ${input.size} words; model output: ${output.size} words.")
        // A complete word-for-word echo needs no model edit. Keep original punctuation,
        // spacing and case rather than adopting any model formatting or quote wrapper.
        if(input.isNotEmpty() && output==input) return raw
        if(!s.endsWith(END)) reject("Qwen omitted the completion marker for changed text.")
        if(clean.isBlank() || output.isEmpty()) reject("Qwen returned no usable text.")
        if(output.size>input.size) reject("Qwen added text instead of only cleaning it.")
        var position=0
        for(word in output) {
            while(position<input.size && input[position]!=word) position++
            if(position==input.size) reject("Qwen added or reordered words.")
            position++
        }
        fun protected(tokens:List<String>)=tokens.filter { it.any(Char::isDigit) || it in setOf("no","not","never","cannot","can't","don't","won't","without","isn't","wasn't","didn't","shouldn't","wouldn't","couldn't") }
        if(protected(input)!=protected(output)) reject("Qwen changed numbers or negation.")
        // Removing many fillers/repetitions can be legitimate even in a short recording.
        fun content(tokens:List<String>):List<String> {
            val result=mutableListOf<String>()
            for(word in tokens) if(word !in setOf("um","uh","erm","er") && result.lastOrNull()!=word) result+=word
            return result
        }
        if(output.size*2<input.size && content(input)!=content(output)) reject("Qwen removed too much content.")
        return clean
    }
}
