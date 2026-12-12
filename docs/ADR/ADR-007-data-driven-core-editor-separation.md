# ADR-007: Data-Driven Music, Gradle Multi-Module Separation & Unified Parameter Runtime

- **Status**: Accepted & Implemented
- **Date**: 2026-12-13
- **Baseline HEAD**: `cf72b294160262fab6d0cbf8f174ec5827740b00`
- **JDK / Gradle**: Java 21 (`Microsoft JDK 21.0.9.10-hotspot`), Gradle `9.3.0`

---

## 1. Context & Goals

WillowTracker transitioned from a single-module JAR where Editor, JavaSound, Codec, and song-specific Java builders shared one source tree into a strictly unidirectional 6-module Gradle architecture:

> Core is the interpreter, WTK is the music, Editor is the authoring tool, Host is the runtime environment.

## 2. Gradle Module Architecture & Dependency Graph

```mermaid
flowchart TD
    E[willowtracker-editor] --> C[willowtracker-core]
    E --> K[willowtracker-codec]
    E --> J[willowtracker-audio-javasound]
    J --> C
    K --> M[willowtracker-model]
    C --> M
    T[willowtracker-tools] --> C
    T --> K
    T --> J
    H[CRH / Headless Host] --> C
    H --> K
```

| Submodule | Responsibility | Dependencies | Automated Boundary Check |
|---|---|---|---|
| `willowtracker-model` | Pure declarative `ModuleData`, `BusDef`, `TrackDef`, `EffectSpec`, `InstrumentDef`, `FilterMode`, `AutomationCurve`, `ParameterSpec`/`ParameterRegistry`/`ParameterTarget`, `ProceduralAssetSpec`, `RenderIntent`, `ModuleMetadata`, `Dx7Algorithms` | `java.base` only | `jdeps` forbids `java.desktop`, `javax.sound`, `editor`, `adapter`, `codec`, `presets`, `examples` |
| `willowtracker-core` | Pure Java PCM renderer, DSP, `EffectFactory`/`EffectRegistry`, `ProceduralAssetGenerator`, `CompiledParameterBindings`, `TrackerCompiler`, `CompiledModule`, `TrackerEngine`, `TrackerPlayer`, `BusHandle`, `ParameterControl`, `PlayerDiagnostics` | `api(:willowtracker-model)` | `jdeps` + JAR inspection forbid `java.desktop`, `javax.sound`, native libs (`.dylib`/`.dll`/`.so`), `editor`, `adapter`, `codec`, `presets`, song names |
| `willowtracker-codec` | Binary `.wtk` (v1–v6), text `.wtk.txt`, `WtkCodec`, `SmfMidiImporter` (neutral starter patches), `Dx7SysexImporter`, `Fc14Reader`/`Fc14Importer`, `WavWriter` | `api(:willowtracker-model)` | `jdeps` forbids `java.desktop` |
| `willowtracker-audio-javasound` | `JavaSoundRealtimeAdapter`, `PcmRing`, `MacAudioQos`, `willow_audio_qos.c` (macOS Clang JNI build with automatic graceful fallback) | `api(:willowtracker-core)` | Isolated host adapter |
| `willowtracker-editor` | Swing desktop tracker, `EditorProjectModel` (public API only), `OriginalEditorExamples`, `GenericParameterPanel` (M3 metadata UI + M5 live SPSC edits) | `core`, `codec`, `audio-javasound` | Zero song-specific presets or `willowtracker-tools` dependency |
| `willowtracker-tools` | `WillowTrackerCliMain`, `CrhHeadlessHostDemo`, `LegacyMigrationTool`, `OfflineRenderer`, benchmarks, original examples, isolated local migration/reference presets | `core`, `codec`, `audio-javasound` | Strictly separated from runtime products |

## 3. Public Headless Engine API & Threading Contract

```java
ModuleData module = WtkCodec.decode(wtkBytes);
CompiledModule compiled = TrackerCompiler.compile(module, runtimeConfig); // off-audio-thread
TrackerPlayer player = TrackerEngine.create(compiled, runtimeConfig);     // isolated runtime state
player.play();                                                             // single host control thread
BusHandle melody = player.bus("melody");
melody.setHostGain(0.0f, 500.0f);
player.render(left, right, 0, frames);                                     // single audio thread, 0 B alloc
```

- **State Isolation**: `CompiledModule` is immutable and safely shareable across concurrent `TrackerPlayer` instances (`SharedCompiledModuleAndApiTest`). Voices, DSP delay lines, RNG state, SPSC `CommandQueue`, and meters are strictly per-player.
- **SPSC Queue Protection**: `CommandQueue.offerParameter(...)` coalesces high-frequency continuous parameter updates when queue occupancy exceeds 75%, reserving headroom so critical `PLAY`/`PAUSE`/`STOP`/`SEEK` commands are never crowded out.
- **Real-Time Parameter Editing (M5)**: `track.gain`, `track.pan`, `filter.cutoff` (preview + cancel), `bus.gain`, `bus.width`, and `effect.wet` update lock-free via SPSC without reopening JavaSound (`EditorModelTest.emptyProjectAndLiveParameterEditingPersistWithoutDeviceRestart`, `ParameterSystemAndRealtimeEditTest`).
- **Trusted Custom DSP Extensions**: `BusDef` carries zero `Supplier<AudioEffect>` lambdas. Programmatic custom effects are registered only in trusted host Java code via `RuntimeConfig.builder().effectRegistry(...)`; WTK files can never specify class names or executable code.

## 4. WTK Format Evolution (v1–v6) & BFX1 Migration Semantics

