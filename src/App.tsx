import React, {useState} from 'react';
import {
  NativeModules,
  Pressable,
  SafeAreaView,
  ScrollView,
  StyleSheet,
  Text,
  TextInput,
} from 'react-native';

type Diagnostics = {
  status(): Promise<string>;
  authorize(): Promise<string>;
  layers(): Promise<string>;
  captureFrameTimes(packageName: string): Promise<string>;
};

const native = NativeModules.QStats as Diagnostics | undefined;
const actions = [
  ['Check Shizuku', 'status'],
  ['Grant permission', 'authorize'],
  ['List rendering layers', 'layers'],
] as const;

export default function App() {
  const [output, setOutput] = useState('Ready');
  const [gamePackage, setGamePackage] = useState('com.noodlecake.altosadventure');
  const [busy, setBusy] = useState(false);

  async function run(action: (diagnostics: Diagnostics) => Promise<string>, message = 'Working…') {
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
      setBusy(false);
    }
  }

  return (
    <SafeAreaView style={styles.root}>
      <ScrollView contentContainerStyle={styles.content} keyboardShouldPersistTaps="handled">
        <Text style={styles.title}>QStats</Text>
        <Text style={styles.secondary}>OriginOS · Phase 1 diagnostics</Text>
        {actions.map(([label, action]) => (
          <Pressable key={action} disabled={busy} style={styles.button}
            onPress={() => run(diagnostics => diagnostics[action]())}>
            <Text style={styles.label}>{label}</Text>
          </Pressable>
        ))}
        <Text style={styles.label}>Game package name</Text>
        <TextInput
          accessibilityLabel="Game package name"
          autoCapitalize="none"
          autoCorrect={false}
          editable={!busy}
          onChangeText={setGamePackage}
          style={styles.input}
          value={gamePackage}
        />
        <Text style={styles.secondary}>
          Open the game first. After starting capture, switch back to the game within 8 seconds,
          play for at least 12 seconds, then return to QStats.
        </Text>
        <Pressable
          disabled={busy || !gamePackage.trim()}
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
  output: {color: '#a9e8ce', fontFamily: 'monospace', fontSize: 12},
});
