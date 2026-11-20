package com.hinz.ideamap.render

import org.json.JSONObject
import org.json.JSONArray

/** Only local display preferences cross the WebView boundary. No map/source writes. */
object ViewerSettings {
    val layouts=setOf("mind_map","outline","flowchart","graph","pros_cons","timeline","tiers")
    fun clean(text:String,ids:Set<String>):String {
        require(text.length<=32_000)
        val input=JSONObject(text)
        val layout=(input.opt("layout") as? String)?.takeIf{it in layouts}?:"mind_map"
        val raw=input.optJSONArray("tiers")
        val tiers=(0 until (raw?.length()?:0).coerceAtMost(8)).mapNotNull{(raw?.opt(it) as? String)?.trim()?.takeIf{it.isNotEmpty() && it.length<=60}}
            .ifEmpty{listOf("Context","Ideas","Details")}
        fun choices(key:String,allowed:(Any?)->Boolean):JSONObject {
            val values=input.optJSONObject(key)?:return JSONObject()
            val result=JSONObject()
            for(id in ids)if(allowed(values.opt(id)))result.put(id,values.opt(id))
            return result
        }
        return JSONObject().put("layout",layout).put("tiers",JSONArray(tiers))
            .put("groups",choices("groups"){it in setOf("pro","con","context")})
            .put("assignments",choices("assignments"){it is Int && it in tiers.indices}).toString()
    }
}

internal fun mapFingerprint(json: String): String =
    java.security.MessageDigest.getInstance("SHA-256").digest(json.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

internal fun mapQuestionId(index: Int, gap: org.json.JSONObject, isMerged: Boolean): String =
    if (!isMerged) index.toString() else "merged-" + java.util.UUID.nameUUIDFromBytes(
        (gap.getString("about_node") + "\n" + gap.getString("question")).toByteArray(Charsets.UTF_8)
    )
