package com.hinz.ideamap.cleanup

/** Decode exactly one complete JSON string, never replace escapes in plain transcript text. */
object CleanupResponseFormat {
    fun normalize(reply:String):String {
        val s=reply.trim()
        decode(s)?.let{return it.trim()}
        if(s.endsWith(CleanupRules.END)) {
            decode(s.removeSuffix(CleanupRules.END).trim())?.let{return it.trim()+CleanupRules.END}
        }
        return s
    }
    private fun decode(s:String):String? {
        if(s.length<2 || s.first()!='"' || s.last()!='"')return null
        val out=StringBuilder();var i=1
        while(i<s.lastIndex){
            val c=s[i++]
            if(c=='"' || c.code<32)return null
            if(c!='\\'){out.append(c);continue}
            if(i>=s.lastIndex)return null
            when(val escape=s[i++]){
                '"','\\','/'->out.append(escape)
                'n'->out.append('\n');'r'->out.append('\r');'t'->out.append('\t')
                'b'->out.append('\b');'f'->out.append('\u000c')
                'u'->{if(i+4>s.lastIndex)return null;val hex=s.substring(i,i+4);if(!hex.all{it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F'})return null;val code=hex.toInt(16);out.append(code.toChar());i+=4}
                else->return null
            }
        }
        return out.toString()
    }
}
