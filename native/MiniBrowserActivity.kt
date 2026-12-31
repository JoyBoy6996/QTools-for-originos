package com.qtools.originos

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.SafeBrowsingResponse
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebViewDatabase
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/** Browser pages never receive a JavaScript/native bridge or privileged QTools APIs. */
open class MiniBrowserActivity:Activity(){
 protected open val privateMode=false
 private lateinit var web:WebView
 private lateinit var address:EditText
 private lateinit var titleLine:TextView
 private lateinit var progress:ProgressBar
 private lateinit var back:Button
 private lateinit var forward:Button
 private lateinit var filesButton:Button
 private lateinit var palette:FilePalette
 private val handler=Handler(Looper.getMainLooper())
 private var appearance=""
 private var face:Typeface?=null
 private var desktop=false
 private var pageGeneration=0L
 private var dialogOpen=false
 private var finished=false
 private var committedBlob:File?=null
 private var pendingBlob:File?=null
 private var blobOutput:FileOutputStream?=null
 private var blobJob=0L
 private var popup:WebView?=null
 private val requests=ConcurrentHashMap<String,String>()
 private val observed=ConcurrentHashMap<String,Candidate>()
 private val candidates=linkedMapOf<String,Candidate>()
 private val data by lazy{getSharedPreferences("qtools_mini_browser",MODE_PRIVATE)}
 private data class Candidate(val url:String,val name:String,val mime:String="",val size:Long=-1,val kind:String="Link")
 private fun dp(v:Int)=(v*resources.displayMetrics.density).roundToInt()
 private fun color(key:String)=Color.parseColor(palette[key])
 private fun round(key:String,radius:Int=22)=GradientDrawable().apply{setColor(color(key));cornerRadius=dp(radius).toFloat()}
 private fun text(value:String,size:Float=13f)=TextView(this).apply{text=value;textSize=size;setTextColor(color("ink"));face?.let{typeface=it};gravity=Gravity.CENTER_VERTICAL}
 private fun button(label:String,description:String=label,click:()->Unit)=Button(this).apply{
  text=label;contentDescription=description;isAllCaps=false;setTextColor(color("ink"));textSize=12f;minHeight=dp(46);minimumHeight=dp(46);minimumWidth=0;minWidth=0;setPadding(dp(11),0,dp(11),0);background=round("raised");face?.let{typeface=it};setOnClickListener{click()}
 }
 private fun row()=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
 private fun put(row:LinearLayout,v:View,weight:Float=0f){row.addView(v,LinearLayout.LayoutParams(if(weight>0)0 else ViewGroup.LayoutParams.WRAP_CONTENT,dp(46),weight).apply{marginEnd=dp(4)})}
 private fun toast(s:String){if(!isFinishing)Toast.makeText(this,s,Toast.LENGTH_SHORT).show()}
 override fun onCreate(savedInstanceState:Bundle?){
  super.onCreate(savedInstanceState)
  if(privateMode&&Build.VERSION.SDK_INT<28){toast("Private browsing requires Android 9 or newer");finish();return}
  appearance=intent.getStringExtra(FileThemeSpec.EXTRA).orEmpty()
  val spec=runCatching{FileThemeSpec.parse(appearance)}.getOrElse{FileThemeSpec.fallback()}
  palette=spec.resolve((resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)!=Configuration.UI_MODE_NIGHT_YES)
  face=runCatching{AppFontStore.typeface(this,AppFontStore.restore(this))}.getOrNull()
  window.statusBarColor=color("bg");window.navigationBarColor=color("bg")
  androidx.core.view.WindowCompat.getInsetsController(window,window.decorView).apply{isAppearanceLightStatusBars=palette.light;isAppearanceLightNavigationBars=palette.light}
  if(privateMode)window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
  val root=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setBackgroundColor(color("bg"));setPadding(dp(8),dp(6),dp(8),dp(6))}
  androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root){v,insets->
   val system=insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())
   v.setPadding(dp(8)+system.left,dp(6)+system.top,dp(8)+system.right,dp(6)+system.bottom);insets
  }
  androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window,false)
  val heading=row();put(heading,button("‹","Close browser"){finish()})
  titleLine=text(if(privateMode)"Private browser" else "Mini browser",16f).apply{maxLines=1;ellipsize=android.text.TextUtils.TruncateAt.END};put(heading,titleLine,1f)
  put(heading,button("⋮","Browser options"){options()});root.addView(heading)
  val bar=row()
  address=EditText(this).apply{singleLineSetup();hint="Search or enter website";setHintTextColor(color("muted"));setTextColor(color("ink"));textSize=14f;background=round("surface");setPadding(dp(15),0,dp(12),0);face?.let{typeface=it}
   setOnEditorActionListener{_,action,event->if(action==EditorInfo.IME_ACTION_GO||event?.keyCode==android.view.KeyEvent.KEYCODE_ENTER&&event.action==android.view.KeyEvent.ACTION_DOWN){navigate(text.toString());true}else false}}
  put(bar,address,1f);put(bar,button("Go","Open address"){navigate(address.text.toString())});root.addView(bar)
  progress=ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply{max=100;progressTintList=android.content.res.ColorStateList.valueOf(color("accent"));visibility=View.INVISIBLE}
  root.addView(progress,LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(3)))
  web=WebView(this);configure(web);root.addView(web,LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,0,1f))
  val controls=row();back=button("‹","Go back"){if(web.canGoBack())web.goBack()};forward=button("›","Go forward"){if(web.canGoForward())web.goForward()};put(controls,back);put(controls,forward);put(controls,button("Home"){home()});put(controls,button("Reload"){web.reload()})
  filesButton=button("Detect files","Detect downloadable files"){scan()};put(controls,filesButton,1f);root.addView(controls)
  setContentView(root);updateControls()
  val initial=intent.getStringExtra(BrowserHandoff.START).orEmpty()
  if(privateMode){clearWebData{if(!isFinishing){if(initial.isNotBlank())navigate(initial)else home()}}}
  else if(initial.isNotBlank())navigate(initial)else home()
 }
 private fun EditText.singleLineSetup(){setSingleLine(true);inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI;imeOptions=EditorInfo.IME_ACTION_GO;setSelectAllOnFocus(true)}
 @Suppress("DEPRECATION")
 private fun lockSettings(view:WebView){
  view.settings.apply{
   javaScriptEnabled=true;domStorageEnabled=true;allowFileAccess=false;allowContentAccess=false
   allowFileAccessFromFileURLs=false;allowUniversalAccessFromFileURLs=false;javaScriptCanOpenWindowsAutomatically=false
   setSupportMultipleWindows(true);setGeolocationEnabled(false);saveFormData=false
   mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW
   cacheMode=if(privateMode)WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
   builtInZoomControls=true;displayZoomControls=false
   useWideViewPort=true;loadWithOverviewMode=true
   if(Build.VERSION.SDK_INT>=26)safeBrowsingEnabled=true
  }
  CookieManager.getInstance().setAcceptCookie(true);CookieManager.getInstance().setAcceptThirdPartyCookies(view,false)
  WebView.setWebContentsDebuggingEnabled(false)
 }
 private fun configure(view:WebView){
  lockSettings(view)
  view.webViewClient=object:WebViewClient(){
   override fun shouldOverrideUrlLoading(v:WebView,request:WebResourceRequest):Boolean{
    if(BrowserPolicy.webUrl(request.url.toString())!=null)return false
    if(request.isForMainFrame)toast("Unsupported link scheme")
    return true
   }
   override fun shouldInterceptRequest(v:WebView,request:WebResourceRequest):android.webkit.WebResourceResponse?{
    val url=BrowserPolicy.withoutFragment(request.url.toString())?:return null
    if(requests.size>=1000&&!requests.containsKey(url))requests.keys.firstOrNull()?.let{requests.remove(it)}
    requests[url]=request.method
    if(request.method=="GET"&&BrowserPolicy.eligible(url,false)&&observed.size<BrowserPolicy.MAX_ITEMS){
     observed.putIfAbsent(url,Candidate(url,DownloadPolicy.name(URLUtil.guessFileName(url,null,null)),kind="Page request"))
    }
    return null
   }
   override fun onPageStarted(v:WebView,url:String,favicon:android.graphics.Bitmap?){
    pageGeneration++;abortBlob(false);candidates.clear();observed.clear()
    if(url!="about:blank")address.setText(url);progress.visibility=View.VISIBLE;updateControls()
   }
   override fun onPageFinished(v:WebView,url:String){
    if(url!="about:blank"){address.setText(url);if(!privateMode)remember("history",url,v.title.orEmpty())}
    progress.visibility=View.INVISIBLE;titleLine.text=if(privateMode)"Private browser" else v.title?.take(90)?.ifBlank{"Mini browser"}?:"Mini browser";updateControls()
   }
   override fun onReceivedSslError(v:WebView,handler:SslErrorHandler,error:SslError){handler.cancel();toast("Secure connection could not be verified")}
   override fun onReceivedError(v:WebView,request:WebResourceRequest,error:WebResourceError){if(request.isForMainFrame){progress.visibility=View.INVISIBLE;toast("Page could not be loaded")}}
   override fun onSafeBrowsingHit(v:WebView,request:WebResourceRequest,threatType:Int,callback:SafeBrowsingResponse){if(Build.VERSION.SDK_INT>=27)callback.backToSafety(true)}
   override fun onRenderProcessGone(v:WebView,detail:android.webkit.RenderProcessGoneDetail):Boolean{
    if(v===web){abortBlob(false);(v.parent as? ViewGroup)?.removeView(v);v.destroy();finished=true;toast("Browser stopped; reopen it to continue");finish()}
    else{v.destroy()}
    return true
   }
  }
  view.webChromeClient=object:WebChromeClient(){
   override fun onProgressChanged(v:WebView,newProgress:Int){progress.progress=newProgress;progress.visibility=if(newProgress<100)View.VISIBLE else View.INVISIBLE}
   override fun onPermissionRequest(request:PermissionRequest){request.deny()}
   override fun onGeolocationPermissionsShowPrompt(origin:String,callback:GeolocationPermissions.Callback){callback.invoke(origin,false,false)}
   override fun onCreateWindow(v:WebView,isDialog:Boolean,isUserGesture:Boolean,resultMsg:android.os.Message):Boolean{
    if(!isUserGesture||popup!=null)return false
    val child=WebView(this@MiniBrowserActivity);popup=child;lockSettings(child);child.settings.javaScriptEnabled=false;child.settings.setSupportMultipleWindows(false)
    child.webViewClient=object:WebViewClient(){
     private fun take(url:String):Boolean{
      if(url=="about:blank")return false
      handler.post{if(popup===child){popup=null;child.stopLoading();child.destroy();BrowserPolicy.webUrl(url)?.let{navigate(it)}?:toast("Unsupported popup")}}
      return true
     }
     override fun shouldOverrideUrlLoading(v:WebView,r:WebResourceRequest)=take(r.url.toString())
     override fun onPageStarted(v:WebView,url:String,favicon:android.graphics.Bitmap?){take(url)}
     override fun onReceivedSslError(v:WebView,h:SslErrorHandler,e:SslError){h.cancel()}
    }
    val transport=resultMsg.obj as? WebView.WebViewTransport?:run{popup=null;child.destroy();return false}
    transport.webView=child;resultMsg.sendToTarget()
    handler.postDelayed({if(popup===child){popup=null;child.destroy();toast("Popup could not be loaded")}},10000)
    return true
   }
  }
  view.setDownloadListener{url,_,disposition,mime,length->
   val valid=BrowserPolicy.withoutFragment(url)
   val blob=BrowserPolicy.blobAllowed(url,web.url.orEmpty())
   if(valid==null&&!blob){toast("Unsupported download link");return@setDownloadListener}
   if(valid!=null&&requests[valid]?.let{it!="GET"}==true){toast("This download requires a form submission and cannot be replayed");return@setDownloadListener}
   val guessed=DownloadPolicy.name(URLUtil.guessFileName(url,disposition,mime))
   val item=Candidate(valid?:url,guessed,mime.orEmpty(),length.coerceAtLeast(-1),"Download")
   addCandidate(item);confirm(listOf(item))
  }
 }
 private fun updateControls(){if(!::web.isInitialized||!::back.isInitialized||!::forward.isInitialized||!::filesButton.isInitialized||finished)return;back.isEnabled=web.canGoBack();forward.isEnabled=web.canGoForward();filesButton.isEnabled=BrowserPolicy.webUrl(web.url.orEmpty())!=null}
 private fun navigate(raw:String){
  val url=BrowserPolicy.searchOrUrl(raw)?:run{toast("Enter a valid web address or search");return}
  (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(address.windowToken,0)
  address.clearFocus();address.setText(url);web.loadUrl(url)
 }
 private fun home(){web.stopLoading();web.loadUrl("about:blank");address.setText("");address.requestFocus();titleLine.text=if(privateMode)"Private browser" else "Mini browser"}
 private fun records(key:String):JSONArray=runCatching{JSONArray(data.getString(key,"[]"))}.getOrDefault(JSONArray())
 private fun remember(key:String,url:String,label:String){
  if(privateMode)return
  val safe=BrowserPolicy.safePage(url)
  if(safe==null)return
  val old=records(key);val next=JSONArray().put(JSONObject().put("url",safe).put("name",label.take(120).ifBlank{Uri.parse(safe).host?:safe}))
  for(i in 0 until old.length()){val item=old.optJSONObject(i)?:continue;if(item.optString("url")!=safe&&next.length()<100)next.put(item)}
  data.edit().putString(key,next.toString()).apply()
 }
 private fun showRecords(key:String){
  val a=records(key);if(a.length()==0){toast("No saved entries");return}
  val entries=List(a.length()){a.getJSONObject(it)}
  AlertDialog.Builder(this).setTitle(if(key=="history")"History" else "Bookmarks")
   .setItems(entries.map{it.optString("name")+"\n"+it.optString("url").take(100)}.toTypedArray()){_,i->navigate(entries[i].getString("url"))}
   .setNeutralButton("Clear"){_,_->AlertDialog.Builder(this).setMessage("Clear all "+key+"?").setNegativeButton("Keep",null).setPositiveButton("Clear"){_,_->data.edit().remove(key).apply()}.show()}
   .setNegativeButton("Close",null).show()
 }
 private fun options(){
  val names=mutableListOf("Find in page",if(desktop)"Mobile site" else "Desktop site","Open in external browser","Clear browsing data")
  if(!privateMode){names.add(0,"Bookmarks");names.add(1,"Bookmark this page");names.add(2,"History");if(Build.VERSION.SDK_INT>=28)names.add("Private browsing")}
  AlertDialog.Builder(this).setTitle("Browser options").setItems(names.toTypedArray()){_,index->
   when(names[index]){
    "Bookmarks"->showRecords("bookmarks");"History"->showRecords("history")
    "Bookmark this page"->{web.url?.let{remember("bookmarks",it,web.title.orEmpty());toast("Bookmark saved")}}
    "Find in page"->find()
    "Desktop site","Mobile site"->{desktop=!desktop;val base=WebSettings.getDefaultUserAgent(this);web.settings.userAgentString=if(desktop)base.replace(Regex("\\([^)]*Android[^)]*\\)"),"(X11; Linux x86_64)").replace(" Mobile","") else base;web.reload()}
    "Open in external browser"->{val url=BrowserPolicy.webUrl(web.url.orEmpty());if(url!=null)runCatching{startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW,Uri.parse(url)),"Open browser"))}.onFailure{toast("No browser available")}else toast("Open a webpage first")}
    "Clear browsing data"->AlertDialog.Builder(this).setMessage("Clear browser cookies, cache and history? You will be signed out.").setNegativeButton("Keep",null).setPositiveButton("Clear"){_,_->clearWebData{if(!privateMode)data.edit().remove("history").apply();home();toast("Browsing data cleared")}}.show()
    "Private browsing"->{val i=Intent(this,PrivateMiniBrowserActivity::class.java).putExtra(FileThemeSpec.EXTRA,appearance);startActivityForResult(i,41875)}
   }
  }.setNegativeButton("Close",null).show()
 }
 private fun clearWebData(done:()->Unit){
  if(::web.isInitialized){web.stopLoading();web.clearCache(true);web.clearHistory();web.clearFormData()}
  WebStorage.getInstance().deleteAllData();WebViewDatabase.getInstance(this).clearHttpAuthUsernamePassword()
  CookieManager.getInstance().removeAllCookies{CookieManager.getInstance().flush();done()}
 }
 private fun find(){
  val input=EditText(this).apply{setSingleLine(true);hint="Find text"}
  AlertDialog.Builder(this).setTitle("Find in page").setView(input).setNegativeButton("Close",null).setPositiveButton("Find"){_,_->val q=input.text.toString();if(q.isNotBlank()){web.findAllAsync(q);AlertDialog.Builder(this).setTitle("Find: "+q.take(60)).setNeutralButton("Previous",null).setPositiveButton("Next",null).setNegativeButton("Done"){_,_->web.clearMatches()}.create().apply{setOnShowListener{getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener{web.findNext(false)};getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{web.findNext(true)}};setOnCancelListener{web.clearMatches()};show()}}}.show()
 }
 private fun addCandidate(item:Candidate){
  if(candidates.size>=BrowserPolicy.MAX_ITEMS&&!candidates.containsKey(item.url))return
  candidates[item.url]=item
 }
 private fun scan(){
  if(BrowserPolicy.webUrl(web.url.orEmpty())==null){toast("Open a webpage first");return}
  val epoch=pageGeneration
  val script="""(function(){const out=[];const nodes=document.querySelectorAll('a[href],area[href],[data-download],[data-url]');for(let i=0;i<Math.min(nodes.length,800);i++){const n=nodes[i];const h=n.getAttribute('href')||n.getAttribute('data-download')||n.getAttribute('data-url');if(!h)continue;try{const u=new URL(h,location.href).href;if(u.length>8192)continue;const a=n.getAttribute('download');out.push({url:u,name:a||'',label:(n.textContent||'').trim().slice(0,120),explicit:a!==null||n.hasAttribute('data-download')});if(out.length>=200)break;}catch(e){}}return JSON.stringify(out);})()"""
  web.evaluateJavascript(script){raw->
   if(finished||epoch!=pageGeneration)return@evaluateJavascript
   runCatching{
    val decoded=JSONTokener(raw).nextValue() as? String?:return@runCatching
    val a=JSONArray(decoded)
    for(i in 0 until minOf(a.length(),BrowserPolicy.MAX_ITEMS)){
     val o=a.optJSONObject(i)?:continue;val u=o.optString("url");val valid=BrowserPolicy.withoutFragment(u)
     val blob=BrowserPolicy.blobAllowed(u,web.url.orEmpty())&&o.optBoolean("explicit")
     if(!blob&&(valid==null||!BrowserPolicy.eligible(valid,o.optBoolean("explicit"),o.optString("label"))))continue
     val candidateUrl=valid?:u
     if(requests[candidateUrl]?.let{it!="GET"}==true||candidates.containsKey(candidateUrl))continue
     val label=o.optString("name").ifBlank{if(blob)"browser-file" else URLUtil.guessFileName(candidateUrl,null,null)}
     addCandidate(Candidate(candidateUrl,DownloadPolicy.name(label),kind=if(blob)"Browser file" else "Page link"))
    }
   }
   observed.values.forEach{if(!candidates.containsKey(it.url))addCandidate(it)}
   showCandidates()
  }
 }
 private fun showCandidates(){
  if(candidates.isEmpty()){toast("No files detected. Try tapping a website download button.");return}
  val rows=candidates.values.filter{requests[it.url]?.let{m->m=="GET"}?:true}.take(BrowserPolicy.MAX_ITEMS)
  if(rows.isEmpty()){toast("No replayable GET download requests detected");return}
  val chosen=BooleanArray(rows.size)
  AlertDialog.Builder(this).setTitle("Detected files")
   .setMultiChoiceItems(rows.map{it.name+" · "+(Uri.parse(it.url).host?:"Browser file")+"\n"+it.kind+if(it.size>=0)" · "+it.size+" bytes" else ""}.toTypedArray(),chosen){_,i,checked->chosen[i]=checked}
   .setNegativeButton("Close",null).setPositiveButton("Continue"){_,_->val selected=rows.filterIndexed{i,_->chosen[i]};if(selected.isEmpty())toast("Select at least one file")else if(selected.size>BrowserPolicy.MAX_SELECTED)toast("Select up to "+BrowserPolicy.MAX_SELECTED+" files at a time")else confirm(selected)}.show()
 }
 private fun confirm(items:List<Candidate>){
  if(dialogOpen||finished||isFinishing)return
  if(items.any{it.url.startsWith("blob:")}&&items.size!=1){toast("Select browser-generated files individually");return}
  if(items.any{requests[it.url]?.let{m->m!="GET"}==true}){toast("Form downloads cannot be safely replayed");return}
  dialogOpen=true
  val executable=items.any{BrowserPolicy.isExecutable(it.name)}
  val message=items.joinToString("\n"){it.name+" — "+(Uri.parse(it.url).host?:"Browser file")}.take(1400)+"\n\nQTools will use applicable browser session cookies for the selected file path. You can review the files before starting."+(if(executable)"\n\nExecutable file: download only from a source you trust." else "")
  AlertDialog.Builder(this).setTitle("Use in Download Manager?").setMessage(message).setNegativeButton("Cancel",null)
   .setPositiveButton("Continue"){_,_->if(items.singleOrNull()?.url?.startsWith("blob:")==true)captureBlob(items.single())else deliver(items.map{selection(it)})}
   .create().apply{setOnDismissListener{dialogOpen=false};show()}
 }
 private fun selection(item:Candidate):BrowserSelection{
  val url=BrowserPolicy.withoutFragment(item.url)?:error("Invalid download URL")
  val cookies=runCatching{CookieManager.getInstance().getCookie(url)}.getOrNull()
  return BrowserSelection(url,item.name,item.mime,item.size,BrowserPolicy.safePage(web.url.orEmpty()).orEmpty(),BrowserPolicy.header(web.settings.userAgentString,512),BrowserPolicy.header(cookies,8192))
 }
 private fun deliver(items:List<BrowserSelection>){
  if(finished)return
  val result=JSONArray().apply{items.forEach{put(it.privateJson())}}.toString()
  if(result.length>200000){toast("Selection is too large");return}
  finished=true;setResult(RESULT_OK,Intent().putExtra(BrowserHandoff.RESULT,result));finish()
 }
 private fun captureBlob(item:Candidate){
  val page=web.url.orEmpty()
  if(!BrowserPolicy.blobAllowed(item.url,page)){toast("This browser file is not available in the current page");return}
  abortBlob(false);val job=++blobJob;val epoch=pageGeneration
  val key="qtools_"+UUID.randomUUID().toString().replace("-","")
  val k=JSONObject.quote(key);val u=JSONObject.quote(item.url);val limit=BrowserPolicy.MAX_BLOB
  val script="(function(){window[$k]={status:'loading'};fetch($u).then(r=>r.blob()).then(b=>{if(b.size>$limit){window[$k]={status:'large'};return;}const f=new FileReader();f.onload=()=>{window[$k]={status:'ready',size:b.size,mime:b.type,data:String(f.result).split(',')[1]||''}};f.onerror=()=>{window[$k]={status:'error'}};f.readAsDataURL(b)}).catch(()=>{window[$k]={status:'error'}});return true})()"
  val busy=android.app.ProgressDialog(this).apply{setMessage("Preparing browser-generated file…");setCancelable(true);setOnCancelListener{abortBlob(true);web.evaluateJavascript("delete window[$k]",null)};show()}
  fun valid()=!finished&&!isFinishing&&epoch==pageGeneration&&job==blobJob
  fun fail(message:String){if(valid()){abortBlob(false);web.evaluateJavascript("delete window[$k]",null);toast(message)};runCatching{busy.dismiss()}}
  val deadline=android.os.SystemClock.elapsedRealtime()+30000
  fun readChunk(id:String,total:Long,mime:String,encodedLength:Int,offset:Int){
   if(!valid()){runCatching{busy.dismiss()};return}
   if(offset>=encodedLength){
    try{blobOutput?.fd?.sync();blobOutput?.close();blobOutput=null;val f=pendingBlob?:error("Missing browser file");require(f.length()==total)
     pendingBlob=null;committedBlob=f;web.evaluateJavascript("delete window[$k]",null);busy.dismiss()
     deliver(listOf(BrowserSelection("",item.name,mime,total,BrowserPolicy.safePage(page).orEmpty(),null,null,id)))
    }catch(e:Exception){fail("Browser file could not be saved")};return
   }
   if(android.os.SystemClock.elapsedRealtime()>deadline){fail("Browser file preparation timed out");return}
   val end=minOf(encodedLength,offset+65536)
   web.evaluateJavascript("window[$k]&&window[$k].data?window[$k].data.slice($offset,$end):''"){raw->
    if(!valid()){runCatching{busy.dismiss()};return@evaluateJavascript}
    try{val value=JSONTokener(raw).nextValue() as? String?:error("Missing data");require(value.length==end-offset);val bytes=Base64.decode(value,Base64.DEFAULT);val f=pendingBlob?:error("Missing file");require(f.length()+bytes.size<=total);blobOutput?.write(bytes)?:error("File closed");readChunk(id,total,mime,encodedLength,end)}
    catch(e:Exception){fail("Browser file could not be read")}
   }
  }
  fun poll(){
   if(!valid()){runCatching{busy.dismiss()};return}
   if(android.os.SystemClock.elapsedRealtime()>deadline){fail("Browser file preparation timed out");return}
   web.evaluateJavascript("(function(){let v=window[$k];return JSON.stringify(v?{status:v.status,size:v.size||0,mime:v.mime||'',length:v.data?v.data.length:0}:{status:'error'})})()"){raw->
    if(!valid()){runCatching{busy.dismiss()};return@evaluateJavascript}
    try{
     val meta=JSONObject(JSONTokener(raw).nextValue() as String)
     when(meta.getString("status")){
      "loading"->handler.postDelayed({poll()},120)
      "ready"->{val size=meta.getLong("size");val length=meta.getInt("length");require(size in 0..limit&&length.toLong()==((size+2)/3)*4)
       val id=UUID.randomUUID().toString();val file=BrowserHandoff.blobFile(this,id);require(file.createNewFile());pendingBlob=file;blobOutput=FileOutputStream(file);readChunk(id,size,meta.optString("mime").ifBlank{item.mime.ifBlank{"application/octet-stream"}},length,0)}
      "large"->fail("Browser-generated files are limited to 8 MB")
      else->fail("Browser-generated file is unavailable")
     }
    }catch(e:Exception){fail("Could not prepare browser file")}
   }
  }
  web.evaluateJavascript(script){if(valid())poll()else runCatching{busy.dismiss()}}
 }
 private fun abortBlob(show:Boolean){blobJob++;runCatching{blobOutput?.close()};blobOutput=null;pendingBlob?.delete();pendingBlob=null;if(show)toast("Browser file cancelled")}
 @Deprecated("Android activity result compatibility")
 override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?){super.onActivityResult(requestCode,resultCode,data);if(requestCode==41875&&resultCode==RESULT_OK&&data!=null){finished=true;setResult(RESULT_OK,data);finish()}}
 @Deprecated("WebView history navigation")
 override fun onBackPressed(){if(::web.isInitialized&&!finished&&web.canGoBack())web.goBack()else finish()}
 override fun onDestroy(){
  abortBlob(false);popup?.let{runCatching{it.destroy()}};popup=null;handler.removeCallbacksAndMessages(null)
  if(::web.isInitialized&&(!finished||web.parent!=null)){
   runCatching{if(privateMode){web.clearCache(true);web.clearHistory();web.clearFormData();WebStorage.getInstance().deleteAllData();WebViewDatabase.getInstance(this).clearHttpAuthUsernamePassword();CookieManager.getInstance().removeAllCookies(null);CookieManager.getInstance().flush()};web.stopLoading();(web.parent as? ViewGroup)?.removeView(web);web.destroy()}
  }
  if(!finished)committedBlob?.delete()
  super.onDestroy()
 }
}
class PrivateMiniBrowserActivity:MiniBrowserActivity(){override val privateMode=true}
