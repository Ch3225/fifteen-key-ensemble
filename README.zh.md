# 十五键合奏 / Fifteen-Key Ensemble

[English](README.md)

[Music Maker Mod](https://github.com/ercanserteli/xercamods)（作者 xerca，mod id `xercamusic`）的附属 mod，**必须同时安装 Music Maker**；
客户端和服务器都要装。mod id：`fifteen_key_ensemble`。

- **十五键演奏界面**：用 Music Maker 的乐器时打开，两个八度加最高的 1（Y U I O P / H J K L ; / N M , . /），圆盘和钢琴键条选调和八度；右上角可切回原来的界面。
- **跟弹**：副手拿总谱，或附近有合奏音乐盒在播放时，选一个声部跟着弹（实时 / 练习）。圆盘上标出谱子的调，“定位”按钮或 F 键把十五键移过去；谱子转调时十五键自己跟着移（“跟随转调”，可以关掉）；十五键可以移到乐器音域外面，够不着的键不出声（“超出音域”，可以关掉）。
- **总谱**：多声部乐谱，由 Music Maker 的乐谱合成，带五线谱编辑器；自带五十八首公版名曲，生存模式里从箱子、怪物、钓鱼等处得到。
- **合奏音乐盒**：放进总谱和乐器就能合奏，可循环、可调速度，接红石。
- **节拍器**。

十五键这种排法不是我们原创的，是受一款已有的游戏启发，这个 mod 在它的基础上做了上面这些功能。

许可证：GPL-3.0-only。曲目来源见 `common/src/main/resources/assets/fifteen_key_ensemble/licenses/MUSIC-CREDITS.txt`，音乐符号用 Bravura 字体（OFL）。

## 支持的版本

| 工程 | Music Maker |
|---|---|
| forge-1.20.1 | 1.2.0 以上 |
| fabric-1.20.1 | 1.2.0 |
| neoforge-1.21.1 | 1.2.1 以上（含 2.0.0） |
| fabric-1.21.1 | 1.2.1 以上（含 2.0.0） |

想要别的 Minecraft 版本或加载器？请到 [Issues](https://github.com/Ch3225/fifteen-key-ensemble/issues) 提一个，写明想要哪个版本。

## 目录结构

```
common/                        四个版本共用：十五键界面、跟弹、总谱数据、编辑器、音乐盒的几何和动画（core/），贴图、语言文件、预置曲
versions/<加载器>-<MC版本>/     每个版本一个独立的 Gradle 工程；同一 Minecraft 版本的 Fabric 直接引用 Forge / NeoForge 工程的源码
tools/                         生成贴图、曲目说明的脚本
```

## 编译

每个版本是 `versions/` 下一个独立的 Gradle 工程，进到那个目录里运行 Gradle。Forge 用 JDK 17，Fabric / NeoForge 用 JDK 21：

```
cd versions/forge-1.20.1
./gradlew build
```

- Forge 工程还需要把 Music Maker 的 mod 文件放到 `versions/forge-1.20.1/libs/xercamusic-1.20.1-1.2.0.jar`；其余三个工程会自己下载。
- 产物在 `versions/<工程名>/build/libs/`：`fifteen_key_ensemble-<加载器>-<MC版本>-<版本>.jar`（Fabric 取不带 `-dev` 的那个）。
