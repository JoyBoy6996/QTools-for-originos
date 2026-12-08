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
new = """    let file = open_existing_no_follow(path)?;
    qtools_lock_file(&file)?;
    Ok(file)"""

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

# FUSE may implement OFD locks even when flock returns ENOSYS. Use exactly the
# same lock implementation for the actual archive and its capability probe.
# Never fall back on contention, and never silently open an unlocked archive.
unix = p
unix.write_text(unix.read_text() + r"""
pub fn qtools_lock_file(file: &File) -> io::Result<()> {
    use std::os::fd::AsRawFd;
    loop {
        if unsafe { libc::flock(file.as_raw_fd(), libc::LOCK_EX | libc::LOCK_NB) } == 0 {
            return Ok(());
        }
        let e = io::Error::last_os_error();
        if e.kind() == io::ErrorKind::Interrupted { continue; }
        #[cfg(any(target_os = "linux", target_os = "android"))]
        if matches!(e.raw_os_error(), Some(libc::ENOSYS | libc::EOPNOTSUPP | libc::EINVAL)) {
            return qtools_ofd_lock(file);
        }
        return Err(e);
    }
}
#[cfg(any(target_os = "linux", target_os = "android"))]
fn qtools_ofd_lock(file: &File) -> io::Result<()> {
    use std::os::fd::AsRawFd;
    let mut lock: libc::flock = unsafe { std::mem::zeroed() };
    lock.l_type = libc::F_WRLCK as _;
    lock.l_whence = libc::SEEK_SET as _;
    // Linux F_OFD_SETLK = 37, including Android ARM64. OFD locks belong to
    // the open file description, unlike process-wide POSIX record locks.
    loop {
        if unsafe { libc::fcntl(file.as_raw_fd(), 37, &mut lock as *mut libc::flock) } == 0 { return Ok(()); }
        let e = io::Error::last_os_error();
        match e.raw_os_error() {
            Some(libc::EINTR) => continue,
            Some(libc::EACCES | libc::EAGAIN) => return Err(io::ErrorKind::WouldBlock.into()),
            _ => return Err(e),
        }
    }
}
#[cfg(all(test, target_os = "linux"))]
#[test]
fn qtools_ofd_lock_excludes_independent_descriptors() {
    let dir = tempfile::tempdir().unwrap();
    let path = dir.path().join("archive");
    fs::write(&path, b"fixture").unwrap();
    let a = open_existing_no_follow(&path).unwrap();
    let b = open_existing_no_follow(&path).unwrap();
    qtools_ofd_lock(&a).unwrap();
    assert_eq!(qtools_ofd_lock(&b).unwrap_err().kind(), io::ErrorKind::WouldBlock);
    drop(a);
    qtools_ofd_lock(&b).unwrap();
}
""")
android = p.with_name("android.rs")
source = android.read_text()
start = source.index("pub fn open_exclusive(path: &Path)")
end = source.index("\n// Falls back to a text file", start)
assert "return Ok(file)" in source[start:end] and "libc::ENOSYS" in source[start:end], "Pinned Android locking source changed"
source = source[:start] + """pub fn open_exclusive(path: &Path) -> io::Result<File> {
    let file = open_existing_no_follow(path)?;
    super::unix::qtools_lock_file(&file)?;
    Ok(file)
}
""" + source[end:]
android.write_text(source.replace('use std::os::fd::AsRawFd;\n', '') if '.as_raw_fd()' not in source else source)
platform = p.with_name("mod.rs")
source = platform.read_text()
assert source.count("mod unix;\n") == 1
platform.write_text(source.replace("mod unix;\n", "mod unix;\n#[cfg(unix)]\npub use unix::qtools_lock_file;\n"))
source = lib.read_text()
assert source.count("pub use fsutil::{same_filesystem, sync_dir};\n") == 1
lib.write_text(source.replace("pub use fsutil::{same_filesystem, sync_dir};\n", "pub use fsutil::{same_filesystem, sync_dir};\n#[cfg(unix)]\npub use platform::qtools_lock_file;\n"))
