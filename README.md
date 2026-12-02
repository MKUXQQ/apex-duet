# Apex：英雄与传家宝（Apex Duet）

这是 Minecraft Fabric 模组工程，模组 ID 为 `apexduet`。项目把 Apex Legends 的英雄技能、进化护盾与天赋，以及多种传家宝/武器的第一人称模型、动作、声音和特效带入游戏。当前源码面向 Minecraft **26.3**。

> 稳定版下载：在本仓库的 GitHub Releases 页面下载最新 `apex-duet-fabric-*.jar`。

## 本版重点：稚狐夜刃手臂显示修复

`2.19.1+26.3` 只处理拿出稚狐夜刃后短暂出现的手臂消失问题。绘制逻辑会在首次绘制时接管玩家，并在每帧恢复缓存的原版手臂和袖层可见状态；只有自定义手臂确实完成绘制时，才跳过对应的原版手臂绘制。**稚狐夜刃的动作、刀路、模型大小和特效没有因本次修复而调整**；沿用此前用户确认正确的动作版本。

验证：Gradle 离线构建通过，JAR 内模组版本、关键类及资源已检查。尚未启动游戏做实机验证，因此“实机中手臂消失已消除”仍需游戏内确认。

## 功能一览

- **英雄终端与英雄选择**：持有英雄终端后右键打开名单；名单涵盖多位英雄，当前可选用并实装技能的是动力小子、疯玛吉和万蒂奇，其他名单条目显示为未实装。
- **动力小子**：蝴蝶刀、兴奋剂、跳板、技能动画与音效；跳板支持空中再次调整方向和天赋扩展。
- **疯玛吉**：暴动钻头、破坏球、火焰与加速垫、震荡效果、侦测标记及对应天赋。
- **万蒂奇**：埃科、侦察目镜、狙击枪、开镜/倍率切换、敌人标记与天赋。
- **物品与补给**：绝命二重奏、稚狐夜刃、棒球棍、蝴蝶刀、英雄终端、护盾电池/小型护盾电池、注射器和医疗箱；英雄战斗界面提供补给轮盘与使用动作。
- **动作与表现**：原版玩家方块手和皮肤袖层、武器第一人称动作、模型、轨迹/发光等效果、界面、提示音与英雄语音。具体资源以 `src/main/resources` 为准。

## 版本与运行要求

| 组件 | 版本要求 |
| --- | --- |
| Minecraft | 26.3 |
| Fabric Loader | 0.20.1 或更新版本 |
| Fabric API | 0.165.0+26.3 或适配 26.3 的更新版本 |
| Java | 25 或更新版本 |

模组同时包含公共/服务端逻辑和客户端逻辑。单人游戏在安装了 Fabric 的客户端安装即可；多人游戏中，服务器和要使用模组功能的客户端都必须安装兼容版本的 Apex Duet、Fabric Loader 与 Fabric API。仅装客户端不能在未安装本模组的服务器上使用英雄技能、天赋和服务端物品逻辑。

## 安装与开始使用

1. 确认实例运行 Minecraft 26.3、Java 25，并已安装 Fabric Loader 与 Fabric API。
2. 从 GitHub Releases 下载最新 `apex-duet-fabric-*.jar`，放入该实例的 `mods` 文件夹。多人游戏还需把相同版本装到服务器 `mods` 文件夹。
3. 启动游戏，在创造模式物品栏打开 **apex** 标签，或使用下方 `/give` 命令取得物品。
4. 手持英雄终端，右键打开英雄名单；左键选英雄，之后用键位设置中的 Apex 类别技能按键。再次持终端打开名单，可取消或更换英雄。
5. 任何玩家都可使用传家宝物品。将绝命二重奏、稚狐夜刃或棒球棍拿在主手时，按默认 **F** 检视；在控制设置中可更改检视键。动力小子持蝴蝶刀时也可按检视键转刀。

> 键位以游戏“选项 → 控制 → 按键绑定 → Apex”显示为准。用户配置或其他模组可能改变按键。

## 默认按键

| 功能 | 默认键 | 说明 |
| --- | --- | --- |
| 检视物品 | F | 检视支持的传家宝；稚狐夜刃和绝命二重奏使用各自的检视动作。 |
| 战术技能 | Z | 疯玛吉：按住瞄准钻头，松开施放；动力小子：使用兴奋剂；万蒂奇：部署/召回埃科或跃迁。 |
| 绝招 | V | 疯玛吉：施放破坏球；动力小子：投掷跳板；万蒂奇：拔出或收起狙击枪。 |
| 选择天赋 | U | 护甲进化获得选择提示后打开天赋选择界面。 |
| 补给轮盘/中断 | X | 打开补给选择；补给动作中再次按键可中断。 |
| 万蒂奇主镜/侧镜 | B | 万蒂奇狙击枪瞄准时切换瞄准镜。 |
| 万蒂奇主镜倍率 | R | 万蒂奇狙击枪瞄准时切换主镜倍率。 |
| 跳跃 | 空格 | 跳板腾空后的额外跳跃按键（可用次数取决于天赋）。 |

