# WillowTracker · Minecraft 客户端内置集成手册（Agent 交接版）

> **目标读者**：负责将 WillowTracker 嵌入 Minecraft 模组（如 CRH / 真理之书，或任意 Forge / NeoForge / Fabric 客户端模组）的 AI Agent 与开发者。
>
> **文档版本**：1.0 · 2026-12-13（基于 WillowTracker 6 模块架构与 ADR-007 实际源码核验）
>
> **核心原则**：Core 是解释器，WTK 是音乐，Editor 是创作工具，Minecraft 客户端是 Host。

---

## 0. 给执行 Agent 的硬约束（红线清单）

在动手写任何一行 Minecraft 模组代码前，**必须严格遵守以下红线**：

1. **最小依赖原则（绝对禁止引入桌面/工具模块）**
   - 模组 **只能** 依赖以下 3 个纯 Java 模块（仅依赖 `java.base`，零 `java.desktop`，零第三方库，零 JNI）：
     - `willowtracker-model`
     - `willowtracker-core`
     - `willowtracker-codec`
   - **绝对禁止** 将 `willowtracker-editor`、`willowtracker-audio-javasound`、`willowtracker-tools` 打入 Minecraft 模组 JAR（不得带入 Swing、JavaSound、macOS `.dylib`、示例歌曲或任何歌曲专用 Java 代码）。
2. **宿主与引擎职责隔离**
   - 游戏业务规则（例如「真理之书」哪条物理定律对应哪条总线、何时暂停、何时切换曲目、如何与 MC 音量联动）**必须全部写在 Minecraft 模组侧**，严禁反向修改 `willowtracker-core` 塞入 Minecraft 或 CRH 业务代码。
   - `PrismriverEngine` 保持独立，**不与 WillowTracker 强合并**；若同一模组同时使用两者，在宿主混音或音频管理层协调输出与音量。
3. **严格线程契约（SPSC）与零分配音频路径**
   - `TrackerPlayer` 的控制方法（`play` / `pause` / `stop` / `seekToTick` / `setBusGain` / `BusHandle.setHostGain` / `ParameterControl.*`）底层是 **单生产者-单消费者（SPSC）无锁环缓冲**。
   - 如果游戏侧存在多个控制来源（UI 点击线程、网络包处理线程、ClientTick 线程），**必须在宿主侧显式串行化**（统一投递到 Minecraft Client 主线程，或使用同一把宿主轻量锁包裹生产者调用），**绝对禁止** 多线程无保护并发写入 `TrackerPlayer`。
   - 调用 `TrackerPlayer.render(left, right, offset, frames)` 的音频拉流线程必须唯一，且每次迭代 **禁止** `new` 缓冲区、禁止解码 WTK、禁止调用 `TrackerCompiler.compile()`、禁止执行文件 I/O。
4. **Java 版本与 Minecraft 兼容性先核验**
   - WillowTracker 当前 `options.release.set(17)`（**Java 17** 字节码），原生兼容 **Minecraft 1.20.1（Java 17）** 以及 **Minecraft 1.20.5+ / 1.21+（Java 21+）**。
   - 若目标环境低于 Java 17（例如旧版 Minecraft 1.16.5 / Java 8），**不得假定可直接运行**，请先与维护者确认兼容方案。
5. **版权与安全边界**
   - WTK 文件是纯声明式数据，Core 不会执行任意 Java 类或脚本。所有公开测试/示例使用原创 `.wtk`；第三方授权曲目由模组维护者按实际授权独立打包部署。
6. **实事求是汇报验证边界**
   - 仅运行 JUnit 无头测试时，不得宣称已在 Minecraft 实机客户端验证；实机音频、资源重载与设备热切换须单独标注实际测试结果。

---

## 1. Gradle 依赖接入与打包配置

### 1.1 先从 WillowTracker 仓库产出并校验 3 个最小 JAR

在 WillowTracker 仓库根目录执行：

```bash
./gradlew :willowtracker-model:jar :willowtracker-core:jar :willowtracker-codec:jar verifyModuleBoundaries
```

产物位于：
- `willowtracker-model/build/libs/willowtracker-model-0.1.0-SNAPSHOT.jar`
- `willowtracker-core/build/libs/willowtracker-core-0.1.0-SNAPSHOT.jar`
- `willowtracker-codec/build/libs/willowtracker-codec-0.1.0-SNAPSHOT.jar`

`verifyModuleBoundaries` 会自动运行 `jdeps` 与 JAR 扫描，保证这 3 个 JAR 不含 `java.desktop`、`javax.sound`、原生动态库或歌曲专用类。

### 1.2 在 Minecraft 模组中引入（三种推荐方式）

#### 方案 A：Gradle Composite Build（本地联调最推荐）

在 Minecraft 模组的 `settings.gradle(.kts)` 中加入：

```kotlin
includeBuild("../WillowTracker")
```

