# ADR-006: File Format Strategy & Reference Project Boundaries

- **Status:** Accepted
- **Date:** 2026-12-08

## Context

WillowTracker needs both human-readable authoring/tuning files and compact binary runtime modules (~20–50 KiB pure synthesis target), while strictly respecting copyright and licensing boundaries for any third-party reference works.

## Decision

1. **Two-Tier Codec (M6)**:
   - **Dev Format**: Hand-written zero-dependency readable text format for presets and songs (diff-friendly).
   - **Binary Container**: Versioned big-endian chunk format (`HEAD`, `INST`, `PATT`, `ARRG`, `AUTO`, `BUSS`, `SAMP`) with unknown-chunk skipping, delta-tick + varint sparse event encoding, deduplicated pattern references, optional JDK `Deflate`, and strict anti-bomb/bounds validation.
2. **Reference Project & Licensing Hygiene**:
   - Public repository tests and default demos use **original compositions** only.
   - Reference sound design parameters (e.g., *Veridis Quo* starting presets) are documented explicitly as original procedural synthesis approximations — never claimed as measured hardware data or derived from master recordings.
   - Local reference MIDI/audio files are excluded via `.gitignore` (`local-ref/`, `*.wav`, `*.mp3`, `*.syx`).

## Consequences

- Safe, clean open-sourceable core repository with verifiable original test assets.
- Clear separation between engine capability, sound design presets, and optional local reference verification.
