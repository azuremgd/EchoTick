# EchoTick · 时序回响

**你向右走了一步，掉进缺口。几步后，分身走到同一处，这次你能为它架起一座桥。**

EchoTick 是一款用 RISC-V 汇编编写的单人解谜游戏。你要在十张地图里，和几步前的自己配合，穿过闸门、翻板与传送门，把白色机器人送进金色舱门。

[下载桌面版](https://github.com/azuremgd/EchoTick/releases/latest/download/EchoTick.jar) · [查看版本与校验值](https://github.com/azuremgd/EchoTick/releases/latest) · [机关图例](演示/游戏规则.png) · [Logisim 组装指南](logisim/README.md)

![第 5 关「错位时空」。白色机器人在中层踩住蓝色踏板，青色分身从上方的光桥走过。](演示/过桥.png)

*EchoTick is a ten-level puzzle game written in RISC-V assembly. Your echo repeats your moves. Change the terrain to change where it ends up. The desktop player and the Logisim circuit run the same game ROMs. The interface is in Chinese.*

## 开始游戏

桌面版只需 **Java 8 或更高版本**和中文字体。下载 [EchoTick.jar](https://github.com/azuremgd/EchoTick/releases/latest/download/EchoTick.jar)，在文件所在目录运行

```sh
java -jar EchoTick.jar
```

| 操作 | 按键 |
| --- | --- |
| 左右移动、上下梯子 | 方向键、WASD 或画面底部的箭头 |
| 撤销一步 | Z，可连续撤销到录制阶段 |
| 重新挑战 | R |
| 确认或进入下一关 | Enter |
| 返回 | Esc、B 或退格 |
| 在标题页或选关页直接选关 | 1 至 9，按 0 进入第 10 关 |

游戏按步推进。即使闸门只开一步，你也可以停下来想清楚再走。通关记录和最佳步数保留到本次游戏结束。

## 分身怎么走

分身记住的是**方向**。你可以改变它脚下的地形，让同一串动作把你们送到不同的地方。

| 阶段 | 规则 | 以第 1 关为例 |
| --- | --- | --- |
| 录制 | 游戏记下开头的 N 步。每关的 N 在 6 到 10 之间。 | 第 6 步结束，分身在起点出现。 |
| 回放 | 从第 N+1 步起，本体每走一步，分身就执行一条旧指令。右侧青色框标出下一条指令。 | 第 7 至 12 步，分身按顺序重放 6 次。 |
| 停留 | 指令用完后，分身停止主动移动。它仍能压住踏板，也会在脚下失去支撑时下落。 | 第 13 步起，只有本体能主动移动。 |

**踩到踏板不会中断回放。** 如果分身只在途中经过踏板，机关可能只开一步。想让分身一直压住它，就得安排好录制的最后一步。

- **移动**　左右一次走一格，上下整架梯子也只算一步。本体撞墙或无梯可爬时不计步，不能按空格等待。分身遇阻会留在原格，仍会用掉一条指令。
- **机关**　任一角色踩住同色踏板，闸门就会开启、虚线光桥会接通，双箭头翻板则会收起。已经进入门框的角色可以在门关闭后走出。
- **落点**　两人先按当前地形移动，落地后再更新踏板。失去支撑会继续下落，进入紫门会传送到另一端。下落和传送不额外计步。
- **失败与撤销**　两人落在同一格、一步内互换位置，或任一人掉出地图，都会失败。按 Z 回到上一个安全位置。回放结束后，如果出口已不可达，游戏会提醒你撤销或重试。每次尝试最多 255 步。

<details>
<summary>第 1 关提示 · 为什么要先走两步回头路？</summary>

先往右走一格，再退回起点。接着往右走到蓝色踏板，录制正好结束。往回走时，分身会重复开头的折返，给你留出爬梯的时间。等它停在蓝色踏板上，你就可以从上层过桥了。

</details>

<details>
<summary>查看十关解法、视频与通关画面</summary>

[逐关按键与关键步骤](演示/通关路线.md) · [下载十关通关视频](https://github.com/azuremgd/EchoTick/releases/download/v1.0.0/EchoTick-demo.mp4)

![十关全部完成后的选关画面](演示/十关全通.png)

</details>

## 同一份机器码，两种运行方式

游戏的移动、回放、机关和胜负判定都写在 [RISC-V 汇编](程序/时序回响.asm) 中。桌面版用 [RV32 解释器](程序/desktop/Rv32.java) 执行指令，Logisim 版由单周期 CPU 执行。两者共用指令 ROM、关卡 ROM 和 [Java 面板](程序/Console.java) 的绘制与按键映射。

### 从源码构建桌面版

准备 Python 3.9+ 和支持 `--release 8` 的 JDK，建议使用 JDK 17 或更新版本。确认终端能找到 `java` 和 `javac`，然后在仓库根目录运行

```sh
python 程序/desktop/build.py --test
java -jar EchoTick.jar
```

构建脚本只用 Python 标准库。`--test` 通过 Swing 输入事件走完十关，核对 203 次方向输入和包含各关初始画面的 213 帧状态。测试路线不会打进游戏包。

### 在 Logisim 中运行

准备 Logisim 2.15.0.2、兼容的单周期 RV32 电路和寄存器元件库。先核对[接口要求](logisim/README.md)，再把下面的示例路径换成本地文件路径。

```sh
python logisim/assemble.py "path/to/base.zip"
python 程序/rebuild.py --panel "path/to/logisim-ita-cn-20200118.exe" --write
```

在 Logisim 打开根目录的 `时序回响.circ`，确保 `EchoCircuit.jar` 和 `cs3410.jar` 与它同级。将时钟滴答频率调到 4.1 kHz，按 Ctrl + K 开启连续时钟，再用手形工具点击游戏画面。

<details>
<summary>关卡检查、仿真回归与重新汇编</summary>

只检查地图和最短路线时，运行以下命令即可，无需安装 Logisim。

```sh
python 程序/测试/CheckMaps.py
```

组装好电路后，可按半周期推进仿真，或开启连续时钟，分别运行两套测试。

```sh
python 程序/rebuild.py --panel "path/to/logisim-ita-cn-20200118.exe" --test full
python 程序/rebuild.py --panel "path/to/logisim-ita-cn-20200118.exe" --test live
```

[full](程序/测试/RealCircuit.java) 覆盖逐关通关、无效输入、碰撞、撤销和复位。[live](程序/测试/LiveClock.java) 在图形环境中通过手形工具和键盘监听器连过十关。两者都等 CPU 回应按键序号后再读取显示寄存器。

需要校验汇编结果时，可在测试命令后加 `--rars "path/to/rars.jar"`。加上 `--write` 会更新本地 ROM 和相关文件，操作前请备份并关闭电路。

</details>

## 修改关卡

[levels.json](程序/levels.json) 定义平台、梯子、机关和录制长度。坐标从左上角开始，向右和向下为正。[rebuild.py](程序/rebuild.py) 将地形编译为关卡 ROM，并计算分身停止回放后出口是否仍可达。[overlay.xml](logisim/overlay.xml) 描述键盘、关卡 ROM 与 CPU 的接线。

静态平台与梯子画在 [地图素材](程序/art) 的 `map*.png` 中。修改布局时，也要更新对应的背景、选关缩略图和测试数据。

## 许可

原创代码、文档和随附游戏素材采用 [MIT 许可](LICENSE)。部分背景美术使用生成式工具制作。Logisim、RARS、外部 CPU 电路和第三方寄存器库各自遵循原有许可，仓库不分发这些组件。