**NeoForge / Forge（Jar-in-Jar）**：
```kotlin
dependencies {
    implementation("willow.music.tracker:willowtracker-core:0.1.0-SNAPSHOT")
    implementation("willow.music.tracker:willowtracker-codec:0.1.0-SNAPSHOT")
    // willowtracker-model 会由 core/codec 的 api 依赖自动传递，但 JarJar 需显式打入全部 3 个：
    jarJar("willow.music.tracker:willowtracker-model:0.1.0-SNAPSHOT")
    jarJar("willow.music.tracker:willowtracker-core:0.1.0-SNAPSHOT")
    jarJar("willow.music.tracker:willowtracker-codec:0.1.0-SNAPSHOT")
}
```

**Fabric Loom（JiJ `include`）**：
```kotlin
dependencies {
    implementation("willow.music.tracker:willowtracker-core:0.1.0-SNAPSHOT")
    implementation("willow.music.tracker:willowtracker-codec:0.1.0-SNAPSHOT")
    include("willow.music.tracker:willowtracker-model:0.1.0-SNAPSHOT")
    include("willow.music.tracker:willowtracker-core:0.1.0-SNAPSHOT")
    include("willow.music.tracker:willowtracker-codec:0.1.0-SNAPSHOT")
}
```

#### 方案 B：直接本地 `libs/` 目录引入（无跨仓库路径依赖）

将上述 3 个 JAR 复制到模组 `libs/` 目录，并通过 `implementation(files(...))` + `jarJar` / `include` / `shadow`（注意如使用 Shadow，可 relocate 到 `<mod_pkg>.shaded.willowtracker` 或保留原包名，因为无第三方冲突依赖）。

### 1.3 打包产物检查清单

打包模组最终 JAR 后，建议执行自检：

```bash
jar tf build/libs/your-mod.jar | grep -iE "editor|javasound|veridis|\.dylib|\.dll|\.so"
```

**期望输出为空**（确认未误打入桌面端、JavaSound 适配器、原生库或参考曲资产）。

---

## 2. WillowTracker 公共 API 精确契约速查

以下全部签名均与 WillowTracker 当前源码精确一致（切勿臆造不存在的方法）：

### 2.1 四层数据与运行生命周期

```text
.wtk bytes (Minecraft ResourceManager / Mod Asset)
      │  WtkCodec.decode(bytes)                 [异步 IO 线程，单次通用解码]
      ▼
ModuleData (不可变持久化定义)
      │  TrackerCompiler.compile(module, cfg)   [异步/后台线程，生成程序化 PCM、编译时间轴与参数槽位]
      ▼
CompiledModule (只读、线程安全，可被多个 TrackerPlayer 并发共享)
      │  TrackerEngine.create(compiled, cfg)    [非音频线程，分配独立 Voice/DSP/RNG/SPSC 队列]
      ▼
TrackerPlayer (音频拉流线程独占 render()；单一串行控制线程调用 play/pause/stop/seek/bus/param)
      │  player.render(left, right, 0, frames)  [音频线程，稳态 0 B 堆分配]
      ▼
Minecraft OpenAL Streamer / Host Audio Mixer
```

### 2.2 核心类与精确方法签名

