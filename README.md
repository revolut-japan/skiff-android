<div align="center">

<img src="assets/icon.svg" alt="Skiff" width="120">

# Skiff

**安卓 SSH 服务器监控与终端** · SSH server monitor and terminal for Android

手机直连你的 **Linux 服务器**，服务器端**无需安装任何程序**，数据**只加密保存在本机**。
Connects straight to your **Linux servers**, needs **nothing installed** on them, and keeps data **encrypted on your device**.

[功能 Features](#功能-features) · [架构 Architecture](#架构-architecture) · [快速开始 Quick Start](#快速开始-quick-start) · [文档 Docs](#文档-docs) · [许可证 License](#许可证-license)

[![build](https://github.com/revolut-japan/skiff-android/actions/workflows/build.yml/badge.svg)](https://github.com/revolut-japan/skiff-android/actions/workflows/build.yml) [![release](https://img.shields.io/github/v/release/revolut-japan/skiff-android?color=blue)](https://github.com/revolut-japan/skiff-android/releases/latest) ![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white) ![Material 3](https://img.shields.io/badge/Material%203-Expressive-6750A4)

</div>

---

<p align="center">
  <img src="docs/images/dashboard.webp" width="19%" alt="仪表盘 Dashboard">
  <img src="docs/images/detail.webp" width="19%" alt="服务器详情 Server page">
  <img src="docs/images/flood.webp" width="19%" alt="告警线 Alert level">
  <img src="docs/images/dark.webp" width="19%" alt="纯黑主题 Pure black theme">
  <img src="docs/images/motion.gif" width="19%" alt="动效 Motion">
</p>
<p align="center">
  <img src="docs/images/terminal.webp" width="19%" alt="终端 Terminal">
  <img src="docs/images/docker.webp" width="19%" alt="Docker">
  <img src="docs/images/tunnels.webp" width="19%" alt="隧道 Tunnels">
  <img src="docs/images/keys.webp" width="19%" alt="密钥 Keys">
  <img src="docs/images/tools.webp" width="19%" alt="工具 Tools">
</p>

## 功能 Features

| 中文 | English |
|------|---------|
| 监控 CPU、内存、磁盘、网速、进程、挂载点和网卡，带历史曲线 | CPU, memory, disk, network, processes, mounts and interfaces, with history charts |
| 负载画成水位：手指横滑读取任意时刻的数值，直接在图上拖动告警线 | Load drawn as a water level: slide a finger to read any moment, drag the alert level on the chart |
| 阈值告警、离线与恢复提醒，可在后台持续监控 | Threshold, offline and recovery alerts, optionally in the background |
| 终端：xterm-256color、多会话、中文显示与输入、快捷键栏 | Terminal: xterm-256color, multiple sessions, CJK display and input, key bar |
| SSH 密钥：导入 OpenSSH / PEM / PKCS#8 / PuTTY 文件，生成密钥，一键安装公钥 | SSH keys: import OpenSSH / PEM / PKCS#8 / PuTTY files, generate, install on a server |
| 登录时询问密码或一次性验证码，可以不保存密码 | Asks for passwords and one-time codes at login, so nothing has to be stored |
| Docker：启动、停止、重启、实时日志，不需要开放远程端口 | Docker: start, stop, restart and live logs without a remote API port |
| 多级跳板机，本地与远程 SSH 隧道 | Chained bastions, local and remote SSH tunnels |
| Lens：识别终端和日志里的 IP、域名、网址、权限串，点按后才查询 | Lens: spots IPs, domains, URLs and permissions; looks things up only when tapped |
| 工具：DNS、WHOIS、TLS、IP、子网、Cron、正则、进制、时间戳、权限、命令速查 | Tools: DNS, WHOIS, TLS, IP, subnet, cron, regex, bases, timestamps, permissions, references |
| 8 种配色或 Material You 壁纸取色，浅色 / 深色 / 纯黑 | 8 palettes or Material You colours, light / dark / pure black |
| 每台服务器是海上的一条小船，浪高就是 CPU；首页版块可排序和隐藏 | Every server is a skiff at sea, riding as high as its load; home sections can be reordered and hidden |
| 弹簧动效；折叠屏和平板为可拖动的双栏 | Spring-based motion; draggable two-pane layout on foldables and tablets |
| 简体中文与英文 | Simplified Chinese and English |
| 加密备份与恢复，可存到 Google Drive | Encrypted backup and restore, including to Google Drive |

<p align="center"><img src="docs/images/foldable.webp" width="70%" alt="折叠屏布局 Foldable layout"></p>

## 架构 Architecture

```
手机 Skiff ──► SSH ──► 服务器 (sh 脚本读取 /proc、df、ps、docker)
Phone       ──► SSH ──► server (a small sh script reads /proc, df, ps, docker)

手机 Skiff ──► 跳板机 (direct-tcpip) ──► 内网服务器
Phone       ──► bastion (direct-tcpip) ──► private server

密码、私钥、设置 ──► AES-256-GCM ──► 本机文件 (密钥由 Android Keystore 保管)
Credentials      ──► AES-256-GCM ──► local file (key held by Android Keystore)
```

没有中转服务器，没有统计或广告组件。
No relay server, no analytics, no ads.

## 快速开始 Quick Start

### 安装 Install

1. 从 [Releases](https://github.com/revolut-japan/skiff-android/releases/latest) 下载 `Skiff-*.apk` 并安装。
   Download and install `Skiff-*.apk` from [Releases](https://github.com/revolut-japan/skiff-android/releases/latest).
2. 点 **＋**，填写地址，或直接粘贴 `ssh -p 22 root@1.2.3.4`。
   Tap **＋** and fill in the address, or paste `ssh -p 22 root@1.2.3.4`.
3. 选择密码登录，或导入密钥文件，点“测试连接”后保存。
   Use a password or import a key file, tap Test, then Save.

### 自行编译 Build

```bash
# JDK 17 + Android SDK 35 + Gradle 8.10
gradle assembleRelease
```

未配置签名时使用调试签名。详见 [docs/building.md](docs/building.md)。
Without a signing key the debug key is used. See [docs/building.md](docs/building.md).

## 文档 Docs

| 文档 Doc | 内容 Content |
|----------|-------------|
| [docs/ssh-keys.md](docs/ssh-keys.md) | 密钥导入、生成与安装 SSH keys |
| [docs/motion.md](docs/motion.md) | 动效规范与弹簧参数 Motion system |
| [docs/building.md](docs/building.md) | 编译、签名与发布 Build, signing, release |
| [docs/testing.md](docs/testing.md) | 自动化测试 Automated tests |
| [SECURITY.md](SECURITY.md) | 安全策略 Security policy |
| [CHANGELOG.md](CHANGELOG.md) | 更新日志 Changelog |

## 仓库结构 Repository Structure

```
app/src/main/java/dev/skiff/ssh
  Ssh.kt  Keys.kt              # 连接、跳板机、密钥、登录询问 connections, keys, prompts
  Monitor.kt  Metrics.kt       # 采集、解析、告警、后台服务 polling, parsing, alerts
  Term.kt  TerminalView.kt     # 终端仿真与绘制 terminal emulator and view
  Store.kt  Model.kt           # 加密存储与数据结构 encrypted storage and models
  Sea.kt  Scenes.kt  Pages.kt  # 天空与海水、各页场景、页面框架 sky and water, scenes, page frame
  Motion.kt  Dock.kt  Art.kt   # 动效、潜水艇底栏、配色 motion, the submarine bar, colours
  ServerScreen.kt              # 服务器页 the page of a server
  WaterLevel.kt                # 水位图、告警线、小船 history chart, alert level, the skiff
  *Screen.kt                   # 界面 UI
app/src/test                   # 单元测试 unit tests
app/src/androidTest            # 端到端测试 end-to-end tests
docs/                          # 文档 documentation
```

## 安全与风险 Security & Risk

- 首次连接时自动信任并记录主机指纹，之后指纹变化会拒绝连接。首次连接请核对编辑页中的指纹。
  The host key is trusted on first use and pinned; a changed key is refused. Check the fingerprint in the edit page the first time.
- “出口检测”默认关闭。开启后由**你的服务器**访问 ipinfo.io、Netflix 等网站，结果仅供参考。
  Exit checks are off by default. When on, **your server** contacts ipinfo.io, Netflix and others; results are estimates.
- DNS 查询使用 Cloudflare，IP 归属使用 ipinfo.io，仅在你点按时发送。
  DNS look-ups use Cloudflare and IP look-ups use ipinfo.io, only when you tap.
- 部分厂商的省电策略会中断后台监控，重要业务请另备告警渠道。
  Some vendors' battery savers stop background monitoring; keep a second alert channel for anything critical.

## 许可证 License

[Apache-2.0 with Commons Clause](LICENSE)

**禁止转卖**：不得出售本软件，或提供价值主要来自本软件功能的付费产品与服务。以 [LICENSE](LICENSE) 为准。

**No resale**: you may not sell the software, or a product or service whose value derives substantially from it. [LICENSE](LICENSE) governs.

界面与图形均为原创，由代码绘制。字体为 Google Sans Flex 的精简版本，按 [SIL OFL 1.1](licenses/GoogleSansFlex-OFL.txt) 授权。

The interface and its artwork are original and drawn in code. The typeface is a subset of Google Sans Flex under the [SIL OFL 1.1](licenses/GoogleSansFlex-OFL.txt).

---

## 项目增长 Project Growth

<p align="center">
  <img src="assets/repo-growth.svg" alt="Project growth" width="900">
</p>

*由 [repo-growth](https://github.com/MacRimi/repo-growth) 每日自动更新 / Updated daily by repo-growth.*
