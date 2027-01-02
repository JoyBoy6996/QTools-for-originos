# QTools CoreSync

CoreSync is a rootless performance tool in QTools that uses the phone's built-in Vivo performance service to keep the CPU and memory system ready for demanding tasks, such as gaming.

## How does it work?

Normally, your phone adjusts its CPU and memory speeds depending on how much work it needs to do. This helps save battery.

CoreSync requests the highest currently available frequency for supported CPU and memory resources. This helps keep them ready instead of waiting for their speeds to increase when more performance is needed.

It does not overclock your phone, disable thermal protection or directly boost the GPU.

## How can it help?

- More stable FPS in games.
- Fewer sudden frame drops and stutters.
- More consistent frame pacing.
- Faster response to demanding workloads.

These are potential benefits, not guaranteed improvements. Results depend on the game, temperature, firmware and device.

## How to use CoreSync

1. Activate QTools Access Domain or connect through a supported shell provider.
2. Open CoreSync.
3. Run the compatibility check while your phone is idle.
4. Choose a duration between 10 and 90 minutes.
5. Activate Max Available.
6. Play your game or use your apps.
7. Stop CoreSync when finished, or let the session expire automatically.

The default duration is 30 minutes. CoreSync verifies that the supported resources respond before allowing activation.

## Device profiles

The tables below list the resource opcodes and frequency information in MHz. Reference caps are examples from the existing profiles or device tests, not fixed activation targets. Hardware maxima are reported by the device and may exceed both the current cap and the highest exposed selectable frequency.

### iQOO Neo 10 — supported in app

- Model: `I2405`
- SoC: `SM8735` (Snapdragon 8s Gen 4)
- Platform: `sun`
- Resources: 9

| Resource | Opcode | Reference cap (MHz) | Reported hardware max (MHz) |
| --- | --- | ---: | ---: |
| CPU cores 0–1 (policy0) | `0x40800100` | 1785.6 | 2016 |
| CPU cores 2–4 (policy2) | `0x40800000` | 2323.2 | 3014.4 |
| CPU cores 5–6 (policy5) | `0x40800300` | 2323.2 | 2803.2 |
| CPU core 7 (policy7) | `0x40800200` | 1920 | 3206.4 |
| DDR BWMON | `0x4303C000` | 4761.6 | 4761.6 |
| LLCC BWMON | `0x41844000` | 1211.2 | 1211.2 |
| DDR Gold | `0x43488000` | 4761.6 | 4761.6 |
| DDR Prime | `0x43484000` | 4761.6 | 4761.6 |
| LLCC Gold | `0x4348C000` | 1211.2 | 1211.2 |

Hardware-maximum request test: all nine resources reached their respective current caps, then restored their previous minimum frequencies after the 10-second native lock expired. Thermal status remained normal in the recorded samples. Dynamic cap tracking during a single lock has not yet been verified.

### iQOO 15 — supported in app

- Model: `I2501`
- SoC: `SM8850` (Snapdragon 8 Elite Gen 5)
- Platform: `canoe`
- Resources: 8

| Resource | Opcode | Reference cap (MHz) | Reported hardware max (MHz) |
| --- | --- | ---: | ---: |
| CPU cores 0–5 (policy0) | `0x40800000` | 2361.6 | 3628.8 |
| CPU cores 6–7 (policy6) | `0x40800200` | 2438.4 | 4608 |
| DDR BWMON | `0x4303C000` | 3187 | 5333 |
| LLCC Gold BWMON | `0x41864000` | 806 | 1350 |
| LLCC Prime BWMON | `0x41844000` | 806 | 1350 |
| DDR Gold | `0x43488000` | 5333 | 5333 |
| DDR Prime | `0x43484000` | 5333 | 5333 |
| LLCC Gold | `0x4348C000` | 1350 | 1350 |

A second device report showed CPU caps of 1785.6 and 1977.6 MHz. This is why frequency caps must be read dynamically. The Prime cluster's reported hardware maximum is 4608 MHz, while the highest exposed selectable frequency in that report was 4396.8 MHz.

### iQOO 15R — native-tested, app integration pending

- Model: `I2508`
- SoC: `SM8845`
- Platform: `canoe`
- Resources: 8
- Uses the same resource opcode and path layout as the iQOO 15, but has its own device identity and hardware limits.

| Resource | Opcode | Cap during 10s test (MHz) | Reported hardware max (MHz) |
| --- | --- | ---: | ---: |
| CPU cores 0–5 (policy0) | `0x40800000` | 2611.2 | 3321.6 |
| CPU cores 6–7 (policy6) | `0x40800200` | 2476.8 | 3801.6 |
| DDR BWMON | `0x4303C000` | 3187 | 4780 |
| LLCC Gold BWMON | `0x41864000` | 806 | 1211 |
| LLCC Prime BWMON | `0x41844000` | 806 | 1211 |
| DDR Gold | `0x43488000` | 4780 | 4780 |
| DDR Prime | `0x43484000` | 4780 | 4780 |
| LLCC Gold | `0x4348C000` | 1211 | 1211 |

The Prime cluster exposes a highest selectable frequency of 3436.8 MHz in its reported frequency table, despite reporting a hardware maximum of 3801.6 MHz.

All eight locks reached the current caps and restored their previous minimum frequencies in the 10-second test. A 2-minute test was also reported successful by the tester. In-app compatibility and manual deactivation remain to be tested after integration.

### Understanding the values

CPU handles processing, DDR refers to the memory system, and LLCC is a fast shared cache that helps reduce delays when accessing data. Gold and Prime identify different memory-system resources. BWMON means bandwidth monitor. For DDR and LLCC, the reported hardware maximum is the parent bus limit; individual clients can have lower caps.

An opcode identifies the resource requested from Vivo's performance service. CoreSync uses `vendor.vivoperfservice` (acquire transaction 4, release transaction 2). CPU requests use integer MHz, while DDR and LLCC requests use kHz.

## Hardware-maximum request research

The current app chooses the highest available frequency within the current resource cap. An experimental method requests CPU hardware maxima from `cpuinfo_max_freq` and DDR/LLCC hardware maxima from `hw_max_freq`, allowing the system to enforce its own limits.

The iQOO Neo 10 test confirmed that the native service can respect existing caps even when the requested CPU frequency is higher. It did not establish whether the same lock follows a changing cap throughout a session. The iQOO 15R test also demonstrated cap-respecting CPU requests, but did not request every reported hardware maximum. Full hardware-maximum testing on the iQOO 15 and iQOO 15R remains pending.

This experimental method is not yet implemented in the app. No maximum-frequency restrictions or thermal protections are modified by the tested request method.

## Compatibility

CoreSync currently supports the iQOO Neo 10 (I2405) and iQOO 15 (I2501). The iQOO 15R has passed native timed-lock testing but is not yet enabled in the app. Other devices are not supported for new sessions.

Firmware updates do not automatically make these devices unsupported, but a new compatibility check may be required. All required resources must pass the check before you can activate CoreSync.

If the check fails, let the phone become idle and try again. If QTools reports that recovery is required, restart your phone before retrying.

## Important notes

- CoreSync may or may not improve performance.
- Keeping CPU and memory speeds high can increase heat and battery consumption.
- Thermal limits can still reduce performance when the phone heats up.
- Use a shorter duration initially and monitor your phone's temperature.
- Stop CoreSync if the phone becomes uncomfortably hot.
- CoreSync does not unlock higher FPS limits in games.

CoreSync uses your phone's existing performance capabilities. It is not a guaranteed FPS booster.
