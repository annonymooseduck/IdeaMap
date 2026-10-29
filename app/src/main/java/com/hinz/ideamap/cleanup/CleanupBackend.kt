package com.hinz.ideamap.cleanup

data class BackendChoice<T>(val value:T,val name:String,val note:String?=null)
object CleanupBackend {
    fun <T> create(preferGpu:Boolean,initialize:(Boolean)->T):BackendChoice<T> {
        if(!preferGpu)return BackendChoice(initialize(false),"CPU")
        return try{BackendChoice(initialize(true),"GPU")}
        catch(e:Exception){BackendChoice(initialize(false),"CPU","GPU initialization failed (${e.javaClass.simpleName}); CPU fallback used.")}
        catch(e:LinkageError){BackendChoice(initialize(false),"CPU","GPU native library unavailable; CPU fallback used.")}
    }
}
