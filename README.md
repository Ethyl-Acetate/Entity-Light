# Entity Light

让 Minecraft 实体真正发光的前置模组（lib）。它直接参与游戏的方块光照计算，不会在世界里放置任何光源方块，
所以不需要处理方块替换，也不会挡住活塞。

> 当前版本 0.1.0，处于可行性验证阶段，只有最基本的功能。

## 支持的版本

| Minecraft | 加载器 | 前置 | Java | 项目目录 |
|---|---|---|---|---|
| 1.7.10 | Forge | UniMixins | 8 | `forge-1.7.10` |
| 1.12.2 | Forge | MixinBooter | 8 | `forge-1.12.2` |
| 1.16.5 | Forge | 无 | 8 | `forge-1.16.5` |
| 1.20.1 | Forge | 无 | 17 | `forge-1.20.1` |
| 1.21.1 | NeoForge | 无 | 21 | `neoforge-1.21.1` |
| 26.1 | NeoForge | 无 | 25 | `neoforge-26.1` |

目前没有 Fabric 版本。

## 安装

客户端和服务端都要安装。把对应版本的 jar 放进 `mods` 文件夹：

- `entitylight-<加载器>-<版本>-0.1.0.jar`：前置模组本身，单独安装不会让任何实体发光
- `entitylight-demo-<加载器>-<版本>-0.1.0.jar`：可选的演示模组，让原版的画、矿车和玩家发光

文件名以 `-dev.jar` 结尾的只用于开发环境，不要放进正常的游戏。

## 在自己的模组里使用

在游戏启动时（模组的构造方法或初始化事件里）为实体类注册光源：

```java
import com.entitylight.api.EntityLights;

// 让 `MyEntity` 从它所在的方块发出 15 级的光
EntityLights.register(MyEntity.class, (entity, output) ->
        output.add(entity.blockPosition().getX(), entity.blockPosition().getY(), entity.blockPosition().getZ(), 15));
```

上面是 1.20.1 的写法，其他版本的接口相同，只是取坐标的方法不同。

- 子类会沿用父类的光源，注册了自己的光源时以自己的为准。
- 一个实体可以调用多次 `output.add`，从多个方块发光，例如一幅占多格的画。
- 多个光源落在同一个方块时，取最亮的。亮度为 1 到 15。
- 注册的方法在服务端每刻对每个已加载的实体调用一次，应该尽量快。位置或亮度改变后，光照会自动更新并同步给客户端。
- 把 `entitylight` 声明为自己模组的必需依赖。

完整的例子见各项目的 `src/demo`，例如
[1.20.1 的演示模组](forge-1.20.1/src/demo/java/com/entitylight/demo/EntityLightDemo.java)。

## 已知问题

### 1.7.10 可能存在的 bug

下面两个问题在 1.12.2 及以后的版本里已经修复，1.7.10 的代码还没有相应的处理。
它们是对照代码推断出来的，**还没有在 1.7.10 的游戏里复现过，也没有修复**。

1. **玩家下线后，原地可能留下一团光。**
   1.7.10 在玩家下线后的下一刻才移除光。如果附近没有其他玩家，区块可能在这之前就带着光保存并卸载了。
   这只涉及局域网或服务器里中途离开的玩家，单人游戏退出存档时有单独的处理。
2. **光源在区块边界附近移除时，客户端的相邻区块可能残留旧光。**
   如果客户端先收到带着旧光的相邻区块，光源随后移除，光源所在的区块最后才到，就没有人清除相邻区块里的旧光。
   这只影响客户端的显示，服务端的光照是正确的。

### 退出存档时卡死（1.12.2 和 1.21.1）

1.12.2 退出存档时，以及 1.21.1 切换维度后立刻退出存档时，游戏可能卡死。
1.21.1 不安装本模组也会发生。1.12.2 从代码和线程堆栈看是原版的问题，但没有做过不装本模组的对照。
详细的原因和依据见 [KNOWN_ISSUES.md](KNOWN_ISSUES.md)。

### 还没有测试过的情况

- 独立服务器和真实的多人联机，目前只用单人游戏的内置服务器测试过
- 26.1 的正式客户端，目前只在开发环境测试过

## 构建

需要上表中对应版本的 JDK。用 JDK 21 运行 Gradle 测试过。

```powershell
# 构建一个版本
.\gradlew.bat :forge-1.20.1:assemble

# 构建全部版本
.\gradlew.bat assemble
```

结果在各项目的 `build/libs` 里。如果 Gradle 找不到某个 JDK，用
`-Porg.gradle.java.installations.paths=<JDK 路径>,<JDK 路径>` 指定。

## 自动测试

自测会启动游戏，自动检查服务端和客户端的光照，然后关闭游戏：

```powershell
.\gradlew.bat :forge-1.20.1:runSelftest
```

结果在该项目的 `runs/selftest/report.txt` 里，最后一行是 `ALL PASSED` 表示全部通过。每个都会启动一个完整的游戏。

除 1.7.10 有自己的自测以外，其他版本共用 `selftest` 目录里的检查项目。

## 许可证

[Apache License 2.0](LICENSE)
