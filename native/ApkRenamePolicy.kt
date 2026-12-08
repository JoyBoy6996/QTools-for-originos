package com.qtools.originos

/** Only package-owned identifiers are rewritten; never substitute class names or arbitrary text. */
internal object ApkRenamePolicy{
 private val pkg=Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
 fun valid(name:String)=name.length<=200&&pkg.matches(name)
 fun owned(value:String,old:String,new:String)=if(value==old||value.startsWith(old+"."))new+value.substring(old.length)else value
 fun className(value:String,old:String)=when{
  value.isBlank()->value
  value.startsWith(".")->old+value
  !value.contains('.') ->old+"."+value
  else->value
 }
 fun authorities(value:String,old:String,new:String):Pair<String,List<String>>{
  val parts=value.split(';')
  require(parts.isNotEmpty()&&parts.all{it.isNotBlank()&&it==it.trim()&&it.length<=512&&it.matches(Regex("[A-Za-z0-9_.-]+"))}){"Unsupported provider authority syntax"}
  val rewritten=parts.map{owned(it,old,new)}
  require(rewritten.distinct().size==rewritten.size){"Provider authority collision after rename"}
  return rewritten.joinToString(";") to parts.filter{owned(it,old,new)==it}
 }
}