| 类 | 关键方法 | 调用线程 | 说明 |
|---|---|---|---|
| `willow.music.tracker.codec.WtkCodec` | `static ModuleData decode(byte[] bytes)` | 后台/加载线程 | 单次通用解码（v1–v6），严禁隐式注入歌曲模板 |
| | `static boolean hasBusEffectsChunk(byte[] bytes)` | 后台/加载线程 | 探测是否包含 `BFX1` 效果链 |
| `willow.music.tracker.api.RuntimeConfig` | `RuntimeConfig.builder()`<br>`.sampleRate(int)`（默认 `48_000`）<br>`.internalBlockSize(int)`（默认 `256`）<br>`.maxTracks(int)`（默认 `64`）<br>`.maxVoices(int)`（默认 `128`）<br>`.maxBuses(int)`（默认 `16`）<br>`.strictVoiceBudget(boolean)`（默认 `false`）<br>`.respectModuleRenderIntent(boolean)`（默认 `true`）<br>`.build()` | 任意非音频线程 | 宿主运行配置，与曲目级 `RenderIntent` 解耦 |
| `willow.music.tracker.api.TrackerCompiler` | `static CompiledModule compile(ModuleData, RuntimeConfig)` | 后台/加载线程 | 校验预算、确定性生成 `GENR` 程序化采样、编译时间轴/自动化/参数槽位 |
| `willow.music.tracker.api.CompiledModule` | `ModuleData sourceModule()`<br>`RenderIntent renderIntent()`<br>`int sampleRate()`<br>`String profileKey()` | 任意线程（只读） | 可按 `(ResourceLocation, sampleRate)` 长期缓存并复用 |
| `willow.music.tracker.api.TrackerEngine` | `static TrackerPlayer create(CompiledModule, RuntimeConfig)` | 后台/主线程 | 构造独占运行态的 `TrackerPlayer` |
| `willow.music.tracker.api.TrackerPlayer` | `void render(float[] left, float[] right, int offset, int frames)` | **唯一音频线程** | 覆写 `[offset, offset+frames)` 立体声 Float32 PCM，稳态 `0 B` 分配 |
| | `void play()` / `pause()` / `stop()` / `seekToTick(long)` | **单一控制线程** | SPSC 非阻塞入队；`stop()` 重置到 tick 0 并清零 Voice/DSP |
| | `BusHandle bus(String busIdOrName)` | **单一控制线程** | 按稳定 Bus ID 或名称获取总线句柄（不存在抛 `IllegalArgumentException`） |
| | `int getBusIndex(String busIdOrName)` | 任意线程 | 不存在返回 `-1`（适合做可选总线探测） |
| | `int resolveParameterSlot(ParameterTarget)` | 非音频线程 | 将稳定 `ParameterTarget` 解析为整型槽位（`-1` 表示不存在） |
| | `boolean setParameter(int slot, float value, float rampMs)` | **单一控制线程** | 零字符串查找、零分配的实时参数更新 |
| | `boolean setTrackGain(int, float)`<br>`boolean setTrackPan(int, float)`<br>`boolean setTrackFilterCutoff(int, float)`<br>`boolean clearTrackFilterCutoffOverride(int)`<br>`boolean setBusWidth(int, float, boolean)`<br>`boolean setEffectWet(int busIdx, int fxIdx, float wet)` | **单一控制线程** | 实时平滑热更新，不重启播放与音频设备 |
| | `boolean isPlaying()` / `isFinished()`<br>`long getCurrentSampleFrame()` / `getCurrentTick()`<br>`int getActiveVoiceCount()` / `getSampleRate()` | 任意线程（`volatile` 读） | 轻量可观测状态 |
| | `PlayerDiagnostics diagnostics()` | UI/调试线程 | 可选诊断视图（`getDroppedCommandCount()`, `getCoalescedCommandCount()`, `blockTimings()`） |
| `willow.music.tracker.api.BusHandle` | `void setHostGain(float targetGain, float rampMs)`<br>`void setStereoWidth(float width, boolean immediate)`<br>`String id()` / `String name()` / `int index()` / `float currentGain()` | **单一控制线程** | `targetGain` 范围 `[0.0, 2.0]`，`rampMs >= 0`；与曲内 `BUS_GAIN` 自动化严格乘算隔离 |

---

## 3. Minecraft 资源组织与异步加载方案

### 3.1 资源路径约定

将自包含 `.wtk` 放入模组资源包目录：

```text
src/main/resources/assets/<modid>/
└── music/
    └── book_of_truth.wtk
```

> **提示**：`.wtk` 内部已自包含音色、程序化鼓组配方（`GENR`）、采样（`SAMP`）、总线效果链（`BFX1`）、自动化（`AUTO`/`AUT2`）、循环范围与母带渲染意图（`MAST`），不依赖任何外部相对路径或 Java 编曲类。

### 3.2 异步解码与 `CompiledModule` 缓存模板

```java
package com.example.mod.client.audio;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import willow.music.tracker.api.CompiledModule;
import willow.music.tracker.api.RuntimeConfig;
import willow.music.tracker.api.TrackerCompiler;
import willow.music.tracker.codec.WtkCodec;
import willow.music.tracker.core.sequencer.ModuleData;

import java.io.InputStream;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;

/**
 * 线程安全的 WTK 编译缓存。在资源重载（F3+T）或切场景时清空并后台异步预编译。
 */
public final class WtkModuleRepository {

    private static final Logger LOGGER = LoggerFactory.getLogger(WtkModuleRepository.class);

    private final Map<ResourceLocation, CompiledModule> cache = new ConcurrentHashMap<>();

    public void clearCache() {
        cache.clear();
    }

    public CompletableFuture<Optional<CompiledModule>> loadAsync(
            ResourceManager resourceManager,
            ResourceLocation location,
            RuntimeConfig runtimeConfig,
            Executor backgroundExecutor) {

        CompiledModule cached = cache.get(location);
        if (cached != null && cached.sampleRate() == runtimeConfig.sampleRate()) {
            return CompletableFuture.completedFuture(Optional.of(cached));
        }

        return CompletableFuture.supplyAsync(() -> {
            Optional<Resource> resOpt = resourceManager.getResource(location);
            if (resOpt.isEmpty()) {
                LOGGER.warn("WTK music resource not found: {}", location);
                return Optional.empty();
            }
            try (InputStream in = resOpt.get().open()) {
                byte[] bytes = in.readAllBytes();
                ModuleData module = WtkCodec.decode(bytes);
                CompiledModule compiled = TrackerCompiler.compile(module, runtimeConfig);
                cache.put(location, compiled);
                return Optional.of(compiled);
            } catch (Exception ex) {
                // 恶意/损坏/超预算 WTK 绝不能导致客户端崩溃
                LOGGER.error("Failed to decode or compile WTK resource {}", location, ex);
                return Optional.empty();
            }
        }, backgroundExecutor);
    }
}
```

