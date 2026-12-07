# WillowTracker

**WillowTracker** 是一个独立、可嵌入、**零第三方运行时依赖**的纯 Java 21 Tracker 音频引擎与 90 年代经典风格中文桌面音序器。

## 核心特性
- **零分配实时音频引擎**：48 kHz / 44.1 kHz 立体声 Float32 渲染，稳态 `0 B` 堆分配、`0 GC`，支持任意 Block Size 位级一致。
- **完整合成器套件**：6-OP PM/FM（完整 32 种 DX7 算法与 `.syx` 导入）、3-OSC 抗混叠减法合成器 + 零延迟反馈 TPT SVF 滤波器、高保真 4 点 Hermite 插值采样器与纯程序化打击乐。
- **5-Bus 严格隔离混音（ADR-005 方案 A）**：每条总线独立持有 DSP 链（Chorus / 8 级 Phaser / BPM 同步延迟 / FDN 混响 / EQ / 饱和 / 压缩），**宿主控制增益与自动化增益乘算分离**，支持 500 ms 平滑「定律淡入淡出」与严格 `0.0f` 零泄漏静音及真隔离 Stem 导出。
- **O(1) 稀疏状态检查点长距离 Seek & 严格 SPSC 命令队列**：加载期预计算稀疏状态检查点，任意长距离跳转零分配、亚毫秒完成；`CommandQueue` 明确单生产者-单消费者（SPSC）内存序与非阻塞溢出计数。
- **二进制 `.wtk` / 文本 `.wtk.txt` / 标准 MIDI `.mid` 编解码**。
- **90 年代经典风格中文桌面 Tracker（无 WebUI）**：致敬 FastTracker II / Impulse Tracker / ProTracker，具备 170 ms 预缓冲防爆音实时播放、竖向 64 行 × 10 通道居中滚屏步进矩阵、QWERTY 键盘弹奏录入（`Z-M / Q-U`）、实时双声道磷光示波器与 5-Bus 交互混音台。

## 快速运行
```bash
# 运行全量单元测试并打包独立零依赖 JAR
./gradlew test jar

# 启动 90 年代经典风格纯中文桌面 Tracker
./gradlew runEditor

# 运行 128 复音性能与零分配基准测试
./gradlew runBenchmarks

# 渲染原创 5-Bus 混音与独立分轨 WAV
./gradlew runM5Demo
```

## 开源许可与版权边界（ADR-006）
- **作者 / 贡献者**：[WillowKoishi](https://github.com/WillowKoishi/)
- **开源协议**：本项目引擎、DSP、编解码器、程序化合成预置、原创示例曲与桌面 Tracker 均采用 [MIT License](LICENSE)。
- **零母带采样原则**：所有音色均由纯 Java DSP 实时数学合成，不含任何外部录音切片或硬件 ROM 固件。
- **公开仓库版权边界**：详见 [ADR-006](docs/ADR/ADR-006-codec-and-reference-project-boundaries.md)。所有公开默认测试均基于原创示例曲；本地学习用的第三方旋律参考编排与渲染产物（`.wav` / `.mid` / `.mp3` / `.wtk`）均通过 `.gitignore` 严格隔离，公开发布前应仅保留原创作品与纯程序合成器预置。
