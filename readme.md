# MusicHud-TuneWeave

MusicHud TuneWeave 是由 [TuneWeave](https://github.com/MOPELotus/TuneWeave) 驱动的 Minecraft 音乐播放与同步项目，支持点歌、队列、歌词、HUD 和多人同步。

MusicHud TuneWeave is an independent AGPL-3.0-only fork of [MusicHud](https://github.com/Ephern/MusicHud), also derived from the former MusicHud-Paper implementation. It is not an official MusicHud release and does not guarantee API or protocol compatibility with upstream MusicHud.

## 支持范围

本分支提供 Minecraft **1.21.1** 的 Fabric 和 NeoForge 客户端模组，运行需要 Java 21。Paper、Velocity、BungeeCord 插件由 [plugin 分支](https://github.com/MOPELotus/MusicHud-TuneWeave/tree/plugin)构建。

群组服只在代理端安装对应插件，所有后端均不安装；独立 Paper 单服直接安装 Paper 插件。客户端仍需安装模组。详见[部署说明](docs/deployment.md)。

## 安装与音乐服务

1. 安装匹配 Minecraft 版本与加载器的 ModernUI；Fabric 还需要 Fabric API。
2. 将 `musichud-tuneweave-fabric-<version>+<mc-version>.jar` 或 `musichud-tuneweave-neoforge-<version>+<mc-version>.jar` 放入 mods 目录。
3. 在游戏内设置页下载或配置 TuneWeave；独立实例默认地址为 http://127.0.0.1:7832。

依赖版本以本分支 gradle.properties 和模组元数据为准。26.2 使用[配套 ModernUI 分支](https://github.com/MOPELotus/ModernUI-MC/releases)。TuneWeave 自动下载会校验 SHA-256，升级仅清理受管理的旧二进制，保留无关用户文件。

音乐平台凭据由客户端持有，不发送给 Minecraft 服务器。项目命名空间为 musichud_tuneweave，不能与上游 MusicHud 并装；配置和 Uni 数据使用独立目录，不自动迁移旧数据。

## 游戏 HUD 与布局预设

HUD 配置页使用预设浏览器和树形布局编辑器，支持子预设继承、独立副本、快速参数、撤销和重做。
本地布局位于游戏配置目录下的 `musichud_tuneweave/layout/`，不读取上游项目的布局目录。
已有 `default` 布局保留为独立本地预设及独立 UUID；损坏文件保留在原位置供恢复，不覆盖为新默认。
新安装默认使用 `horizontal`。TuneWeave 平台来源图标可通过 `platform` 元素和可见性条件配置。
歌词与文字使用 Scene 渲染，保留逐字高亮、翻译、溢出渐隐和跑马灯；停止或切换播放会话时立即退休旧歌词。
游戏 HUD 与页面背景共用背景实现，封面按一次解码、多尺寸派生管理；桌面 HUD 的独立接缝不影响游戏 HUD。


## 构建与测试

构建使用 JDK 25；1.21.1 分支的测试还需要 JDK 21。

```bash
./gradlew common:test fabric:build neoforge:build --rerun-tasks
```

Windows 使用 gradlew.bat。网络/下载集成测试默认不运行，可显式执行 common:test -PintegrationTests。产物位于 fabric/build/libs 和 neoforge/build/libs，使用不含 -sources/-dev-shadow 后缀的分发 JAR。

## 许可证与致谢

本项目遵循 [AGPL-3.0-only](license)（[本分支源码](https://github.com/MOPELotus/MusicHud-TuneWeave/tree/1.21.1)），保留上游作者及贡献者归属。Java 包名为 indi.mopelotus.musichud。
