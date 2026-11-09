package com.hinz.ideamap.cleanup

class CleanupRejected(val candidate: String, reason: String) : IllegalArgumentException(reason)

/** Conservative checks are not a guarantee of meaning preservation; show both texts for review. */
object CleanupRules {
    const val END = "<END_CLEAN>"
    fun chunks(text:String,limit:Int=500):List<String> {
        require(limit >= 2) { "Section limit must be at least two characters." }
        require(text.isNotBlank()) { "There is no transcript to clean." }
        val result=mutableListOf<String>(); var start=0
        while(start<text.length) {
            var end=minOf(start+limit,text.length)
            if(end<text.length) {
                // Prefer the last sentence/paragraph boundary within the budget.
                // Whitespace belongs to the preceding chunk so joining is lossless.
                val sentence=Regex("[.!?][\\\"’”']?\\s+|\\n[ \\t]*\\n").findAll(text.substring(start,end))
                    .lastOrNull()?.range?.last?.plus(start+1)
                val boundary=text.lastIndexOfAny(charArrayOf(' ','\n'),end-1)
                if(sentence!=null) end=sentence
                else if(boundary>start) end=boundary+1
                else if(Character.isHighSurrogate(text[end-1])) end--
            }
            result+=text.substring(start,end);start=end
        }
        return result
    }
    private val words=Regex("[\\p{L}\\p{N}]+(?:['’][\\p{L}]+)?")
    private fun tokens(s:String)=words.findAll(s).map { it.value.lowercase().replace('’','\'') }.toList()

    // Verify a deletion-only alignment: hesitation sounds or extra adjacent copies
    // of an already-retained phrase (up to six words). Never skip a distinct tail.
    private fun verifiedDisfluencyEdit(input:List<String>,output:List<String>):Boolean {
        if(output.isEmpty())return false
        val protected=setOf("no","not","never","cannot","can't","don't","won't","without","isn't","wasn't","didn't","shouldn't","wouldn't","couldn't")
        val meaningful=setOf("had","that","very","really","so","too","more","much")
        val reachable=Array(input.size+1){BooleanArray(output.size+1)}
        reachable[0][0]=true
        for(i in input.indices)for(j in 0..output.size)if(reachable[i][j]){
            if(j<output.size && input[i]==output[j])reachable[i+1][j+1]=true
            if(input[i] in setOf("um","uh","erm","er"))reachable[i+1][j]=true
            for(k in 1..minOf(6,i,j,input.size-i)){
                val phrase=input.subList(i,i+k)
                if(phrase.any{it in protected || it.any(Char::isDigit)})continue
                if(phrase.any{it in meaningful})continue
                if(phrase==input.subList(i-k,i) && phrase==output.subList(j-k,j))reachable[i+k][j]=true
            }
        }
        return reachable[input.size][output.size]
    }

    fun validate(raw:String,reply:String):String {
        val s=CleanupResponseFormat.normalize(reply)
        val clean=s.removeSuffix(END).trim()
        val input=tokens(raw);val output=tokens(clean)
        fun reject(reason:String):Nothing=throw CleanupRejected(clean,"$reason Input: ${input.size} words; model output: ${output.size} words.")
        if (!CleanupComparison.preservesMarkers(raw, clean)) reject("Qwen changed or removed an audio marker.")
        // A complete word-for-word echo needs no model edit. Keep original punctuation,
        // spacing and case rather than adopting any model formatting or quote wrapper.
        if(input.isNotEmpty() && output==input) return raw
        val verified=verifiedDisfluencyEdit(input,output)
        if(!s.endsWith(END) && !verified) reject("Qwen omitted the completion marker for changed text.")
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
        if(!verified && output.size*2<input.size && content(input)!=content(output)) reject("Qwen removed too much content.")
        return clean
    }
}
