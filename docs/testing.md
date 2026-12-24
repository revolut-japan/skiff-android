# 测试 Testing

每次推送代码都会运行 `.github/workflows/build.yml`，测试对象是压缩后的正式版 APK。
Every code push runs `.github/workflows/build.yml` against the shrunk release APK.

**单元测试 Unit tests**：终端仿真、指标解析、Lens、子网、Cron、备份、各种密钥格式、地址解析。

**端到端测试 End to end**：Android 14 模拟器连接同一台机器上的真实 sshd 与 Docker。

| 测试 Test | 覆盖 Covers |
|---|---|
| `everything` | 监控、服务器页的五个读数、跳板机、Docker、终端、本地隧道、告警、指纹变化拒绝连接 |
| `formInputMethodBackgroundAndLookups` | 添加服务器、中文输入、Lens、DNS / WHOIS / TLS、远程隧道、后台监控、备份 |
| `keysAndPrompts` | 系统文件选择器导入密钥、生成、安装公钥、登录时询问密码 |
| `motionTour` | 开启动画走一遍首页、底栏、服务器页（读历史、拖告警线、翻页、切换服务器）与终端，手机与折叠屏各一次，并录屏 |
| `largeText` | 系统字体放大到 1.3 倍，检查首页和服务器页文字没有被切掉、最长一页能滑到底且不被按钮盖住，并截取各主要页面 |

截图与录屏在每次运行的 `screenshots` 附件中。Screenshots and the recording are in the `screenshots` artifact.

尚未自动化 Not automated：真机后台保活、一次性验证码登录、系统图标主题。
