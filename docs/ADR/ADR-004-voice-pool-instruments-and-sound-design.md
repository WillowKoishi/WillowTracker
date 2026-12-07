# ADR-004: Voice Pool, Instrument Definitions & Synthesis Architecture

- **Status:** Accepted
- **Date:** 2026-12-08

## Context

WillowTracker must support multi-track polyphony (default 64 tracks, 128 voices), Mono/Legato/Portamento, Choke Groups, 6-OP PM/FM, 3-OSC Subtractive synthesis, Sampler playback, and procedural percussion — all parameterized, serializable, and free of arbitrary script execution.

## Decision

1. **Versioned, Validated Data Models**:
   - Instrument presets (`InstrumentDef`) are immutable, versioned data definitions with explicit units (ms, Hz, cents, rad, linear gain), bounded ranges, and safe defaults. Out-of-range or NaN/Inf values are rejected at construction time.
2. **Voice Lifecycle & Stealing**:
   - Every `Voice` owns independent oscillator phase(s), envelope state(s), per-voice filter state (ensuring Filter ADSR modulates per-voice), LFO state, portamento frequency state, and a ~3 ms linear de-click fade ramp.
   - `Choke Group > 0`: triggering a note in group `g` immediately triggers a fast de-click choke fade on all other active voices in group `g`.
   - `Voice Stealing`: when all `maxVoices` slots are busy, select the lowest-energy voice in `RELEASE` state first; if none are releasing, select the oldest lowest-energy active voice and crossfade/de-click cleanly.
3. **Phased Synthesis Engines**:
   - **M1 Foundation**: Sine, Triangle, PolyBLEP Saw, PolyBLEP Pulse/PWM, deterministic seeded noise (SplitMix64/Xorshift32), ADSR envelope.
   - **M2 FM/PM**: 6-OP general DAG modulation matrix + controlled 1-sample self-feedback + multi-stage Rate/Level operator envelopes + DX7 32-algorithm mapping and `.syx` importer (approximate, non-bit-exact hardware claim).
   - **M3 Subtractive & Sampler**: 3-OSC subtractive voice + per-voice TPT SVF (12/24 dB) + memory-resident mono/stereo sampler with interpolation and loop points.

## Consequences

- Per-voice filters and envelopes cleanly support polyphonic chords (e.g., FM Pipes, Phaser Pad) and expressive mono leads/basses (Analog Bass).
- Every preset can be serialized cleanly in both readable dev format and compact binary format.
