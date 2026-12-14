# EchoTick · 时序回响

**你第一遍掉进了缺口。第二遍，你得让过去的自己走过去。**

[下载桌面版](https://github.com/azuremgd/EchoTick/releases/latest/download/EchoTick.jar) · [游戏规则](演示/游戏规则.png) · [Logisim 组装指南](logisim/README.md) · [十关演示视频](https://github.com/azuremgd/EchoTick/releases/download/v1.0.0/EchoTick-demo.mp4)

![第 5 关，白色本体在中层踩住蓝色踏板，青色分身从上方的光桥走过](演示/过桥.png)

一款用 RISC-V 汇编编写的单人解谜游戏。十张地图里，另一个角色只会重放你走过的方向。你可以让它替你开门，也能在它脚下撤掉一块地板。上图是第 5 关，本体正用两块相邻的踏板为分身搭桥。

EchoTick is a ten-level puzzle game written in RISC-V assembly. Record your first moves, then change the terrain as your echo replays them. The standalone player runs the same ROMs as the Logisim circuit. The game UI is in Chinese.

## 开始游戏

下载 [EchoTick.jar](https://github.com/azuremgd/EchoTick/releases/latest/download/EchoTick.jar)。装有 Java 8 或更新版本和中文字体的桌面环境即可运行，无需课程文件。在下载目录执行

```sh
java -jar EchoTick.jar
```

| 操作 | 按键 |
| --- | --- |
| 移动或爬梯 | 方向键、WASD 或画面底部的箭头 |
| 撤销一步、重新挑战 | Z、R |
| 确认、下一关 | Enter |
| 返回 | B、退格或 Esc |
| 标题页或选关页直达某关 | 1 到 9，0 代表第 10 关 |

## 先试第一关

1. **录制。** 先向右一步，再退回起点。继续往右走到蓝色踏板。走完第 6 步，分身在起点出现。
2. **同步。** 从第 7 步起，你走一步，分身就重放一个方向。开头那次折返给你留出了爬梯的时间。右侧青色高亮框指向分身的下一条指令。
3. **收尾。** 第 12 步结束，分身用完 6 条指令，停在蓝色踏板上。趁桥面亮起，让本体走进金色舱门。

每关录制 **N** 步，N 在 6 到 10 之间。分身于第 N 步结束时出现，第 N+1 步才开始行动，连续执行 N 条指令。**踩踏板不会提前结束回放。** 本体走不动时不计步，分身遇阻仍会用掉一条指令。每次上下梯子只算一步。没有计时压力，也不能原地等待。

- 闸门通电时可以进入。已进门框后，即使门关闭也能走出去。
- 虚线光桥通电后接通，双箭头翻板通电后收起。只要有人踩住任一同色踏板，该路机关就保持通电。
- 按当前地形移动后再结算踏板。脚下失去支撑会继续下落。掉进紫门也能传送，下落和传送都不多算一步。
- 两人同格、一步内交换位置，或任一人掉出地图都会失败。按 Z 回到上一个安全位置，可以一直撤回到录制阶段。
- 回放结束后，若当前位置已无法通关，游戏会提示撤销或重试。每次尝试最多 255 步。进度保存在本次运行的内存里。

<details>
<summary>卡住了？查看通关路线与测试画面</summary>

[十关完整按键、视频时间点和关键步解释](演示/通关路线.md)

![通关后的选关画面](演示/十关全通.png)

</details>

## 从源码运行

在仓库根目录执行。构建需要 Python 3.9+ 和支持 `--release 8` 的 JDK，建议用 JDK 17 或更新版本。确保 `java` 和 `javac` 已在 PATH 中。脚本只用标准库。

```sh
python 程序/desktop/build.py --test
java -jar EchoTick.jar
```

`--test` 通过 Swing 输入处理程序跑完十关，逐步检查两人的位置、机关和通关状态。桌面版的 [RV32 解释器](程序/desktop/Rv32.java) 只实现本游戏实际用到的指令和 I/O。它和电路版使用相同的指令与关卡 HEX，构建时从 [Console.java](程序/Console.java) 复用画面和按键映射。测试路线不进入游戏包。

### 在 Logisim 中运行

需自备兼容的单周期 CPU 底板、寄存器元件库及 Logisim 2.15.0.2。先阅读[底板要求](logisim/README.md)。把下面两个示例路径改为本地文件路径。

```sh
python logisim/assemble.py "path/to/base.zip"
python 程序/rebuild.py --panel "path/to/logisim-ita-cn-20200118.exe" --write
```

在 Logisim 打开根目录下的 `时序回响.circ`。保持 `EchoCircuit.jar`、`cs3410.jar` 与电路同级。把时钟滴答频率调到 4.1 KHz，开启时钟连续（Ctrl + K），切到手形工具点击画面。

### 检查关卡与仿真

```sh
python 程序/测试/CheckMaps.py
python 程序/rebuild.py --panel "path/to/logisim-ita-cn-20200118.exe" --test full
python 程序/rebuild.py --panel "path/to/logisim-ita-cn-20200118.exe" --test live
```

第一条只需 Python，后两条需要完成电路组装。`full` 按半周期推进仿真，覆盖十关、无效输入、撤销、碰撞和复位。`live` 在图形环境中开启连续时钟，经手形工具和键盘监听器连过十关。两种方式都等待 CPU 返回输入序号，再读显示寄存器。要重新汇编，可在第二条命令中加 `--rars "path/to/rars.jar"` 校验。加 `--write` 会更新本地生成物，操作前请备份并关闭电路。

## 代码导览

| 入口 | 可以从这里了解 |
| --- | --- |
| [时序回响.asm](程序/时序回响.asm) | CPU 如何处理录制、回放、重力、碰撞、撤销与成绩 |
| [levels.json](程序/levels.json) | 十关的地形、起点、出口、梯子、机关与录制长度 |
| [rebuild.py](程序/rebuild.py) | 将地形编译成 ROM，并计算分身停下后出口是否可达 |
| [overlay.xml](logisim/overlay.xml) | 连接面板与 CPU，读取按键和关卡数据 |
| [RealCircuit.java](程序/测试/RealCircuit.java) | 十关预期轨迹、203 次方向输入与 213 帧状态检查 |

关卡坐标以左上为原点，向右、向下为正。静态平台和梯子画在 `程序/art/map*.png` 中。修改关卡时，请同步更新背景、缩略图与测试数据。

## 许可

仓库中的原创代码、文档和随附游戏素材按 [MIT 许可](LICENSE) 发布。部分背景美术使用生成式工具制作。Logisim、RARS、课程 CPU 底板及第三方寄存器库由使用者自行提供，各自遵循原有许可。开源包不包含这些组件。
