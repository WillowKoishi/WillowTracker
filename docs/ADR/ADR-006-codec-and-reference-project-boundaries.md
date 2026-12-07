# ADR-006: Binary/Text Codec & Public Repository Copyright Boundaries

## Status
Accepted (Updated with explicit MIT license & local-study boundary rules)

## Context
WillowTracker ships a standalone zero-dependency pure-Java music engine and interactive sound-design suite. While sound-design benchmarking and ear-training may reference commercial tracks (*Veridis Quo*), any public repository release must maintain strict legal and engineering hygiene.

## Decision
1. **License**: The WillowTracker engine, codecs, DSP suite, procedural presets, original demo compositions, and desktop tracker UI are licensed under the **MIT License** (`LICENSE` at repository root).
2. **Strict No-Master-Sampling Rule**: All sound patches in `willow.music.tracker.presets` (`VeridisQuoPresets`, `ProceduralPercussion`, `VeridisQuoBusConfig`) are 100% original procedural synthesis definitions — zero extracted master audio, zero third-party sample packs, and zero hardware ROM dumps.
3. **Copyright Boundary for Compositions**:
   - **Public Original Compositions (MIT-licensed)**: `OriginalDemoSong`, `M1OriginalDemoMain`, `M2FmDemoMain`, `M3SubtractiveSamplerDemoMain`, `M5FullMixAndStemsDemoMain` — all default CI/unit tests and public benchmark suites run strictly on original compositions.
   - **Local Study & Transcription References**: `VeridisQuoArrangementBuilder`, `VeridisQuoFaithfulDemoMain`, and `VeridisQuoMidiRenderMain` are provided strictly for private local ear-training and sound-design verification. Before publishing this repository publicly, third-party melody transcriptions must be excluded or moved under gitignored `local-ref/`.
4. **Gitignore Enforcement**: `.gitignore` strictly blocks `local-ref/`, `*.wav`, `*.mp3`, `*.flac`, `*.m4a`, `*.mid`, `*.midi`, `*.syx`, and `*.wtk` from accidental commit.
5. **Codec Security**: `BinaryModuleCodec` enforces magic header checks (`WTK1`), version checks, bounds validation on every chunk/array length, unknown-chunk forward skipping, and decompression-bomb caps.
