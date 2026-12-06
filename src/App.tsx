import React, {useEffect, useRef, useState} from 'react';
import {
  AppState,
  PermissionsAndroid,
  Platform,
  NativeModules,
  View,
  Pressable,
  StatusBar,
  ScrollView,
  StyleSheet,
  Text,
  TextInput,
} from 'react-native';
import {SafeAreaProvider, SafeAreaView} from 'react-native-safe-area-context';
import {GameIcon} from './GameIcon';
import {HistoryScreen} from './HistoryScreen';
import {RangeSlider} from './RangeSlider';

type Diagnostics = {
  status(): Promise<string>;
  connectionStatus(): Promise<string>;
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

type OverlayConfig = {
  enabled: boolean; locked: boolean; detailed: boolean; graph: boolean;
  size: number; opacity: number; color: string; permitted: boolean;
};
const defaultOverlay: OverlayConfig = {enabled:false, locked:false, detailed:false,
  graph:false, size:33, opacity:75, color:'mint', permitted:false};
type Launchable = {packageName: string; label: string; game: boolean};
type Snapshot = {
  recording?: {id: string; active: boolean; recordingElapsedMs: number; durationMinutes: number; historyStatus: string} | null;
  automatic?: boolean;
  foregroundPackage?: string | null;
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
const active = (s: string) => !['stopped', 'error', 'disconnected'].includes(s);
const format = (v?: number | null) => typeof v !== 'number' || !Number.isFinite(v) ? '—' : v.toFixed(2);

const thermalLabel = (v: unknown) => typeof v === 'number' && Number.isInteger(v) && v >= 0 && v <= 6 ? ['None','Light','Moderate','Severe','Critical','Emergency','Shutdown'][v] : 'Unavailable';
const uptimeLabel = (v: unknown) => {
  if(typeof v !== 'number' || !Number.isFinite(v) || v < 0) return 'Unavailable';
  const sec=Math.floor(v),d=Math.floor(sec/86400),h=Math.floor(sec/3600)%24,m=Math.floor(sec/60)%60;
  return (d?d+'d ':'')+(d||h?h+'h ':'')+m+'m '+sec%60+'s';
};
const native = NativeModules.QTools as Diagnostics | undefined;

export default function App() {
  return <SafeAreaProvider style={styles.root}><StatusBar barStyle="light-content" /><MonitorScreen /></SafeAreaProvider>;
}

function MonitorScreen() {
  const [output, setOutput] = useState('Ready');
  const [diagnosticOutput,setDiagnosticOutput]=useState('');
  const [device, setDevice] = useState<Record<string, any> | null>(null);
  const [deviceError, setDeviceError] = useState('');
  async function refreshDevice() {
    if (!native) return;
    try { setDevice(JSON.parse(await native.deviceDiagnostics())); setDeviceError(''); }
    catch (error) { setDeviceError(String(error)); }
  }
  const [tab, setTab] = useState<'Home' | 'Tools' | 'Games' | 'FPS' | 'Overlay' | 'Settings' | 'Diagnostics'>('Home');
  useEffect(() => {
    if (tab !== 'Home') return;
    let disposed = false;
    let timer: ReturnType<typeof setTimeout> | undefined;
    async function update() {
      if (AppState.currentState === 'active' && !disposed) await refreshDevice();
      if (!disposed) timer = setTimeout(update, 2000);
    }
    void update();
    return () => {disposed = true; if(timer)clearTimeout(timer);};
  }, [tab]);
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
    if (!native || overlayChanging.current) return;
    overlayChanging.current = true;
    overlayVersion.current++;
    setOverlayBusy(true); setOverlayError('');
    try {
      const next = JSON.parse(await native.saveOverlaySettings(JSON.stringify({...overlay, ...patch, sizeScale:2}))) as OverlayConfig;
      setOverlay(next);
    } catch (error) { setOverlayError(String(error)); }
    finally { overlayChanging.current = false; setOverlayBusy(false); }
  }
  async function overlayPermission() {
    if (!native) return;
    try { await native.requestOverlayPermission(); }
    catch (error) { setOverlayError(String(error)); }
  }
  const [connection,setConnection]=useState<{connected:boolean;authorized:boolean}|null>(null);
  const [connectionError,setConnectionError]=useState('');
  const [notificationAllowed,setNotificationAllowed]=useState<boolean|null>(null);
  const [connectionBusy,setConnectionBusy]=useState(false);
  const connectionAction=useRef(false);
  const [automatic, setAutomatic] = useState(true);
  const [apps, setApps] = useState<Launchable[]>([]);
  const [extraGames, setExtraGames] = useState<string[]>([]);
  const changingGames = useRef(false);
  const [gamesBusy, setGamesBusy] = useState(false);
  const [search, setSearch] = useState('');
  const [appsLoading, setAppsLoading] = useState(true);
  const [appsError, setAppsError] = useState('');
  const included = apps.filter(app => app.game || extraGames.includes(app.packageName));
  const labels: Record<string, string> = {...Object.fromEntries(apps.map(app => [app.packageName, app.label])), 'com.qtools.originos':'QTools'};
  const unclassified = apps.filter(app => !app.game &&
    (app.label + ' ' + app.packageName).toLowerCase().includes(search.trim().toLowerCase()));

  async function loadApps() {
    if (!native) { setAppsError('Native bridge unavailable'); setAppsLoading(false); return; }
    setAppsLoading(true);
    setAppsError('');
    try {
      const next = JSON.parse(await native.listLaunchableApps()) as Launchable[];
      setApps(next);
      const saved = JSON.parse(await native.getIncludedGames()) as string[];
      setExtraGames(saved.filter(pkg => next.some(app => app.packageName === pkg && !app.game)));
    } catch (error) {
      setAppsError(error instanceof Error ? error.message : String(error));
    } finally { setAppsLoading(false); }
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
  const operation = useRef(0);
  const inAction = useRef(false);
  const running = active(snapshot.state);
  const monitoringRequested = useRef(false);
  useEffect(()=>{
    if(tab!=='Settings')return;
    let disposed=false;
    let refreshing=false;
    async function update(){
      if(!native||disposed||refreshing||AppState.currentState!=='active')return;
      refreshing=true;
      try{
        const status=JSON.parse(await native.connectionStatus()) as {connected:boolean;authorized:boolean};
        const allowed=Platform.OS!=='android'||Number(Platform.Version)<33||await PermissionsAndroid.check(PermissionsAndroid.PERMISSIONS.POST_NOTIFICATIONS);
        if(!disposed){setConnection(status);setNotificationAllowed(allowed);setConnectionError('');}
        if(!disposed)void refreshOverlay();
      }catch(error){if(!disposed){setConnection(null);setConnectionError(String(error));}}
      finally{refreshing=false;}
    }
    void update();
    const timer=setInterval(()=>void update(),2000);
    const sub=AppState.addEventListener('change',state=>{if(state==='active')void update();});
    return()=>{disposed=true;clearInterval(timer);sub.remove();};
  },[tab]);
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
    finally{connectionAction.current=false;setConnectionBusy(false);}
  }
  useEffect(() => {
    let disposed = false;
    let initial = true;
    let timer: ReturnType<typeof setTimeout> | undefined;
    async function poll() {
      if (!native || disposed) return;
      if ((initial || monitoringRequested.current) && !inAction.current && AppState.currentState === 'active') {
        initial = false;
        const version = operation.current;
        try {
          const next = JSON.parse(await native.monitorSnapshot()) as Snapshot;
          if (!disposed && version === operation.current && !inAction.current) {
            setSnapshot(next);
            monitoringRequested.current = active(next.state);
            if (next.state === 'disconnected') setOutput('Monitoring interrupted. Restart Shizuku to begin a new session.');
            if (monitoringRequested.current) {
              setAutomatic(Boolean(next.automatic));
              if (!next.automatic && next.packageName) setGamePackage(next.packageName);
            }
          }
        } catch (error) {
          if (!disposed && version === operation.current && !inAction.current) {
            monitoringRequested.current = false;
            setSnapshot(old => active(old.state) ? {
              ...old, fps: null, state: 'disconnected',
              error: error instanceof Error ? error.message : String(error),
            } : old);
          }
        }
      }
      if (!disposed) timer = setTimeout(poll, 500);
    }
    void poll();
    return () => { disposed = true; if (timer) clearTimeout(timer); };
  }, []);

  async function control(start: boolean, enableOverlay = false) {
    if (inAction.current || overlayChanging.current || changingGames.current || !native) return;
    if (start && !overlay.permitted) {
      setOverlayError('Grant overlay permission first, then tap Start FPS monitor.');
      await overlayPermission();
      return;
    }
    inAction.current = true;
    operation.current++;
    setBusy(true);
    try {
      if (start && Platform.OS === 'android' && Number(Platform.Version) >= 33) {
        const permission = PermissionsAndroid.PERMISSIONS.POST_NOTIFICATIONS;
        if (!(await PermissionsAndroid.check(permission))) {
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
      setSnapshot(next);
      monitoringRequested.current = active(next.state);
      if (start) {
        setAutomatic(Boolean(next.automatic));
        await refreshOverlay();
      }
      setOutput(start && !active(next.state)
        ? (next.error ?? 'Monitoring ended before startup completed.')
        : start
        ? 'System-wide FPS monitor started. Tap the overlay to record.'
        : 'Monitoring stopped.');
    } catch (error) {
      const message = error instanceof Error ? error.message : String(error);
      setOutput(message);
      if (enableOverlay) { setOverlayError(message); await refreshOverlay(); }
      // Reconcile a session that ended or failed while the start request was pending.
      try {
        const next = JSON.parse(await native.monitorSnapshot()) as Snapshot;
        setSnapshot(next);
        monitoringRequested.current = active(next.state);
      } catch (_) { /* Preserve the last known snapshot on bridge failure. */ }
    } finally {
      inAction.current = false;
      setBusy(false);
    }
  }

  async function stopRecording() {
    if (!native || inAction.current) return;
    inAction.current = true; operation.current++; setBusy(true);
    try {setSnapshot(JSON.parse(await native.controlRecording(-1)) as Snapshot);setOutput('Recording ended. FPS monitor remains on.');}
    catch(error) {setOutput(String(error));}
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

  return (
    <SafeAreaView style={styles.root}>
      <ScrollView key={tab} style={{flex:1}} contentContainerStyle={styles.content} keyboardShouldPersistTaps="handled">
        <View style={styles.brand}><View><Text style={styles.eyebrow}>SYSTEM UTILITIES</Text><Text style={styles.title}>QTools</Text></View><View style={styles.statusPill}><Text style={styles.accent}>{running ? '● ARMED' : '○ READY'}</Text></View></View>
        {tab === 'Home' && <>
          <Text style={styles.section}>Device overview</Text>
          <Text style={styles.secondary}>Live phone metrics • refreshes while this page is visible</Text>
          <View style={styles.hero}>
            <Text style={styles.section}>{device?.device ?? 'Device information'}</Text>
            <Text style={styles.secondary}>{device?.soc ?? '—'} · {device?.os ?? '—'}</Text>
          </View>
          {[
            {title:'Processor & graphics', items:[['CPU usage','cpuUsage','%'],['Available CPU cores','cpuCores',''],['Highest readable CPU frequency','cpuFrequency',' MHz'],['GPU usage','gpuUsage','%'],['GPU frequency','gpuFrequency',' MHz'],['CPU temperature','cpuTemperature',' °C'],['GPU temperature','gpuTemperature',' °C']]},
            {title:'Memory & storage',items:[['RAM used','ramUsed',' GiB'],['RAM total','ramTotal',' GiB'],['Storage used','storageUsed',' GiB'],['Storage total','storageTotal',' GiB']]},
            {title:'Battery & thermal',items:[['Battery','batteryPercent','%'],['Battery temperature','batteryC',' °C'],['Battery current','batteryMa',' mA'],['Battery voltage','batteryVoltage',' V'],['Battery health status','batteryHealth',''],['Charging','charging',''],['Thermal severity','thermalStatus','']]},
            {title:'Display & system',items:[['Refresh rate','dashboardDisplayHz',' Hz'],['Resolution','resolution',''],['Uptime','uptimeSeconds',' s']]},
            {title:'Network',items:[['Connection','connection',''],['Receive','rxKBps',' kB/s'],['Send','txKBps',' kB/s']]},
          ].map(group => <View key={group.title} style={{gap:10}}>
            <Text style={styles.section}>{group.title}</Text>
            <View style={styles.metrics}>{group.items.map(([label,key,unit]) => {
              const value = device?.[key];
              const shown = key === 'thermalStatus' ? thermalLabel(value) : key === 'uptimeSeconds' ? uptimeLabel(value) : value == null ? 'Unavailable' : typeof value === 'boolean' ? (value ? 'Yes' : 'No') : typeof value === 'number' ? format(value)+unit : String(value);
              return <View key={key} style={styles.metric}><Text style={styles.secondary}>{label}</Text><Text style={styles.label}>{shown}</Text></View>;
            })}</View>
          </View>)}
          {deviceError ? <Text style={styles.warning}>{deviceError}</Text> : null}
          <Text style={styles.secondary}>Refresh rate is not measured FPS. Battery current and network counters are device-wide; battery health is the Android condition, not capacity percentage. Restricted sensors remain unavailable.</Text>
        </>}
        {tab === 'Tools' && <>
          <Text style={styles.section}>Tools</Text>
          <Pressable style={styles.gameRow} onPress={() => setTab('Games')}>
            <View style={styles.gameText}><Text style={styles.section}>Games</Text><Text style={styles.secondary}>Browse installed games and manage your library</Text></View><Text style={styles.accent}>›</Text>
          </Pressable>
        </>}
        {tab === 'Games' && <>
          <Pressable style={styles.button} onPress={() => setTab('Tools')}><Text style={styles.label}>‹ Tools</Text></Pressable>
          <Text style={styles.section}>Game library</Text>
          <Text style={styles.secondary}>Your game library is independent of system-wide FPS monitoring.</Text>
          <Text style={styles.secondary}>{included.length} included games · {apps.length} launchable apps</Text>
        {included.map(app => <View key={app.packageName} style={styles.gameRow}>
          <GameIcon pkg={app.packageName} label={app.label}/><View style={styles.gameText}><Text style={styles.label}>{app.label}</Text><Text style={styles.secondary}>{app.game ? 'Recognized game' : 'Manually included'}</Text></View>
          {!app.game && !running ? <Pressable disabled={busy || gamesBusy || appsLoading} onPress={() => void toggleExtra(app.packageName)}><Text style={styles.accent}>Remove</Text></Pressable> : null}
        </View>)}
          {appsError ? <Text style={styles.secondary}>{appsError}</Text> : null}
          {!running ? <>
            <Pressable disabled={busy || appsLoading || gamesBusy || running} onPress={() => void loadApps()} style={styles.button}>
              <Text style={styles.label}>{appsLoading ? 'Finding apps…' : 'Refresh installed games'}</Text>
            </Pressable>
            {included.length === 0 ? <Text style={styles.secondary}>No recognized games. Search below to add one.</Text> : null}
            <Text style={styles.label}>Add an unclassified game (optional)</Text>
            <TextInput accessibilityLabel="Find an installed app" autoCorrect={false} editable={!busy && !appsLoading}
              placeholder="Search installed apps" placeholderTextColor="#a5b0c0" value={search}
              onChangeText={setSearch} style={styles.input} />
            {search.trim() ? unclassified.slice(0, 12).map(app => {
              const selected = extraGames.includes(app.packageName);
              return <Pressable key={app.packageName} disabled={busy || appsLoading || gamesBusy || running}
                accessibilityRole="button" accessibilityState={{selected, disabled: busy || appsLoading}}
                style={[styles.button, selected && styles.selected]}
                onPress={() => void toggleExtra(app.packageName)}>
                <View style={styles.gameRow}><GameIcon pkg={app.packageName} label={app.label}/><View style={styles.gameText}><Text style={styles.label}>{selected ? 'Remove' : 'Add'} · {app.label}</Text><Text style={styles.secondary}>{app.packageName}</Text></View></View>
              </Pressable>;
            }) : null}
            {search.trim() && unclassified.length === 0 ? <Text style={styles.secondary}>No matching unclassified apps.</Text> : null}
            {extraGames.length > 0 ? <Text style={styles.secondary}>Added: {apps.filter(app => extraGames.includes(app.packageName)).map(app => app.label).join(', ')}</Text> : null}
          </> : null}
        </>}

        {tab === 'FPS' && <>
          <View style={styles.hero}>
            <Text style={styles.eyebrow}>SYSTEM-WIDE FPS</Text>
            <Text style={styles.fps}>{format(snapshot.fps)} FPS</Text>
            <Text style={styles.secondary}>{snapshot.foregroundPackage ? labels[snapshot.foregroundPackage] ?? snapshot.foregroundPackage : 'No current foreground sample'}</Text>
            {snapshot.recording?.active ? <Text style={styles.warning}>● REC · {Math.floor(snapshot.recording.recordingElapsedMs / 1000)} s</Text> : null}
            <Pressable disabled={busy || overlayBusy} style={styles.button} onPress={() => void control(!running,true)}>
              <Text style={styles.label}>{running ? 'Stop FPS monitor' : 'Start FPS monitor'}</Text>
            </Pressable>
            {!overlay.permitted ? <Pressable style={styles.button} onPress={() => void overlayPermission()}><Text style={styles.label}>Grant overlay permission</Text></Pressable> : null}
            <Text style={styles.secondary}>Tap the interactive overlay to record. In touch-through mode use the notification. Monitoring by itself never saves sessions.</Text>
            {snapshot.recording?.active ? <Pressable disabled={busy} style={styles.button} onPress={() => void stopRecording()}><Text style={styles.label}>Stop recording</Text></Pressable> : null}
          </View>
          <Pressable style={styles.gameRow} onPress={() => setTab('Overlay')}><View style={styles.gameText}><Text style={styles.label}>Overlay customization</Text><Text style={styles.secondary}>Size, opacity, colour & touch mode</Text></View><Text style={styles.accent}>›</Text></Pressable>
          {snapshot.error || snapshot.overlayError || snapshot.historyError || overlayError ? <Text style={styles.warning}>{snapshot.error || snapshot.overlayError || snapshot.historyError || overlayError}</Text> : null}
          <Text selectable style={styles.secondary}>{output}</Text>
          <HistoryScreen labels={labels} running={Boolean(snapshot.recording?.active)} revision={snapshot.recording?.id}/>
        </>}
        {tab === 'Overlay' && <>
          <Pressable style={styles.button} onPress={() => setTab('FPS')}><Text style={styles.label}>‹ FPS</Text></Pressable>
          <Text style={styles.section}>Customize your widget</Text>
          <Pressable disabled={busy || overlayBusy} onPress={()=>void changeOverlay({enabled:!overlay.enabled})} style={styles.button}><Text style={styles.label}>{overlay.enabled?'Hide widget':'Show widget'}</Text></Pressable>
          <View style={styles.preview}>
            <Text style={[styles.fps,{fontSize:28 * (0.75 + 0.75 * overlay.size / 100), opacity:overlay.opacity/100, color: overlay.color === 'white' ? '#ffffff' : overlay.color === 'amber' ? '#ffd166' : overlay.color === 'cyan' ? '#67e8f9' : '#a9e8ce'}]}>— FPS</Text>
            {overlay.detailed ? <Text style={styles.label}>AVG —     1% —</Text> : null}
            {overlay.graph ? <View style={styles.previewLine}/> : null}
            <Text style={styles.secondary}>Appearance preview · no live data</Text>
          </View>
        <View style={styles.metrics}>
          {([
            ['Mode', overlay.detailed ? 'Detailed' : 'Compact', {detailed: !overlay.detailed}],
            ['Touch', overlay.locked ? 'Touch-through' : 'Interactive', {locked: !overlay.locked}],
            ['Graph', overlay.graph ? 'On' : 'Off', {graph: !overlay.graph}],
          ] as [string, string, Partial<OverlayConfig>][]).map(([label, value, patch]) =>
            <Pressable key={label} disabled={overlayBusy || busy} style={styles.metric} onPress={() => void changeOverlay(patch)}>
              <Text style={styles.secondary}>{label}</Text><Text style={styles.label}>{value}</Text>
            </Pressable>
          )}
        </View>
        <Text style={styles.secondary}>Interactive: tap to record or drag to move. Touch-through: use the notification for recording. Android caps touch-through opacity. At 0% opacity the overlay is removed, not invisible and touch-blocking.</Text>
        <RangeSlider label="Overlay size" value={overlay.size} disabled={overlayBusy || busy} onCommit={size=>void changeOverlay({size})}/>
        <RangeSlider label="Opacity" value={overlay.opacity} disabled={overlayBusy || busy} onCommit={opacity=>void changeOverlay({opacity})}/>
        <Text style={styles.label}>Accent colour</Text>
        <View style={styles.metrics}>{['mint','white','amber','cyan'].map(color =>
          <Pressable key={color} disabled={overlayBusy || busy} style={[styles.metric, overlay.color === color && styles.selected]} onPress={() => void changeOverlay({color})}>
            <Text style={styles.label}>{color}</Text>
          </Pressable>
        )}</View>
        {overlayError ? <Text style={styles.secondary}>{overlayError}</Text> : null}

        </>}
        {tab === 'Settings' && <>
          <Text style={styles.section}>Settings</Text>
          <Text style={styles.eyebrow}>PERMISSIONS</Text>
          <View style={styles.hero}>
            {([
              ['Shizuku',connection==null?'Checking…':!connection.connected?'Not running':connection.authorized?'Connected':'Permission required',connection?.connected&&!connection.authorized?'Grant':'', 'shizuku'],
              ['Display over other apps',overlay.permitted?'Allowed':'Not allowed',overlay.permitted?'':'Grant','overlay'],
              ['Notifications',notificationAllowed==null?'Checking…':notificationAllowed?'Allowed':'Not allowed',notificationAllowed===false?'Grant':'','notifications']
            ] as const).map(([label,status,action,key])=><View key={key} style={styles.settingsRow}>
              <View style={styles.gameText}><Text style={styles.label}>{label}</Text><Text style={styles.secondary}>{status}</Text></View>
              {action?<Pressable accessibilityRole="button" disabled={connectionBusy} style={styles.smallButton} onPress={()=>void requestConnection(key)}><Text style={styles.accent}>{action}</Text></Pressable>:null}
            </View>)}
            {connection?.connected===false?<Text style={styles.secondary}>Start Shizuku in its app, then return here.</Text>:null}
            {connectionError?<Text style={styles.warning}>{connectionError}</Text>:null}
          </View>
          <Text style={styles.eyebrow}>APP</Text>
          <Pressable style={styles.gameRow} onPress={()=>setTab('Diagnostics')}><View style={styles.gameText}><Text style={styles.label}>Advanced diagnostics</Text><Text style={styles.secondary}>FPS engine, rendering layers & debug tools</Text></View><Text style={styles.accent}>›</Text></Pressable>
          <View style={styles.hero}><Text style={styles.label}>QTools</Text><Text style={styles.secondary}>Version 1.0 · com.qtools.originos</Text><Text style={styles.secondary}>Local utilities · no root · no ads</Text></View>
        </>}
        {tab === 'Diagnostics' && <>
          <Pressable style={styles.button} onPress={()=>setTab('Settings')}><Text style={styles.label}>‹ Settings</Text></Pressable>
          <Text style={styles.section}>Advanced diagnostics</Text>
        <Text style={styles.label}>Sampling efficiency · current app</Text>
        <Text style={styles.secondary}>Latency reads: {snapshot.readCount ?? 0} · Mean read: {format(snapshot.meanReadMs)} ms</Text>
        <Text style={styles.secondary}>Last buffer span: {format(snapshot.bufferSpanMs)} ms · Next delay: {snapshot.nextDelayMs ?? '—'} ms</Text>
        <Text style={styles.secondary}>Reads exceeding their observed buffer span: {snapshot.slowReads ?? 0} · No-new-frame samples: {snapshot.idleSamples ?? 0}</Text>
        <Text style={styles.secondary}>CPU time for monitoring run (excludes dumpsys child processes): app {format(snapshot.appCpuMs == null ? null : snapshot.appCpuMs / 1000)} s · privileged service {format(snapshot.serviceCpuMs == null ? null : snapshot.serviceCpuMs / 1000)} s</Text>
        <Text style={styles.secondary}>Idle samples do not lower the active minimum. Actual long presentation intervals still affect average and 1% low.</Text>
        <Text style={styles.section}>Debug tools</Text>
        <Pressable disabled={busy || running} style={styles.button} onPress={()=>void run(n=>n.layers())}><Text style={styles.label}>List rendering layers</Text></Pressable>
        <Pressable disabled={busy || running || !(snapshot.packageName || gamePackage.trim())} style={styles.button} onPress={() => run(diagnostics => diagnostics.timeStats(snapshot.packageName || gamePackage.trim()))}>
          <Text style={styles.label}>Inspect existing OS TimeStats</Text>
        </Pressable>
        <Text style={styles.secondary}>For the last measured app (or manual package). Read-only; cumulative OS data, not the current QTools session or an independent accuracy guarantee.</Text>
        <Text style={styles.label}>State: {snapshot.state}</Text>
        {snapshot.automatic ? <>
          <Text style={styles.secondary}>Foreground: {snapshot.foregroundPackage ?? 'Unknown or unavailable'}</Text>
          <Text style={styles.secondary}>App switches: {snapshot.gameSwitches ?? 0}</Text>
          {snapshot.state === 'waiting_game' || snapshot.state === 'paused' ? <Text style={styles.secondary}>Waiting for a foreground app. Last collected statistics are retained.</Text> : null}
        </> : null}
        {snapshot.packageName ? <Text style={styles.secondary}>Target: {snapshot.packageName}</Text> : null}
        {snapshot.state === 'idle' ? <Text style={styles.secondary}>No new presented frames. The app may be idle or in the background.</Text> : null}
        {snapshot.error ? <Text style={styles.secondary}>{snapshot.error}</Text> : null}
        {snapshot.overlayError ? <Text selectable style={styles.secondary}>Overlay diagnostic: {snapshot.overlayError}</Text> : null}
        {snapshot.state === 'disconnected' ? <Text style={styles.secondary}>Last available statistics (incomplete session). Restart Shizuku and start a new session when ready.</Text> : null}
        <Text style={styles.secondary}>Counted frame intervals: {snapshot.frames ?? 0} · Discontinuities: {snapshot.gaps ?? 0}</Text>
        <Text style={styles.secondary}>Buffer overlap losses: {snapshot.overlapLosses ?? 0} · Layer/reset gaps: {snapshot.layerChanges ?? 0}</Text>
        <Text style={styles.secondary}>Largest frame buffer: {snapshot.bufferFrames ?? 0} · Slowest latency read: {snapshot.maxReadMs ?? 0} ms</Text>
        <Text style={styles.secondary}>Monitoring elapsed {snapshot.automatic ? '(all apps and pauses)' : '(including 8 s startup)'}: {((snapshot.elapsedMs ?? 0) / 1000).toFixed(2)} s · Observed interval time: {((snapshot.observedMs ?? 0) / 1000).toFixed(2)} s</Text>
        {(snapshot.observedMs ?? 0) > (snapshot.elapsedMs ?? 0) + 1000 ? <Text style={styles.secondary}>Timing mismatch: observed intervals exceed elapsed session time. Statistics may be unreliable.</Text> : null}
        {(snapshot.gaps ?? 0) > 0 ? <Text style={styles.secondary}>Incomplete intervals: statistics exclude unobserved gaps.</Text> : null}
        {snapshot.layer ? <Text selectable style={styles.secondary}>Rendering layer: {snapshot.layer}</Text> :
          snapshot.lastRenderingLayer ? <Text selectable style={styles.secondary}>Last measured layer: {snapshot.lastRenderingLayer}</Text> : null}
        {!running ? <>
          <Text style={styles.label}>Target app package</Text>
          <TextInput accessibilityLabel="Package for diagnostics" placeholder="com.example.app" placeholderTextColor="#91a4b9" value={gamePackage} onChangeText={setGamePackage} autoCorrect={false} autoCapitalize="none" style={styles.input}/>
          <Text style={styles.secondary}>Open the target app first. Start capture, switch back within 8 seconds, keep it rendering for at least 12 seconds, then return.</Text>
          <Pressable disabled={busy || running || !gamePackage.trim()}
            onPress={() => run(diagnostics => diagnostics.captureFrameTimes(gamePackage.trim()), 'Capture scheduled. Switch to the game now.')}
            style={styles.button}>
            <Text style={styles.label}>Capture frame timestamps</Text>
          </Pressable>
        </> : null}

          {snapshot.historyError ? <Text selectable style={styles.warning}>{snapshot.historyError}</Text> : null}
        {diagnosticOutput ? <Text selectable style={styles.output}>{diagnosticOutput}</Text> : null}

        </>}
      </ScrollView>
      <View style={styles.nav}>{(['Home','Tools','FPS','Settings'] as const).map((name,index) => (
        <Pressable accessibilityRole="tab" accessibilityState={{selected:tab===name || (tab==='Games' && name==='Tools') || (tab==='Overlay' && name==='FPS') || (tab==='Diagnostics' && name==='Settings')}} key={name} style={[styles.navItem,(tab===name || (tab==='Games' && name==='Tools') || (tab==='Overlay' && name==='FPS') || (tab==='Diagnostics' && name==='Settings')) && styles.navActive]} onPress={() => setTab(name)}>
          <Text style={[styles.navIcon,(tab===name || (tab==='Games' && name==='Tools') || (tab==='Overlay' && name==='FPS') || (tab==='Diagnostics' && name==='Settings')) && styles.accent]}>{['⌂','▦','◷','⚙'][index]}</Text>
          <Text style={[styles.navText,tab===name && styles.accent]}>{name}</Text>
        </Pressable>
      ))}</View>
    </SafeAreaView>
  );
}

const styles = StyleSheet.create({
  root: {flex: 1, backgroundColor: '#0c1119'},
  content: {padding: 20, gap: 14, paddingBottom: 28},
  title: {fontSize: 34, fontWeight: '700', color: '#fff'},
  secondary: {color: '#a5b0c0'},
  button: {padding: 15, backgroundColor: '#223142', borderRadius: 14},
  label: {color: '#fff', fontWeight: '600'},
  input: {padding: 12, color: '#fff', borderColor: '#526279', borderWidth: 1, borderRadius: 8},
  fps: {fontSize: 42, fontWeight: '700', color: '#a9e8ce'},
  metrics: {flexDirection: 'row', flexWrap: 'wrap', gap: 12},
  metric: {width: '46%', backgroundColor: '#1d2938', padding: 12, borderRadius: 12},
  selected: {borderColor: '#a9e8ce', borderWidth: 1},
  graph: {height: 80, flexDirection: 'row', alignItems: 'flex-end', gap: 1, backgroundColor: '#253449'},
  brand: {flexDirection:'row', justifyContent:'space-between',alignItems:'center',marginBottom:6},
  eyebrow: {fontSize:10,color:'#91a4b9',letterSpacing:1.7,fontWeight:'700'},
  section: {fontSize:20,color:'#edf5ff',fontWeight:'700'},
  accent: {color:'#a9e8ce',fontWeight:'700'},
  warning: {color:'#fca5a5'},
  statusPill: {backgroundColor:'#1b302e',borderRadius:16,paddingHorizontal:12,paddingVertical:8},
  hero: {backgroundColor:'#151e29',borderWidth:1,borderColor:'#2a3a4a',borderRadius:22,padding:18,gap:12},
  preview: {backgroundColor:'#151e29',borderRadius:18,padding:18,gap:8,alignItems:'center'},
  previewLine: {height:3,width:120,backgroundColor:'#a9e8ce'},
  gameRow: {flexDirection:'row',alignItems:'center',gap:12,backgroundColor:'#151e29',borderRadius:14,padding:12},
  gameText: {flex:1,gap:3},
  settingsRow:{flexDirection:'row',alignItems:'center',gap:10,paddingVertical:5},
  smallButton:{backgroundColor:'#223142',paddingHorizontal:12,paddingVertical:10,borderRadius:10},
  nav: {flexDirection:'row',backgroundColor:'#141d28',borderTopColor:'#263344',borderTopWidth:1,padding:6,gap:3},
  navItem: {flex:1,alignItems:'center',paddingVertical:9,borderRadius:12,gap:3},
  navActive: {backgroundColor:'#233548'},
  navIcon: {fontSize:20,color:'#99aabb'},
  navText: {fontSize:10,color:'#99aabb',fontWeight:'600'},
  output: {color: '#a9e8ce', fontFamily: 'monospace', fontSize: 12},
});
