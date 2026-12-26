import {diagnosticEvent} from './DiagnosticsClient';
import React,{createContext,useContext,useEffect,useRef,useState,useMemo,useCallback} from 'react';
import {AppState,PermissionsAndroid,Platform,NativeModules} from 'react-native';
import {appendLive,LivePoint,percent} from './UIModel';
import {appendTrend,TrendPoint,dashboardPeriod,qualityStatusPeriod} from './QualityModel';
import {useUI} from './Design';
import {visiblePolling} from './VisiblePolling';
import {providerForegroundHandler,providerStatusMode} from './ProviderStatusPolicy';
export type Diagnostics = {
  status(): Promise<string>;
  connectionStatus(): Promise<string>;
  monitorConnectionStatus(): Promise<string>;
  selectedProviderStatus(): Promise<string>;
  deviceDiagnostics(): Promise<string>;
  timeStats(packageName: string): Promise<string>;
  overlaySettings(): Promise<string>;
  saveOverlaySettings(raw: string): Promise<string>;
  requestOverlayPermission(): Promise<string>;
  authorize(): Promise<string>;
  layers(): Promise<string>;
  captureFrameTimes(packageName: string): Promise<string>;
  startMonitoring(packageName: string): Promise<string>;
  listLaunchableApps(): Promise<string>;
  getIncludedGames(): Promise<string>;
  saveIncludedGames(raw: string): Promise<string>;
  startAutoMonitoring(extraPackages: string[]): Promise<string>;
  startOverlayMonitoring(extraPackages: string[]): Promise<string>;
  startSystemMonitoring(): Promise<string>;
  controlRecording(minutes: number): Promise<string>;
  monitorSnapshot(): Promise<string>;
  stopMonitoring(): Promise<string>;
};

export type HudStyle = { enabled:boolean; metrics:string[]; layout:"pill"|"stacked"; size:number; opacity:number; color:string; showMetricLabels:boolean };
export type OverlayConfig = HudStyle & { secondary:HudStyle;
  enabled: boolean; locked: boolean; detailed: boolean; graph: boolean;
  size: number; opacity: number; color: string; permitted: boolean;
  batteryTemperature: boolean; cpuUsage: boolean; cpuTemperature: boolean; showMetricLabels: boolean;
  gpuUsage: boolean; gpuTemperature: boolean; batteryPower: boolean;
};
const defaultOverlay: OverlayConfig = {enabled:false, locked:false, detailed:false,
  graph:false, size:33, opacity:75, color:'theme', permitted:false, metrics:['fps','average','low','cpuUsage','gpuUsage','ramPercent','batteryC','batteryPowerW'], layout:'stacked', secondary:{enabled:false,metrics:['batteryC','cpuTemperature','gpuTemperature','ddrTemperature','cameraTemperature'],layout:'stacked',size:33,opacity:55,color:'white',showMetricLabels:true},
  batteryTemperature:true, cpuUsage:true, cpuTemperature:true, showMetricLabels:true, gpuUsage:true, gpuTemperature:true, batteryPower:true};
export type Launchable = {packageName: string; label: string; game: boolean};
export type Snapshot = {
  recording?: {id: string; active: boolean; recordingElapsedMs: number; durationMinutes: number; historyStatus: string} | null;
  automatic?: boolean;
  /** Resolved primary application; raw focus is diagnostic only. */
  foregroundPackage?: string | null;
  focusedPackage?: string | null;
  gameSwitches?: number;
  lastRenderingLayer?: string | null;
  overlayError?: string | null;
  historyError?: string | null;
  readCount?: number;
  meanReadMs?: number;
  bufferSpanMs?: number;
  nextDelayMs?: number;
  idleSamples?: number;
  slowReads?: number;
  serviceCpuMs?: number;
  appCpuMs?: number;
  sampledAtNs?: number;
  state: string;
  packageName?: string;
  layer?: string | null;
  fps?: number | null;
  average?: number | null;
  minimum?: number | null;
  maximum?: number | null;
  low?: number | null;
  frames?: number;
  gaps?: number;
  overlapLosses?: number;
  layerChanges?: number;
  bufferFrames?: number;
  maxReadMs?: number;
  elapsedMs?: number;
  observedMs?: number;
  frameTimes?: number[];
  error?: string | null;
};
type ProviderStatus={connected:boolean;authorized:boolean;provider:'daemon'|'shizuku';uid?:number|null;reason?:string;detail?:string};
const active = (s: string) => !['stopped', 'error', 'disconnected'].includes(s);
export const native = NativeModules.QTools as Diagnostics | undefined;