---

## 4. Minecraft 音频后端对接方案

Minecraft 客户端自带 LWJGL OpenAL（`org.lwjgl.openal.AL10` / `ALC10`）。**强烈推荐方案 A（独立 OpenAL 流式 Source）**，因为：
1. 跨 Forge / NeoForge / Fabric 及 MC 1.20.5–1.21.x API 最稳定（直接用 LWJGL `AL10`，几乎不受原版 `SoundEngine` 私有字段变动影响）。
2. 可精确控制缓冲区大小与队列水位，兼顾抗游戏帧率卡顿与 500 ms 总线淡变低延迟响应。
3. 可独立于原版 `Channel` 池运行，不会因为周围大量爆炸/脚步音效占满 247 个普通 OpenAL 通道而被踢掉。

### 4.1 推荐方案 A：LWJGL OpenAL 零分配流式播放器模板

> **关键设计参数**：
> - 采样率：`48_000 Hz`（或启动时通过 `ALC10.alcGetInteger(device, ALC10.ALC_FREQUENCY)` 获取当前 OpenAL 混音采样率并传入 `RuntimeConfig`）
> - 缓冲区：`BUFFER_COUNT = 5`，每块 `CHUNK_FRAMES = 1024`（`~21.3 ms/块`，总缓冲 `~106 ms`；在流畅与 500 ms 淡变响应间取得最佳平衡）
> - PCM 格式：`AL_FORMAT_STEREO16`，**原生小端字节序**（`ByteOrder.nativeOrder()`），带限幅 clamp 与 `0 B` 稳态堆分配。

