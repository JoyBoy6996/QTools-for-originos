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
    def call(operation, pause=False, crash=None, **kwargs):
        request = {"id": "12345678-1234-1234-1234-123456789abc", "archive": str(archive),
                   "output": str(root / "output"), "operation": operation, **kwargs}
        options = {**env, **({"QTOOLS_HATCH_TEST_PAUSE": "1"} if pause else {})}
        if crash:
            options["HATCHZIP_CRASH_AT"] = crash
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
            if crash:
                assert code != 0, lines
                return code, lines[-1] if lines else {}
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
    assert code == 0 and result["data"]["smartEnabled"], result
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
    # Actual OS lock conflict, followed by automatic release without unlinking.
    import fcntl
    with open(state / "engine.lock", "r+b") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        code, result = call("inspect")
        assert code != 0 and "Another archive worker is active" in result["message"], result
    code, result = call("inspect")
    assert code == 0, result
    smart_archive = root / "smart.zip"
    smart_out = root / "smart-out"
    with zipfile.ZipFile(smart_archive, "w", zipfile.ZIP_DEFLATED) as z:
        z.writestr("first.txt", "first" * 4096)
        z.writestr("second.txt", "second" * 4096)
    original = hashlib.sha256(smart_archive.read_bytes()).hexdigest()
    code, result = call("plan", archive=str(smart_archive), output=str(smart_out), selected=["first.txt"])
    assert code == 0 and not result["data"]["smartEnabled"], result
    code, result = call("extract", pause=True, archive=str(smart_archive), output=str(smart_out), smart=True, consent=True)
    assert code == 0 and result["data"]["paused"], result
    assert smart_archive.exists(), "Source lost before resume"
    code, result = call("resume", archive=str(smart_archive), output=str(smart_out), recoveryId="12345678-1234-1234-1234-123456789abc")
    assert code == 0, result
    assert not smart_archive.exists(), "Smart Extract failed to consume archive"
    assert (smart_out / "first.txt").read_text() == "first" * 4096
    assert (smart_out / "second.txt").read_text() == "second" * 4096
    for n, point in enumerate(("after-extract", "after-journal")):
        source = root / ("crash-" + str(n) + ".zip")
        dest = root / ("crash-out-" + str(n))
        recovery_id = "12345678-1234-1234-1234-123456789ab" + str(n)
        expected = {"a.txt": b"A" * 16384, "b.txt": b"B" * 16384}
        with zipfile.ZipFile(source, "w", zipfile.ZIP_DEFLATED) as z:
            for name, value in expected.items():
                z.writestr(name, value)
        code, _ = call("extract", crash=point, archive=str(source), output=str(dest), id=recovery_id, smart=True, consent=True)
        assert code != 0 and source.exists(), point
        journal = json.loads(pathlib.Path(str(source) + ".hatchzip").read_text())
        if point == "after-journal":
            # Never continue reclaiming when committed output is altered.
            manifest = json.loads((state / "tasks" / (recovery_id + ".manifest")).read_text())
            committed = next(row for row in manifest if journal.get("done") or row["start"] >= journal["committed_len"])
            changed = dest / committed["path"]
            original_bytes = changed.read_bytes()
            changed.write_bytes(b"!" * len(original_bytes))
            before_resume = source.read_bytes()
            code, result = call("resume", archive=str(source), output=str(dest), recoveryId=recovery_id)
            assert code != 0 and "checksum changed" in result["message"], result
            assert source.read_bytes() == before_resume
            changed.write_bytes(original_bytes)
        code, result = call("resume", archive=str(source), output=str(dest), recoveryId=recovery_id)
        assert code == 0, (point, result)
        assert not source.exists(), point
        for name, value in expected.items():
            assert (dest / name).read_bytes() == value
    print("PASS: normal and Smart Extract, lock contention and release, pause/resume, actual crash before/after journal, changed output refusal, selection restriction and traversal")
