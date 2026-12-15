package com.qtools.originos

/** Never retry a mutation unless a fresh read proves the original is still present. */
internal object TweaksWritePath {
    data class Method(val name:String,val write:()->Unit)
    private fun display(value:String?)=when(value){
        null->"<absent>"
        ""->"<empty>"
        else->value.take(120)
    }
    private fun detail(e:Throwable)=(e.message?:e.javaClass.simpleName).replace(Regex("[\\r\\n]+")," ").take(150)
    fun apply(key:TweaksPolicy.Key,expected:String?,desired:String?,read:()->String?,methods:List<Method>):String {
        val label=key.table+"/"+key.row
        val failures=mutableListOf<String>()
        fun verify():String?=try{read()}catch(e:Exception){
            throw IllegalStateException("$label: readback unavailable; stop retries. "+detail(e),e)
        }
        check(verify()==expected){"$label: setting changed before write"}
        if(expected==desired)return "unchanged"
        for(method in methods){
            val before=verify()
            if(before==desired)return "readback"
            check(before==expected){"$label: external change before "+method.name+" ("+display(before)+")"}
            try{method.write()}catch(e:Exception){failures.add(method.name+": "+detail(e))}
            catch(e:LinkageError){failures.add(method.name+": "+detail(e))}
            val actual=verify()
            if(actual==desired)return method.name
            check(actual==expected){"$label: "+method.name+" returned "+display(actual)+", requested "+display(desired)+"; no further writes"}
            if(failures.none{it.startsWith(method.name+":")})failures.add(method.name+": value unchanged")
        }
        error("$label: requested "+display(desired)+", original "+display(expected)+". "+failures.joinToString("; ").take(320))
    }
}
