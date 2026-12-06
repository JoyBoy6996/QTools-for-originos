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

type Diagnostics = {
  status(): Promise<string>;
  overlaySettings(): Promise<string>;
  saveOverlaySettings(raw: string): Promise<string>;
  requestOverlayPermission(): Promise<string>;
  authorize(): Promise<string>;
  layers(): Promise<string>;
  captureFrameTimes(packageName: string): Promise<string>;
  startMonitoring(packageName: string): Promise<string>;
  listLaunchableApps(): Promise<string>;
  startAutoMonitoring(extraPackages: string[]): Promise<string>;
  startOverlayMonitoring(extraPackages: string[]): Promise<string>;
  monitorSnapshot(): Promise<string>;
  stopMonitoring(): Promise<string>;
};

type OverlayConfig = {
  enabled: boolean; locked: boolean; detailed: boolean; graph: boolean;
  size: number; opacity: number; color: string; permitted: boolean;
};
const defaultOverlay: OverlayConfig = {enabled:false, locked:true, detailed:false,
  graph:false, size:100, opacity:75, color:'mint', permitted:false};
type Launchable = {packageName: string; label: string; game: boolean};
type Snapshot = {
  automatic?: boolean;
  foregroundPackage?: string | null;
  gameSwitches?: number;
  lastRenderingLayer?: string | null;
  overlayError?: string | null;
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
const format = (v?: number | null) => v == null ? '—' : v.toFixed(2);

const native = NativeModules.QStats as Diagnostics | undefined;
const actions = [
  ['Check Shizuku', 'status'],
  ['Grant permission', 'authorize'],
  ['List rendering layers', 'layers'],
] as const;

export default function App() {
  return <SafeAreaProvider style={styles.root}><StatusBar barStyle="light-content" /><MonitorScreen /></SafeAreaProvider>;
}

function MonitorScreen() {
  const [output, setOutput] = useState('Ready');
  const [gamePackage, setGamePackage] = useState('com.noodlecake.altosadventure');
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
      const next = JSON.parse(await native.saveOverlaySettings(JSON.stringify({...overlay, ...patch}))) as OverlayConfig;
      setOverlay(next);
    } catch (error) { setOverlayError(String(error)); }
    finally { overlayChanging.current = false; setOverlayBusy(false); }
  }
  async function overlayPermission() {
    if (!native) return;
    try { await native.requestOverlayPermission(); }
    catch (error) { setOverlayError(String(error)); }
  }
  const [automatic, setAutomatic] = useState(true);
  const [apps, setApps] = useState<Launchable[]>([]);
  const [extraGames, setExtraGames] = useState<string[]>([]);
  const [search, setSearch] = useState('');
  const [appsLoading, setAppsLoading] = useState(true);
  const [appsError, setAppsError] = useState('');
  const included = apps.filter(app => app.game || extraGames.includes(app.packageName));
  const unclassified = apps.filter(app => !app.game &&
    (app.label + ' ' + app.packageName).toLowerCase().includes(search.trim().toLowerCase()));

  async function loadApps() {
    if (!native) { setAppsError('Native bridge unavailable'); setAppsLoading(false); return; }
    setAppsLoading(true);
    setAppsError('');
    try {
      const next = JSON.parse(await native.listLaunchableApps()) as Launchable[];
      setApps(next);
      setExtraGames(old => old.filter(pkg => next.some(app => app.packageName === pkg && !app.game)));
    } catch (error) {
      setAppsError(error instanceof Error ? error.message : String(error));
    } finally { setAppsLoading(false); }
  }
  useEffect(() => { void loadApps(); }, []);
  const [snapshot, setSnapshot] = useState<Snapshot>({state: 'stopped'});
  const operation = useRef(0);
  const inAction = useRef(false);
  const running = active(snapshot.state);
  const monitoringRequested = useRef(false);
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
    if (inAction.current || overlayChanging.current || !native) return;
    if (enableOverlay && !overlay.permitted) {
      setOverlayError('Grant overlay permission first, then tap Enable overlay.');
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
        ? (enableOverlay ? await native.startOverlayMonitoring(extraGames) : automatic ? await native.startAutoMonitoring(extraGames) : await native.startMonitoring(gamePackage.trim()))
        : await native.stopMonitoring();
      const next = JSON.parse(raw) as Snapshot;
      setSnapshot(next);
      monitoringRequested.current = active(next.state);
      if (enableOverlay) {
        setAutomatic(Boolean(next.automatic));
        await refreshOverlay();
      }
      setOutput(start && !active(next.state)
        ? (next.error ?? 'Monitoring ended before startup completed.')
        : start
        ? (enableOverlay ? 'Overlay armed. Open an included game to see FPS.' : automatic ? 'Automatic monitoring armed. Open an included game.' : 'Monitoring started. Switch to the game.')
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

  async function run(action: (diagnostics: Diagnostics) => Promise<string>, message = 'Working…') {
    if (inAction.current) return;
    inAction.current = true;
    operation.current++;
    setBusy(true);
    setOutput(message);
    try {
      if (!native) {
        throw new Error('Native bridge unavailable');
      }
      setOutput(await action(native));
    } catch (error) {
      setOutput(error instanceof Error ? error.message : String(error));
    } finally {
      inAction.current = false;
      setBusy(false);
    }
  }

  return (
    <SafeAreaView style={styles.root}>
      <ScrollView contentContainerStyle={styles.content} keyboardShouldPersistTaps="handled">
        <Text style={styles.title}>QStats</Text>
        <Text style={styles.secondary}>OriginOS · Phase 4 floating FPS overlay</Text>
        {actions.map(([label, action]) => (
          <Pressable key={action} disabled={busy || running} style={styles.button}
            onPress={() => run(diagnostics => diagnostics[action]())}>
            <Text style={styles.label}>{label}</Text>
          </Pressable>
        ))}
        <Text style={styles.label}>Floating FPS overlay</Text>
        <Text style={styles.secondary}>{overlay.permitted ? 'Display over other apps: granted' : 'Display over other apps: permission needed'}</Text>
        {!overlay.permitted ? <Pressable disabled={busy || overlayBusy} onPress={() => void overlayPermission()} style={styles.button}>
          <Text style={styles.label}>Grant overlay permission</Text>
        </Pressable> : null}
        <Pressable disabled={overlayBusy || busy || (!running && appsLoading)} onPress={() => {
          if (!running) void control(true, true);
          else if (overlay.enabled) void changeOverlay({enabled: false});
          else if (!overlay.permitted) void overlayPermission();
          else void changeOverlay({enabled: true});
        }} style={styles.button}>
          <Text style={styles.label}>{!running ? 'Enable overlay & start monitoring' : overlay.enabled ? 'Hide overlay' : 'Enable overlay'}</Text>
        </Pressable>
        <Text style={styles.secondary}>Enable overlay starts automatic monitoring if stopped. The widget shows — until game data is available. Hide overlay only hides the widget; Stop monitoring ends the session.</Text>
        <View style={styles.metrics}>
          {([
            ['Mode', overlay.detailed ? 'Detailed' : 'Compact', {detailed: !overlay.detailed}],
            ['Touch', overlay.locked ? 'Touch-through' : 'Drag to move', {locked: !overlay.locked}],
            ['Graph', overlay.graph ? 'On' : 'Off', {graph: !overlay.graph}],
          ] as [string, string, Partial<OverlayConfig>][]).map(([label, value, patch]) =>
            <Pressable key={label} disabled={overlayBusy || busy} style={styles.metric} onPress={() => void changeOverlay(patch)}>
              <Text style={styles.secondary}>{label}</Text><Text style={styles.label}>{value}</Text>
            </Pressable>
          )}
        </View>
        <Text style={styles.secondary}>Unlock to drag the widget in-game. Lock touches again from the notification. Touch-through opacity is capped by Android.</Text>
        <Text style={styles.label}>Overlay size · {overlay.size}%</Text>
        <View style={styles.metrics}>{[75,100,125,150].map(size =>
          <Pressable key={size} disabled={overlayBusy || busy} style={[styles.metric, overlay.size === size && styles.selected]} onPress={() => void changeOverlay({size})}>
            <Text style={styles.label}>{size}%</Text>
          </Pressable>
        )}</View>
        <Text style={styles.label}>Window opacity · {overlay.opacity}%</Text>
        <View style={styles.metrics}>{[35,55,75,100].map(opacity =>
          <Pressable key={opacity} disabled={overlayBusy || busy} style={[styles.metric, overlay.opacity === opacity && styles.selected]} onPress={() => void changeOverlay({opacity})}>
            <Text style={styles.label}>{opacity}%</Text>
          </Pressable>
        )}</View>
        <Text style={styles.label}>Accent colour</Text>
        <View style={styles.metrics}>{['mint','white','amber','cyan'].map(color =>
          <Pressable key={color} disabled={overlayBusy || busy} style={[styles.metric, overlay.color === color && styles.selected]} onPress={() => void changeOverlay({color})}>
            <Text style={styles.label}>{color}</Text>
          </Pressable>
        )}</View>
        {overlayError ? <Text style={styles.secondary}>{overlayError}</Text> : null}
        <Text style={styles.label}>Monitoring mode</Text>
        <View style={styles.metrics}>
          {([true, false] as const).map(mode => (
            <Pressable key={String(mode)} disabled={busy || running}
              accessibilityRole="button" accessibilityState={{selected: automatic === mode, disabled: busy || running}}
              style={[styles.metric, automatic === mode && styles.selected]} onPress={() => setAutomatic(mode)}>
              <Text style={styles.label}>{mode ? 'Automatic' : 'Manual'}</Text>
            </Pressable>
          ))}
        </View>
        {automatic ? <>
          <Text style={styles.secondary}>Recognized games: {included.length}. Monitoring pauses outside these apps. Switching games starts new game statistics.</Text>
          {appsError ? <Text style={styles.secondary}>{appsError}</Text> : null}
          {!running ? <>
            <Pressable disabled={busy || appsLoading} onPress={() => void loadApps()} style={styles.button}>
              <Text style={styles.label}>{appsLoading ? 'Finding apps…' : 'Refresh installed games'}</Text>
            </Pressable>
            {included.length ? <Text style={styles.secondary}>{included.map(app => app.label).join(', ')}</Text> : null}
            <Text style={styles.label}>Add an unclassified game (optional)</Text>
            <TextInput accessibilityLabel="Find an installed app" autoCorrect={false} editable={!busy && !appsLoading}
              placeholder="Search installed apps" placeholderTextColor="#a5b0c0" value={search}
              onChangeText={setSearch} style={styles.input} />
            {search.trim() ? unclassified.slice(0, 12).map(app => {
              const selected = extraGames.includes(app.packageName);
              return <Pressable key={app.packageName} disabled={busy || appsLoading}
                accessibilityRole="button" accessibilityState={{selected, disabled: busy || appsLoading}}
                style={[styles.button, selected && styles.selected]}
                onPress={() => setExtraGames(old => selected ? old.filter(pkg => pkg !== app.packageName) : [...old, app.packageName])}>
                <Text style={styles.label}>{selected ? 'Remove' : 'Add'} · {app.label}</Text>
                <Text style={styles.secondary}>{app.packageName}</Text>
              </Pressable>;
            }) : null}
            {search.trim() && unclassified.length === 0 ? <Text style={styles.secondary}>No matching unclassified apps.</Text> : null}
            {extraGames.length > 0 ? <Text style={styles.secondary}>Added: {apps.filter(app => extraGames.includes(app.packageName)).map(app => app.label).join(', ')}</Text> : null}
          </> : null}
        </> : <>
          <Text style={styles.label}>Game package name</Text>
          <TextInput accessibilityLabel="Game package name" autoCapitalize="none" autoCorrect={false}
            editable={!busy && !running} onChangeText={setGamePackage} style={styles.input} value={gamePackage} />
        </>}
        <Pressable disabled={busy || overlayBusy || (!running && (automatic ? appsLoading || included.length === 0 : !gamePackage.trim()))}
          onPress={() => control(!running)} style={styles.button}>
          <Text style={styles.label}>{running ? 'Stop monitoring' : 'Start monitoring'}</Text>
        </Pressable>
        <Text style={styles.secondary}>{automatic ? 'Start monitoring, then open any included game. When enabled, the overlay stays ready with empty values outside games. Return here or use the notification to stop.' : 'Start monitoring and switch to the game within 8 seconds. Return here to stop and inspect the session.'}</Text>
        <Text style={styles.label}>State: {snapshot.state}</Text>
        {snapshot.automatic ? <>
          <Text style={styles.secondary}>Foreground: {snapshot.foregroundPackage ?? 'Unknown or unavailable'}</Text>
          <Text style={styles.secondary}>Game switches: {snapshot.gameSwitches ?? 0}</Text>
          {snapshot.state === 'waiting_game' || snapshot.state === 'paused' ? <Text style={styles.secondary}>Waiting for an included foreground game. Last collected statistics are retained.</Text> : null}
        </> : null}
        {snapshot.packageName ? <Text style={styles.secondary}>Target: {snapshot.packageName}</Text> : null}
        {snapshot.state === 'idle' ? <Text style={styles.secondary}>No new presented frames. The game may be paused or in the background.</Text> : null}
        {snapshot.error ? <Text style={styles.secondary}>{snapshot.error}</Text> : null}
        {snapshot.overlayError ? <Text selectable style={styles.secondary}>Overlay diagnostic: {snapshot.overlayError}</Text> : null}
        {snapshot.state === 'disconnected' ? <Text style={styles.secondary}>Last available statistics (incomplete session). Restart Shizuku and start a new session when ready.</Text> : null}
        <Text style={styles.fps}>{format(snapshot.fps)} FPS</Text>
        <View style={styles.metrics}>
          {([['Average', snapshot.average], ['Min sample', snapshot.minimum],
             ['Max sample', snapshot.maximum], ['1% low (recent)', snapshot.low]] as const).map(([name, value]) => (
            <View key={name} style={styles.metric}>
              <Text style={styles.secondary}>{name}</Text>
              <Text style={styles.label}>{format(value)}</Text>
            </View>
          ))}
        </View>
        <Text style={styles.secondary}>Counted frame intervals: {snapshot.frames ?? 0} · Discontinuities: {snapshot.gaps ?? 0}</Text>
        <Text style={styles.secondary}>Buffer overlap losses: {snapshot.overlapLosses ?? 0} · Layer/reset gaps: {snapshot.layerChanges ?? 0}</Text>
        <Text style={styles.secondary}>Largest frame buffer: {snapshot.bufferFrames ?? 0} · Slowest latency read: {snapshot.maxReadMs ?? 0} ms</Text>
        <Text style={styles.secondary}>Monitoring elapsed {snapshot.automatic ? '(all games and pauses)' : '(including 8 s startup)'}: {((snapshot.elapsedMs ?? 0) / 1000).toFixed(2)} s · Observed interval time: {((snapshot.observedMs ?? 0) / 1000).toFixed(2)} s</Text>
        {(snapshot.observedMs ?? 0) > (snapshot.elapsedMs ?? 0) + 1000 ? <Text style={styles.secondary}>Timing mismatch: observed intervals exceed elapsed session time. Statistics may be unreliable.</Text> : null}
        {(snapshot.gaps ?? 0) > 0 ? <Text style={styles.secondary}>Incomplete intervals: statistics exclude unobserved gaps.</Text> : null}
        {snapshot.layer ? <Text selectable style={styles.secondary}>Rendering layer: {snapshot.layer}</Text> :
          snapshot.lastRenderingLayer ? <Text selectable style={styles.secondary}>Last measured layer: {snapshot.lastRenderingLayer}</Text> : null}
        <Text style={styles.label}>Frame times · last 120 intervals (ms)</Text>
        <View style={styles.graph}>
          {(snapshot.frameTimes ?? []).map((ms, i) => (
            <View key={i} style={{flex: 1, height: Math.min(80, Math.max(1, ms)), backgroundColor: '#a9e8ce'}} />
          ))}
        </View>
        <Text style={styles.secondary}>Bar height capped at 80 ms. Average uses observed complete intervals; 1% low uses up to 6,000 recent intervals and needs 100.</Text>
        {!automatic ? <>
          <Text style={styles.secondary}>Open the game first. After starting capture, switch back within 8 seconds, play for at least 12 seconds, then return.</Text>
          <Pressable disabled={busy || running || !gamePackage.trim()}
            onPress={() => run(diagnostics => diagnostics.captureFrameTimes(gamePackage.trim()), 'Capture scheduled. Switch to the game now.')}
            style={styles.button}>
            <Text style={styles.label}>Capture frame timestamps</Text>
          </Pressable>
        </> : null}
        <Text selectable style={styles.output}>{output}</Text>
      </ScrollView>
    </SafeAreaView>
  );
}

const styles = StyleSheet.create({
  root: {flex: 1, backgroundColor: '#101318'},
  content: {padding: 24, gap: 16},
  title: {fontSize: 36, fontWeight: '700', color: '#fff'},
  secondary: {color: '#a5b0c0'},
  button: {padding: 16, backgroundColor: '#253449', borderRadius: 12},
  label: {color: '#fff', fontWeight: '600'},
  input: {padding: 12, color: '#fff', borderColor: '#526279', borderWidth: 1, borderRadius: 8},
  fps: {fontSize: 42, fontWeight: '700', color: '#a9e8ce'},
  metrics: {flexDirection: 'row', flexWrap: 'wrap', gap: 12},
  metric: {width: '45%', backgroundColor: '#253449', padding: 12, borderRadius: 10},
  selected: {borderColor: '#a9e8ce', borderWidth: 1},
  graph: {height: 80, flexDirection: 'row', alignItems: 'flex-end', gap: 1, backgroundColor: '#253449'},
  output: {color: '#a9e8ce', fontFamily: 'monospace', fontSize: 12},
});
