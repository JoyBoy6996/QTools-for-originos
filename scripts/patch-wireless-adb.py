"""Fail closed if the pinned libadb sources differ from the audited patch anchors."""
from pathlib import Path
import sys
root = Path(sys.argv[1])
def patch(name, edits):
    p = root / name
    text = p.read_text()
    for old, new in edits:
        assert text.count(old) == 1, f"{name}: unexpected patch anchor {old[:80]!r}"
        text = text.replace(old, new, 1)
    p.write_text(text)

patch("AdbConnection.java", [
    ("this.mSocket = new Socket(host, port);",
     "this.mSocket = new Socket(java.net.Proxy.NO_PROXY);\n            this.mSocket.connect(new java.net.InetSocketAddress(host, port), 5000);\n            this.mSocket.setSoTimeout(30000);"),
    ("waitForConnection(Long.MAX_VALUE, TimeUnit.MILLISECONDS);\n\n        // Add this stream",
     "if (!waitForConnection(10, TimeUnit.SECONDS)) throw new java.net.SocketTimeoutException(\"ADB connect deadline\");\n\n        // Add this stream"),
    ("synchronized (stream) {\n            stream.wait();\n        }",
     "synchronized (stream) {\n            long end = android.os.SystemClock.elapsedRealtime() + 10000;\n            while (!stream.openFinished()) {\n                long remaining = end - android.os.SystemClock.elapsedRealtime();\n                if (remaining <= 0) { mOpenedStreams.remove(localId); throw new java.net.SocketTimeoutException(\"ADB open deadline\"); }\n                stream.wait(remaining);\n            }\n        }"),
    ("mConnectionThread.join();", "mConnectionThread.join(2000);"),
    ("waitForConnection(Long.MAX_VALUE, TimeUnit.MILLISECONDS);\n\n        return mMaxData;",
     "if (!waitForConnection(10, TimeUnit.SECONDS)) throw new java.net.SocketTimeoutException(\"ADB connect deadline\");\n\n        return mMaxData;"),
    ("if (stream.isClosed()) {\n            mOpenedStreams.remove(localId);",
     "if (!stream.openAcknowledged() || stream.isClosed()) {\n            mOpenedStreams.remove(localId);"),
    ("public boolean isConnectionEstablished() {", "public boolean usesTls() { return mTlsInputStream != null; }\n\n    public boolean isConnectionEstablished() {"),
    ("tlsSocket.startHandshake();", "tlsSocket.setSoTimeout(30000);\n                                tlsSocket.startHandshake();"),
])
patch("AdbStream.java", [
    ("void readyForWrite() {", "boolean openAcknowledged() { return mWriteReady.get(); }\n\n    boolean openFinished() { return openAcknowledged() || mPendingClose || mIsClosed; }\n\n    void readyForWrite() {"),
    ("if (closedByPeer && !mReadQueue.isEmpty()) {", "if (closedByPeer) {"),
    ("while ((data = mReadQueue.poll()) == null && !mIsClosed) {",
     "long deadline = android.os.SystemClock.elapsedRealtime() + 20000;\n            while ((data = mReadQueue.poll()) == null && !mIsClosed && !mPendingClose) {"),
    ("mReadQueue.wait();", "long remaining = deadline - android.os.SystemClock.elapsedRealtime();\n                    if (remaining <= 0) throw new java.net.SocketTimeoutException(\"ADB read deadline\");\n                    mReadQueue.wait(remaining);"),
    ("while (!mIsClosed && !mWriteReady.compareAndSet(true, false)) {",
     "long deadline = android.os.SystemClock.elapsedRealtime() + 10000;\n            while (!mIsClosed && !mWriteReady.compareAndSet(true, false)) {"),
    ("                    wait();", "                    long remaining = deadline - android.os.SystemClock.elapsedRealtime();\n                    if (remaining <= 0) throw new java.net.SocketTimeoutException(\"ADB write deadline\");\n                    wait(remaining);"),
    ("if (mIsClosed) {\n                throw new IOException(\"Stream closed.\");\n            }\n\n            if (mPendingClose", "if (mIsClosed) return -1;\n\n            if (mPendingClose"),
])
patch("PairingConnectionCtx.java", [
    ("private DataInputStream mInputStream;", "private volatile Socket activeSocket;\n    private volatile boolean aborted;\n    public void abort() {\n        aborted = true;\n        Socket s = activeSocket;\n        if (s != null) try { s.close(); } catch (IOException ignored) {}\n    }\n\n    private DataInputStream mInputStream;"),
    ("socket = new Socket(mHost, mPort);", "socket = new Socket(java.net.Proxy.NO_PROXY);\n            activeSocket = socket;\n            if (aborted) { socket.close(); throw new IOException(\"Pairing cancelled\"); }\n            socket.connect(new java.net.InetSocketAddress(mHost, mPort), 5000);\n            socket.setSoTimeout(12000);"),
    ("sslSocket.startHandshake();", "sslSocket.setSoTimeout(12000);\n        sslSocket.startHandshake();"),
    ("Log.d(TAG, theirPeerInfo.toString());", "// Never log paired peer identity."),
    ("Arrays.fill(mPswd, (byte) 0);", "Arrays.fill(mPswd, (byte) 0);\n        abort();"),
    ("mInputStream.close();", "if (mInputStream != null) mInputStream.close();"),
    ("mOutputStream.close();", "if (mOutputStream != null) mOutputStream.close();"),
    ("if (mState != State.Ready) {\n            mPairingAuthCtx.destroy();", "if (mPairingAuthCtx != null) {\n            mPairingAuthCtx.destroy();"),
])
patch("SslUtils.java", [
    ("private static SSLContext sslContext;", "// Each credential gets a fresh TLS context."),
    ("if (sslContext != null) {\n            return sslContext;\n        }", "SSLContext sslContext;"),
])

patch("AdbInputStream.java", [
    ("return bytes[0];", "return bytes[0] & 0xff;"),
    ("if (mAdbStream.isClosed()) return -1;\n        return mAdbStream.read", "return mAdbStream.read"),
])
patch("android/AdbMdns.java", [
    ("private boolean mRegistered;\n    private boolean mRunning;", "private volatile boolean mRegistered;\n    private volatile boolean mRunning;"),
    ("mRegistered = true;\n    }", "mRegistered = true;\n        if (!mRunning) try { mNsdManager.stopServiceDiscovery(mDiscoveryListener); } catch (Exception ignored) {}\n    }"),
    ("mNsdManager.resolveService(serviceInfo, new ResolveListener(this));", "if (mRunning) try { mNsdManager.resolveService(serviceInfo, new ResolveListener(this)); } catch (Exception ignored) {}"),
    ("mNsdManager.stopServiceDiscovery(mDiscoveryListener);\n        }", "try { mNsdManager.stopServiceDiscovery(mDiscoveryListener); } catch (Exception ignored) {}\n        }"),
])