- **Single-Pass Generic Open**: `WtkCodec.decode(bytes)` / `EditorProjectModel.openWtk(...)` decode once without injecting any song-specific template.
- **Three Distinct BFX1 Scenarios** (verified in `CodecAndSecurityTest.bfx1PresentEmptyChainAndLegacyMissingBfx1HaveDistinctSemantics`):
  1. `BFX1` present with effects: file's own effects load authoritatively; legacy templates are ignored.
  2. `BFX1` present with explicitly empty chain: remains dry even if `decodeWithLegacyBusTemplate` is called.
  3. Historical v1–v3 file missing `BFX1`: normal `decode` remains dry; explicit `decodeWithLegacyBusTemplate` / `LegacyMigrationTool.migrateLegacyWtkToSelfContained` applies the user-supplied template.
- **WTK v6 Additive Chunks**:
  - `META`: `ModuleMetadata` (author, license, projectId, generatorVersion)
  - `MAST`: `RenderIntent` (masterSeed, masterHeadroomGain, masterLimiterCeiling, limiterAttackMs, limiterReleaseMs, referenceSampleRate, requiredVoices)
  - `GENR`: declarative `ProceduralAssetSpec` recipes (`pitch-swept-kick`, `vintage-snare`, `metallic-hat`, `noise-sweep`), resolved once at compile/load time with bounded LRU caching and strict frame/count budgets (`ProceduralAssetGenerator`)
  - `IDTB`: stable persistent IDs for buses, tracks, and effects
  - `AUT2`: stable `ParameterTarget` automation curves resilient to track/bus/effect reordering and renaming
- **Text Format (`.wtk.txt`)**: Supports `META`, `RENDER_INTENT`, `PROC_ASSET`, `INST_SAMPLER_PROC`, `BUS_ID`, `TRACK_ID`, and `AUTO_TARGET`. Raw non-procedural binary PCM samplers explicitly fail with `UnsupportedOperationException` rather than silently dropping audio data.

## 5. CRH / Book of Truth Host Integration Guide

1. **Dependencies**: Add only `:willowtracker-core` and `:willowtracker-codec` (transitively pulls `:willowtracker-model`). Do NOT add `:willowtracker-editor`, `:willowtracker-audio-javasound`, or `:willowtracker-tools`.
2. **Lifecycle**:
   - Load `.wtk` bytes from resource pack/mod asset -> `WtkCodec.decode(bytes)`.
   - Compile off-audio-thread -> `TrackerCompiler.compile(module, RuntimeConfig.builder().sampleRate(hostSr).build())`.
   - Instantiate player -> `TrackerEngine.create(compiled, runtimeConfig)`.
   - Bind host law groups to stable bus IDs via `player.bus("melody")` ... `player.bus("rhythm")`.
   - On law toggle: `busHandle.setHostGain(modified ? 0.0f : 1.0f, 500.0f)` from a single serialized game/control thread.
   - All-zero host gains produce strict `0.0f` stereo output while sequencer timeline & DSP LFOs advance continuously.
   - On screen close / world unload / resource reload: stop host mixer pull loop and release references cleanly.
3. **Verification Status**:
   - **Verified**: Standalone headless host (`CrhHeadlessHostDemo`), `HeadlessHostAndMigrationTest`, `CrhBookOfTruthExample`, and `CoreCorrectnessAndStemIsolationTest` five-bus isolation tests.
   - **Not Yet Verified**: Live in-game Minecraft / CRH mod runtime integration (must be verified in the CRH repository after consuming the published Core + Codec JARs).

## 6. Verification & Regression Report (M0 Baseline vs Post-Refactor)

- **Frozen M0 Original Float32 PCM & 5-Bus Stem Regression** (`OriginalPcmBaselineTest`, 48 kHz / 256 frames / seed `0x57494C4C4F575452L`):
  - `fixtureBasicMultiTempo` SHA-256: `7cb9a9e198dd2491d5a67bfa50f8bd9807dd7a7b04631f582ff20731f48e70e6` — **BIT-IDENTICAL PASS**
  - `fixtureFmAndFiveBusDsp` SHA-256: `899d1a605f2084c7d693800aa6c2484c2f3f9ea9c5464af6f3a8100a355e5811` — **BIT-IDENTICAL PASS**
  - `fixtureSamplerLoopAndAutomation` SHA-256: `009a207422dc118ac247441415ea6767fe49bf22904d464912bb0d4a69481790` — **BIT-IDENTICAL PASS**
  - All 5 isolated Bus Stems (`melody`, `harmony`, `bass`, `modulation`, `rhythm`) — **BIT-IDENTICAL PASS**
- **Module Boundary Audit**: `./gradlew verifyModuleBoundaries` (`jdeps` + JAR scan on `model`, `core`, `codec`) — **PASS**
- **Pre-existing Windows Environment Findings (Preserved Unmodified from M0 Baseline)**:
  1. `RealtimeOutputTest.partialWritesPreserveEveryFrameAndSingleRenderOwnerInBothModes` (in `:willowtracker-audio-javasound`): `FakeDevice` calls `LockSupport.parkNanos(~354µs)` per 68-byte write; under default Windows ~15.6 ms system timer granularity, 294 writes exceed the 3s wall-clock deadline.
  2. `CoreCorrectnessAndStemIsolationTest.sparseCheckpointLongDistanceSeekIsFastZeroAllocationAndRestoresCompleteState` (in `:willowtracker-tools`): zero-allocation assertion (`0 B`) passes; average seek time slightly exceeds `< 1.0 ms` under Windows test runner scheduling (same failure existed on untouched `HEAD cf72b29`).
- **Real Audio Hardware Playback**: Not executed in this automated headless session; real hardware latency/underrun measurement requires interactive testing on a desktop audio device via `./gradlew runEditor` or `RealtimeStabilityMain`.
