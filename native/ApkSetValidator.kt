package com.qtools.originos

import com.android.apksig.ApkVerifier
import com.reandroid.apk.ApkModule
import com.reandroid.arsc.chunk.xml.ResXmlElement
import com.reandroid.arsc.value.ValueType
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** Manifest identity, not filename, determines the role and dependencies of each part. */
internal object ApkSetValidator{
 const val MAX_PARTS=128
 const val MAX_SET=2L*1024*1024*1024
 const val MAX_EXPANDED=4L*1024*1024*1024
 // File-size ceilings are not a guarantee of heap availability for complex resources.
 const val MAX_PART=ApkArchivePolicy.MAX_APK
 private const val NS="http://schemas.android.com/apk/res/android"
 data class Part(val file:File,val name:String,val pkg:String,val low:Int,val high:Int,val min:Int?,val configFor:String?,val feature:Boolean,val dependencies:Set<String>,val required:Set<String>,val types:Set<String>,val splitRequired:Boolean){
  fun json()=JSONObject().put("name",name).put("role",if(name.isEmpty())"Base" else if(feature)"Feature" else "Configuration").put("bytes",file.length()).put("depends",JSONArray(dependencies.sorted())).put("configFor",configFor?:JSONObject.NULL)
 }
 data class SetInfo(val base:Part,val parts:List<Part>,val signer:String,val warnings:List<String>)
 private fun children(e:ResXmlElement)=e.iterator().asSequence().filterIsInstance<ResXmlElement>()
 private fun str(e:ResXmlElement?,name:String):String?{
  val a=e?.searchAttribute(NS,name)?:e?.searchAttributeByName(name)?:return null
  require(a.getValueType()==ValueType.STRING){"Unsupported manifest value: $name"}
  return a.getValueAsString()
 }
 private fun flag(e:ResXmlElement?,name:String):Boolean{
  val a=e?.searchAttribute(NS,name)?:e?.searchAttributeByName(name)?:return false
  require(a.getValueType()==ValueType.BOOLEAN){"Unsupported manifest flag: $name"}
  return a.getValueAsBoolean()
 }
 private fun types(s:String?)=s.orEmpty().split(',').map{it.trim()}.filter{it.isNotEmpty()}.toSet()
 fun read(file:File,a:ApkModule):Part{
  val m=checkNotNull(a.getAndroidManifest());val root=checkNotNull(m.getManifestElement());val app=m.getApplicationElement()
  val pkg=m.getPackageName().orEmpty();require(pkg.isNotBlank())
  val name=m.getSplit().orEmpty()
  require(name.length<=200&&(name.isEmpty()||Regex("[A-Za-z0-9_][A-Za-z0-9_.-]*").matches(name))){"Invalid split name"}
  val version=m.getVersionCode()?:error("Version code missing")
  val high=root.searchAttribute(NS,"versionCodeMajor")?.getData()?:0
  val configFor=str(root,"configForSplit")
  val deps=children(root).filter{it.getName()=="uses-split"}.map{str(it,"name")?:error("Unnamed split dependency")}.toSet()
  val play=app?.let{children(it).any{n->n.getName()=="meta-data"&&str(n,"name")=="com.android.vending.splits.required"&&
    n.searchAttribute(NS,"value")?.let{v->v.getValueType()==ValueType.BOOLEAN&&!v.getValueAsBoolean()}!=true}}?:false
  return Part(file,name,pkg,version,high,m.getMinSdkVersion(),configFor, name.isNotEmpty()&&(flag(root,"isFeatureSplit")||!name.startsWith("config.")&&configFor==null),deps,
   types(str(root,"requiredSplitTypes"))+types(str(app,"requiredSplitTypes")),types(str(root,"splitTypes")),flag(app,"isSplitRequired")||play)
 }
 fun metadata(file:File)=ApkEditorEngine.openPart(file,true){read(file,it)}
 fun validateParts(parts:List<Part>):Part{
  val base=ApkSetGraph.validate(parts.map{p->ApkSetGraph.Node(p.name,p.pkg,p.low,p.high,p.feature,p.configFor,p.dependencies,p.required,p.types,p.splitRequired)})
  return parts.single{it.name==base.name}
 }
 fun resourceIdentities(files:List<File>,cancel:()->Unit){
  val ids=HashMap<Int,String>()
  for(f in files)ApkEditorEngine.openPart(f,true){a->
   if(a.hasTableBlock())for(r in a.getTableBlock(false).getResources().asSequence()){
    cancel();if(!r.iterator(true).hasNext())continue
    val identity=r.getPackageName()+":"+r.getType()+"/"+r.getName()
    val old=ids.putIfAbsent(r.getResourceId(),identity)
    require(old==null||old==identity){"Conflicting resource identity: $identity"}
   }
  }
 }
 fun certificate(file:File,min:Int):String{
  val v=ApkVerifier.Builder(file).setMinCheckedPlatformVersion(min).build().verify()
  require(v.isVerified&&v.signerCertificates.isNotEmpty()){"APK signature is not valid: "+file.name}
  return v.signerCertificates.map{cert->MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString(":"){"%02X".format(it.toInt() and 255)}}.sorted().joinToString(",")
 }
 fun inspect(files:List<File>,cancel:()->Unit={},aligned:Boolean=false,verify:Boolean=true):SetInfo{
  require(files.size in 1..MAX_PARTS&&files.sumOf{it.length()}<=MAX_SET){"APK set exceeds size limit"}
  var expanded=0L
  val parts=files.map{f->cancel();expanded+=ApkArchivePolicy.validate(f,aligned,cancel,maxExpanded=minOf(ApkArchivePolicy.MAX_EXPANDED,MAX_EXPANDED-expanded));require(expanded<=MAX_EXPANDED){"Expanded set exceeds limit"};metadata(f)}
  val base=validateParts(parts);val min=base.min?:1
  require(min in 1..10000){"Unsupported minSdk"}
  val signers=if(verify)parts.map{cancel();certificate(it.file,min)}.distinct()else emptyList()
  require(!verify||signers.size==1){"Split signing certificates differ"}
  val warnings=mutableListOf("Known manifest dependencies checked; missing on-demand modules cannot always be detected.")
  if(parts.none{it.name.isNotEmpty()})warnings.add("Only a base APK was supplied; this workspace cannot merge it.")
  if(parts.any{it.feature})warnings.add("Feature modules may be merged when manifest, resources and executable content checks pass.")
  return SetInfo(base,parts.sortedWith(compareBy<Part>{it.name.isNotEmpty()}.thenBy{it.name}),signers.firstOrNull().orEmpty(),warnings)
 }
}
