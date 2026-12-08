// QTools adapter for the pinned HatchZip Android fork. Archive data stays in Rust.
use anyhow::{Result, Context, ensure, bail};
use hatchzip_core::{archive::{Kind,storage::Reads},engine::{Run,Progress,Outcome},journal::Paths,session::{self,Output,State}};
use hatchzip_android::tree::Tree;
use serde_json::{Value,json};
use std::{fs,io::{self,BufRead,Write},path::{Path,PathBuf,Component},os::unix::fs::MetadataExt,sync::{Arc,atomic::{AtomicBool,AtomicU64,Ordering}},time::{Instant,Duration}};
const RESERVE:u64=2*1024*1024*1024;
const MAX_ENTRIES:usize=200_000;
fn emit(v:Value){let mut o=io::stdout().lock();let _=writeln!(o,"{}",v);let _=o.flush();}
fn root()->PathBuf{
 #[cfg(not(target_os="android"))]
 if let Some(p)=std::env::var_os("QTOOLS_HATCH_TEST_ROOT"){return p.into()}
 "/storage/emulated/0".into()
}
fn s<'a>(v:&'a Value,k:&str)->Result<&'a str>{v[k].as_str().with_context(||format!("Missing {k}"))}
fn scoped(raw:&str,missing:bool)->Result<PathBuf>{
 let p=PathBuf::from(raw);
 ensure!(raw.len()<=2048&&!raw.contains('\\')&&!raw.chars().any(char::is_control)&&p.is_absolute()&&p.starts_with(root())&&p!=root(),"Choose a file or folder in internal storage");
 ensure!(!raw.split('/').any(|x|x=="."||x==".."||x.starts_with(".qtools-transfer-")),"Unsafe path");
 let mut cur=PathBuf::new();
 for c in p.components(){ensure!(matches!(c,Component::RootDir|Component::Normal(_)),"Unsafe path");cur.push(c);match fs::symlink_metadata(&cur){
  Ok(m)=>ensure!(!m.file_type().is_symlink()&&(m.is_file()||m.is_dir()),"Links or special files are unsupported"),
  Err(e) if missing&&cur==p&&e.kind()==io::ErrorKind::NotFound=>{},
  Err(e)=>return Err(e.into())
 }}
 Ok(p)
}
fn regular(p:&Path)->Result<fs::Metadata>{let m=fs::symlink_metadata(p)?;ensure!(m.is_file()&&!m.file_type().is_symlink()&&m.nlink()==1,"Expected regular file without hard links");Ok(m)}
fn identity(p:&Path)->Result<Value>{let m=regular(p)?;Ok(json!({"path":p,"size":m.len(),"dev":m.dev(),"ino":m.ino(),"mtime":m.mtime(),"ns":m.mtime_nsec()}))}
fn safe_name(p:&Path)->Result<()>{
 let v=p.to_str().context("Unsupported filename")?;
 ensure!(!v.is_empty()&&v.len()<=2048&&!p.is_absolute()&&!v.contains('\\')&&!v.chars().any(char::is_control)&&p.components().all(|c|matches!(c,Component::Normal(_)))&&!v.split('/').any(|c|c.contains(".hatchzip")||c.starts_with(".qtools-transfer-")),"Unsafe archive entry");
 Ok(())
}
fn validate_parts(job:&hatchzip_core::engine::Job)->Result<Vec<Value>>{
 ensure!(job.item_count()<=MAX_ENTRIES&&job.remaining_size()<=512*1024*1024*1024,"Archive exceeds safety limits");
 ensure!(job.storage.original_len().saturating_sub(job.tail_start)<=64*1024*1024,"Saved archive index exceeds recovery limit");
 let mut names=std::collections::HashSet::new();
 for item in job.units.iter().flat_map(|u|&u.items){
  safe_name(&item.path)?;ensure!(matches!(&item.kind,Kind::File|Kind::Dir),"Archive links are unsupported");
  ensure!(names.insert(item.path.clone()),"Duplicate archive entries");
 }
 ensure!(!job.storage.parts().is_empty()&&job.storage.parts().len()<=128,"Unsupported volume count");
 job.storage.parts().iter().map(|p|{let path=scoped(p.path.to_str().context("Invalid volume path")?,false)?;ensure!(path.parent()==job.storage.primary().parent(),"Volumes must be together");identity(&path)}).collect()
}
fn safe_siblings(p:&Path)->Result<()>{
 for (i,e) in fs::read_dir(p.parent().context("Source directory missing")?)?.enumerate(){
  ensure!(i<50_000,"Source directory exceeds limit");let t=e?.file_type()?;
  ensure!(!t.is_symlink()&&(t.is_dir()||t.is_file()),"Source directory contains links or special files");
 }
 Ok(())
}
fn check_sidefiles(p:&Paths)->Result<()>{
 for x in [&p.journal,&p.tail,&p.folders].into_iter().chain(p.stub.iter()){
  if fs::symlink_metadata(x).is_ok(){scoped(x.to_str().context("Invalid journal path")?,false)?;ensure!(regular(x)?.len()<=64*1024*1024,"Recovery metadata too large");}
 }
 Ok(())
}
fn record(state:&Path,id:&str)->Result<PathBuf>{
 ensure!(id.len()==36&&id.bytes().all(|b|b.is_ascii_hexdigit()||b==b'-'),"Invalid recovery ID");
 Ok(state.join("tasks").join(format!("{id}.json")))
}
fn save_record(p:&Path,v:&Value)->Result<()>{
 let tmp=p.with_extension("tmp");let mut f=fs::OpenOptions::new().create_new(true).write(true).open(&tmp)?;
 f.write_all(&serde_json::to_vec(v)?)?;f.sync_all()?;fs::rename(tmp,p)?;fs::File::open(p.parent().context("Missing registry")?)?.sync_all()?;Ok(())
}
fn check_record(v:&Value,primary:&Path,out:&Path)->Result<()>{
 ensure!(v["primary"]==json!(primary)&&v["output"]==json!(out)&&v["keep"]==true,"Recovery destination changed");
 let m=fs::symlink_metadata(out)?;ensure!(m.is_dir()&&v["outputDev"]==json!(m.dev())&&v["outputIno"]==json!(m.ino()),"Recovery output directory replaced");
 let parts=v["parts"].as_array().context("Missing volumes")?;
 ensure!(!parts.is_empty()&&parts.len()<=128,"Invalid recovery volumes");
 for part in parts{let path=scoped(s(part,"path")?,false)?;ensure!(&identity(&path)?==part,"Archive changed since extraction began");}
 Ok(())
}
fn execute(req:&Value,state:&Path,stop:&AtomicBool)->Result<Value>{
 let op=s(req,"operation")?;
 ensure!(matches!(op,"inspect"|"plan"|"test"|"extract"|"resume"),"Unsupported operation");
 ensure!(req["smart"]!=true,"Smart Extract is locked pending device recovery validation");
 let source=scoped(s(req,"archive")?,false)?;regular(&source)?;safe_siblings(&source)?;
 let (primary,paths)=session::locate(&source)?;
 scoped(primary.to_str().context("Invalid primary path")?,false)?;regular(&primary)?;check_sidefiles(&paths)?;
 let resume=op=="resume";
 let out=if matches!(op,"inspect"|"test"){session::default_output(&primary)}else{scoped(s(req,"output")?,true)?};
 let out=scoped(out.to_str().context("Invalid destination")?,true)?;
 ensure!(out!=primary&&!primary.starts_with(&out),"Destination overlaps source");
 let id=req["recoveryId"].as_str().unwrap_or(s(req,"id")?);let rec=record(state,id)?;
 let saved=if resume{
  ensure!(regular(&rec)?.len()<=1024*1024,"Recovery record too large");let v:Value=serde_json::from_slice(&fs::read(&rec)?)?;
  check_record(&v,&primary,&out)?;ensure!(paths.exists(),"Recovery journal missing; source kept, review partial output");
  let j:Value=serde_json::from_slice(&fs::read(&paths.journal)?)?;
  ensure!(j["keep"]==true&&j["output"]==json!(out)&&j["replace"].is_null()&&j["shared"]!=true&&j["restoring"].is_null()&&j["skip_damaged"]!=true,"Unsafe recovery journal");
  let a=j["parts"].as_array().context("Missing journal volumes")?;let b=v["parts"].as_array().context("Missing saved volumes")?;
  ensure!(j["links"].as_array().is_some_and(|links|links.is_empty()),"Unexpected archive links in journal");
  ensure!(a.len()==b.len()&&a.iter().zip(b).all(|(x,y)|x.get(0)==y.get("path")&&x.get(1)==y.get("size")),"Journal volume set changed");
  let mut todo=vec![out.clone()];let mut n=0;
  while let Some(d)=todo.pop(){for e in fs::read_dir(d)?{let e=e?;n+=1;ensure!(n<=MAX_ENTRIES*2,"Recovery tree exceeds limit");let t=e.file_type()?;ensure!(t.is_dir()||t.is_file(),"Unsafe recovery output");if t.is_dir(){todo.push(e.path())}else{regular(&e.path())?;}}}
  Some(v)
 }else{ensure!(!paths.any_exist(),"Archive has recovery metadata; use Recovery");None};
 if matches!(op,"extract"|"plan"){ensure!(fs::symlink_metadata(&out).is_err(),"Choose a new destination folder");}
 let selected=if resume{None}else if let Some(a)=req["selected"].as_array(){
  ensure!(a.len()<=100,"Too many selected entries");let v=a.iter().map(|x|{let p=PathBuf::from(x.as_str().context("Invalid selection")?);safe_name(&p)?;Ok(p)}).collect::<Result<Vec<_>>>()?;
  if v.is_empty(){None}else{Some(v)}
 }else{None};
 ensure!(selected.is_none()||matches!(op,"plan"|"extract"),"Invalid selection");
 let password=req["password"].as_str().filter(|x|!x.is_empty()).map(str::to_owned);
 let reads=Arc::new(Reads::default());
 let (state_open,_)=session::open_encrypted(&primary,&paths,Output::Named(out.clone()),selected.as_deref(),false,password,&reads,|_|None)?;
 let (job,journal)=match state_open{
  State::Fresh(j,_)=>{ensure!(!resume,"Missing recovery");(j,None)},
  State::Resume(j,r)=>{ensure!(resume&&r.keep&&r.output==out,"Unexpected recovery");(j,Some(r))},
  State::Orphan(_)=>bail!("Final cleanup interrupted; original kept; review output")
 };
 let parts=validate_parts(&job)?;
 if let Some(v)=saved{ensure!(v["parts"]==json!(parts),"Recovery volume identities changed");}
 ensure!(!stop.load(Ordering::Relaxed),"Stopped");
 let total=job.remaining_size();
 if op=="inspect"{
  let tree=Tree::new(Some(&job));let dir=req["dir"].as_str().unwrap_or("");let rows=tree.list(dir).context("Folder not found")?;
  let offset=req["offset"].as_u64().unwrap_or(0) as usize;ensure!(offset<=rows.len(),"Invalid page");let end=offset.saturating_add(100).min(rows.len());
  return Ok(json!({"primary":primary,"format":job.format_name,"archiveSize":job.storage.original_len(),"totalSize":total,"entries":job.item_count(),"encrypted":job.encrypted(),"output":out,"dir":dir,"rows":&rows[offset..end],"next":if end<rows.len(){end as i64}else{-1}}));
 }
 if op=="test"{session::check_sfv(&job.storage,&||stop.load(Ordering::Relaxed))?;job.verify(&|_|{})?;return Ok(json!({"message":"Archive integrity test passed"}))}
 let plan=session::plan(&job,&out,resume,RESERVE,true)?;
 if op=="plan"{return Ok(json!({"free":plan.free,"needed":plan.needed,"reserve":plan.keep_free,"fits":plan.fits,"smartNeeds":plan.in_place_needs,"smartFits":plan.in_place_fits(),"smartEnabled":false}))}
 ensure!(plan.fits,"Insufficient storage including 2 GiB reserve");
 emit(json!({"type":"progress","done":0,"total":total,"stage":"Verifying archive"}));
 session::check_sfv(&job.storage,&||stop.load(Ordering::Relaxed))?;
 if !resume{job.verify(&|_|{})?;}
 ensure!(!stop.load(Ordering::Relaxed),"Stopped before extraction");
 for part in &parts{ensure!(&identity(Path::new(s(part,"path")?))?==part,"Source changed during verification");}
 let j=if let Some(j)=journal{j.check_folders(&paths)?;session::clear_uncommitted(&job,&out)?;j}else{
  ensure!(!rec.exists(),"Recovery record already exists");
  fs::create_dir(&out)?;let m=fs::symlink_metadata(&out)?;
  save_record(&rec,&json!({"id":id,"archive":source,"primary":primary,"sourceParent":primary.parent(),"output":out,"outputDev":m.dev(),"outputIno":m.ino(),"parts":parts,"keep":true}))?;
  session::begin(&job,&paths,out.clone(),true,None)?
 };
 #[cfg(not(target_os="android"))]
 if std::env::var_os("QTOOLS_HATCH_TEST_PAUSE").is_some(){stop.store(true,Ordering::Relaxed);}
 let full=j.total_size;let done=Arc::new(AtomicU64::new(full.saturating_sub(total)));let last=std::sync::Mutex::new(Instant::now()-Duration::from_secs(1));
 let run=Run{job,journal:j,paths,stop,progress:Progress{on_bytes:Box::new(move|n|{let b=done.fetch_add(n,Ordering::Relaxed)+n;if let Ok(mut t)=last.lock(){if t.elapsed()>=Duration::from_millis(400){*t=Instant::now();emit(json!({"type":"progress","done":b,"total":full,"stage":"Extracting"}));}}}),on_commit:Box::new(|_|{})},keep_free:RESERVE};
 match run.execute()?{
  Outcome::Finished(f)=>{ensure!(f.damaged.is_empty(),"Damaged output");for p in &parts{ensure!(&identity(Path::new(s(p,"path")?))?==p,"Source changed during extraction");}fs::remove_file(&rec)?;fs::File::open(rec.parent().context("Missing registry")?)?.sync_all()?;Ok(json!({"message":f.warning.unwrap_or("Extracted; original kept".to_string()),"output":out}))},
  Outcome::Paused=>Ok(json!({"message":"Paused; resume from Recovery","paused":true,"recoveryId":id}))
 }
}
fn main(){
 let result=(||->Result<Value>{
  let state=PathBuf::from(std::env::args().nth(1).context("Missing state directory")?);
  fs::create_dir_all(state.join("tasks"))?;
  let lock=fs::OpenOptions::new().read(true).write(true).create(true).truncate(false).open(state.join("engine.lock"))?;
  lock.try_lock().map_err(|_|anyhow::anyhow!("Another archive worker is active"))?;
  session::set_state_dir(state.clone());
  let mut line=String::new();let mut input=io::stdin().lock();input.read_line(&mut line)?;ensure!(line.len()<=65536,"Request too large");let req:Value=serde_json::from_str(&line)?;drop(input);drop(line);
  let stop=Arc::new(AtomicBool::new(false));let flag=stop.clone();
  std::thread::spawn(move||{let mut s=String::new();let _=io::stdin().read_line(&mut s);flag.store(true,Ordering::Relaxed);});
  execute(&req,&state,&stop)
 })();
 match result{Ok(data)=>emit(json!({"type":"result","data":data})),Err(e)=>{emit(json!({"type":"error","message":format!("{e:#}")}));std::process::exit(1)}}
}
