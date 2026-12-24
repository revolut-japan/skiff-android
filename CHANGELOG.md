# 更新日志 Changelog

## 1.1.0 — 2026-12-24

- 新增 SSH 密钥管理：导入密钥文件（OpenSSH、PEM、PKCS#8、PuTTY `.ppk`，支持口令）、粘贴、生成 Ed25519 / RSA 4096
- 新增一键把公钥安装到服务器，验证可用后自动改用密钥登录
- 新增登录时询问密码和一次性验证码，不保存密码也能连接
- 新增粘贴 `ssh -p 22 user@host` 自动填表、复制服务器、终端启动命令
- 全新动效：以弹簧动画为基础的 Material 3 Expressive 风格，覆盖按钮、开关、卡片、导航、弹窗和页面切换
- 全新图标，支持 Android 主题图标
- 折叠屏和平板使用侧边导航与多列布局
- 修复离线重试时状态闪烁、返回前台后刷新慢

SSH key import, generation and installation, on-demand passwords and one-time codes, expressive spring motion, a new icon, and foldable layouts.

升级说明：1.0 中保存在服务器里的私钥会自动移入密钥列表。
Upgrading: private keys stored inside 1.0 server entries move to the key list automatically.

## 1.0.0 — 2026-12-23

- 首个版本：监控、告警、终端、Docker、跳板机、SSH 隧道、Lens 识别与 12 个工具

First version: monitoring, alerts, terminal, Docker, bastions, SSH tunnels, Lens and 12 tools.
