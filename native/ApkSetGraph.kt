package com.qtools.originos

/** Platform-independent split topology validation. Names come from compiled manifest metadata. */
internal object ApkSetGraph {
 data class Node(
  val name:String,val pkg:String,val low:Int,val high:Int,val feature:Boolean,val configFor:String?,
  val dependencies:Set<String>,val required:Set<String>,val types:Set<String>,val splitRequired:Boolean
 )
 fun validate(parts:List<Node>):Node{
  require(parts.size in 1..128){"Select 1–128 APKs"}
  require(parts.map{it.name}.distinct().size==parts.size){"Duplicate split name or multiple base APKs"}
  val base=parts.singleOrNull{it.name.isEmpty()}?:error("Exactly one base APK is required")
  require(!base.feature&&base.configFor.isNullOrEmpty()){"Invalid base module"}
  require(parts.all{it.pkg==base.pkg&&it.low==base.low&&it.high==base.high}){"APK package or version mismatch"}
  require(!base.splitRequired||parts.size>1){"Base requires additional splits"}
  val byName=parts.associateBy{it.name}
  fun deps(p:Node)=p.dependencies+listOfNotNull(p.configFor?.takeIf{it.isNotEmpty()})
  val visiting=HashSet<String>();val done=HashSet<String>()
  fun visit(p:Node){
   if(p.name in done)return
   require(visiting.add(p.name)){"Cyclic split dependency"}
   for(d in deps(p)){
    require(d.isNotEmpty());val target=byName[d]?:error("Missing required split: $d")
    require(target.feature){"Dependency must target a feature: $d"};visit(target)
   }
   visiting.remove(p.name);done.add(p.name)
  }
  parts.forEach(::visit)
  for(p in parts.filter{it.feature&&it.splitRequired})require(parts.any{it.configFor==p.name}){"Feature requires configuration splits: "+p.name}
  val provided=parts.flatMap{it.types}.toSet();val required=parts.flatMap{it.required}.toSet()
  require(provided.containsAll(required)){"Missing required split types: "+(required-provided).joinToString()}
  return base
 }
}