## 物品 ID 与获取

可在创造模式的 **apex** 标签页找到常用武器、终端和补给。启用作弊或有权限时，也可通过 `/give` 获取：

```mcfunction
/give @s apexduet:hero_terminal
/give @s apexduet:twin_blades
/give @s apexduet:fox_blades
/give @s apexduet:grand_slam
/give @s apexduet:butterfly_knife
/give @s apexduet:shield_cell 4
/give @s apexduet:shield_battery 2
/give @s apexduet:syringe 4
/give @s apexduet:med_kit 2
```

英雄技能生成的暴动钻头、破坏球、跳板、埃科和万蒂奇狙击枪属于技能实体/表现物，不是都作为普通创造栏装备提供。物品的本地化名称见 `src/main/resources/assets/apexduet/lang/zh_cn.json`。

## 指令

- `/qqapex`：显示简要用法。
- `/qqapex hud`：显示 Apex 界面缩放和位置。
- `/qqapex hud scale <倍率>`：调整界面缩放，范围为 0.5–3 倍。
- `/qqapex hud pos <x> <y>`：设置相对默认位置的物理像素偏移；X 向右为正，Y 向上为正。
- `/qqapex hud reset`：恢复默认界面设置。
- `/qqapex inspect <basic|ben|bottle|bottle_on_kill|sushi_1|sushi_2|sushi_3|ash|pathfinder|revenant>`：在主手持有绝命二重奏时播放对应检视。
- `/qqapex armor reset`、`/qqapex armor reset @s`、`/qqapex armor reset <玩家>`：重置指定玩家的 Apex 护甲/进化状态并恢复生命。`@a` 可重置全体在线玩家。此指令要求管理员权限；单人游戏世界所有者可使用。

HUD 指令通过服务端发给当前客户端，因此客户端和服务端需要运行兼容模组。

## 源码与资源目录

```text
src/main/java/       模组注册、物品、英雄技能、网络、服务端状态和通用逻辑
src/client/java/     第一人称手臂/武器渲染、动作、客户端输入、HUD 和客户端特效
src/main/resources/  模组元数据、Mixin 配置、模型几何数据、贴图、声音、语言、配方和数据定义
tools/               离线资源生成、采样/验证、素材处理与构建辅助脚本
gradle/wrapper/      Gradle Wrapper 配置与启动文件
build.gradle         Minecraft/Fabric/Java 版本、依赖和构建配置
settings.gradle      Gradle 工程配置
```

正式源码范围及个人/临时文件排除说明见 [docs/SOURCE_SCOPE.md](docs/SOURCE_SCOPE.md)。

Fox blades 的关键源码入口：`FoxBladeHands.java`（玩家双臂接管和绘制）、`FoxBladeMotion.java`（动作状态/姿态）、`FoxBladeFrames.java` 与 `FoxBladeAttackFrames.java`（动作帧）、`FoxBladeEffects.java` 与 `FoxBladeVfx.java`（攻击效果）、`FirstPerson.java`（第一人称手臂与皮肤袖层）。本次手臂可见性修复还涉及 `client/mixin/DuetHands.java`。

模型和贴图作为源码资源一同保留在 `src/main/resources/assets/apexduet/`；离线生成脚本在 `tools/`。脚本如需原始创作工程、参考素材或本机依赖，其适用条件应以脚本注释及参数为准；发布仓库不会包含私人游戏安装目录、临时缓存或参考视频。

## 从源码构建

需要安装 JDK 25。Windows PowerShell：

```powershell
.\gradlew.bat build
```

macOS/Linux：

```sh
./gradlew build
```

Gradle Wrapper 会在首次运行时获取 Gradle 9.8.2。构建完成的模组 JAR 位于 `build/libs/`。如果网络不可用且构建依赖均已缓存，可尝试 `build --offline`。

## 许可与素材

本仓库公开项目源码与资源的目的在于展示和协作开发。Apex Legends、英雄名称及相关原始素材属于各自权利人；本项目不代表 EA 或 Respawn Entertainment。第三方库仍遵循其各自许可。若要转载或再分发素材，请先确认对应权利与许可。

## 反馈与问题定位

提交问题时请注明 Minecraft、Fabric Loader、Fabric API、Java 和模组版本，并描述操作步骤。涉及动作或渲染问题时，附上动作发生阶段及画面/日志信息有助于定位。请先确认是否只影响特定英雄、物品、皮肤臂型或服务器。
