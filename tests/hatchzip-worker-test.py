import hashlib, json, os, pathlib, subprocess, sys, tempfile, zipfile

worker = pathlib.Path(sys.argv[1]).resolve()
with tempfile.TemporaryDirectory() as tmp:
    base = pathlib.Path(tmp)
    root = base / "shared"
    root.mkdir()
    state = base / "state"
    state.mkdir()
    archive = root / "sample.zip"
    with zipfile.ZipFile(archive, "w", zipfile.ZIP_DEFLATED) as z:
        z.writestr("folder/hello.txt", "hello hatchzip")
        z.writestr("other.txt", "other")
    before = hashlib.sha256(archive.read_bytes()).hexdigest()
    env = {**os.environ, "QTOOLS_HATCH_TEST_ROOT": str(root)}
    def call(operation, pause=False, **kwargs):
        request = {"id": "12345678-1234-1234-1234-123456789abc", "archive": str(archive),
                   "output": str(root / "output"), "operation": operation, **kwargs}
        options = {**env, **({"QTOOLS_HATCH_TEST_PAUSE": "1"} if pause else {})}
        p = subprocess.Popen([str(worker), str(state)], stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True, env=options)
        try:
            p.stdin.write(json.dumps(request) + "\n")
            p.stdin.flush()
            lines = []
            for line in p.stdout:
                lines.append(json.loads(line))
                if lines[-1]["type"] in ("result", "error"):
                    break
            p.stdin.close()
            code = p.wait(timeout=120)
            assert lines, p.stderr.read()
            return code, lines[-1]
        finally:
            if p.poll() is None:
                p.kill()
                p.wait()
    code, result = call("inspect")
    assert code == 0 and result["data"]["entries"] >= 2, result
    code, result = call("test")
    assert code == 0, result
    code, result = call("plan")
    assert code == 0 and not result["data"]["smartEnabled"], result
    code, result = call("extract", smart=True)
    assert code != 0 and not (root / "output").exists(), result
    code, result = call("extract", pause=True)
    assert code == 0 and result["data"]["paused"], result
    assert hashlib.sha256(archive.read_bytes()).hexdigest() == before
    code, result = call("resume", recoveryId="12345678-1234-1234-1234-123456789abc")
    assert code == 0, result
    assert (root / "output/folder/hello.txt").read_text() == "hello hatchzip"
    assert hashlib.sha256(archive.read_bytes()).hexdigest() == before
    code, result = call("extract")
    assert code != 0 and hashlib.sha256(archive.read_bytes()).hexdigest() == before, result
    code, result = call("inspect", archive=str(base / "not-allowed.zip"))
    assert code != 0, result
    bad = root / "bad.zip"
    with zipfile.ZipFile(bad,"w") as z:
        z.writestr("../escape", "unsafe")
    code, result = call("extract", archive=str(bad), output=str(root / "bad-out"))
    assert code != 0 and not (root / "escape").exists(), result
    print("PASS: real Rust inspect/test/plan/extract, pause/resume, source preservation, destination conflict, traversal and destructive gate")
