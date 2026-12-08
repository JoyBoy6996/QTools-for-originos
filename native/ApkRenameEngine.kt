package com.qtools.originos

import com.reandroid.apk.ApkModule
import com.reandroid.arsc.chunk.xml.ResXmlElement
import com.reandroid.arsc.chunk.xml.ResXmlAttribute
import com.reandroid.arsc.value.ValueType

internal object ApkRenameEngine{
 private const val NS="http://schemas.android.com/apk/res/android"
 private val permissionTags=setOf("permission","permission-tree","permission-group","uses-permission","uses-permission-sdk-23","uses-permission-sdk-m")
 private val componentTags=setOf("activity","activity-alias","service","receiver","provider")
 private val classes=setOf("name","targetActivity","backupAgent","appComponentFactory","manageSpaceActivity","parentActivityName","zygotePreloadName")
 private val permissionAttrs=setOf("permission","readPermission","writePermission","permissionGroup")
 data class Result(val authorities:List<String>,val permissions:List<String>,val warnings:List<String>)
 private fun nodes(root:ResXmlElement):Sequence<ResXmlElement> = sequence{
  val stack=java.util.ArrayDeque<ResXmlElement>();stack.push(root);var count=0
  while(stack.isNotEmpty()){
   val node=stack.pop();require(++count<=20000){"Manifest node limit"};yield(node)
   node.iterator().asSequence().filterIsInstance<ResXmlElement>().toList().asReversed().forEach{stack.push(it)}
  }
 }
 private class Plan(private val a:ApkModule){
  private val literals=mutableListOf<Pair<ResXmlAttribute,String>>()
  private val resources=linkedMapOf<Int,Pair<List<com.reandroid.arsc.value.Entry>,List<String>>>()
  fun rewrite(att:ResXmlAttribute,transform:(String)->String){
   when(att.getValueType()){
    ValueType.STRING->{val old=att.getValueAsString().orEmpty();val next=transform(old);if(next!=old)literals.add(att to next)}
    ValueType.REFERENCE->{
     val id=att.getData()
     val entries=a.getTableBlock(false)?.getEntries(id)?.asSequence()?.filter{!it.isNull()}?.toList().orEmpty()
     require(entries.isNotEmpty()){"Unresolved manifest reference: "+att.getName()+" @"+Integer.toHexString(id)}
     require(entries.all{!it.isComplex()&&it.getValueType()==ValueType.STRING&&it.getValueAsStyleDocument()?.hasElements()!=true}){"Unsupported non-string manifest reference: "+att.getName()}
     val values=entries.map{transform(it.getValueAsString().orEmpty())}
     val prior=resources[id]
     require(prior==null||prior.second==values){"Shared resource has conflicting rename requirements: "+Integer.toHexString(id)}
     resources[id]=entries to values
    }
    else->error("Unsupported manifest attribute type: "+att.getName())
   }
  }
  fun apply(){
   literals.forEach{(a,s)->a.setValueAsString(s)}
   resources.values.forEach{(entries,values)->entries.zip(values).forEach{(e,v)->if(e.getValueAsString()!=v)e.setValueAsString(v)}}
  }
 }
 fun declaredAuthorities(a:ApkModule):Set<String>{
  val all=linkedSetOf<String>()
  val app=a.getAndroidManifest().getApplicationElement()?:return emptySet()
  for(n in app.iterator().asSequence().filterIsInstance<ResXmlElement>().filter{it.getName()=="provider"}){
   val att=n.searchAttribute(NS,"authorities")?:error("Provider has no authority")
   val values=when(att.getValueType()){
    ValueType.STRING->listOf(att.getValueAsString().orEmpty())
    ValueType.REFERENCE->a.getTableBlock(false)?.getEntries(att.getData())?.asSequence()?.filter{!it.isNull()}?.map{
     require(!it.isComplex()&&it.getValueType()==ValueType.STRING){"Unresolved provider authority"};it.getValueAsString().orEmpty()
    }?.distinct()?.toList().orEmpty()
    else->error("Unsupported provider authority")
   }
   require(values.size==1){"Provider authority differs between resource configurations or is unresolved"}
   val items=values.single().split(';')
   require(items.all{it.isNotBlank()}){"Empty provider authority"}
   for(item in items)require(all.add(item)){"Duplicate provider authority: $item"}
  }
  return all
 }
 fun rename(a:ApkModule,new:String):Result{
  require(ApkRenamePolicy.valid(new)){"Invalid application ID"}
  val m=checkNotNull(a.getAndroidManifest());val root=checkNotNull(m.getManifestElement());val old=m.getPackageName()
  require(!old.isNullOrBlank()){"Missing original application ID"}
  if(old==new)return Result(emptyList(),emptyList(),emptyList())
  require(root.searchAttribute(NS,"sharedUserId")==null){"Shared UID applications cannot be renamed safely"}
  require(nodes(root).none{it.getName()=="instrumentation"}){"Instrumentation target contracts prevent safe renaming"}
  val authorities=linkedSetOf<String>();val permissions=linkedSetOf<String>();val warnings=linkedSetOf<String>();val plan=Plan(a)
  for(n in nodes(root)){
   val tag=n.getName()
   for(att in n.getAttributes().asSequence().toList()){
    if(att.getUri()!=NS)continue
    val key=att.getName()
    when{
     (tag=="application"||tag in componentTags)&&key in classes->{
      // Only class-specific fields; component namespace remains unchanged.
      plan.rewrite(att){ApkRenamePolicy.className(it,old)}
     }
     tag=="provider"&&key=="authorities"->plan.rewrite(att){value->
      val (next,fixed)=ApkRenamePolicy.authorities(value,old,new)
      if(next!=value)authorities.add("$value → $next")
      if(fixed.isNotEmpty())warnings.add("Unchanged provider authorities may conflict with installed apps: "+fixed.joinToString())
      next
     }
     key in permissionAttrs||(tag in permissionTags&&key=="name")->plan.rewrite(att){value->
      val next=ApkRenamePolicy.owned(value,old,new)
      if(next!=value)permissions.add("$value → $next");next
     }
     key in setOf("taskAffinity","process")&&(tag=="application"||tag in componentTags)->plan.rewrite(att){ApkRenamePolicy.owned(it,old,new)}
     key=="name"&&tag in setOf("action","category")&&att.getValueType()==ValueType.STRING->{
      val value=att.getValueAsString().orEmpty()
      if(ApkRenamePolicy.owned(value,old,new)!=value)warnings.add("Package-specific intent name kept unchanged: "+value.take(180))
     }
    }
   }
  }
  // Only rename the manifest and package-owned resource tables, not foreign library namespaces.
  plan.apply()
  declaredAuthorities(a)
  m.setPackageName(new)
  if(a.hasTableBlock())for(p in a.getTableBlock(false).getPackageArray().listItems()){
   val previous=p.getName()
   if(previous!=null){val next=ApkRenamePolicy.owned(previous,old,new);if(next!=previous)p.setName(next)}
  }
  a.refreshManifest();a.refreshTable()
  warnings.add("Executable code is unchanged; hardcoded identifiers and integrity checks can prevent launch.")
  return Result(authorities.toList(),permissions.toList(),warnings.toList())
 }
}