function useController() {
  const {quality,ready}=useUI();
  const dashboardMs=dashboardPeriod(quality.efficiencyMode),statusMs=qualityStatusPeriod(quality.efficiencyMode);
  const [output, setOutput] = useState('Ready');
  const [actionError,setActionError]=useState('');
  const [diagnosticOutput,setDiagnosticOutput]=useState('');
  const [device, setDevice] = useState<Record<string, any> | null>(null);
  const [deviceError, setDeviceError] = useState('');
  const [tab,setTab]=useState<string>('Home');
  const visible=useRef(tab);visible.current=tab;
  const [cpuTrend,setCpuTrend]=useState<TrendPoint[]>([]),[ramTrend,setRamTrend]=useState<TrendPoint[]>([]),[deviceRefreshing,setDeviceRefreshing]=useState(false);
  const deviceRequest=useRef<Promise<void>|null>(null);
  const cpuWarmup=useRef(Date.now());const [cpuLoading,setCpuLoading]=useState(true);
  const refreshDevice=useCallback((manual=false):Promise<void>=>{
    const bridge=native;if(!bridge||visible.current!=='Home'||AppState.currentState!=='active')return Promise.resolve();
    if(manual)setDeviceRefreshing(true);
    if(deviceRequest.current)return deviceRequest.current;
    const task=Promise.resolve().then(async()=>{
      try{
        const next=JSON.parse(await bridge.deviceDiagnostics());
        if(visible.current!=='Home'||AppState.currentState!=='active')return;
        setDevice(next);setDeviceError('');
        const valid=typeof next.cpuUsage==='number'&&Number.isFinite(next.cpuUsage)&&next.cpuUsage>=0&&next.cpuUsage<=100;
        setCpuLoading(!valid&&Date.now()-cpuWarmup.current<10000);
        const now=Date.now();
        setCpuTrend(old=>appendTrend(old,now,next.cpuUsage));
        setRamTrend(old=>appendTrend(old,now,percent(next.ramUsed,next.ramTotal)));
      }catch(error){if(visible.current==='Home'&&AppState.currentState==='active'){setDevice(null);setCpuLoading(false);setDeviceError(String(error));const now=Date.now();setCpuTrend(old=>appendTrend(old,now,null));setRamTrend(old=>appendTrend(old,now,null));}}
      finally{deviceRequest.current=null;setDeviceRefreshing(false);}
    });
    deviceRequest.current=task;
    return task;
  },[]);
  useEffect(() => {
    if(tab!=='Home'||!ready)return;
    cpuWarmup.current=Date.now();
    const loop=visiblePolling(()=>refreshDevice(),dashboardMs,AppState.currentState==='active');
    const sub=AppState.addEventListener('change',state=>{if(state==='active')cpuWarmup.current=Date.now();loop.setActive(state==='active');});
    return()=>{loop.dispose();sub.remove();};
  },[tab,ready,dashboardMs,refreshDevice]);
  const [gamePackage, setGamePackage] = useState('');
  const [busy, setBusy] = useState(false);
  const [overlay, setOverlay] = useState<OverlayConfig>(defaultOverlay);
  const [overlayBusy, setOverlayBusy] = useState(false);
  const [overlayError, setOverlayError] = useState('');
  const overlayChanging = useRef(false);
  const overlayVersion = useRef(0);
  async function refreshOverlay() {
    if (!native || overlayChanging.current) return;
    const version = overlayVersion.current;
    try {
      const next = JSON.parse(await native.overlaySettings()) as OverlayConfig;
      if (!overlayChanging.current && version === overlayVersion.current) setOverlay(next);
    } catch (error) { setOverlayError(String(error)); }
  }
  useEffect(() => {
    void refreshOverlay();
    const sub = AppState.addEventListener('change', state => {
      if (state === 'active') void refreshOverlay();
    });
    return () => sub.remove();
  }, []);
  async function changeOverlay(patch: Partial<OverlayConfig>) {
    if (!native || overlayChanging.current) return false;
    overlayChanging.current = true;
    overlayVersion.current++;
    setOverlayBusy(true); setOverlayError('');
    try {
      const current=JSON.parse(await native.overlaySettings()) as OverlayConfig;
      const next = JSON.parse(await native.saveOverlaySettings(JSON.stringify({...current, ...patch, sizeScale:2}))) as OverlayConfig;
      setOverlay(next);
      return true;
    } catch (error) { setOverlayError(String(error));return false; }
    finally { overlayChanging.current = false; setOverlayBusy(false); }
  }
  async function overlayPermission() {
    if (!native) return;
    try { await native.requestOverlayPermission(); }
    catch (error) { setOverlayError(String(error)); }
  }
  const [connection,setConnection]=useState<{connected:boolean;authorized:boolean;provider?:'daemon'|'shizuku'}|null>(null);
  const [providerStatus,setProviderStatus]=useState<ProviderStatus|null>(null);
  const [providerStatusError,setProviderStatusError]=useState('');
  const providerProbe=useRef<{generation:number;promise:Promise<boolean>}|null>(null),providerGeneration=useRef(0);
  const lastProviderProbe=useRef({generation:-1,at:0,verified:false});
  const refreshProviderStatus=useCallback(async function probe(force=false):Promise<boolean>{
    const bridge=native;
    if(!bridge||AppState.currentState!=='active')return false;
    const generation=providerGeneration.current;
    const current=providerProbe.current;
    if(current){
      const verified=await current.promise;
      if(current.generation!==providerGeneration.current&&AppState.currentState==='active')return probe(force);
      return verified&&current.generation===providerGeneration.current&&AppState.currentState==='active';
    }
    if(!force&&lastProviderProbe.current.generation===generation&&Date.now()-lastProviderProbe.current.at<750)return lastProviderProbe.current.verified;
    const promise=Promise.resolve().then(async()=>{
      let verified=false;
      try{
        const next=JSON.parse(await bridge.selectedProviderStatus()) as ProviderStatus;
        if((next.provider!=='daemon'&&next.provider!=='shizuku')||typeof next.connected!=='boolean'||typeof next.authorized!=='boolean'||(next.authorized&&(!next.connected||next.uid!==2000)))throw Error('Invalid provider status');
        if(generation===providerGeneration.current){
          setProviderStatus(old=>old?.provider===next.provider&&old.connected===next.connected&&old.authorized===next.authorized&&old.uid===next.uid&&old.reason===next.reason&&old.detail===next.detail?old:next);
          setProviderStatusError('');verified=next.connected&&next.authorized;
        }
      }catch{
        if(generation===providerGeneration.current){setProviderStatus(null);setProviderStatusError('Provider status check failed. Retry connection.');}
      }finally{
        lastProviderProbe.current={generation,at:Date.now(),verified};
        providerProbe.current=null;
      }
      return verified&&generation===providerGeneration.current&&AppState.currentState==='active';
    });
    providerProbe.current={generation,promise};
    return promise;
  },[]);
  // Global status belongs to the selected provider, not to the current route.
  const invalidateProviderStatus=useCallback(()=>{
    providerGeneration.current++;setProviderStatus(null);setProviderStatusError('');
  },[]);
  useEffect(()=>{
    // Independently of the visible route, a native Activity can pause and
    // resume the React UI. The probe joins/retries any older in-flight request.
    const onForeground=providerForegroundHandler(AppState.currentState==='active',
      invalidateProviderStatus,()=>{void refreshProviderStatus();});
    const sub=AppState.addEventListener('change',onForeground);
    return()=>{sub.remove();providerGeneration.current++;};
  },[invalidateProviderStatus,refreshProviderStatus]);
  const providerMode=providerStatusMode(tab);
  useEffect(()=>{
    if(providerMode==='idle')return;
    const loop=providerMode==='periodic'?visiblePolling(refreshProviderStatus,statusMs,AppState.currentState==='active'):null;
    if(!loop)void refreshProviderStatus();
    const sub=AppState.addEventListener('change',s=>loop?.setActive(s==='active'));
    return()=>{sub.remove();loop?.dispose();};
    // Retain the same polling loop when swiping between root tabs.
  },[providerMode,connection?.provider,refreshProviderStatus,statusMs]);
  useEffect(()=>{if(tab==='Home'&&(connection?.provider==='daemon'||connection?.connected&&connection.authorized)){cpuWarmup.current=Date.now();void refreshDevice();}},[tab,connection?.connected,connection?.authorized,connection?.provider,refreshDevice]);
  const [connectionError,setConnectionError]=useState('');
  const [notificationAllowed,setNotificationAllowed]=useState<boolean|null>(null);
  const [connectionBusy,setConnectionBusy]=useState(false);
  const connectionAction=useRef(false);
  const [apps, setApps] = useState<Launchable[]>([]);
  const [extraGames, setExtraGames] = useState<string[]>([]);
  const changingGames = useRef(false);
  const [gamesBusy, setGamesBusy] = useState(false);
  const [search, setSearch] = useState('');
  const [appsLoading, setAppsLoading] = useState(true);
  const loadingApps=useRef(false);
  const [appsError, setAppsError] = useState('');
  const included = useMemo(()=>apps.filter(app => app.game || extraGames.includes(app.packageName)),[apps,extraGames]);
  const labels: Record<string, string> = useMemo(()=>({...Object.fromEntries(apps.map(app => [app.packageName, app.label])), 'com.qtools.originos':'QTools'}),[apps]);
  const unclassified = useMemo(()=>apps.filter(app => !app.game &&
    (app.label + ' ' + app.packageName).toLowerCase().includes(search.trim().toLowerCase())),[apps,search]);

  async function loadApps() {
    if (!native) { setAppsError('Native bridge unavailable'); setAppsLoading(false); return; }
    if(loadingApps.current)return;
    loadingApps.current=true;setAppsLoading(true);
    setAppsError('');
    try {
      const next = JSON.parse(await native.listLaunchableApps()) as Launchable[];
      setApps(next);
      const saved = JSON.parse(await native.getIncludedGames()) as string[];
      setExtraGames(saved.filter(pkg => next.some(app => app.packageName === pkg && !app.game)));
    } catch (error) {
      setAppsError(error instanceof Error ? error.message : String(error));
    } finally { loadingApps.current=false;setAppsLoading(false); }
  }
  useEffect(() => { void loadApps(); }, []);
  async function toggleExtra(pkg: string) {
    if (!native || changingGames.current || busy || running || appsLoading) return;
    changingGames.current = true;
    setGamesBusy(true); setAppsError('');
    try {
      const next = extraGames.includes(pkg) ? extraGames.filter(x => x !== pkg) : [...extraGames, pkg];
      setExtraGames(JSON.parse(await native.saveIncludedGames(JSON.stringify(next))) as string[]);
    } catch (error) { setAppsError(String(error)); }
    finally { changingGames.current = false; setGamesBusy(false); }
  }
  const [snapshot, setSnapshot] = useState<Snapshot>({state: 'stopped'});
  const [live,setLive]=useState<LivePoint[]>([]);
  const lastSample=useRef<{key:string;pkg:string;at:number}|null>(null);
  function receive(next:Snapshot){
    const detail=visible.current==='FPS'||visible.current==='Diagnostics';
    setSnapshot(old=>detail||old.state!==next.state||old.recording?.id!==next.recording?.id||old.recording?.active!==next.recording?.active||old.error!==next.error||old.overlayError!==next.overlayError||old.historyError!==next.historyError?next:old);
    if(!active(next.state)){lastSample.current=null;setLive(old=>old.length?[]:old);return;}
    if(visible.current!=='FPS')return;
    const now=Date.now(),pkg=next.packageName??'',key=String(next.sampledAtNs??0)+':'+next.state+':'+pkg;
    const last=lastSample.current;
    if(last?.key===key)return;
    const reset=!last||last.pkg!==pkg||now<=last.at||now-last.at>30000;
    const fps=next.state==='monitoring'||next.state==='idle'?next.fps:null;
    setLive(old=>appendLive(!reset&&last&&now-last.at>1800?appendLive(old,last.at+500,null):old,now,fps,reset));
    lastSample.current={key,pkg,at:now};
  }
  const operation = useRef(0);
  const inAction = useRef(false);
  const running = active(snapshot.state);
  const monitoringRequested = useRef(false);
  const monitorRead=useRef(false);
  const notificationPrompted=useRef(false);
  useEffect(()=>{
    if(!['Home','Tools','GameMode','Settings','Permissions','AppManager','Shell','NetworkLock','PrivilegeProvider'].includes(tab))return;
    const settings=tab==='Settings'||tab==='Permissions';
    let disposed=false;
    let refreshing=false;
    async function update(){
      if(!native||disposed||refreshing||AppState.currentState!=='active')return;
      refreshing=true;
      try{
        const status=JSON.parse(await native.connectionStatus()) as {connected:boolean;authorized:boolean;provider?:'daemon'|'shizuku'};
        if(!disposed){setConnection(old=>old?.connected===status.connected&&old?.authorized===status.authorized&&old?.provider===status.provider?old:status);setConnectionError('');}
        if(settings){const allowed=Platform.OS!=='android'||Number(Platform.Version)<33||await PermissionsAndroid.check(PermissionsAndroid.PERMISSIONS.POST_NOTIFICATIONS);if(!disposed){setNotificationAllowed(allowed);void refreshOverlay();}}
      }catch(error){if(!disposed){setConnection(null);setConnectionError(String(error));}}
      finally{refreshing=false;}
    }
    const loop=visiblePolling(update,statusMs,AppState.currentState==='active');
    const sub=AppState.addEventListener('change',state=>loop.setActive(state==='active'));
    return()=>{disposed=true;loop.dispose();sub.remove();};
  },[tab,statusMs]);
  async function requestConnection(action:'shizuku'|'overlay'|'notifications'){
    if(connectionAction.current||!native)return;
    connectionAction.current=true;setConnectionBusy(true);setConnectionError('');
    try{
      if(action==='shizuku')await native.authorize();
      else if(action==='overlay')await native.requestOverlayPermission();
      else if(Platform.OS==='android'&&Number(Platform.Version)>=33){
        const result=await PermissionsAndroid.request(PermissionsAndroid.PERMISSIONS.POST_NOTIFICATIONS);
        setNotificationAllowed(result===PermissionsAndroid.RESULTS.GRANTED);
        if(result===PermissionsAndroid.RESULTS.NEVER_ASK_AGAIN)setConnectionError('Enable notifications from Android app settings.');
      }
    }catch(error){setConnectionError(String(error));}
    finally{connectionAction.current=false;setConnectionBusy(false);if(action==='shizuku')void refreshProviderStatus();}
  }
  useEffect(() => {
    let disposed = false;
    let initial = true;
    let timer: ReturnType<typeof setTimeout> | undefined;
    async function poll() {
      if(!native||disposed||AppState.currentState!=='active')return;
      if(monitorRead.current){if(timer)clearTimeout(timer);timer=setTimeout(poll,500);return;}
      if ((initial || monitoringRequested.current) && !inAction.current && AppState.currentState === 'active') {
        initial = false;monitorRead.current=true;
        const version = operation.current;
        try {
          const next = JSON.parse(await native.monitorSnapshot()) as Snapshot;
          if (!disposed && version === operation.current && !inAction.current) {
            receive(next);
            monitoringRequested.current = active(next.state);
            if (next.state === 'disconnected') setOutput('Monitoring interrupted. Reconnect the selected access method to begin a new session.');
            if (monitoringRequested.current) {
              if (!next.automatic && next.packageName) setGamePackage(next.packageName);
            }
          }
        } catch (error) {
          if (!disposed && version === operation.current && !inAction.current) {
            // Bridge errors are transient; continue polling until the native terminal state is known.
            setActionError(error instanceof Error ? error.message : String(error));
            initial=true; // retry even when initial native snapshot read failed
          }
        }finally{monitorRead.current=false;}
      }
      if(timer)clearTimeout(timer);
      if(!disposed&&AppState.currentState==='active'&&(initial||monitoringRequested.current))timer=setTimeout(poll,visible.current==='FPS'?500:1500);
    }
    const sub=AppState.addEventListener('change',state=>{
      if(timer){clearTimeout(timer);timer=undefined;}
      if(state==='active'){initial=true;void poll();}
    });
    void poll();
    return()=>{disposed=true;if(timer)clearTimeout(timer);sub.remove();};
  },[running,tab]);

  async function control(start: boolean, enableOverlay = false) {
    if (inAction.current || overlayChanging.current || changingGames.current || !native) return;
    inAction.current = true;
    operation.current++;
    setBusy(true);setActionError('');
    try {
      if(start){
        const current=JSON.parse(await native.overlaySettings()) as OverlayConfig;
        setOverlay(current);
        if(!current.permitted)throw Error('Allow display over other apps in Permissions.');
        const state=JSON.parse(await native.monitorConnectionStatus()) as {connected:boolean;authorized:boolean;provider?:'daemon'|'shizuku'};
        if(!state.connected)throw Error('Connect in Access first.');
        if(!state.authorized)throw Error('Grant permission in Access.');
        setOverlayError('');setLive([]);lastSample.current=null;
      }
      if (start && Platform.OS === 'android' && Number(Platform.Version) >= 33) {
        const permission = PermissionsAndroid.PERMISSIONS.POST_NOTIFICATIONS;
        if (!(await PermissionsAndroid.check(permission)) && !notificationPrompted.current) {
          notificationPrompted.current=true;
          const result = await PermissionsAndroid.request(permission);
          if (result !== PermissionsAndroid.RESULTS.GRANTED) {
            setOverlayError('Notification permission denied. Monitoring can run, but notification controls may not be visible.');
          }
        }
      }
      const raw = start
        ? (await native.startSystemMonitoring())
        : await native.stopMonitoring();
      const next = JSON.parse(raw) as Snapshot;
      receive(next);
      monitoringRequested.current = active(next.state);
      diagnosticEvent('FPS','operation',start&&!active(next.state)?'unverified':'success');
      if (start) {
        await refreshOverlay();
      }
      setOutput(start && !active(next.state)
        ? (next.error ?? 'Monitoring ended before startup completed.')
        : start
        ? 'System-wide FPS monitor started. Tap the overlay to record.'
        : 'Monitoring stopped.');
    } catch (error) {
      diagnosticEvent('FPS','operation','failure');
      const message = error instanceof Error ? error.message : String(error);
      setOutput(message);setActionError(message);
      if (enableOverlay) { setOverlayError(message); await refreshOverlay(); }
      // Reconcile a session that ended or failed while the start request was pending.
      try {
        const next = JSON.parse(await native.monitorSnapshot()) as Snapshot;
        receive(next);
        monitoringRequested.current = active(next.state);
      } catch (_) { /* Preserve the last known snapshot on bridge failure. */ }
    } finally {
      inAction.current = false;
      setBusy(false);
    }
  }

  async function record(minutes:number) {
    if (!native || inAction.current) return;
    inAction.current = true; operation.current++; setBusy(true);setActionError('');
    try {receive(JSON.parse(await native.controlRecording(minutes)) as Snapshot);setOutput(minutes<0?'Recording ended. FPS monitor remains on.':'Recording started.');}
    catch(error) {setOutput(String(error));setActionError(String(error));}
    finally {inAction.current=false;setBusy(false);}
  }

  async function run(action: (diagnostics: Diagnostics) => Promise<string>, message = 'Working…') {
    if (inAction.current) return;
    inAction.current = true;
    operation.current++;
    setBusy(true);
    setDiagnosticOutput(message);
    try {
      if (!native) {
        throw new Error('Native bridge unavailable');
      }
      setDiagnosticOutput(await action(native));
    } catch (error) {
      setDiagnosticOutput(error instanceof Error ? error.message : String(error));
    } finally {
      inAction.current = false;
      setBusy(false);
    }
  }

  return {device,deviceError,refreshDevice,deviceRefreshing,cpuTrend,ramTrend,cpuLoading,tab,setTab,overlay,overlayBusy,overlayError,changeOverlay,refreshOverlay,overlayPermission,
  connection,providerStatus,providerStatusError,refreshProviderStatus,invalidateProviderStatus,connectionError,notificationAllowed,connectionBusy,requestConnection,apps,labels,included,unclassified,search,setSearch,
  extraGames,toggleExtra,appsLoading,appsError,gamesBusy,loadApps,snapshot,running,busy,output,actionError,diagnosticOutput,gamePackage,setGamePackage,control,record,run,live};
}
type Controller=ReturnType<typeof useController>;
const Context=createContext<Controller|null>(null);
export function useQ(){const v=useContext(Context);if(!v)throw Error('Missing QTools controller');return v;}
export function ControllerProvider({children}:{children:React.ReactNode}){const value=useController();return React.createElement(Context.Provider,{value},children);}