```java
package com.example.mod.client.audio;

import org.lwjgl.openal.AL10;
import org.lwjgl.openal.ALC10;
import org.lwjgl.system.MemoryUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import willow.music.tracker.api.TrackerPlayer;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 面向 Minecraft LWJGL OpenAL 的零分配立体声流式驱动器。
 *
 * <p>线程归属：
 * <ul>
 *   <li>唯一内部守护线程调用 {@code player.render(...)} 并向 OpenAL 队列送入 PCM16 数据。</li>
 *   <li>外部仅通过 {@link #setOutputGain(float)}、{@link #setPaused(boolean)}、{@link #close()} 交互。</li>
 * </ul>
 */
public final class WillowOpenAlStreamer implements AutoCloseable {

    private static final Logger LOGGER = LoggerFactory.getLogger(WillowOpenAlStreamer.class);

    public static final int DEFAULT_BUFFER_COUNT = 5;
    public static final int DEFAULT_CHUNK_FRAMES = 1024; // ~21.3 ms @ 48 kHz

    private final TrackerPlayer player;
    private final int sampleRate;
    private final int bufferCount;
    private final int chunkFrames;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile boolean paused = false;
    private volatile float outputGain = 1.0f; // 由 Minecraft SoundSource.MUSIC * MASTER 驱动
    private volatile Throwable failure;

    private Thread workerThread;

    public WillowOpenAlStreamer(TrackerPlayer player) {
        this(player, DEFAULT_BUFFER_COUNT, DEFAULT_CHUNK_FRAMES);
    }

    public WillowOpenAlStreamer(TrackerPlayer player, int bufferCount, int chunkFrames) {
        this.player = Objects.requireNonNull(player, "player");
        this.sampleRate = player.getSampleRate();
        this.bufferCount = Math.max(3, bufferCount);
        this.chunkFrames = Math.max(256, chunkFrames);
    }

    /** 建议由 ClientTick 每帧更新：mc.options.getSoundSourceVolume(MUSIC) * MASTER。 */
    public void setOutputGain(float gain) {
        this.outputGain = Float.isFinite(gain) ? Math.max(0.0f, Math.min(1.0f, gain)) : 0.0f;
    }

    public void setPaused(boolean paused) {
        this.paused = paused;
    }

    public boolean isRunning() {
        return running.get();
    }

    public Throwable failure() {
        return failure;
    }

    public synchronized void start() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        failure = null;
        workerThread = new Thread(this::streamLoop, "WillowTracker-OpenAL-Stream");
        workerThread.setDaemon(true);
        workerThread.setPriority(Thread.NORM_PRIORITY + 1);
        workerThread.start();
    }

    private void streamLoop() {
        int source = 0;
        int[] buffers = new int[bufferCount];
        float[] left = new float[chunkFrames];
        float[] right = new float[chunkFrames];
        // 16-bit Stereo = 4 bytes/frame，使用 off-heap Direct ByteBuffer，退出时显式释放
        ByteBuffer pcmBuf = MemoryUtil.memAlloc(chunkFrames * 4).order(ByteOrder.nativeOrder());
        int[] unqueueTmp = new int[1];

        try {
            // 检查 OpenAL Context 是否有效（避免无声卡或正在 reload SoundEngine 时崩溃）
            if (ALC10.alcGetCurrentContext() == 0L) {
                throw new IllegalStateException("No active OpenAL context available");
            }

            source = AL10.alGenSources();
            AL10.alSourcei(source, AL10.AL_SOURCE_RELATIVE, AL10.AL_TRUE);
            AL10.alSource3f(source, AL10.AL_POSITION, 0.0f, 0.0f, 0.0f);
            AL10.alSourcef(source, AL10.AL_ROLLOFF_FACTOR, 0.0f);
            AL10.alSourcef(source, AL10.AL_GAIN, outputGain);

            for (int i = 0; i < bufferCount; i++) {
                buffers[i] = AL10.alGenBuffers();
                fillAndUpload(buffers[i], left, right, pcmBuf);
            }
            AL10.alSourceQueueBuffers(source, buffers);
            AL10.alSourcePlay(source);

            float lastGain = outputGain;
            boolean wasPaused = false;

            while (running.get()) {
                // 若 OpenAL Context 在 SoundEngine.reload() 时被销毁，立即安全退出
                if (ALC10.alcGetCurrentContext() == 0L) {
                    LOGGER.warn("OpenAL context lost; stopping WillowTracker stream");
                    break;
                }

                float g = outputGain;
                if (g != lastGain) {
                    AL10.alSourcef(source, AL10.AL_GAIN, g);
                    lastGain = g;
                }

                boolean p = paused;
                if (p != wasPaused) {
                    if (p) {
                        AL10.alSourcePause(source);
                    } else {
                        AL10.alSourcePlay(source);
                    }
                    wasPaused = p;
                }

                if (p) {
                    Thread.sleep(10L);
                    continue;
                }

                int processed = AL10.alGetSourcei(source, AL10.AL_BUFFERS_PROCESSED);
                if (processed > 0) {
                    while (processed-- > 0 && running.get()) {
                        AL10.alSourceUnqueueBuffers(source, unqueueTmp);
                        int bufId = unqueueTmp[0];
                        fillAndUpload(bufId, left, right, pcmBuf);
                        AL10.alSourceQueueBuffers(source, bufId);
                    }
                    // 关键防坑：如果发生欠载导致 OpenAL 进入 AL_STOPPED，重新补齐后必须再次 alSourcePlay！
                    int state = AL10.alGetSourcei(source, AL10.AL_SOURCE_STATE);
                    if (state != AL10.AL_PLAYING && running.get() && !paused) {
                        AL10.alSourcePlay(source);
                    }
                } else {
                    Thread.sleep(5L);
                }
            }
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        } catch (Throwable t) {
            failure = t;
            LOGGER.error("WillowTracker OpenAL stream terminated with error", t);
        } finally {
            running.set(false);
            if (ALC10.alcGetCurrentContext() != 0L) {
                if (source != 0) {
                    AL10.alSourceStop(source);
                    int queued = AL10.alGetSourcei(source, AL10.AL_BUFFERS_QUEUED);
                    while (queued-- > 0) {
                        AL10.alSourceUnqueueBuffers(source, unqueueTmp);
                    }
                    AL10.alDeleteSources(source);
                }
                for (int b : buffers) {
                    if (b != 0) AL10.alDeleteBuffers(b);
                }
            }
            MemoryUtil.memFree(pcmBuf);
        }
    }

    private void fillAndUpload(int bufferId, float[] left, float[] right, ByteBuffer pcmBuf) {
        player.render(left, right, 0, chunkFrames);
        pcmBuf.clear();
        for (int i = 0; i < chunkFrames; i++) {
            float l = left[i];
            float r = right[i];
            short sl = floatToPcm16(l);
            short sr = floatToPcm16(r);
            pcmBuf.putShort(sl);
            pcmBuf.putShort(sr);
        }
        pcmBuf.flip();
        AL10.alBufferData(bufferId, AL10.AL_FORMAT_STEREO16, pcmBuf, sampleRate);
    }

    private static short floatToPcm16(float sample) {
        if (!Float.isFinite(sample)) return 0;
        float clamped = Math.max(-1.0f, Math.min(1.0f, sample));
        return (short) Math.round(clamped * 32767.0f);
    }

    @Override
    public synchronized void close() {
        running.set(false);
        Thread t = workerThread;
        workerThread = null;
        if (t != null && t != Thread.currentThread()) {
            t.interrupt();
            try {
                t.join(1500L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
```

