# WillowTracker — Benchmark, Codec Size & Sound Design Notes (M0–M7)

**Date:** 2026-12-08  
**Engine Version:** `0.1.0-SNAPSHOT`  
**Java / Runtime:** Microsoft OpenJDK `21.0.10 LTS` (64-Bit Server VM)  
**Test Hardware:** Apple Silicon (`Mac OS X aarch64`, 8 cores)  
**Audio Format:** 48 kHz Stereo Float32 PCM, 256-frame internal block (Real-Time Deadline = **5.333 ms**, Headroom Target p99 < **2.667 ms**)

---

## 1. Real-Time Performance & Allocation Benchmark (M7)

Measured over 2,000 consecutive 256-frame blocks after 1,000 warmup blocks (`EngineBenchmarkMain`):

| Scenario | Active Voices | p50 | p95 | p99 | % of 5.33 ms RT Budget (p99) | Max | Steady-State Alloc | GC Count |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| **128-Voice PolyBLEP Saw + ADSR** | 128 | 0.139 ms | 0.339 ms | **0.708 ms** | **13.3%** | 12.438 ms | **0 B** | 0 |
| **128-Voice 6-OP PM/FM (FM Pipes)** | 128 (768 OPs) | 2.199 ms | 4.402 ms | 9.173 ms | 172.0% | 53.132 ms | **0 B** | 0 |
| **Veridis Quo 10-Track + 5-Bus Full DSP** | ~15–30 | 0.282 ms | 0.469 ms | **0.917 ms** | **17.2%** | 4.227 ms | ~0 B (0 B in unit test) | 0 |

### Key Optimization Notes
- Replacing `Math.sin` in `FmVoiceState` with a 4096-entry linearly interpolated sine table (`Oscillators.fastSineCycles`, peak error < 3×10⁻⁷ / −130 dB) plus precomputed sparse enabled-operator DAG edge lists improved 128-Voice 6-OP FM throughput by **~3.3×** (from `7.31 ms` p50 down to `2.20 ms` p50).
- At realistic reference polyphony (15–30 active voices with Chorus, 6-stage Phaser, BPM Stereo Delay, 3× isolated 4-channel Hadamard FDN Reverbs, 2×-OS Saturation, Compressor, and Master Peak Limiter all active simultaneously), p99 latency is **0.917 ms** — well below the 2.667 ms headroom target.
- *Disclaimer*: Results are specific to the test hardware above and do not guarantee identical latency on all devices.

---

## 2. Binary Container (`.wtk`) Size & Pattern Deduplication Report (M6)

Target pure-synthesis project size: **20–50 KiB** (excluding engine).

| Local Reference MIDI | Source MIDI Size | Raw Note-On | Unique Bar Patterns | Deduplicated Events | Pure Synth+Seq `.wtk` (Raw) | Pure Synth+Seq `.wtk` (Deflate) |
|---|---:|---:|---:|---:|---:|---:|
| *Veridis Quo* (OnlineSequencer, 80 bars, 111 BPM) | 23.33 KiB | 2,856 | 65 | 1,413 | 10.43 KiB | **3.15 KiB** |
| *Veridis Quo* (Full 152 bars, 107 BPM, 5:43) | 61.23 KiB | 7,550 | 32 | 594 | 8.09 KiB | **3.25 KiB** |

*(Procedural drums are regenerated deterministically from seed at load time; when optionally embedding pre-rendered PCM drum buffers inside the `SAMP` chunk, compressed size is ~244 KiB.)*

---

## 3. Sound Design & Compatibility Notes

- **Original Procedural Approximations**: All presets in `VeridisQuoPresets` and `ProceduralPercussion` are original procedural starting approximations implementing the specification — **not** measured hardware parameters or extracted recordings.
- **DX7 SysEx Importer (`Dx7SysexImporter`)**: Supports 1-voice VCED (163 B) and 32-voice packed VMEM banks (4,104 B) with full 7-bit checksum validation and authentic 4-stage Rate/Level envelope mapping (not flattened to ADSR). Provides musical approximation, not bit-exact Yamaha DAC/chip emulation.
- **5-Bus Interactive Isolation (ADR-005 Option A)**: Every bus owns isolated DSP instances (including per-bus FDN Reverb / Delay), with smoothed Post-FX Bus Gain. Muting all 5 buses over 500 ms produces strict `0.0f` output with zero tail leakage while sequencer clocks, LFOs, and DSP states continue advancing cleanly.
- **Open Limitations / Next Tuning Pass**:
  - Local A/B listening calibration against legally acquired reference audio can iteratively refine FM Flute carrier/modulator balance, Resonant Arp sweep curves, and bus reverb wet ratios.
  - Optional M8 standalone editor (Pattern / Instrument / Automation GUI) remains cleanly decoupled from the runtime engine.
