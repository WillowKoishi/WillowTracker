# ADR-002: Real-Time Audio Thread & Zero-Allocation Memory Model

- **Status:** Accepted
- **Date:** 2026-12-08

## Context

At 48 kHz and 256-frame blocks, the real-time deadline is 5.33 ms (target p99 < 2.67 ms for headroom). Garbage collection pauses, lock contention, or I/O on the audio render thread cause dropouts and glitches.

## Decision

1. **Pre-Allocated Pools & Buffers**:
   - `VoicePool` pre-allocates `maxVoices` (default 128) `Voice` instances up front during construction/loading.
   - `Mixer` pre-allocates per-bus and master stereo `float[]` buffers sized to `internalBlockSize` (default 256 frames).
   - Arbitrary external `render(left, right, offset, frames)` lengths are sliced internally into chunks of `<= internalBlockSize` frames, requiring zero heap allocations regardless of caller buffer size.
2. **Lock-Free Host-to-Audio Communication**:
   - Host control mutations (`setBusGain`, `seek`, `stop`, parameter updates) are enqueued via a fixed-capacity single-producer single-consumer (SPSC) ring buffer (`CommandQueue`) backed by pre-allocated command slots and `AtomicLong` head/tail cursors.
   - The audio thread drains pending commands at block boundaries without blocking locks or allocations.
3. **No Disk I/O in Audio Thread**:
   - Samples and optional pre-rendered percussion caches are decoded/generated during load time only.

## Consequences

- Steady-state rendering allocates 0 bytes on the heap (verified via `ThreadMXBean` allocation tests).
- Configuration caps (`maxTracks`, `maxVoices`, `maxBuses`) are fixed at engine creation time and never dynamically resized on the audio thread.
