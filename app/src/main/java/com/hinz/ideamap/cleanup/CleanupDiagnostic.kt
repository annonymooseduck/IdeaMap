package com.hinz.ideamap.cleanup

/** Fixed synthetic inputs only. Never obtains a recording or transcript from Room. */
object CleanupDiagnostic {
    const val suite="length-position-v1"
    private const val context="The workshop will take place in the garden room on Saturday. Maya will open the side door before the visitors arrive. The tables belong beside the window, with a clear path through the middle of the room. We will place the paper on the shelves and leave the blue box near the entrance. After lunch, the group will finish the display and put the tools away."
    private val word="Um we need need chairs, chairs, chairs for the room."
    private val phrase="The next step the next step the next step is to call Maya."
    private val wordClean="We need chairs for the room."
    private val phraseClean="The next step is to call Maya."
    val fixtures=listOf(
        "word / short" to word,
        "word / long / beginning" to "$word $context",
        "word / long / end" to "$context $word",
        "phrase / short" to phrase,
        "phrase / long / beginning" to "$phrase $context",
        "phrase / long / end" to "$context $phrase",
        "facts and unfinished thought" to "Bring 12 chairs, not 20. But I am",
        "meaningful repetition" to "It was very, very important. I had had enough."
    )
    // Reference outputs are only used for reporting; never added to the model prompt.
    val references=listOf(wordClean,"$wordClean $context","$context $wordClean",
        phraseClean,"$phraseClean $context","$context $phraseClean",
        fixtures[6].second,fixtures[7].second)
    fun comparison(index:Int,response:String):String {
        fun comparable(text:String)=text.trim().replace(Regex("\\s+")," ").lowercase()
        val candidate=CleanupResponseFormat.normalize(response).removeSuffix(CleanupRules.END)
        return "Reference output (not sent to model):\n${references[index]}\nReference match (ignoring whitespace/case): ${comparable(candidate)==comparable(references[index])}"
    }
    fun evaluate(input:String,response:String):String {
        val normalized=CleanupResponseFormat.normalize(response)
        val marker=normalized.endsWith(CleanupRules.END)
        return try {
            val accepted=CleanupRules.validate(input,response)
            "Completion marker: $marker\nValidator: ${if(accepted==input) "UNCHANGED" else "EDIT ACCEPTED"}\nValidated text:\n$accepted"
        }catch(e:CleanupRejected){"Completion marker: $marker\nValidator: REJECTED\nReason: ${e.message}"}
    }
}
