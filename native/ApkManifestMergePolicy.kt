package com.qtools.originos

import com.reandroid.apk.ApkModule
import com.reandroid.arsc.chunk.xml.ResXmlElement
import com.reandroid.arsc.chunk.xml.ResXmlAttribute
import com.reandroid.arsc.value.ValueType

/** Verify the exact subset the pinned library merges; reject unsupported manifest semantics. */
internal object ApkManifestMergePolicy{
 private const val NS="http://schemas.android.com/apk/res/android"
 private val rootTags=setOf("uses-permission","uses-permission-sdk-23","uses-permission-sdk-m","permission","permission-group","permission-tree","uses-feature","uses-library")
 private val appTags=setOf("activity","activity-alias","service","receiver","provider","meta-data","uses-library","uses-native-library","property")
 private val classTags=setOf("activity","activity-alias","service","receiver","provider")
 private val ignoredMeta=setOf("com.android.vending.splits","com.android.vending.splits.required","com.android.stamp.source","com.android.stamp.type","com.android.vending.derived.apk.id","com.android.dynamic.apk.fused.modules")
 private fun children(e:ResXmlElement?)=e?.iterator()?.asSequence()?.filterIsInstance<ResXmlElement>()?:emptySequence()
 private fun name(e:ResXmlElement):String?=e.searchAttribute(NS,"name")?.takeIf{it.getValueType()==ValueType.STRING}?.getValueAsString()
 private fun value(a:ResXmlAttribute)=if(a.getValueType()==ValueType.STRING)a.getValueAsString().orEmpty() else if(a.getValueType()==ValueType.BOOLEAN)a.getValueAsBoolean().toString() else a.getData().toString()
 private fun attrs(e:ResXmlElement?)=e?.getAttributes()?.asSequence()?.associate{(it.getUri().orEmpty()+":"+it.getName()) to (it.getValueType().name+":"+value(it))}.orEmpty()
 private fun canonical(e:ResXmlElement,depth:Int=0):String{
  require(depth<=64){"Manifest nesting limit"}
  fun field(s:String)=s.length.toString()+":"+s
  return field(e.getUri().orEmpty())+field(e.getName())+attrs(e).toSortedMap().entries.joinToString(""){field(it.key)+field(it.value)}+"["+children(e).joinToString(""){field(canonical(it,depth+1))}+"]"
 }
 private fun named(e:ResXmlElement,scope:String,pkg:String):String{
  val n=name(e)?:error("Unsupported unnamed "+scope+"/"+e.getName())
  val id=if(scope=="application"&&e.getName() in classTags)ApkRenamePolicy.className(n,pkg)else n
  return scope+"/"+e.getName()+"/"+id
 }
 private fun flag(root:ResXmlElement,name:String):Boolean{
  val a=root.searchAttribute(NS,name)?:root.searchAttributeByName(name)?:return false
  require(a.getValueType()==ValueType.BOOLEAN){"Unsupported $name"}
  return a.getValueAsBoolean()
 }
 fun preflight(modules:List<Pair<ApkSetValidator.Part,ApkModule>>):Map<String,String>{
  val (base,baseModule)=modules.first();require(base.name.isEmpty())
  val bm=checkNotNull(baseModule.getAndroidManifest());val br=checkNotNull(bm.getManifestElement());val ba=bm.getApplicationElement()
  require(!flag(br,"isolatedSplits")){"Isolated split class loading cannot be flattened safely"}
  val expected=linkedMapOf<String,String>()
  fun include(n:ResXmlElement,scope:String,strict:Boolean){
   if(scope=="application"&&n.getName()=="meta-data"&&name(n) in ignoredMeta)return
   if(name(n)==null){require(!strict){"Unsupported unnamed "+scope+"/"+n.getName()};return}
   val key=named(n,scope,base.pkg);val sig=canonical(n)
   val old=expected.putIfAbsent(key,sig);require(old==null||old==sig){"Conflicting manifest declaration: $key (different values or attributes across APK modules)"}
  }
  for(n in children(br))if(n.getName() in rootTags)include(n,"manifest",false)
  for(n in children(ba))if(n.getName() in appTags)include(n,"application",false)
  val baseAttrs=attrs(ba);val baseSdk=children(br).firstOrNull{it.getName()=="uses-sdk"}
  if(baseAttrs[NS+":hasCode"]=="BOOLEAN:false"){
   require(modules.none{(_,a)->a.listInputSources().any{ApkMergeEngine.isDex(it.getAlias())}}){"Base disables code but the set contains DEX"}
  }
  for((part,module) in modules.drop(1)){
   val m=checkNotNull(module.getAndroidManifest());val root=checkNotNull(m.getManifestElement())
   require(!flag(root,"isolatedSplits")){"Isolated split: "+part.name}
   val app=m.getApplicationElement()
   for((key,v) in attrs(app)){
    if(key.endsWith(":hasCode")){
     require(v=="BOOLEAN:false"||baseAttrs[key]==null||baseAttrs[key]==v){"Base has incompatible code policy: "+part.name}
    }else require(baseAttrs[key]==v){"Feature application attribute differs: "+part.name+" / "+key}
   }
   for(n in children(root)){
    when(n.getName()){
     "application","uses-split"->Unit
     "uses-sdk"->{
      // Omitted attributes do not add requirements to the base manifest.
      // Any explicit differing requirement must still block the merge.
      val declared=attrs(n);val baseDeclared=attrs(baseSdk)
      require(children(n).none()&&declared.all{(key,v)->baseDeclared[key]==v}){"Feature SDK differs: "+part.name}
     }
     "module"->require(m.isFusingInclude()){"Feature lacks supported fusing metadata: "+part.name}
     in rootTags->{require(part.feature){"Unexpected configuration manifest declaration: "+part.name};include(n,"manifest",true)}
     else->error("Unsupported feature manifest element: "+part.name+" / "+n.getName())
    }
   }
   for(n in children(app)){
    // Configuration splits may carry named application metadata. Preserve it with
    // the same conflict and readback checks as feature metadata. Do not admit
    // executable components or other application declarations from config splits.
    val tag=n.getName()
    require(tag=="meta-data"||part.feature&&tag in appTags){"Unsupported module application element: "+part.name+" / "+tag}
    if(tag=="meta-data"){
     val key=name(n)?:error("Unnamed application metadata: "+part.name)
     if(key in ignoredMeta)continue
     require(key.isNotBlank()&&children(n).none()){"Malformed application metadata: "+part.name+" / "+key}
     val value=n.searchAttribute(NS,"value")
     val resource=n.searchAttribute(NS,"resource")
     require((value!=null) xor (resource!=null)){"Metadata must declare exactly one value or resource: "+part.name+" / "+key}
     if(resource!=null)require(resource.getValueType()==ValueType.REFERENCE){"Invalid metadata resource reference: "+part.name+" / "+key}
    }
    include(n,"application",true)
   }
  }
  return expected
 }
 fun verify(merged:ApkModule,pkg:String,expected:Map<String,String>){
  val m=checkNotNull(merged.getAndroidManifest());val root=checkNotNull(m.getManifestElement());val app=m.getApplicationElement()
  val actual=HashMap<String,String>()
  for((scope,nodes) in listOf("manifest" to children(root),"application" to children(app)))for(n in nodes){
   if(n.getName() !in (if(scope=="manifest")rootTags else appTags)||name(n)==null||scope=="application"&&n.getName()=="meta-data"&&name(n) in ignoredMeta)continue
   val key=named(n,scope,pkg);val sig=canonical(n);val previous=actual.putIfAbsent(key,sig)
   require(previous==null||previous==sig){"Merged manifest collision: $key"}
  }
  for((key,sig) in expected)require(actual[key]==sig){"Manifest declaration lost or changed: $key"}
  require(actual.keys==expected.keys){"Unexpected merged manifest declarations"}
 }
 fun removeDeliveryMetadata(a:ApkModule){
  val m=checkNotNull(a.getAndroidManifest());val root=checkNotNull(m.getManifestElement())
  for(n in children(m.getApplicationElement()).toList())if(n.getName()=="meta-data"&&name(n) in ignoredMeta)n.removeSelf()
  for(n in children(root).toList())if(n.getName() in setOf("uses-split","module"))n.removeSelf()
  m.refreshFull()
 }
}
