# 部署说明

| 使用方式 | 安装位置 |
| --- | --- |
| 单人游戏 | 客户端安装对应 Minecraft 版本和加载器的模组 |
| 独立 Fabric / NeoForge 模组服 | 客户端和服务器均安装匹配的模组；Fabric 服务器还需要 Fabric API |
| 独立 Paper 服务器 | 客户端安装模组，Paper 服务器安装 Paper 插件 |
| Velocity 群组服 | 客户端安装模组，只在 Velocity 代理安装 Velocity 插件 |
| BungeeCord 群组服 | 客户端安装模组，只在 BungeeCord 代理安装 BungeeCord 插件 |

**群组服的所有后端均不要安装本项目的插件或服务端模组，禁止代理端与后端双装。** 公共播放状态、队列和管理命令由代理持有；切换后端仍由同一代理协调播放。

Paper 会检查实际生效的代理转发配置并拒绝错误部署。Paper 插件及 Fabric / NeoForge 专用服模组会回应代理的存在性探测；客户端模组和单人内置服务器不回应此探测。代理会在进入后端和切服时检测冲突；发现双装后会提示并断开受影响的连接。请从所有后端移除本项目的插件或服务端模组，按服务器正常维护流程重新启动并连接。此检测不负责扫描离线后端，也不提供任意插件热重载支持。

公共播放协议现为 `3.0.0-alpha`，完整保留共享时间线的纳秒精度。升级时须同时更新客户端及负责公共播放的服务器模组或代理插件；旧 `2.x` 协议端会在握手时被拒绝。

自动连接最多尝试三次握手；手动连接仅尝试一次。断线、切世界或切换模式会取消旧连接的重试。支持队列请求通道的双方会返回加队接受结果及删队拒绝原因；旧端仍使用原单向通道，“已发送”不代表服务器已接受。队列结果超时不会重发操作，请先检查队列再决定是否重新提交。

## 客户端

Minecraft 1.21.x 使用 Java 21，26.x 使用 Java 25。客户端安装与游戏版本和加载器匹配的 MusicHud TuneWeave 和 [ModernUI Lumen 3.13.0.18](https://github.com/MOPELotus/ModernUI-MC-Lumen/releases/tag/v3.13.0.18)。Fabric 还需安装 Fabric API。Lumen 无需额外安装 Forge Config API Port。

普通版（`-universal.jar`）支持自定义字体。MiSans 版（`-universal-misans.jar`）提供字体安装和字重设置，安装缺失的字体后请重启游戏。两版只能选择一份，升级或切换时替换旧 JAR。完整版本表和其他兼容的 ModernUI 构建见 [README](../README.md#客户端依赖)。

在游戏内配置 TuneWeave。可选择自动下载，也可运行独立实例并配置地址（默认 http://127.0.0.1:7832）。音乐账号、Cookie 和 token 只保留在客户端；服务器及代理不运行 TuneWeave，也不保存音乐平台凭据。

## 服务器和代理

独立 Fabric / NeoForge 模组服使用与服务端 Minecraft 版本及加载器匹配的模组 JAR，放入 `mods` 目录。客户端仍按上面的依赖说明安装。专用服务器不安装 ModernUI、不启动 TuneWeave，也不配置音乐账号；它只协调客户端解析的公共播放会话。此方式与独立 Paper 插件服并列，不在同一服务端混装模组和插件。

从 plugin 分支构建与平台对应的 Paper、Velocity 或 BungeeCord JAR，放入对应平台的 plugins 目录。使用不含 -plain 或 -sources 后缀的部署 JAR。插件字节码目标为 Java 21；实际运行 Java 版本还须满足所用服务器或代理自身要求。

代理需要能解析后端发送的命令树。连接 1.21.1、1.21.6–1.21.11 或 26.1–26.2 的 NeoForge 后端时，如果代理报告命令参数解码失败，请检查代理对 NeoForge 命令参数的支持。

- Velocity 可在 NeoForge 后端使用 [Proxy Compatible Forge](https://modrinth.com/mod/proxy-compatible-forge) 的命令兼容功能。请核对其支持的游戏版本，并沿用服务器原有的身份转发设置。
- BungeeCord 需要兼容该代理的命令树适配方案，例如在后端向客户端发送命令提示时，将 NeoForge 的模组 ID 和枚举参数表示为原版单词参数。Velocity 的命令封装格式不适用于 BungeeCord。

如果 26.4 的 NeoForge 后端在切服时报告 `Duplicate handler name: neoforge:vanilla_filter`，请检查 `NetworkFilters.injectIfNecessary` 的堆栈。该错误在没有安装 MusicHud 的后端也会发生。联测时，BungeeCord 连接这个版本的 NeoForge 后端需要额外保护同一连接上的网络过滤器更新。服主应先在测试环境确认所用 NeoForge 构建或兼容组件能处理这一并发问题。

这些兼容组件由服主单独配置，发行包中不包含它们。MusicHud TuneWeave 在群组服中仍然只安装于代理层。

客户端和插件应使用相互匹配的 MusicHud TuneWeave 版本。项目命名空间为 musichud_tuneweave，与上游 MusicHud 不兼容，不能同时安装。配置和 Uni 数据使用本项目独立目录，不自动迁移上游旧数据。

### CurseForge client edition

The CF client only connects to a TuneWeave service installed and started outside the mod. It has no executable configuration, acquisition, automatic startup, child-process management or process-log controls. Enter the running service address in the client settings. CF connection preferences use `musichud_tuneweave-cf-server.toml`; switching editions preserves the standard edition’s local-process configuration. The first-use notice and version notifications link only to the [project homepage](https://github.com/MOPELotus/MusicHud-TuneWeave). The standard edition retains its complete TuneWeave management features.
