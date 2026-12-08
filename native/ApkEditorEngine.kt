package com.qtools.originos

import com.reandroid.apk.ApkModule
import com.reandroid.archive.BlockInputSource
import com.reandroid.archive.FileInputSource
import com.reandroid.archive.writer.ZipAligner
import com.reandroid.arsc.chunk.xml.ResXmlAttribute
import com.reandroid.arsc.chunk.xml.ResXmlDocument
import com.reandroid.arsc.chunk.xml.ResXmlElement
import com.reandroid.arsc.value.Entry
import com.reandroid.arsc.value.ValueType
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

internal object ApkEditorEngine {
 private const val NS="http://schemas.android.com/apk/res/android"
 private val pkg=Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
 private fun manifest(a:ApkModule)=checkNotNull(a.getAndroidManifest())
 private fun children(e:ResXmlElement)=e.iterator().asSequence().filterIsInstance<ResXmlElement>()
 private fun app(a:ApkModule)=checkNotNull(manifest(a).getApplicationElement()){"Application element missing"}
 private fun text(s:String,max:Int=4096):String{require(s.length<=max&&!s.any{it.code<32&&it !in listOf('\t','\n','\r')}){"Invalid text"};return s}
 fun <T> open(file:File,work:(ApkModule)->T):T=openPart(file,false,work)
 fun <T> openPart(file:File,allowSplit:Boolean,work:(ApkModule)->T):T{
  val a=ApkModule.loadApkFile(file)
  try{
   a.setLoadDefaultFramework(false);val m=manifest(a)
   val root=checkNotNull(m.getManifestElement())
   if(allowSplit){require(!m.getPackageName().isNullOrBlank());return work(a)}
   val app=app(a)
   val splitFlag=app.searchAttribute(NS,"isSplitRequired")
   val splitTypes=root.searchAttribute(NS,"requiredSplitTypes")
   val playSplit=children(app).any{n->n.getName()=="meta-data"&&n.searchAttribute(NS,"name")?.getValueAsString()=="com.android.vending.splits.required"&&n.searchAttribute(NS,"value")?.let{it.getValueType()==ValueType.BOOLEAN&&!it.getValueAsBoolean()}!=true}
   require(!m.isSplit()&&!children(root).any{it.getName()=="uses-split"}&&(splitFlag==null||splitFlag.getValueType()==ValueType.BOOLEAN&&!splitFlag.getValueAsBoolean())&&(splitTypes==null||splitTypes.getValueAsString()=="")&&!playSplit){"Split-dependent APK unsupported"}
   require(!m.getPackageName().isNullOrBlank());return work(a)
  }finally{a.close()}
 }
 private fun permissions(a:ApkModule)=children(checkNotNull(manifest(a).getManifestElement())).filter{it.getName() in setOf("uses-permission","uses-permission-sdk-23","uses-permission-sdk-m")}.mapNotNull{e->e.searchAttribute(NS,"name")?.getValueAsString()?.let{e to it}}.toList()
 fun info(a:ApkModule):JSONObject{
  val m=manifest(a)
  val ref=m.getApplicationLabelReference()
  val label=m.getApplicationLabelString()?:if(ref!=null&&a.hasTableBlock()){
   a.getTableBlock(false)?.getEntries(ref)?.asSequence()?.firstOrNull{!it.isNull()&&it.isDefault()&&it.getValueType()==ValueType.STRING}?.getValueAsString()?:m.getPackageName()
  }else m.getPackageName()
  return JSONObject().put("packageName",m.getPackageName()).put("label",label).put("versionCodeMajor",major(a))
   .put("versionName",m.getVersionName()?:JSONObject.NULL).put("versionCode",m.getVersionCode()?:JSONObject.NULL)
   .put("minSdk",m.getMinSdkVersion()?:JSONObject.NULL).put("targetSdk",m.getTargetSdkVersion()?:JSONObject.NULL)
   .put("permissions",JSONArray(permissions(a).map{it.second}.distinct().sorted()))
 }
 private fun major(a:ApkModule)=manifest(a).getManifestElement()?.searchAttribute(NS,"versionCodeMajor")?.getData()?:0
 private fun resources(a:ApkModule):Sequence<Entry>{
  if(!a.hasTableBlock())return emptySequence()
  return (a.getTableBlock(false)?:return emptySequence()).getResources().asSequence().flatMap{it.iterator(true).asSequence()}
 }
 private fun editable(e:Entry):Boolean{
  if(e.isNull()||e.isComplex())return false
  val t=e.getValueType()?:return false
  return e.getTypeName()=="string"&&t==ValueType.STRING&&e.getValueAsStyleDocument()?.hasElements()!=true&&(e.getValueAsString()?.length?:0)<=4096||e.getTypeName()=="color"&&t.isColor()
 }
 private fun hex(n:Int)=String.format(java.util.Locale.ROOT,"#%08X",n)
 private fun color(s:String):Int{require(Regex("#[0-9a-fA-F]{6}([0-9a-fA-F]{2})?").matches(s)){"Use #RRGGBB or #AARRGGBB"};val d=s.drop(1);return (if(d.length==6)"FF"+d else d).toLong(16).toInt()}
 private fun page(rows:Sequence<JSONObject>,q:String,offset:Int):JSONObject{
  require(q.length<=120&&offset in 0..200000)
  val list=rows.filter{it.toString().contains(q.trim(),true)}.drop(offset).take(101).toList()
  return JSONObject().put("rows",JSONArray(list.take(100))).put("more",list.size>100)
 }
 private fun doc(a:ApkModule,file:String):ResXmlDocument{
  if(file=="AndroidManifest.xml")return manifest(a)
  require(ApkArchivePolicy.xml(file))
  require(checkNotNull(a.getInputSource(file)).getLength()<=ApkArchivePolicy.MAX_BINARY)
  return a.loadResXmlDocument(file)
 }
 private fun nodes(d:ResXmlDocument):Sequence<Pair<String,ResXmlElement>> = sequence{
  val stack=java.util.ArrayDeque<Pair<String,ResXmlElement>>();stack.push("0" to checkNotNull(d.getDocumentElement()));var count=0
  while(stack.isNotEmpty()){val pair=stack.pop();require(++count<=20000){"XML node limit"};yield(pair);val (p,e)=pair
   for(i in e.size()-1 downTo 0){val n=e.get(i);if(n is ResXmlElement)stack.push("$p/$i" to n)}}
 }
 private fun attrEditable(file:String,e:ResXmlElement,a:ResXmlAttribute):Boolean{
  val t=a.getValueType()
  if(t!=ValueType.STRING&&t!=ValueType.BOOLEAN&&!t.isInteger()&&!t.isColor())return false
  if(t==ValueType.STRING&&(a.getValueAsString()?.length?:0)>4096)return false
  return file!="AndroidManifest.xml"||e.getName() in setOf("application","activity","activity-alias","service","receiver","provider")&&a.getUri()==NS&&a.getName() in setOf("label","enabled","exported","description","process","authorities")
 }
 private fun attrValue(a:ResXmlAttribute)=when{
  a.getValueType()==ValueType.STRING->a.getValueAsString().orEmpty()
  a.getValueType()==ValueType.BOOLEAN->a.getValueAsBoolean().toString()
  a.getValueType().isColor()->hex(a.getData())
  a.getValueType().isInteger()->a.getData().toString()
  else->a.decodeValue().orEmpty()
 }
 fun browse(a:ApkModule,kind:String,file:String,q:String,offset:Int):JSONObject=when(kind){
  "resources"->page(resources(a).filter{editable(it)}.map{e->JSONObject().put("id",e.getResourceId()).put("config",e.getResConfig().toString()).put("name",e.getTypeName()+"/"+e.getName()).put("value",(if(e.getValueType().isColor())hex(e.getResValue().getData())else e.getValueAsString().orEmpty()).take(4096)).put("kind",if(e.getValueType().isColor())"color" else "string")},q,offset)
  "files"->page(a.listInputSources().asSequence().sortedBy{it.getAlias()}.map{val n=it.getAlias();JSONObject().put("path",n).put("bytes",it.getLength()).put("asset",ApkArchivePolicy.asset(n)).put("image",ApkArchivePolicy.image(n)).put("xml",ApkArchivePolicy.xml(n))},q,offset)
  "xml"->page(nodes(doc(a,file)).flatMap{(p,e)->e.getAttributes().asSequence().mapIndexed{i,att->JSONObject().put("node",p).put("tag",e.getName()).put("index",i).put("name",att.getName(true)).put("value",attrValue(att).take(4096)).put("kind",att.getValueType().name).put("editable",attrEditable(file,e,att))}},q,offset)
  else->error("Unknown browser")
 }
 private fun attach(a:ApkModule,path:String,file:File,replace:Boolean){
  require(file.isFile&&file.length() in 1L..ApkArchivePolicy.MAX_BLOB);val before=a.getInputSource(path)
  require((before!=null)==replace){"Entry missing or already exists"}
  if(!replace){
   require(a.listInputSources().none{existing->val n=existing.getAlias();n.removeSuffix("/")==path||n.startsWith(path+"/")||!n.endsWith("/")&&path.startsWith(n+"/")}){"Conflicting file/directory path"}
  }
  val src=FileInputSource(file,path);if(before!=null)src.copyAttributes(before);a.add(src)
 }
 fun apply(a:ApkModule,e:JSONObject,blob:(String)->File){
  val m=manifest(a);val s=e.optString("value")
  when(val kind=e.getString("kind")){
   "label"->{require(s.isNotBlank());m.setApplicationLabel(text(s,200))}
   "versionName"->{require(s.isNotBlank());m.setVersionName(text(s,200))}
   "versionCode"->{require(major(a)==0){"64-bit version code editing is unsupported"};val n=s.toIntOrNull();require(n!=null&&n>0){"Invalid version code"};m.setVersionCode(n)}
   "package"->{
    require(e.optBoolean("consent")&&s.length<=200&&pkg.matches(s)){"Invalid package ID"}
    require(checkNotNull(m.getManifestElement()).searchAttribute(NS,"sharedUserId")==null&&(m.getApplicationElement()?.let{children(it).none{child->child.getName()=="provider"}}?:true)&&children(checkNotNull(m.getManifestElement())).none{it.getName()=="instrumentation"}){"Package has providers or shared UID; rename unsupported"}
    val old=m.getPackageName()
    for((_,node) in nodes(m))if(node===m.getApplicationElement()||node.getName() in setOf("activity","activity-alias","service","receiver","provider","instrumentation")){
     for(name in listOf("name","targetActivity","backupAgent","appComponentFactory","manageSpaceActivity")){
      val att=node.searchAttribute(NS,name)?:continue;val v=att.getValueAsString().orEmpty()
      if(att.getValueType()==ValueType.STRING&&v.isNotBlank()&&(v.startsWith(".")||!v.contains('.')))att.setValueAsString(old+(if(v.startsWith("."))"" else ".")+v)
     }
    }
    a.setPackageName(s)
   }
   "permissionAdd"->{require(Regex("[A-Za-z_][A-Za-z0-9_.]{0,254}").matches(s)&&s.contains('.')&&permissions(a).none{it.second==s});m.addUsesPermission(s)}
   "permissionRemove"->{val matches=permissions(a).filter{it.second==s};require(matches.isNotEmpty());matches.forEach{it.first.removeSelf()}}
   "resource"->{val t=checkNotNull(a.getTableBlock(false));val entry=t.getEntries(e.getInt("id")).asSequence().filter{it.getResConfig().toString()==e.getString("config")&&editable(it)}.singleOrNull()?:error("Ambiguous or unsupported resource")
    if(entry.getTypeName()=="string")entry.setValueAsString(text(s))else entry.setValueAsRaw(ValueType.COLOR_ARGB8,color(s))}
   "attribute"->{val file=e.getString("file");val d=doc(a,file);val node=nodes(d).firstOrNull{it.first==e.getString("node")}?.second?:error("XML node missing")
    val i=e.getInt("index");require(i in 0 until node.getAttributeCount());val att=node.getAttributeAt(i);require(att.getName(true)==e.getString("name")&&attrEditable(file,node,att))
    when(val t=att.getValueType()){ValueType.STRING->att.setValueAsString(text(s));ValueType.BOOLEAN->{require(s=="true"||s=="false");att.setValueAsBoolean(s=="true")};ValueType.DEC,ValueType.HEX->att.setData(s.toIntOrNull()?:error("Invalid integer"));else->{require(t.isColor());att.setValueType(ValueType.COLOR_ARGB8);att.setData(color(s))}}
    d.refreshFull();if(file!="AndroidManifest.xml")a.add(BlockInputSource(checkNotNull(a.getInputSource(file)),d))}
   "icon"->{val id=e.getString("blob").replace("-","");val t=checkNotNull(a.getTableBlock(false));val p=t.getPackages(m.getPackageName()).asSequence().singleOrNull()?:error("Ambiguous resource package")
    val path="res/drawable/qtools_icon_"+id+".png";require(!a.containsFile(path));val entry=p.getOrCreate("","drawable","qtools_icon_"+id);entry.setValueAsString(path);attach(a,path,blob(e.getString("blob")),false);m.setIconResourceId(entry.getResourceId());m.setRoundIconResourceId(entry.getResourceId())}
   "replace","add"->{val path=e.getString("path");require(ApkArchivePolicy.asset(path)||kind=="replace"&&ApkArchivePolicy.image(path));attach(a,path,blob(e.getString("blob")),kind=="replace")}
   "delete"->{val path=e.getString("path");require(ApkArchivePolicy.asset(path));check(a.removeInputSource(path)!=null)}
   else->error("Unsupported edit")
  }
  a.refreshManifest();a.refreshTable()
 }
 fun write(a:ApkModule,out:File){
  a.setApkSignatureBlock(null)
  a.listInputSources().map{it.getAlias()}.filter{ApkArchivePolicy.signature(it)}.forEach{a.removeInputSource(it)}
  a.refreshManifest();a.refreshTable()
  a.getInputSource("resources.arsc")?.let{it.setMethod(java.util.zip.ZipEntry.STORED);a.getUncompressedFiles().addPath(it)}
  val writer=a.createApkFileWriter(out)
  try{val align=ZipAligner.apkAligner();align.setFileAlignment(ZipAligner.PREDICATE_NATIVE_LIBS,16384);writer.setZipAligner(align);writer.write()}
  catch(e:Throwable){runCatching{writer.close()};throw e}
 }
}
