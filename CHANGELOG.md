# 更新日志 Changelog

## 1.2.1 — 2026-12-24

修复 Fixed

- 首页“动态”卡片最后一行（CPU、内存、磁盘）被切掉一半：卡片高度原来是固定的，系统字体稍大或字形较高时放不下，现在随文字撑开
- “正在监控”页的进程、信息、网络列表显示不全：原来不能滚动，超出部分看不到。现在可以上下滑动，边缘渐隐并带滚动条，长内容自动换行，文字也加深了
- CPU 告警线的数字压在色块边缘看不清，现在始终完整落在色块内或色块上方
- 详情页上滑后的“系统”卡片补全信息：地区、网络归属、可用性、容器、连接数和可更新数
- 从详情列表打开“正在监控”时，状态栏的时间和图标在浅色背景上看不见
- 同类隐患一并处理：在线数量条、第二和第三张动态卡片、命令卡片、各页标题栏改为随文字增高；悬浮底栏和详情页页头限制字体放大倍数，避免文字溢出
- 详情页的系统信息过长时以省略号结尾，不再被底栏盖住

The last line of the home cards was cut in half with larger or taller system fonts. The lists on the live view could not be scrolled, so longer ones were never fully visible. Cards, headings and title bars now grow with their text; the floating bar and the server page header limit how far type can scale.

测试 Tests: 新增大字体（1.3 倍）自动测试，检查首页文字是否完整显示、“正在监控”的列表能否滑到最后一行。

## 1.2.0 — 2026-12-24

- 界面按 Yoin 的设计语言重做：暖色渐变背景、圆体粗字、每台服务器有自己的异形底板和实时封面
- 新首页：动态卡片、服务器、近期负载热图、工具箱、命令卡片、占用最高的进程、终端会话和分组，可自行排序和隐藏
- 底栏改为悬浮胶囊：显示当前服务器和 CPU 占用，下滑收起，内容在底栏后化成网点
- 新详情页：上滑时封面拆成条纹收进页头，指标逐行显示，点按展开曲线
- 新增“正在监控”全屏页：左右滑动封面切换服务器，拖动竖条设置 CPU 告警线
- 折叠屏和平板改为左右双栏，分隔条可拖动
- 首次打开封面不再短暂显示 0%

A redesign in the spirit of Yoin: live covers, a floating bar, a full-screen live view, a page that folds its cover into the header, and two draggable panes on large screens.

升级说明：使用“壁纸取色”的会改为新的默认配色，可在 设置 → 主题配色 里改回。
Upgrading: the wallpaper palette is replaced by the new default once; switch back in Settings → Colour palette.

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
