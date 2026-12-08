"""Apply the narrow, checked QTools integration patch to the pinned HatchZip source."""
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

# Expose only the two filesystem operations the adapter needs, rather than
# making the whole private implementation module public. Keep the upstream
# filesystem semantics for Android as well as for host tests.
lib = Path(sys.argv[1]) / "crates/core/src/lib.rs"
source = lib.read_text()
anchor = "pub use engine::human;\n"
assert source.count(anchor) == 1 and source.splitlines().count("mod fsutil;") == 1, "Pinned HatchZip library layout changed"
fsutil = lib.with_name("fsutil.rs").read_text()
assert fsutil.count("pub fn sync_dir(dir: &Path) -> Result<()> {") == 1, "Pinned sync_dir API changed"
assert fsutil.count("pub fn same_filesystem(a: &Path, b: &Path) -> bool {") == 1, "Pinned same_filesystem API changed"
lib.write_text(source.replace(anchor, anchor + "pub use fsutil::{same_filesystem, sync_dir};\n"))
