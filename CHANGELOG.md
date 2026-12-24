# 更新日志 Changelog

## 1.3.1 — 2026-12-24

悬浮底栏 Floating bottom bars

- **底栏悬浮在页面上**：潜水艇离开海床，四周都能看到页面内容，艇身随水波轻轻起伏，影子落在海床上 the submarine floats above the sea bed with the page visible all around it, bobs in the swell and casts a shadow
- **服务器页的“终端”和“Docker”**也换成悬浮的潜水艇，不再垫一条深色底：亮灯的长窗进入终端，艇身颜色跟随当前读数页，列表可以滚到它后面 Terminal and Docker on the page of a server now float the same way: the lit window leads to the terminal, the hull takes the colour of the reading on show
- **折叠屏和平板**：打开双栏时，底栏只悬浮在左侧列表上，右侧页面用满整个高度，并有自己的“终端”和“Docker” beside an open page the bar floats over the list only, so the page gets the full height and its own Terminal and Docker
- 屏幕较窄时，底栏长窗只显示 CPU，不再出现被截断的内存读数 on narrow screens the long window shows the CPU only instead of a cut off second value

## 1.3.0 — 2026-12-24

全新界面：每一页都是同一片海 A new look: every page is a place on the same sea

天空放标题，水面放场景，水下放内容，底部是海床。所有图形由代码绘制，颜色跟随 Material 主题，深色模式下变成星空和月亮。

| 页面 Page | 场景 Scene |
|---|---|
| 首页 Home | 每台服务器是一条小船，CPU 越高浪越高；离线的船会倾斜、没有企鹅 a skiff per server, riding as high as its load |
| 服务器 Server | 负载就是水位；连不上时起雾 load is the water level; fog while it is out of reach |
| 终端 Terminal | 灯塔 a lighthouse |
| Docker | 货轮，每个容器是一个货柜 a cargo ship with a box per container |
| 隧道 Tunnels | 潜水艇，并画出“手机 → 服务器 → 目标”的路线 a submarine, and the route from phone to target |
| 密钥 Keys | 夕阳下的宝箱 a treasure chest at sunset |
| 工具 Tools | 小岛与工具箱，每件工具是一个救生圈 an island, with a ring buoy per tool |
| 设置 Settings | 船舵 the helm |

- **底栏变成潜水艇**：舷窗是页面，当前页亮灯，企鹅坐在玻璃罩里跟着移动；长窗显示当前服务器的 CPU 水位；艇身颜色跟随所在页面 the bottom bar is a submarine: lit porthole for the current page, a long window with the load of the server in focus, painted in the colour of the page
- **添加服务器**：“测试连接”和“保存”固定在底部，测试结果不会再落在屏幕外 Test and Save stay in view, and so does the result
- **默认配色改为海蓝**：仍在用旧默认配色（砖红）的会自动换成新配色，想换回可在 设置 → 主题配色 里选 the default palette is now sea blue; the old one can still be selected
- 每台服务器的代表色更鲜明 clearer colours for servers

服务器页重做 A new server page

原来的封面页、数字列表页和“正在监控”页内容重复，切换靠隐藏手势，现在合并成一页，交互和界面都重新设计。

- **五个读数就是导航**：CPU、内存、磁盘、网络、系统一直显示在顶部，点哪个就看哪个，也可以左右滑动翻页
- **负载画成水位**：小船浮在当前数值上；手指在图上横滑，可以读取任意时刻的数值；离线期间的曲线会断开，不再连成一条直线
- **告警线直接在图上拖**：CPU、内存、磁盘都可以，原来只有 CPU；点一下铃铛标签可以精确设置
- **进程点开看详情**：完整命令、已运行时间，可复制；内存页按内存占用排序，磁盘页列出全部挂载点
- **系统信息逐行排列**，点一行即可复制，不再挤成一段
- **点标题切换服务器**，切换后停留在同一个读数，方便对比
- **终端和 Docker 固定在底部**，不再盖住内容；已经有终端会话时会回到原来的会话
- 连不上服务器时，页内直接显示原因和“重新连接”按钮
- 网络图上传、下载分列上下，不靠颜色区分

The cover, the list and the live view showed the same data and were switched by hidden gestures. They are now one page: five readings that act as tabs, load drawn as a water level that can be read with a finger, alert levels for CPU, memory and disk that are dragged on the chart, processes that unfold, facts that copy on tap, a server switcher in the title, and buttons that no longer cover the content.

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
