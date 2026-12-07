# WillowTracker

Lightweight, embeddable, zero-dependency pure Java Tracker music engine supporting procedural synthesis (6-OP PM/FM, subtractive, percussion), sampling, multi-track polyphony, real-time DSP, and interactive bus mixing.

> *Don't play the recording. Build the instrument.*

## Design Principles

- **Zero runtime dependencies**: Pure Java 21 standard library only.
- **Audio-thread safe**: Pre-allocated voice pool and block buffers, steady-state zero heap allocation, no blocking locks, no disk I/O.
- **Sample-accurate sequencing**: Integer sample frame clock, PPQ 960 + tempo map, sub-block event splitting, block-size invariant output.
- **Per-bus isolated DSP**: Post-FX bus gain with smooth ramping; full mute produces strict `0.0f` silence while transport/LFO/DSP states continue advancing.

## Quick Start

```bash
export JAVA_HOME=~/Library/Java/JavaVirtualMachines/ms-21.0.10/Contents/Home
./gradlew test
./gradlew runEditor
./gradlew runM1Demo runM2Demo runM3Demo runM5Demo
./gradlew runBenchmarks
./gradlew jar
```

## Architecture Decisions

See [docs/ADR/](docs/ADR/) for architectural decision records.
