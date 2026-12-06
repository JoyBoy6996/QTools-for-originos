import React, {useEffect, useRef, useState} from 'react';
import {
  AppState,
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
  authorize(): Promise<string>;
  layers(): Promise<string>;
  captureFrameTimes(packageName: string): Promise<string>;
  startMonitoring(packageName: string): Promise<string>;
  monitorSnapshot(): Promise<string>;
  stopMonitoring(): Promise<string>;
};

type Snapshot = {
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
            if (monitoringRequested.current && next.packageName) setGamePackage(next.packageName);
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

  async function control(start: boolean) {
    if (inAction.current || !native) return;
    inAction.current = true;
    operation.current++;
    setBusy(true);
    try {
      const raw = start ? await native.startMonitoring(gamePackage.trim()) : await native.stopMonitoring();
      setSnapshot(JSON.parse(raw) as Snapshot);
      monitoringRequested.current = start;
      setOutput(start ? 'Monitoring started. Switch to the game.' : 'Monitoring stopped.');
    } catch (error) {
      setOutput(error instanceof Error ? error.message : String(error));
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
        <Text style={styles.secondary}>OriginOS · Phase 2 live monitor</Text>
        {actions.map(([label, action]) => (
          <Pressable key={action} disabled={busy || running} style={styles.button}
            onPress={() => run(diagnostics => diagnostics[action]())}>
            <Text style={styles.label}>{label}</Text>
          </Pressable>
        ))}
        <Text style={styles.label}>Game package name</Text>
        <TextInput
          accessibilityLabel="Game package name"
          autoCapitalize="none"
          autoCorrect={false}
          editable={!busy && !running}
          onChangeText={setGamePackage}
          style={styles.input}
          value={gamePackage}
        />
        <Pressable disabled={busy || (!running && !gamePackage.trim())}
          onPress={() => control(!running)} style={styles.button}>
          <Text style={styles.label}>{running ? 'Stop monitoring' : 'Start live monitoring'}</Text>
        </Pressable>
        <Text style={styles.secondary}>Start monitoring and switch to the game within 8 seconds. Return to QStats to stop and inspect the session. No floating overlay yet.</Text>
        <Text style={styles.label}>State: {snapshot.state}</Text>
        {snapshot.packageName ? <Text style={styles.secondary}>Target: {snapshot.packageName}</Text> : null}
        {snapshot.state === 'idle' ? <Text style={styles.secondary}>No new presented frames. The game may be paused or in the background.</Text> : null}
        {snapshot.error ? <Text style={styles.secondary}>{snapshot.error}</Text> : null}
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
        <Text style={styles.secondary}>Session elapsed (including 8 s startup): {((snapshot.elapsedMs ?? 0) / 1000).toFixed(2)} s · Observed interval time: {((snapshot.observedMs ?? 0) / 1000).toFixed(2)} s</Text>
        {(snapshot.observedMs ?? 0) > (snapshot.elapsedMs ?? 0) + 1000 ? <Text style={styles.secondary}>Timing mismatch: observed intervals exceed elapsed session time. Statistics may be unreliable.</Text> : null}
        {(snapshot.gaps ?? 0) > 0 ? <Text style={styles.secondary}>Incomplete intervals: statistics exclude unobserved gaps.</Text> : null}
        {snapshot.layer ? <Text selectable style={styles.secondary}>{snapshot.layer}</Text> : null}
        <Text style={styles.label}>Frame times · last 120 intervals (ms)</Text>
        <View style={styles.graph}>
          {(snapshot.frameTimes ?? []).map((ms, i) => (
            <View key={i} style={{flex: 1, height: Math.min(80, Math.max(1, ms)), backgroundColor: '#a9e8ce'}} />
          ))}
        </View>
        <Text style={styles.secondary}>Bar height capped at 80 ms. Average uses observed complete intervals; 1% low uses up to 6,000 recent intervals and needs 100.</Text>
        <Text style={styles.secondary}>
          Open the game first. After starting capture, switch back to the game within 8 seconds,
          play for at least 12 seconds, then return to QStats.
        </Text>
        <Pressable
          disabled={busy || running || !gamePackage.trim()}
          onPress={() => run(
            diagnostics => diagnostics.captureFrameTimes(gamePackage.trim()),
            'Capture scheduled. Switch to the game now.',
          )}
          style={styles.button}>
          <Text style={styles.label}>Capture frame timestamps</Text>
        </Pressable>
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
  graph: {height: 80, flexDirection: 'row', alignItems: 'flex-end', gap: 1, backgroundColor: '#253449'},
  output: {color: '#a9e8ce', fontFamily: 'monospace', fontSize: 12},
});
