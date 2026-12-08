// QTools adapter for the pinned HatchZip Android fork. Archive data stays in Rust.
use anyhow::{Result, Context, ensure, bail};
use hatchzip_core::{archive::{Kind,storage::Reads},engine::{Run,Progress,Outcome},journal::Paths,session::{self,Output,State}};
use hatchzip_android::tree::Tree;
use serde_json::{Value,json};
use std::{fs,io::{self,BufRead,Read,Write},path::{Path,PathBuf,Component},os::unix::{fs::MetadataExt,io::AsRawFd},sync::{Arc,atomic::{AtomicBool,AtomicU64,Ordering}},time::{Instant,Duration}};
const RESERVE:u64=2*1024*1024*1024;
const MAX_ENTRIES:usize=200_000;
// Linux/Android flock ABI; descriptor lifetime owns the lock.
unsafe extern "C" { fn flock(fd: std::ffi::c_int, operation: std::ffi::c_int) -> std::ffi::c_int; }
fn lock_worker(state:&Path)->Result<fs::File>{
 let path=state.join("engine.lock");
 if let Ok(m)=fs::symlink_metadata(&path){ensure!(m.is_file()&&!m.file_type().is_symlink()&&m.nlink()==1,"Unsafe worker lock");}
 let file=fs::OpenOptions::new().read(true).write(true).create(true).truncate(false).open(path)?;
 ensure!(file.metadata()?.is_file()&&file.metadata()?.nlink()==1,"Invalid worker lock");
 loop{
  if unsafe{flock(file.as_raw_fd(),2|4)}==0{return Ok(file)}
  let e=io::Error::last_os_error();
  if e.kind()==io::ErrorKind::Interrupted{continue}
  if e.kind()==io::ErrorKind::WouldBlock{bail!("Another archive worker is active; wait for its checkpoint")}
  return Err(e).context("Cannot acquire archive worker lock")
 }
}
// Smart extraction is initially restricted to plain ZIP, with upstream commit/restart logic.
// Scratch files are exclusively created and only their own names are removed.
fn probe_truncate(dir:&Path)->Result<()>{
 let path=dir.join(format!(".qtools-transfer-hatch-probe-{}",std::process::id()));
 let mut f=fs::OpenOptions::new().read(true).write(true).create_new(true).open(&path)?;
 let result=(||->Result<()>{
  let mut buf=vec![0u8;1024*1024];let mut x=0x9e3779b9u32;
  for v in &mut buf{x^=x<<13;x^=x>>17;x^=x<<5;*v=x as u8;}
  hatchzip_core::qtools_lock_file(&f).context("Storage does not support safe archive locking")?;
  let second=fs::OpenOptions::new().read(true).write(true).open(&path)?;
  match hatchzip_core::qtools_lock_file(&second){
   Err(e) if e.kind()==io::ErrorKind::WouldBlock=>{},
   Err(e)=>return Err(e).context("Could not verify archive lock"),
   Ok(())=>bail!("Storage does not enforce exclusive archive locks")
  }
  drop(second);
  f.write_all(&buf)?;f.sync_all()?;let before=f.metadata()?.blocks();
  f.set_len(0)?;f.sync_all()?;
  ensure!(f.metadata()?.len()==0&&f.metadata()?.blocks()<before,"Truncation did not release allocated blocks");
  hatchzip_core::sync_dir(dir)?;
  Ok(())
 })();
 drop(f);let cleanup=fs::remove_file(&path);result?;cleanup?;
 hatchzip_core::sync_dir(dir)?;
 Ok(())
}
fn smart_check(job:&hatchzip_core::engine::Job,out:&Path,selected:bool)->Result<bool>{
 ensure!(job.format_name=="zip"&&job.storage.parts().len()==1&&!job.encrypted(),"Smart Extract supports unencrypted, single-volume ZIP only for now");
 ensure!(!selected,"Smart Extract requires the complete archive");
 if let Some(reason)=job.in_place_refusal(){bail!("{reason}")}
 ensure!(hatchzip_core::same_filesystem(job.storage.primary(),out),"Source and output must share a filesystem");
 let source=job.storage.primary().parent().context("Missing archive directory")?;
 let dest=out.parent().context("Missing destination directory")?;
 let _=fs::OpenOptions::new().read(true).write(true).open(job.storage.primary()).context("Archive is not writable")?;
 probe_truncate(source)?;if source!=dest{probe_truncate(dest)?;}
 Ok(job.punch_support().is_some())
}
fn manifest_path(rec:&Path)->PathBuf{rec.with_extension("manifest")}
fn zip_manifest(job:&hatchzip_core::engine::Job)->Result<Value>{
 let mut zip=zip::ZipArchive::new(fs::File::open(job.storage.primary())?)?;
 let mut rows=Vec::new();
 for u in &job.units{
  let e=zip.by_index_raw(u.key)?;
  ensure!(u.items.len()==1,"Unexpected ZIP unit");
  let i=&u.items[0];
  ensure!(e.header_start()==u.start&&e.size()==i.size,"ZIP index mismatch");
  if i.kind==Kind::File{rows.push(json!({"path":i.path,"start":u.start,"size":i.size,"crc":e.crc32()}));}
 }
 Ok(json!(rows))
}
fn read_manifest(rec:&Path)->Result<Value>{
 let p=manifest_path(rec);ensure!(regular(&p)?.len()<=64*1024*1024,"Recovery manifest too large");
 Ok(serde_json::from_slice(&fs::read(p)?)?)
}
fn crc_file(path:&Path,size:u64,stop:&AtomicBool)->Result<u32>{
 let m=regular(path)?;ensure!(m.len()==size,"Committed output size changed: {}",path.display());
 let mut table=[0u32;256];for (i,v) in table.iter_mut().enumerate(){let mut x=i as u32;for _ in 0..8{x=if x&1!=0{(x>>1)^0xedb88320}else{x>>1};}*v=x;}
 let mut f=fs::File::open(path)?;let mut buf=vec![0u8;128*1024];let mut crc=!0u32;let mut count=0u64;
 loop{ensure!(!stop.load(Ordering::Relaxed),"Stopped");let n=f.read(&mut buf)?;if n==0{break}count+=n as u64;ensure!(count<=size,"Committed output grew");for b in &buf[..n]{crc=(crc>>8)^table[((crc^*b as u32)&255) as usize];}}
 ensure!(count==size&&f.metadata()?.len()==size,"Committed output changed while reading");
 Ok(!crc)
}
fn verify_committed(manifest:&Value,out:&Path,boundary:u64,done:bool,stop:&AtomicBool)->Result<()>{
 let rows=manifest.as_array().context("Invalid recovery manifest")?;
 ensure!(rows.len()<=MAX_ENTRIES,"Recovery manifest exceeds limit");
 let mut names=std::collections::HashSet::new();
 for row in rows{
  let p=PathBuf::from(s(row,"path")?);safe_name(&p)?;ensure!(names.insert(p.clone()),"Duplicate recovery entry");
  let start=row["start"].as_u64().context("Invalid entry offset")?;
  if done||start>=boundary{
   let path=out.join(p);scoped(path.to_str().context("Invalid output")?,false)?;
   ensure!(crc_file(&path,row["size"].as_u64().context("Invalid entry size")?,stop)? as u64==row["crc"].as_u64().context("Invalid entry checksum")?,"Committed output checksum changed: {}",path.display());
  }
 }
 Ok(())
}
fn clear_record(rec:&Path)->Result<()>{
 fs::remove_file(rec)?;
 let m=manifest_path(rec);if m.exists(){fs::remove_file(m)?;}
 fs::File::open(rec.parent().context("Missing registry")?)?.sync_all()?;Ok(())
}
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
fn check_record(v:&Value,primary:&Path,out:&Path,keep:bool,done:bool)->Result<()>{
 ensure!(v["primary"]==json!(primary)&&v["output"]==json!(out)&&v["keep"]==keep,"Recovery destination or mode changed");
 let m=fs::symlink_metadata(out)?;ensure!(m.is_dir()&&v["outputDev"]==json!(m.dev())&&v["outputIno"]==json!(m.ino()),"Recovery output directory replaced");
 let parts=v["parts"].as_array().context("Missing volumes")?;
 ensure!(!parts.is_empty()&&parts.len()<=128,"Invalid recovery volumes");
 for part in parts{let path=scoped(s(part,"path")?,!keep&&done)?;if !keep&&done&&!path.exists(){continue}let now=identity(&path)?;if keep{ensure!(&now==part,"Archive changed since extraction began");}else{ensure!(parts.len()==1&&now["dev"]==part["dev"]&&now["ino"]==part["ino"]&&now["size"].as_u64().unwrap_or(u64::MAX)<=part["size"].as_u64().unwrap_or(0),"Smart Extract source replaced or enlarged");}}
 Ok(())
}
fn execute(req:&Value,state:&Path,stop:&AtomicBool)->Result<Value>{
 let op=s(req,"operation")?;
 ensure!(matches!(op,"inspect"|"plan"|"test"|"extract"|"resume"),"Unsupported operation");
 let resume=op=="resume";
 let id=req["recoveryId"].as_str().unwrap_or(s(req,"id")?);let rec=record(state,id)?;
 let saved_record=if resume{ensure!(regular(&rec)?.len()<=1024*1024,"Recovery record too large");Some(serde_json::from_slice::<Value>(&fs::read(&rec)?)?)}else{None};
 let keep=saved_record.as_ref().map(|v|v["keep"].as_bool().context("Invalid recovery mode")).transpose()?.unwrap_or(req["smart"]!=true);
 ensure!(keep||resume||op=="plan"||op=="extract"&&req["consent"]==true,"Confirm that Smart Extract consumes the original archive");
 let source=scoped(s(req,"archive")?,resume&&!keep)?;if source.exists(){regular(&source)?;}safe_siblings(&source)?;
 let (primary,paths)=session::locate(&source)?;
 scoped(primary.to_str().context("Invalid primary path")?,resume&&!keep)?;if primary.exists(){regular(&primary)?;}check_sidefiles(&paths)?;
 let out=if matches!(op,"inspect"|"test"){session::default_output(&primary)}else{scoped(s(req,"output")?,true)?};
 let out=scoped(out.to_str().context("Invalid destination")?,true)?;
 ensure!(out!=primary&&!primary.starts_with(&out),"Destination overlaps source");
 let saved=if let Some(v)=saved_record{
  ensure!(v["archive"]==json!(source),"Recovery source changed");
  if !paths.exists()&&!keep&&!primary.exists()&&!paths.any_exist(){
   check_record(&v,&primary,&out,false,true)?;
   verify_committed(&read_manifest(&rec)?,&out,0,true,stop)?;
   clear_record(&rec)?;return Ok(json!({"message":"Recovered completed Smart Extract","output":out}));
  }
  ensure!(paths.exists(),"Recovery journal missing; preserve remaining archive and review output");
  let j:Value=serde_json::from_slice(&fs::read(&paths.journal)?)?;
  let done=j["done"]==true;
  check_record(&v,&primary,&out,keep,done)?;
  // Writable open may replay truncation from the previous journal commit.
  if !keep{ensure!(hatchzip_core::same_filesystem(&primary,&out),"Recovery storage changed");}
  ensure!((j["keep"]==true)==keep&&j["output"]==json!(out)&&j["replace"].is_null()&&j["shared"]!=true&&j["restoring"].is_null()&&j["skip_damaged"]!=true,"Unsafe recovery journal");
  let a=j["parts"].as_array().context("Missing journal volumes")?;let b=v["parts"].as_array().context("Missing saved volumes")?;
  ensure!(j["links"].as_array().is_some_and(|links|links.is_empty()),"Unexpected archive links in journal");
  ensure!(a.len()==b.len()&&a.iter().zip(b).all(|(x,y)|x.get(0)==y.get("path")&&x.get(1)==y.get("size")),"Journal volume set changed");
  let mut todo=vec![out.clone()];let mut n=0;
  while let Some(d)=todo.pop(){for e in fs::read_dir(d)?{let e=e?;n+=1;ensure!(n<=MAX_ENTRIES*2,"Recovery tree exceeds limit");let t=e.file_type()?;ensure!(t.is_dir()||t.is_file(),"Unsafe recovery output");if t.is_dir(){todo.push(e.path())}else{regular(&e.path())?;}}}
  if !keep{ensure!(j["format"]=="zip"&&j["only"].is_null()&&b.len()==1,"Unsupported Smart Extract recovery");let boundary=j["committed_len"].as_u64().context("Missing commit boundary")?;ensure!(boundary<=b[0]["size"].as_u64().unwrap_or(0),"Invalid commit boundary");verify_committed(&read_manifest(&rec)?,&out,boundary,done,stop)?;}
  Some(v)
 }else{ensure!(!paths.any_exist(),"Archive has recovery metadata; use Recovery");None};
 if matches!(op,"extract"|"plan"){ensure!(fs::symlink_metadata(&out).is_err(),"Choose a new destination folder");}
 let selected=if resume{None}else if let Some(a)=req["selected"].as_array(){
  ensure!(a.len()<=100,"Too many selected entries");let v=a.iter().map(|x|{let p=PathBuf::from(x.as_str().context("Invalid selection")?);safe_name(&p)?;Ok(p)}).collect::<Result<Vec<_>>>()?;
  if v.is_empty(){None}else{Some(v)}
 }else{None};
 ensure!(selected.is_none()||matches!(op,"plan"|"extract"),"Invalid selection");
 ensure!(keep||selected.is_none(),"Smart Extract requires all entries");
 let password=req["password"].as_str().filter(|x|!x.is_empty()).map(str::to_owned);
 let reads=Arc::new(Reads::default());
 ensure!(!stop.load(Ordering::Relaxed),"Stopped");
 let (state_open,_)=session::open_encrypted(&primary,&paths,Output::Named(out.clone()),selected.as_deref(),!keep&&matches!(op,"extract"|"resume"),password,&reads,|_|None)?;
 let (job,journal)=match state_open{
  State::Fresh(j,_)=>{ensure!(!resume,"Missing recovery");(j,None)},
  State::Resume(j,r)=>{ensure!(resume&&r.keep==keep&&r.output==out,"Unexpected recovery");(j,Some(r))},
  State::Orphan(mut r)=>{ensure!(resume&&r.keep==keep&&r.done,"Unexpected final cleanup state");let f=hatchzip_core::engine::finish_orphaned(&mut r,&paths)?;clear_record(&rec)?;return Ok(json!({"message":f.warning.unwrap_or("Extraction completed".to_string()),"output":out}));}
 };
 let parts=validate_parts(&job)?;
 if let Some(v)=saved{if keep{ensure!(v["parts"]==json!(parts),"Recovery volume identities changed");}else{ensure!(job.format_name=="zip"&&parts.len()==1,"Invalid Smart Extract volume set");}}
 ensure!(!stop.load(Ordering::Relaxed),"Stopped");
 let total=job.remaining_size();
 if op=="inspect"{
  let tree=Tree::new(Some(&job));let dir=req["dir"].as_str().unwrap_or("");let rows=tree.list(dir).context("Folder not found")?;
  let offset=req["offset"].as_u64().unwrap_or(0) as usize;ensure!(offset<=rows.len(),"Invalid page");let end=offset.saturating_add(100).min(rows.len());
  return Ok(json!({"primary":primary,"format":job.format_name,"archiveSize":job.storage.original_len(),"totalSize":total,"entries":job.item_count(),"encrypted":job.encrypted(),"output":out,"dir":dir,"rows":&rows[offset..end],"next":if end<rows.len(){end as i64}else{-1}}));
 }
 if op=="test"{session::check_sfv(&job.storage,&||stop.load(Ordering::Relaxed))?;job.verify(&|_|{})?;return Ok(json!({"message":"Archive integrity test passed"}))}
 let plan=session::plan(&job,&out,resume,RESERVE,keep)?;
 if op=="plan"{
  let cap=smart_check(&job,&out,selected.is_some());
  let (enabled,punch,reason)=match cap{Ok(p)=>(true,p,String::new()),Err(e)=>(false,false,format!("{e:#}"))};
  return Ok(json!({"free":plan.free,"needed":plan.normal_needs,"reserve":plan.keep_free,"fits":plan.normal_fits(),"smartNeeds":plan.in_place_needs,"smartFits":enabled&&plan.in_place_fits(),"smartEnabled":enabled,"holePunch":punch,"smartReason":reason}))
 }
 if !keep&&!resume{smart_check(&job,&out,false)?;}

 ensure!(plan.fits,"Insufficient storage including 2 GiB reserve");
 emit(json!({"type":"progress","done":0,"total":total,"stage":"Verifying archive"}));
 if !resume||keep{session::check_sfv(&job.storage,&||stop.load(Ordering::Relaxed))?;}
 if !resume{job.verify(&|_|{})?;}
 ensure!(!stop.load(Ordering::Relaxed),"Stopped before extraction");
 for part in &parts{ensure!(&identity(Path::new(s(part,"path")?))?==part,"Source changed during verification");}
 let j=if let Some(j)=journal{j.check_folders(&paths)?;session::clear_uncommitted(&job,&out)?;j}else{
  ensure!(!rec.exists(),"Recovery record already exists");
  fs::create_dir(&out)?;let m=fs::symlink_metadata(&out)?;
  if !keep{let manifest=zip_manifest(&job)?;ensure!(serde_json::to_vec(&manifest)?.len()<=64*1024*1024,"Recovery manifest too large");save_record(&manifest_path(&rec),&manifest)?;fs::File::open(out.parent().context("Missing output parent")?)?.sync_all()?;}
  save_record(&rec,&json!({"id":id,"archive":source,"primary":primary,"sourceParent":primary.parent(),"output":out,"outputDev":m.dev(),"outputIno":m.ino(),"parts":parts,"keep":keep}))?;
  for part in &parts{ensure!(&identity(Path::new(s(part,"path")?))?==part,"Source changed while preparing recovery metadata");}
  session::begin(&job,&paths,out.clone(),keep,None)?
 };
 #[cfg(not(target_os="android"))]
 if std::env::var_os("QTOOLS_HATCH_TEST_PAUSE").is_some(){stop.store(true,Ordering::Relaxed);}
 let full=j.total_size;let done=Arc::new(AtomicU64::new(full.saturating_sub(total)));let last=std::sync::Mutex::new(Instant::now()-Duration::from_secs(1));
 let run=Run{job,journal:j,paths,stop,progress:Progress{on_bytes:Box::new(move|n|{let b=done.fetch_add(n,Ordering::Relaxed)+n;if let Ok(mut t)=last.lock(){if t.elapsed()>=Duration::from_millis(400){*t=Instant::now();emit(json!({"type":"progress","done":b,"total":full,"stage":"Extracting"}));}}}),on_commit:Box::new(|_|{})},keep_free:RESERVE};
 match run.execute()?{
  Outcome::Finished(f)=>{ensure!(f.damaged.is_empty(),"Damaged output");if keep{for p in &parts{ensure!(&identity(Path::new(s(p,"path")?))?==p,"Source changed during extraction");}}else{verify_committed(&read_manifest(&rec)?,&out,0,true,&AtomicBool::new(false))?;}clear_record(&rec)?;Ok(json!({"message":f.warning.unwrap_or(if keep{"Extracted; original kept"}else{"Smart Extract completed; archive consumed"}.to_string()),"output":out}))},
  Outcome::Paused=>Ok(json!({"message":"Paused; resume from Recovery","paused":true,"recoveryId":id}))
 }
}
fn main(){
 let result=(||->Result<Value>{
  let state=PathBuf::from(std::env::args().nth(1).context("Missing state directory")?);
  fs::create_dir_all(state.join("tasks"))?;
  let _lock=lock_worker(&state)?;
  session::set_state_dir(state.clone());
  let mut line=String::new();let mut input=io::stdin().lock();input.read_line(&mut line)?;ensure!(line.len()<=65536,"Request too large");let req:Value=serde_json::from_str(&line)?;drop(input);drop(line);
  let stop=Arc::new(AtomicBool::new(false));let flag=stop.clone();
  std::thread::spawn(move||{let mut s=String::new();let _=io::stdin().read_line(&mut s);flag.store(true,Ordering::Relaxed);});
  execute(&req,&state,&stop)
 })();
 match result{Ok(data)=>emit(json!({"type":"result","data":data})),Err(e)=>{emit(json!({"type":"error","message":format!("{e:#}")}));std::process::exit(1)}}
}