> **关于 OpenAL Context 线程安全提示**：
> LWJGL OpenAL 的 `AL10` 调用绑定到当前进程（或线程局部）的 ALC Context。大多数桌面 OpenAL-Soft 实现采用全局 Current Context（Minecraft 启动 `Library.init()` 后设置），因此后台流线程可正常调用 `alBufferData` / `alSourceQueueBuffers`。但当用户在 Minecraft 设置里 **切换音频设备或按 `F3+T` 重载声音引擎** 时，`Library.cleanup()` 会销毁旧 Context，**必须在 `SoundEngine` 重载前关闭旧 `WillowOpenAlStreamer`，重载完成后再重新创建**（详见第 6 节生命周期矩阵）。
>
> 如果目标平台/模组要求所有 `AL10` 调用必须在 `SoundEngineExecutor` 单线程上执行（更严格），可以将 `WillowOpenAlStreamer` 改为：后台线程只负责把 `TrackerPlayer.render` 写入无锁 PCM 队列，由 `SoundEngineExecutor` 或 `ClientTick` 定时做 `alSourceUnqueueBuffers` / `alBufferData` / `alSourceQueueBuffers`。

### 4.2 可选方案 B：包装为原版 `net.minecraft.client.sounds.AudioStream`

若模组希望直接交由原版 `SoundManager` 调度（自动继承原版音乐分类静音与设备重载），可实现 `AudioStream`（注意：Minecraft 原版接口签名随 1.20 / 1.21 小版本略有差异，请以目标工程实际反编译源码为准）：
- `getFormat()` 返回 `new AudioFormat(player.getSampleRate(), 16, 2, true, false)`（48 kHz 16-bit Signed Little-Endian Stereo）。
- `read(int size)` 分配/复用指定字节数的 `ByteBuffer`，按 `size / 4` frames 调用 `player.render(...)` 并编码 PCM16。
- `close()` 调用 `player.stop()`。

**局限**：原版 `AudioStream` 默认预缓冲较大（约 1 秒），会导致 500 ms 总线淡入淡出存在明显听觉滞后；因此对「真理之书」这类交互混音场景，**优先推荐方案 A（~100 ms OpenAL 环形队列）**。

### 4.3 与 PrismriverEngine 的协调方式

- 两者保持完全独立，无编译期互依赖。
- **共存策略（二选一）**：
  1. **独立 OpenAL Source + 宿主音乐调度器**：CRH 客户端维护统一的 `ModMusicCoordinator`；播放 WillowTracker 曲目时通知原版 `MusicManager` / `PrismriverEngine` 淡出或静音，避免两首 BGM 叠音。
  2. **统一宿主软件混音器**：若 CRH 已有自建软件混音回调，在同一音频线程依次调用 `willowPlayer.render(bufL, bufR, 0, frames)` 与 PrismriverEngine 渲染后线性叠加限幅输出。

---

## 5. CRH「真理之书」五总线交互混音控制器模板

完整演示：**稳定 Bus ID 绑定 + SPSC 生产者串行化 + 500 ms 平滑淡变 + 全静音不断拍 + 可选实时参数热更新**。

