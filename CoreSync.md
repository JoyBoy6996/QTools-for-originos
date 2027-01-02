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

## Supported device profiles

### iQOO Neo 10

- Model: I2405
- Processor: Snapdragon 8s Gen 4 (SM8735)
- Supported resources: 9

| Resource | Reference frequency |
| --- | ---: |
| CPU cores 0–1 | 1785.6 MHz |
| CPU cores 2–4 | 2323.2 MHz |
| CPU cores 5–6 | 2323.2 MHz |
| CPU core 7 | 1920 MHz |
| DDR bandwidth monitor | 4761.6 MHz |
| LLCC bandwidth monitor | 1211.2 MHz |
| DDR Gold | 4761.6 MHz |
| DDR Prime | 4761.6 MHz |
| LLCC Gold | 1211.2 MHz |

### iQOO 15

- Model: I2501
- Processor: Snapdragon 8 Elite Gen 5 (SM8850)
- Supported resources: 8

| Resource | Reference frequency |
| --- | ---: |
| CPU cores 0–5 | 2361.6 MHz |
| CPU cores 6–7 | 2438.4 MHz |
| DDR bandwidth monitor | 3187 MHz |
| LLCC Gold bandwidth monitor | 806 MHz |
| LLCC Prime bandwidth monitor | 806 MHz |
| DDR Gold | 5333 MHz |
| DDR Prime | 5333 MHz |
| LLCC Gold | 1350 MHz |

**Note:** These are reference values from the device profiles, not fixed targets or guaranteed operating speeds. CoreSync reads the available frequencies and current limits from your phone whenever you activate it.

CPU handles processing, DDR refers to the memory system, and LLCC is a fast shared cache that helps reduce delays when accessing data. Gold and Prime identify different memory-system resources.

## Compatibility

CoreSync currently supports the iQOO Neo 10 (I2405) and iQOO 15 (I2501). Other devices are not supported for new sessions.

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
