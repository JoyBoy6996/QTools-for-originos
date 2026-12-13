#!/system/bin/sh
# Read-only, one-shot QPE device snapshot. No root or persistent polling.
section() { printf '\n=== %s ===\n' "$1"; }
section "Time and boot identity"
date
cat /proc/uptime
section "Memory (KiB)"
grep -E '^(MemTotal|MemFree|MemAvailable|SwapTotal|SwapFree):' /proc/meminfo
section "QTools and Shizuku processes"
ps -A -o USER,PID,PPID,RSS,NAME | awk 'NR==1 || $5 ~ /^(com[.]qtools[.]originos(:.*)?|qtools-daemon|shizuku_server)$/'
section "Process identity and OOM adjustment"
for p in $(pidof com.qtools.originos qtools-daemon shizuku_server 2>/dev/null); do
    printf 'PID %s\n' "$p"
    cat "/proc/$p/stat"
    cat "/proc/$p/oom_score_adj"
done
section "App services"
dumpsys activity services com.qtools.originos
section "App exit history"
dumpsys activity exit-info com.qtools.originos
section "App memory accounting"
dumpsys meminfo com.qtools.originos
section "Memory pressure (may be restricted)"
cat /proc/pressure/memory || printf 'Memory pressure unavailable to this UID\n'
