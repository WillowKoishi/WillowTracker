# ADR-003: Sample-Accurate Timing, Sequencer & Seek Strategy

- **Status:** Accepted
- **Date:** 2026-12-08

## Context

Block-boundary-only event dispatch introduces timing jitter dependent on buffer size and sample rate. Naive per-block float accumulation causes drift over long songs.

## Decision

1. **Integer Sample Clock & Musical Time**:
   - Rendering advances an exact `long sampleFrame` counter.
   - Musical time uses `PPQ = 960` (configurable) paired with a sorted `TempoMap` of tempo change points `(long tick, double bpm)`.
   - Each tempo segment precomputes its cumulative exact `double startFrame` and `samplesPerTick = (sampleRate * 60.0) / (bpm * ppq)`, allowing exact `tick -> sampleFrame` conversion (`Math.round` / fractional remainder) with zero cumulative drift across hours of playback.
2. **Sub-Block Event Splitting**:
   - Within each internal render block `[blockStartFrame, blockStartFrame + frames)`, the sequencer inspects the next scheduled event frame.
   - Whenever an event falls inside the current block, rendering splits cleanly at `eventFrame - currentFrame`, dispatches all events scheduled at `eventFrame`, and continues until the block completes.
   - This guarantees identical sample-accurate output regardless of caller block size (e.g., 64, 128, 256, or prime sizes like 513).
3. **Loop Semantics**:
   - Loop wrap repositions the sequencer event cursor to `loopStartTick` without resetting LFO phases, Delay lines, Phaser state, or Reverb tails.
4. **Seek Strategy**:
   - First version replays song state deterministically from the nearest lightweight checkpoint (or tick 0 for short songs) to target tick without synthesizing audio samples, rebuilding active notes, tempo, and automation state cleanly before resuming rendering.

## Consequences

- Deterministic, block-size-invariant offline and real-time rendering.
- Microtiming offsets (in ticks or frames) and `noteId`-targeted Note-Off events work naturally at single-sample resolution.