```java
package com.example.mod.client.audio;

import willow.music.tracker.api.BusHandle;
import willow.music.tracker.api.CompiledModule;
import willow.music.tracker.api.RuntimeConfig;
import willow.music.tracker.api.TrackerEngine;
import willow.music.tracker.api.TrackerPlayer;
import willow.music.tracker.model.ParameterRegistry;
import willow.music.tracker.model.ParameterTarget;

import java.util.EnumMap;
import java.util.Map;

/**
 * CRH「真理之书」音乐控制器（严格宿主侧实现，Core 零游戏逻辑）。
 *
 * <p>所有修改控制指令的方法均通过 {@code controlLock} 串行化，满足 TrackerPlayer 严格 SPSC 契约。
 */
public final class BookOfTruthMusicController implements AutoCloseable {

    /** 物理定律分组与曲目稳定 Bus ID 的映射（由 CRH 维护者自定义，Core 不固定 5 条）。 */
    public enum PhysicalLawGroup {
        MELODY("melody"),
        HARMONY("harmony"),
        BASS("bass"),
        MODULATION("modulation"),
        RHYTHM("rhythm");

        private final String busId;

        PhysicalLawGroup(String busId) {
            this.busId = busId;
        }

        public String busId() {
            return busId;
        }
    }

    public static final float DEFAULT_FADE_MS = 500.0f;

    private final Object controlLock = new Object();
    private final TrackerPlayer player;
    private final WillowOpenAlStreamer streamer;
    private final Map<PhysicalLawGroup, BusHandle> handles = new EnumMap<>(PhysicalLawGroup.class);
    private final Map<PhysicalLawGroup, Boolean> modifiedStates = new EnumMap<>(PhysicalLawGroup.class);
    private final int optionalCutoffSlot;

    public BookOfTruthMusicController(CompiledModule compiled, RuntimeConfig runtimeConfig) {
        this.player = TrackerEngine.create(compiled, runtimeConfig);
        for (PhysicalLawGroup group : PhysicalLawGroup.values()) {
            modifiedStates.put(group, false);
            // 仅绑定曲目中存在的总线，增强对不同编曲结构的容错
            if (player.getBusIndex(group.busId()) >= 0) {
                handles.put(group, player.bus(group.busId()));
            }
        }
        // 示例：预绑定可选实时滤波器截止频率槽位（若曲目存在该稳定 ID 轨道）
        this.optionalCutoffSlot = player.resolveParameterSlot(
                ParameterTarget.track("trk_arp", ParameterRegistry.TRACK_FILTER_CUTOFF));
        this.streamer = new WillowOpenAlStreamer(player);
    }

    public void start() {
        synchronized (controlLock) {
            player.play();
            streamer.start();
        }
    }

    /**
     * 真理之书修改/恢复某条物理定律时调用：
     * modified = true -> 对应总线 500 ms 平滑淡出至 0.0f；
     * modified = false -> 500 ms 平滑淡入恢复至 1.0f（不断拍、不重启）。
     */
    public void onLawModified(PhysicalLawGroup group, boolean modified) {
        synchronized (controlLock) {
            modifiedStates.put(group, modified);
            BusHandle handle = handles.get(group);
            if (handle != null) {
                handle.setHostGain(modified ? 0.0f : 1.0f, DEFAULT_FADE_MS);
            }
        }
    }

    /** 一次性同步全部物理定律状态（例如刚打开界面或收到服务端全量状态包时）。 */
    public void syncAllLaws(Map<PhysicalLawGroup, Boolean> states, float rampMs) {
        synchronized (controlLock) {
            for (PhysicalLawGroup group : PhysicalLawGroup.values()) {
                boolean mod = states.getOrDefault(group, false);
                modifiedStates.put(group, mod);
                BusHandle handle = handles.get(group);
                if (handle != null) {
                    handle.setHostGain(mod ? 0.0f : 1.0f, rampMs);
                }
            }
        }
    }

    /** 可选：根据界面或世界状态实时平滑调节预绑定参数（零分配、不重启设备）。 */
    public void setOptionalFilterCutoffHz(float cutoffHz) {
        if (optionalCutoffSlot < 0) return;
        synchronized (controlLock) {
            player.setParameter(optionalCutoffSlot, cutoffHz, 6.0f);
        }
    }

    /** 每 ClientTick 调用一次，联动 Minecraft 音乐与主音量，以及暂停状态。 */
    public void onClientTick(float mcMusicVolume, float mcMasterVolume, boolean shouldPause) {
        streamer.setOutputGain(mcMusicVolume * mcMasterVolume);
        streamer.setPaused(shouldPause);
    }

    public boolean isHealthy() {
        return streamer.isRunning() && streamer.failure() == null;
    }

    @Override
    public void close() {
        synchronized (controlLock) {
            streamer.close();
            player.stop();
        }
    }
}
```

### 语义保证（已在 WillowTracker Core 单元测试验证）
- **乘算隔离**：最终总线输出 = `BusDSP(tracks) × HostGain × AutomationGain`。宿主将某总线设为 `0.0f` 后，歌曲内置 `BUS_GAIN` 自动化**绝对无法覆盖静音**。
- **全静音不断拍**：全部 5 条总线宿主增益降为 `0.0f` 后，立体声输出为严格 `0.0f`（零混响/延迟尾音泄漏），但音序器时钟、包络与总线 DSP LFO 持续推进；恢复任意定律时平滑淡入且拍点精确对齐。

---

## 6. Minecraft 客户端生命周期与释放矩阵

| Minecraft 客户端事件 | 必须执行的操作 | 常见后果（若遗漏） |
|---|---|---|
| **打开真理之书 / 进入场景** | 通过 `WtkModuleRepository.loadAsync(...)` 异步加载编译，完成后在 Client 主线程创建 `BookOfTruthMusicController` 并 `syncAllLaws(..., 0f)` 再 `start()` | 主线程阻塞掉帧；进入界面瞬间未修改定律的声部闪响一下才淡出 |
| **离开真理之书 / 切回普通场景** | 若需淡出，先将所有总线淡出或降低 `outputGain` 后调用 `controller.close()` | 后台线程与 OpenAL Source 持续泄漏 |
| **退出世界 / 断开服务器** (`LoggingOut` / `DISCONNECT`) | 立即调用 `controller.close()`，清空当前播放实例（`CompiledModule` 缓存可保留） | 回到主菜单音乐仍在后台播放 |
| **按 `F3+T` 资源重载** (`PreparableReloadListener`) | **先** `controller.close()`，**再** `repository.clearCache()`；若界面仍开则重新异步加载并恢复当前定律映射 | 资源包覆盖的新 `.wtk` 不生效，或 OpenAL Context 重建导致异常 |
| **切换系统声卡 / `SoundEngine.reload()`** | 监听声音引擎重载（或检测 `controller.isHealthy() == false`）：`close()` 旧 streamer，基于已有 `CompiledModule` 重建并 `seekToTick(lastTick)` 续播 | 切换耳机/音箱后永久无声或 `AL_INVALID_NAME` |
| **打开 ESC 暂停菜单**（单人模式） | `streamer.setPaused(mc.isPaused())`（或按游戏设计决定界面音乐是否继续） | 暂停时音乐不同步 |
| **退出游戏** (`Minecraft.close()`) | 确保调用 `controller.close()` 释放 Direct `ByteBuffer` 与后台线程 | JVM 退出挂起或原生内存泄漏警告 |

