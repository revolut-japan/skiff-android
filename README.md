# Skiff

安卓 SSH 服务器监控与终端，Material 3 界面，服务器端无需安装任何程序。
An Android SSH server monitor and terminal. Nothing to install on the server.

- 仪表盘：CPU、内存、磁盘、网速、历史曲线、进程、挂载点、网卡
- 告警：CPU / 内存 / 磁盘阈值，离线与恢复
- 终端：xterm-256color、中文显示与输入、多会话
- Docker：启动、停止、重启、实时日志
- 跳板机、本地与远程 SSH 隧道
- 内容识别：IP、域名、网址、权限串，点按后可查 DNS / WHOIS / TLS / IP 归属
- 工具：子网、Cron、正则、进制、时间戳、权限、Linux 命令与 C 标准库速查
- 主题：壁纸取色、6 种预设色、浅色 / 深色 / 纯黑，简体中文与英文
- 安全：全部数据以 AES-GCM 加密，密钥由 Android Keystore 保管；首次连接记录主机指纹，变化时拒绝连接

要求 Android 8.0 或更高版本。推送到 `main` 后由 GitHub Actions 编译并在模拟器中测试。
