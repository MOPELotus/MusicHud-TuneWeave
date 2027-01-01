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

安装与 Minecraft 版本及 Fabric/NeoForge 匹配的 ModernUI 和 MusicHud TuneWeave 模组；Fabric 还需要 Fabric API。完整版本表和 ModernUI 下载路线见 [README](../README.md#客户端依赖)。1.21.9 / 1.21.10 / 1.21.11 / 26.2 / 26.3 配套 ModernUI 不需要 Forge Config API Port；其余表列版本的官方 ModernUI Fabric 构建仍需要对应版本的 API Port，NeoForge 无需另装。

26.x 客户端运行需要 Java 25，1.21.x 客户端运行需要 Java 21。26.2 / 26.3 使用 [MusicHud TuneWeave 配套的 ModernUI 分支](https://github.com/MOPELotus/ModernUI-MC/releases)。

1.21.9 / 1.21.10 / 1.21.11 / 26.2 / 26.3 配套 ModernUI 当前使用 `3.13.0.9`。普通版（`-universal.jar`）与 MiSans 版（`-universal-misans.jar`）均可使用，按 Minecraft 版本和加载器选包，只安装其中一版；升级/切换时替换旧 JAR。普通版允许自定义字体，MiSans 版保留字体安装与字重设置；缺少字体时需主动下载并重启。两版首次创建各自配置时继承旧 `client.toml` 并保留原文件，详见 [README](../README.md#客户端依赖)。

在游戏内配置 TuneWeave。可选择自动下载，也可运行独立实例并配置地址（默认 http://127.0.0.1:7832）。音乐账号、Cookie 和 token 只保留在客户端；服务器及代理不运行 TuneWeave，也不保存音乐平台凭据。

## 服务器和代理

独立 Fabric / NeoForge 模组服使用与服务端 Minecraft 版本及加载器匹配的模组 JAR，放入 `mods` 目录。客户端仍按上面的依赖说明安装。专用服务器不安装 ModernUI、不启动 TuneWeave，也不配置音乐账号；它只协调客户端解析的公共播放会话。此方式与独立 Paper 插件服并列，不在同一服务端混装模组和插件。

从 plugin 分支构建与平台对应的 Paper、Velocity 或 BungeeCord JAR，放入对应平台的 plugins 目录。使用不含 -plain 或 -sources 后缀的部署 JAR。插件字节码目标为 Java 21；实际运行 Java 版本还须满足所用服务器或代理自身要求。

客户端和插件应使用相互匹配的 MusicHud TuneWeave 版本。项目命名空间为 musichud_tuneweave，与上游 MusicHud 不兼容，不能同时安装。配置和 Uni 数据使用本项目独立目录，不自动迁移上游旧数据。

### CurseForge client edition

The CF client only connects to a TuneWeave service installed and started outside the mod. It has no executable configuration, acquisition, automatic startup, child-process management or process-log controls. Enter the running service address in the client settings. CF connection preferences use `musichud_tuneweave-cf-server.toml`; switching editions preserves the standard edition’s local-process configuration. The first-use notice and version notifications link only to the [project homepage](https://github.com/MOPELotus/MusicHud-TuneWeave). The standard edition retains its complete TuneWeave management features.

## 服务器空闲电台

默认关闭。服务器保存节目表和公开曲目清单，不需要安装 TuneWeave API 服务，也不保存音乐平台账号。歌单提供者可以离线。空服期间不下载或解码音频，有听众时才由已连接的客户端通过各自的 TuneWeave 服务解析当前曲目。播放权限仍取决于在线客户端。

1. 在客户端打开歌单或专辑详情，等曲目加载完成，点击星标旁的「导出服务器电台曲单」按钮。导出的 JSON 位于 `config/musichud-tuneweave/radio-export/`。核对提示中的导出数量。Uni Playlist 只导出可独立解析的公开条目，跳过云盘、直播和缺少有效时长的内容。
2. 把文件复制到负责公共播放的服务器上。模组服使用 `config/musichud-tuneweave/radio/`，插件服使用插件数据目录下的 `musichud-tuneweave/radio/`。群组服只配置代理。把曲单改成便于识别的英文文件名，如 `daily.json`。只使用字母、数字、下划线和短横线作为文件名主体。
3. 在同一目录创建 `radio.json`。只有一张曲单时，在下面的 `programs` 中只保留第一项。保留多项时请备齐对应的曲单文件。

```json
{
  "enabled": true,
  "zone": "Asia/Shanghai",
  "empty": "VIRTUAL",
  "finishTrack": false,
  "radioFirst": false,
  "programs": [
    {"name": "日常电台", "file": "daily.json", "shuffle": true, "seed": 7},
    {"name": "工作日晚间", "file": "night.json", "weekdays": [1,2,3,4,5], "from": "20:00", "until": "02:00"},
    {"name": "跨年电台", "file": "newyear.json", "dates": ["12-31/01-01"]},
    {"name": "春节特辑", "file": "festival.json", "dates": ["2027-02-06/2027-02-12"], "from": "08:00", "until": "22:00"}
  ]
}
```

- 有日期限制的节目优先，其次比较是否指定时段、星期，同级按书写顺序选第一项。星期一到日为 1 到 7。时段含开始、不含结束，跨午夜按开始日判断。日期范围两端均包含，可用每年的 `MM-dd` 或指定年份的 `yyyy-MM-dd`，农历节日请填当年对应公历日期。跨时段时当前曲目播完再选节目。没有匹配项时静默。
- 默认循环顺序播放。`shuffle` 使用固定 `seed` 洗牌，修改种子可重新排列。可将单个 `"file": "daily.json"` 替换成 `"mix": {"daily.json": 2, "night.json": 1}`，每轮将前一张曲单的每首歌放入两次、后一张放入一次，洗牌后尽量错开相邻重复曲目。权重为 1 到 16。每份曲单最多 4 MiB，全表按权重展开后最多 10000 首。
- `VIRTUAL` 用服务器时钟和曲目时长推算位置，中途加入可能从半首开始。`PAUSE` 在最后一名听众退出时暂停，`RESTART` 在下次有听众时从头开始。暂停和跳曲偏移只保留在当前服务进程中。
- 手动点歌默认立即打断电台，玩家之间按队列顺序播放。`finishTrack` 开启后等电台当前曲目播完。玩家空闲源默认优先于电台，`radioFirst` 开启后电台优先。电台时间轴在插播期间继续推进。
- 有人连接时每 5 秒检查本地文件。曲单更新需重新导出并替换文件，建议先写临时文件再改名。配置错误时保留上次有效节目表。设为 `"enabled": false` 或移走 `radio.json` 可停用。曲目解析失败会跳过，连续失败一轮或五首后暂停尝试一分钟，期间仍可点歌。
