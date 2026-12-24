# 动效 Motion

首页与底栏的风格参考 Material 3 Expressive 与播放器 [Yoin 的动效设计](https://www.bilibili.com/video/BV1v1UQzVE24)；服务器页是 Skiff 自己的设计，把负载画成水位。实现见 `Motion.kt` 与 `WaterLevel.kt`，均为原创代码。
Home and the floating bar are inspired by Material 3 Expressive and the motion design of the Yoin player. The server page is Skiff's own design and draws load as a water level. All code is original.

| 弹簧 Spring | damping | stiffness | 用途 Use |
|---|---|---|---|
| `fast` | 0.6 | 800 | 按压、开关、图标 presses, switches, icons |
| `default` | 0.8 | 380 | 页面、列表、导航 pages, lists, navigation |
| `slow` | 0.8 | 200 | 进度条、旋转 bars, spins |
| `effects` | 1.0 | 1600 | 颜色与透明度，不回弹 colour and alpha, no overshoot |

| 动作 Gesture | 反应 Reaction |
|---|---|
| 按下按钮 Press | 圆角收紧并压扁，松手回弹 corners tighten, body squashes, springs back |
| 按下封面 Press a cover | 底板与封面向相反方向倾斜 the backing shape and the cover lean apart |
| 终端按键 Terminal keys | 按下的键变宽，相邻键让位 the pressed key widens, neighbours give way |
| 连接、保存、开启 Connect, save, enable | 半调圆点波纹 halftone burst |
| 上滑首页 Scroll home | 底栏收起，回滑时弹回；内容在底栏后化成网点 the bar leaves and springs back; content dissolves into dots behind it |
| 负载变化 Load changes | 水面升降，小船跟着浮沉 the water rises or falls and the skiff rides on it |
| 在图上横滑 Slide across the chart | 竖线跟随手指，大号数字变成那一刻的读数 a line follows the finger, the big number shows that moment |
| 拖动铃铛标签 Drag the bell | 告警线跟随手指，每 5% 轻震一下 the alert level follows, with a tick every 5% |
| 点读数或左右滑 Tap a reading or swipe | 换到对应的一页，下划线跟随手指 opens the page behind it, the marker follows the finger |
| 点进程 Tap a process | 原地展开完整命令 unfolds the full command in place |
| 展开双栏 Open a second pane | 左栏弹性收窄，分隔条可拖动 the list springs aside, the divider can be dragged |
| 等待 Waiting | 波浪线进度 wavy progress line |

系统关闭动画后，以上动效会一并停用。Turning off animations in system settings disables all of this.