---

## 7. 常见坑与排查手册（Agent 避雷）

1. **坑 1：欠载后 OpenAL 永久沉默**
   - 当游戏发生严重 GC/加载卡顿导致全部 5 个 OpenAL Buffer 播完时，OpenAL 会自动把 Source 状态切为 `AL_STOPPED`。后续即使重新 `alSourceQueueBuffers`，**如果不显式再次调用 `AL10.alSourcePlay(source)`，声音将永远停在 `AL_STOPPED`**。上述 `WillowOpenAlStreamer` 已内置状态检查与自动续播。
2. **坑 2：PCM 字节序错误导致全屏刺耳白噪**
   - `ByteBuffer.allocateDirect(...)` 默认是 **Big-Endian**，而 Windows / Linux / macOS OpenAL 的 `AL_FORMAT_STEREO16` 要求 **原生字节序（Little-Endian）**！必须调用 `.order(ByteOrder.nativeOrder())`。
3. **坑 3：跨线程并发调用 `TrackerPlayer` 破坏 SPSC 队列**
   - 不要在 Netty 网络 IO 线程里直接调用 `player.bus(...).setHostGain(...)` 而同时在 UI 线程里调用 `player.stop()`。统一使用 `synchronized (controlLock)` 或 `Minecraft.getInstance().execute(...)` 串行化生产者。
4. **坑 4：采样率不匹配导致变调/变速**
   - `TrackerCompiler.compile(module, runtimeConfig)` 产出的 `CompiledModule` 绑定了 `runtimeConfig.sampleRate()`；传入 `AL10.alBufferData` 的采样率 **必须** 使用 `player.getSampleRate()`，严禁写死与 `RuntimeConfig` 不同的数值。
5. **坑 5：对缺失 `BFX1` 的历史 `.wtk` 误以为引擎丢了效果器**
   - `WtkCodec.decode(bytes)` 严格忠于文件内容，不会隐式猜测混音。如果旧工程缺少 `BFX1`，请先在离线环境用 `willowtracker-tools` 的 `LegacyMigrationTool.migrateLegacyWtkToSelfContained(...)` 升级成自包含 `.wtk` 后再放入模组资源包。
6. **坑 6：高频滑块或每帧更新淹没 `STOP`/`SEEK` 指令**
   - `WillowTrackerPlayer` 的 `CommandQueue` 已内置 75% 水位高频参数合并保护，但宿主侧仍应避免在值未变化时每帧重复发送相同参数；可通过 `player.diagnostics().getDroppedCommandCount()` 与 `getCoalescedCommandCount()` 监控。

---

## 8. 接入验收清单（交给下游 Agent 逐项勾选）

### 8.1 构建与离线自动化测试（无 Minecraft 窗口可运行）
- [ ] 模组仅依赖 `willowtracker-model`、`willowtracker-core`、`willowtracker-codec`；最终模组 JAR 中不含 `editor`、`javasound`、`tools`、`.dylib`/`.dll`/`.so` 与第三方未授权曲目。
- [ ] 单元测试加载模组内置 `.wtk` 字节，通过 `WtkCodec.decode` → `TrackerCompiler.compile` → `TrackerEngine.create` 渲染出有限且非零的 Float32 PCM。
- [ ] 单元测试验证目标曲目包含预期的稳定 Bus ID，且全总线 `setHostGain(0.0f, 500.0f)` 后输出严格 `0.0f`、时间轴继续前进、恢复后有音频输出。
- [ ] 单元测试验证多并发线程反复调用 `onLawModified` 不出现竞态或 `CommandQueue` 丢弃关键走带指令。

### 8.2 Minecraft 实机联调验收（需在真实客户端标注实测状态）
- [ ] 进入真理之书界面音乐正常起播，无明显卡顿、爆音或主线程卡死（验证异步加载）。
- [ ] 逐条修改与恢复 5 组物理定律：500 ms 平滑淡出/淡入自然，无混响/延迟尾音串轨泄漏。
- [ ] 5 条定律全部修改后完全静音；等待 10 秒后恢复任意定律，音乐不断拍且平滑淡入。
- [ ] 调节 Minecraft「主音量」与「音乐」滑块，实时联动生效。
- [ ] 按 `F3+T` 重载资源包、切换 Windows/macOS 系统默认音频输出设备，音乐无崩溃且能干净重启/恢复。
- [ ] 连续进出世界与开关真理之书 5 次，通过 `jstack` / VisualVM 确认无 `WillowTracker-OpenAL-Stream` 线程残留、无 DirectBuffer 持续增长。
