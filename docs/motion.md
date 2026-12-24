# 动效 Motion

风格参考 Material 3 Expressive 与播放器 [Yoin 的动效设计](https://www.bilibili.com/video/BV1v1UQzVE24)。实现见 `Motion.kt`，均为原创代码。
Inspired by Material 3 Expressive and the motion design of the Yoin player. All code in `Motion.kt` is original.

| 弹簧 Spring | damping | stiffness | 用途 Use |
|---|---|---|---|
| `fast` | 0.6 | 800 | 按压、开关、图标 presses, switches, icons |
| `default` | 0.8 | 380 | 页面、列表、导航 pages, lists, navigation |
| `slow` | 0.8 | 200 | 进度条、旋转 bars, spins |
| `effects` | 1.0 | 1600 | 颜色与透明度，不回弹 colour and alpha, no overshoot |

| 动作 Gesture | 反应 Reaction |
|---|---|
| 按下按钮 Press | 圆角收紧并压扁，松手回弹 corners tighten, body squashes, springs back |
| 终端按键 Terminal keys | 按下的键变宽，相邻键让位 the pressed key widens, neighbours give way |
| 删除 Delete | 变成红色花边形，垃圾桶晃动 blooms into a red cookie, the bin rattles |
| 连接、保存、开启 Connect, save, enable | 半调圆点波纹 halftone burst |
| 导航 Navigation | 选中项展开并显示名称 the selected tab stretches to show its name |
| 等待 Waiting | 波浪线进度 wavy progress line |

系统关闭动画后，以上动效会一并停用。Turning off animations in system settings disables all of this.
