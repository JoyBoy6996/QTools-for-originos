package com.qtools.originos

/** Same three-column format and actual-present timestamp as the old regex parser. */
internal object PresentationParser {
    fun parse(raw:String):List<Long>{
        val result=ArrayList<Long>(128)
        var ordered=true
        for(line in raw.lineSequence().drop(1)){
            val tokens=java.util.StringTokenizer(line.trim()," \t\n\r\u000B\u000C")
            if(tokens.countTokens()!=3)continue
            tokens.nextToken()
            val stamp=tokens.nextToken().toLongOrNull()?:continue
            if(stamp<=0||stamp==Long.MAX_VALUE)continue
            val last=result.lastOrNull()
            if(last!=null&&stamp<last)ordered=false
            if(last!=stamp)result.add(stamp)
        }
        return if(ordered)result else result.distinct().sorted()
    }
}
