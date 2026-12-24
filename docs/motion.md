# 动效 Motion

整个 App 是一片海：天空放标题，水面放场景，水下放内容，底部是海床。场景见 `Scenes.kt`，海水与天空见 `Sea.kt`，页面框架见 `Pages.kt`，底栏见 `Dock.kt`，水位图见 `WaterLevel.kt`。图形全部由代码绘制，没有图片素材。
The whole app is one sea: titles in the sky, scenes on the surface, content below it, sand at the bottom. Everything is drawn in code.

弹簧参数参考 Material 3 Expressive。Springs follow Material 3 Expressive.

| 弹簧 Spring | damping | stiffness | 用途 Use |
|---|---|---|---|
| `fast` | 0.6 | 800 | 按压、开关、图标 presses, switches, icons |
| `default` | 0.8 | 380 | 页面、列表、导航 pages, lists, navigation |
| `slow` | 0.8 | 200 | 进度条、旋转 bars, spins |
| `effects` | 1.0 | 1600 | 颜色与透明度，不回弹 colour and alpha, no overshoot |

| 动作 Gesture | 反应 Reaction |
|---|---|
| 按下按钮 Press | 圆角收紧并压扁，松手回弹 corners tighten, body squashes, springs back |
| 切换页面 Change tabs | 舷窗亮灯，企鹅坐着玻璃罩滑过去，螺旋桨加速 the porthole lights up, the bird rides over in its dome, the propeller speeds up |
| 终端按键 Terminal keys | 按下的键变宽，相邻键让位 the pressed key widens, neighbours give way |
| 连接、保存、开启 Connect, save, enable | 水面涟漪和水滴 rings and drops of water |
| 底栏 Bottom bar | 潜水艇悬浮在页面上，随水波起伏，影子落在海床上 the submarine floats above the page, bobs and casts a shadow |
| 上滑首页 Scroll home | 潜水艇下潜，回滑时浮上来 the submarine dives and comes back up |
| 负载变化 Load changes | 水面升降，小船跟着浮沉，负载越高晃得越厉害 the water rises or falls and the skiff rides on it, rocking more under load |
| 离线 Offline | 起雾，海面平静，船倾斜 fog, a flat sea and a listing boat |
| 在图上横滑 Slide across the chart | 竖线跟随手指，大号数字变成那一刻的读数 a line follows the finger, the big number shows that moment |
| 拖动铃铛标签 Drag the bell | 告警线跟随手指，每 5% 轻震一下 the alert level follows, with a tick every 5% |
| 点读数或左右滑 Tap a reading or swipe | 换到对应的一页，下划线跟随手指 opens the page behind it, the marker follows the finger |
| 点进程 Tap a process | 原地展开完整命令 unfolds the full command in place |
| 展开双栏 Open a second pane | 左栏弹性收窄，分隔条可拖动 the list springs aside, the divider can be dragged |
| 等待 Waiting | 波浪线进度 wavy progress line |

系统关闭动画后，以上动效会一并停用。Turning off animations in system settings disables all of this.
