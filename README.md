# WillowTracker

**WillowTracker** 是一个独立、可嵌入、**零第三方运行时依赖**的纯 Java 17+ 数据驱动 Tracker 音频引擎与 90 年代经典风格中文桌面音序器。

> Core 是解释器，WTK 是音乐，Editor 是创作工具，Host 是运行环境。

## Gradle 多模块架构（ADR-007）

| 模块 | 职责 | 运行时依赖 |
|---|---|---|
| `willowtracker-model` | 纯声明式数据模型（`ModuleData`、`BusDef`、`TrackDef`、`EffectSpec`、`FilterMode`、`ParameterSpec`、`ProceduralAssetSpec`、`RenderIntent`） | 仅 `java.base` |
| `willowtracker-core` | 纯 Java PCM 合成与渲染引擎、DSP 工厂、程序化资源加载期生成器、零分配 SPSC 参数热更新与公共无界面 API（`TrackerCompiler`、`CompiledModule`、`TrackerEngine`、`TrackerPlayer`、`BusHandle`） | `willowtracker-model`（零 `java.desktop`、零 JNI） |
| `willowtracker-codec` | 二进制 `.wtk`（v1–v6）、文本 `.wtk.txt`、`WtkCodec`、中性 MIDI 导入器、DX7 `.syx` / FC14 导入器、WAV 编码器 | `willowtracker-model`（零 `java.desktop`） |
| `willowtracker-audio-javasound` | `JavaSoundRealtimeAdapter`、`PcmRing` 与可选 macOS JNI Audio QoS（不可用自动降级） | `willowtracker-core` |
| `willowtracker-editor` | 90 年代经典风格纯中文 Swing 桌面 Tracker（含元数据驱动通用参数面板与不重启设备的实时参数热更新） | `core`、`codec`、`audio-javasound` |
| `willowtracker-tools` | CLI 离线渲染/转换工具、无界面宿主示例（`CrhHeadlessHostDemo`）、旧格式显式迁移工具、基准测试与原创/本地回归工具 | `core`、`codec`、`audio-javasound` |

## 核心特性
- **全数据驱动与单次通用解码**：打开 `.wtk` 仅执行一次通用解码，不再隐式注入歌曲专用混音模板；区分 `BFX1` 存在、明确空效果链与历史缺失 `BFX1` 的显式迁移语义。
- **独立可共享的编译产物**：`CompiledModule` 只读可跨多个 `TrackerPlayer` 并发共享；每个 `TrackerPlayer` 独占 Voice、DSP、RNG 与 SPSC 队列。
- **统一参数系统与实时热更新**：基于 `ParameterSpec` / `ParameterRegistry` 与稳定对象 ID 寻址（轨道重排、总线重命名不破坏自动化绑定），运行期编译为整型槽位零分配更新；常规参数（Track Gain/Pan/Cutoff、Bus Gain/Width、Effect Wet）不重启 JavaSound。
- **程序化资源与 Render Intent**：支持声明式程序化鼓组/扫频配方（加载/编译期确定性生成 PCM + 缓存 + 资源预算），并将作品级 `RenderIntent`（种子、Master Headroom、Limiter）与宿主 `RuntimeConfig` 解耦。
- **完整合成器与 5-Bus 隔离混音**：6-OP PM/FM（32 种 DX7 算法）、3-OSC 减法 + TPT SVF、Hermite 采样器、每总线独立 DSP 链与宿主/自动化增益乘算隔离。

## 无界面宿主最小接入示例（CRH / 游戏宿主）
```java
ModuleData module = WtkCodec.decode(wtkBytes);
CompiledModule compiled = TrackerCompiler.compile(module, RuntimeConfig.defaults());
TrackerPlayer player = TrackerEngine.create(compiled, RuntimeConfig.defaults());
player.play();
player.bus("melody").setHostGain(0.0f, 500.0f); // 平滑淡出，不重启播放
player.render(left, right, 0, frames);          // 音频线程，稳态 0 B 堆分配
```

## 快速运行与构建
```bash
# 独立构建零桌面依赖的 Core JAR 并执行 jdeps 边界门禁审计
./gradlew :willowtracker-core:check verifyModuleBoundaries

# 运行全模块检查与测试
./gradlew check

# 启动 90 年代经典风格纯中文桌面 Tracker
./gradlew runEditor

# 运行独立无界面宿主演示（从原创自包含 WTK 渲染并验证 5-Bus 静音协议）
./gradlew runHeadlessHostDemo

# 运行 128 复音性能与零分配基准测试
./gradlew runBenchmarks
```

## 开源许可与版权边界（ADR-006 / ADR-007）
- **作者 / 贡献者**：[WillowKoishi](https://github.com/WillowKoishi/)
- **开源协议**：本项目引擎、DSP、编解码器、原创示例与桌面 Tracker 均采用 [MIT License](LICENSE)。
- **架构与集成文档**：
  - [ADR-007：全数据驱动与多模块分离架构](docs/ADR/ADR-007-data-driven-core-editor-separation.md)
  - [Minecraft 客户端内置集成手册（Agent 交接版）](docs/MINECRAFT_INTEGRATION_HANDBOOK.md)
  - [ADR-006：编解码与版权边界](docs/ADR/ADR-006-codec-and-reference-project-boundaries.md)
