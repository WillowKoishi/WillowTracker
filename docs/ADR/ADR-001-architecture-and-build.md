# ADR-001: Project Structure, Zero Runtime Dependencies & Build Baseline

- **Status:** Accepted
- **Date:** 2026-12-08

## Context

WillowTracker is a standalone, lightweight, embeddable pure-Java Tracker music engine. It must not depend on PrismriverEngine, CRH, Minecraft, OpenAL, JavaSound, or heavyweight external audio libraries in its core runtime.

## Decision

1. **Language & Build**: Java 21 (`sourceCompatibility = 21`, `targetCompatibility = 21`), single Gradle 9.3.0 `java-library` project initially (`willow-tracker`).
2. **Root Package**: `willow.music.tracker` (cleanly separated into `api`, `core.*`, `codec`, `io`, `adapter`, `examples`, `benchmarks`).
3. **Zero Third-Party Runtime Dependencies**: `implementation` / `api` configurations remain empty. Only `testImplementation` uses JUnit Jupiter 5.10.2.
4. **Host Decoupling**: Core engine converts musical data + control events into interleaved or planar Stereo Float32 PCM (`render(left, right, offset, frames)`). Audio device playback and game/host integration live strictly outside `core`.

## Consequences

- Minimal JAR footprint and trivial embedding into any Java 21+ host.
- Hand-written lightweight codec/parser/DSP primitives instead of external dependencies, keeping every algorithm verifiable and allocation-free.
