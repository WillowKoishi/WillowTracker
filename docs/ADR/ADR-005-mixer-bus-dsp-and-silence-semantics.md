# ADR-005: Mixer Topology, Per-Bus Isolated DSP & Strict Silence Semantics

- **Status:** Accepted
- **Date:** 2026-12-08

## Context

Interactive mixing (such as the five-bus "Book of Truth" integration where each bus corresponds to a toggleable physical law) requires 500 ms smooth fade-out/fade-in per bus without restarting playback, without reverb/delay tail leakage from muted buses, and with strictly zero output (`0.0f`) when all buses are muted.

## Decision

1. **Acyclic Routing Graph**:
   `Voice -> Track Gain/Pan -> Bus Local DSP Chain -> Post-FX Bus Gain (smoothed) -> Master Mix -> Master Safety Limiter (-1 dBFS, ~6 dB headroom)`
2. **Per-Bus Isolated FX & Spatial Effects (Option A)**:
   - Each Bus owns its own isolated DSP effect chain (including Bus-level Chorus, Phaser, EQ, Saturation, Compressor, and optional per-bus Delay/Reverb instances).
   - No shared post-bus wet reverb/delay send crosses bus boundaries by default, completely preventing muted-bus tail leakage.
3. **Post-FX Bus Gain & Strict Zero Output**:
   - Bus gain ramping (`setBusGain(bus, targetGain, rampMs)`) is applied strictly **after** the Bus DSP chain.
   - While a bus gain is `0.0f`, sequencer timing, voice envelopes, LFOs, and Bus DSP states continue advancing so unmuting resumes in exact phase and beat alignment.
   - When a bus gain has finished ramping to `0.0f`, its contribution to the master buffer is skipped/multiplied by exact `0.0f`. When all buses are at `0.0f` and master limiter state has settled (with zero input), output frames are strictly `0.0f`.
4. **Numerical Safety**:
   - Feedback parameters are clamped below instability bounds; denormals are flushed to zero; output frames guard against NaN/Inf.

## Consequences

- Clean, rock-solid bus isolation for arbitrary interactive stem muting.
- Slightly higher per-bus DSP state memory (e.g., 5 lightweight FDN/Chorus instances), which remains negligible relative to the 2.67 ms p99 budget.
