"""Replace pinned upstream std::fs::File::try_lock with Android-compatible flock."""
from pathlib import Path
import sys
p = Path(sys.argv[1]) / "crates/core/src/platform/unix.rs"
s = p.read_text()
old = """    let file = fs::OpenOptions::new().read(true).write(true).open(path)?;
    match file.try_lock() {
        Ok(()) => Ok(file),
        Err(fs::TryLockError::WouldBlock) => Err(io::ErrorKind::WouldBlock.into()),
        Err(fs::TryLockError::Error(e)) => Err(e),
    }"""
new = """    use std::os::fd::AsRawFd;
    let file = open_existing_no_follow(path)?;
    loop {
        if unsafe { libc::flock(file.as_raw_fd(), libc::LOCK_EX | libc::LOCK_NB) } == 0 {
            return Ok(file);
        }
        let e = io::Error::last_os_error();
        if e.kind() != io::ErrorKind::Interrupted {
            return Err(e);
        }
    }"""
assert s.count(old) == 1, "Pinned HatchZip lock source changed"
p.write_text(s.replace(old, new))
