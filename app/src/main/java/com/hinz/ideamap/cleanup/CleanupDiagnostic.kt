package com.hinz.ideamap.cleanup

/** Fixed synthetic inputs only. Never obtains a recording or transcript from Room. */
object CleanupDiagnostic {
    val fixtures=listOf(
        "word repetition" to "Um we need need chairs, chairs, chairs for the room.",
        "phrase repetition" to "The next step the next step the next step is to call Maya.",
        "facts and unfinished thought" to "Bring 12 chairs, not 20. But I am",
        "meaningful repetition" to "It was very, very important. I had had enough."
    )
    fun evaluate(input:String,response:String):String {
        val normalized=CleanupResponseFormat.normalize(response)
        val marker=normalized.endsWith(CleanupRules.END)
        return try {
            val accepted=CleanupRules.validate(input,response)
            "Completion marker: $marker\nValidator: ${if(accepted==input) "UNCHANGED" else "EDIT ACCEPTED"}\nValidated text:\n$accepted"
        }catch(e:CleanupRejected){"Completion marker: $marker\nValidator: REJECTED\nReason: ${e.message}"}
    }
}
