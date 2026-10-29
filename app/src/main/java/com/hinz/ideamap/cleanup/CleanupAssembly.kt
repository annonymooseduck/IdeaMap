package com.hinz.ideamap.cleanup

/** Restore original edge whitespace; chunk boundaries are not paragraph boundaries. */
object CleanupAssembly {
    fun section(original:String,cleaned:String):String {
        if(original==cleaned)return original
        val leading=original.takeWhile{it.isWhitespace()}
        val trailing=original.takeLastWhile{it.isWhitespace()}
        return leading+cleaned.trim()+trailing
    }
}
