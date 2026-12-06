# 背鳍匕首：2.33 原生动画、蒙皮、几何特效与声音实现

本文记录当前源码和已保存资产，不是另拟的动作方案。第一人称已由手描关键点表改为本机官方游戏导出的原生骨骼曲线、固定模型 bind 和权重蒙皮；视频用于核对动作身份、可见效果及光学时窗，文字不用于压缩原动作时长。本文不承诺游戏内一比一，也不把离线检查写成游戏观感验收。

## 1. 来源与证据

| 内容 | 实际来源 | 本地依据 |
| --- | --- | --- |
| 原生动画与骨架 | 本机官方安装的 `D:/steam/steamapps/common/Apex Legends/paks/Win64/common.rpak`，应用 `common(01).rpak` | `_work/dorsal-native-assets-2.33/manifest.json` 与其 `export/` 中的 CAST |
| 模型 bind、11 个受权骨及源模型对位 | 同一官方包中的 LOD0 模型；与现有 bbmodel/产品几何对位 | `_work/dorsal-native-model-2.33/model-calibration.json` |
| 武器独立声音 | 官方安装的 `audio/ship/general.mbnk` v50 和 `general_stream_patch_1.mstr` | `_work/dorsal-audio-2.33/official-bank-export/audio/`、`audio-validation.json` |
| 官方视觉参考 | EA Godzilla 活动展示、PlayApex 官方检视展示 | `_work/dorsal-official-2.31/ea-dorsal-item.mp4`、`playapex-dorsal-inspect.mp4` |
| 用户完整动作视频 | 用于动作身份及历史画面对照，不再作为产品音频输入 | `_work/dorsal-reference/dorsal-all-animations.mp4` |

原生资源由第三方只读解码器 reSource Xtractor 2.4.1 导出；这不意味着工具是 EA 官方工具。动画、模型和声音资产的来源是官方安装文件。保留官网/官方展示出处：`https://www.ea.com/games/apex-legends/apex-legends/news/godzilla-event`、`https://x.com/PlayApex/status/2122374364062450141`。

原始 `seqdesc.events` 尚未提取。CAST 中 Notifications 为空不能证明原作没有声音/VFX 事件：已核导出器未写出这些事件。因此下述 FX 秒数来自官方视频光学对照；声音在动作 t0 启动是本模组集成策略，均不得称为原生 notify。

## 2. 坐标、比例与固定 bind

- 产品黑鳞柄心保持局部 `(0,0,0)`，不是尾鳍。真 TIP 为 `(.5488862,.04492518,-.000020165)`，刃根界 `BLADE_START=.10840895`；`+X` 向真刀尖、`+Y` 向蓝晶背棘，Z 为厚度。
- 12 份原 DUET 几何、原纹理与 UV 保留；新增权重 sidecar，不改写原顶点资源。基础整刀长 `.800` 产品单位。源码 `FIRST_PERSON_SCALE=.615032`，基础长度约 `.492026` 视图单位；精确校准比值为 `.6150322265625`，不再使用旧比例，也不再追加手描 `p()×.5`。
- 源位置单位换算 `UNIT=.0254`。全轨共用 `C=(0,1,0,0)` 和 `OFFSET=(.0219154813673,-.0739094954155,.0471888698814)`；不针对某一动作另拟轴翻转或屏幕姿态拟合。
- 源骨 `def_c_base` 的固定握点 `GRIP=(-.00048828125,-1.875,-.7)`，源到模型的旋转四元数 `ROT=(-.5,-.5,.5,.5)`，均为 xyzw 顺序。

```text
knife.position = qrot(C, base.position + qrot(base.rotation, GRIP)) * UNIT + OFFSET
knife.rotation = C * base.rotation * ROT
product = G * official_bind_local
G.linear = .04129864892115346 * M
M = [[0,1,0], [0,0,-1], [-1,0,0]]
G.translation = (.0774349667272,-.0289090542448,-.0000201653559)
D_j = G * A_j * inverse(B_j) * inverse(G)
```

`A_j` 是相对动画 `def_c_base` 的完整仿射变换，`B_j` 是相对官方 bind `weapon_bone` 的骨变换。右/左掌分别来自 `ja_r_propHand`、`ja_l_propHand` 的 FK 轨；不能强制刀柄始终等于掌点，也不能在抛接时把刀重新锁回手里。相机叶节点的缩放不叠入刚性第一人称视图。

## 3. DANI v2 与真实 11 骨蒙皮

共有 **27 条** `assets/apexduet/animations/dorsal_native_*.bin`。大端 DANI v2 的 16 字节头依次为 `uint32 magic=0x44414E49`、`uint32 version=2`、`float32 fps`、`uint32 frameCount`。每帧 **164 个 float32**：

| 数据 | 布局 |
| --- | --- |
| 三路身体/武器姿态 | right_palm、knife_grip、left_palm，各 `position.xyz + quaternion.xyzw`，共 21 floats |
| 11 路局部蒙皮 | 每骨 `position.xyz + polar_rotation.xyzw + symmetric_stretch(xx,yy,zz,xy,xz,yz)`，共 143 floats |

位置连续线性插值，旋转 SLERP，对称伸缩线性插值；保留源非均匀缩放和剪切，不把刀片、颌部和伸缩刃全部当刚性整体。源关键帧时刻保持，有限动作时长严格为 `(frameCount-1)/fps`，不是 `frameCount/fps`；不统一倍速。

权重文件为 `geometry/dorsal_skin_weights.bin`（DWSK v1），每顶点最多 4 骨影响，骨索引与权重集合经过保存回读。骨顺序固定：

```text
0 def_c_base       1 def_c_plate_04  2 def_c_plate_05
3 def_l_jaw        4 def_l_teef      5 def_r_jaw
6 def_r_teef       7 def_c_plate_03  8 def_c_plate_02
9 def_c_plate_01  10 def_c_blade_slide
```

第一人称调用 `DorsalDaggerSkin.submit`，提交时快照 11 骨矩阵；BASE/CRYSTAL 两次延迟绘制共享该快照。原 `ItemModel` 接口保留给物品 GUI/其他视角，其旧分组展开逻辑不再代表第一人称原生变形。

## 4. 动作索引与精确时长

下表资源省略前缀 `dorsal_native_` 和后缀 `.bin`；末键从 0 起算。动作名为官方导出名，不能用历史视频中文标签替代索引。

| Clip / variant | 资源 | 官方曲线 | fps | 末键 | 时长/秒 |
| --- | --- | --- | ---: | ---: | ---: |
| DRAW 0 | draw_0 | drawfirst | 30 | 85 | 2.833333 |
| DRAW 1 | draw_1 | draw_sprinting_base | 30 | 18 | .600000 |
| DRAW 2 | draw_2 | draw | 30 | 45 | 1.500000 |
| DRAW 3 | draw_3 | draw3 | 30 | 36 | 1.200000 |
| DRAW 4 | draw_4 | draw2 | 30 | 51 | 1.700000 |
| DRAW 5 | draw_5 | draw_base | 30 | 30 | 1.000000 |
| DRAW 6 | draw_6 | draw_sprinting | 30 | 40 | 1.333333 |
| DRAW 7 | draw_7 | draw_sprinting3 | 30 | 46 | 1.533333 |
| DRAW 8 | draw_8 | draw_sprinting2 | 30 | 25 | .833333 |
| INSPECT 0 | inspect_0 | inspect_2_IP | 30 | 340 | 11.333333 |
| INSPECT 1 | inspect_1 | inspect_3 | 30 | 323 | 10.766667 |
| INSPECT 2 | inspect_2 | inspect_beam | 30 | 420 | 14.000000 |
| ATTACK 0 | attack_0 | melee_idle_first | 30 | 25 | .833333 |
| ATTACK 1 | attack_1 | melee_idle_second | 30 | 25 | .833333 |
| ATTACK 2 | attack_2 | melee_idle_third | 30 | 25 | .833333 |
| ATTACK 3 | attack_3 | melee_jump | 30 | 25 | .833333 |
| ATTACK 4 | attack_4 | melee_door_01 | 30 | 37 | 1.233333 |
| ATTACK 5 | attack_5 | melee_crouch | 30 | 25 | .833333 |
| ATTACK 6 | attack_6 | melee_sprinting_first | 30 | 25 | .833333 |
| ATTACK 7 | attack_7 | melee_sprinting_second | 30 | 25 | .833333 |
| ATTACK 8 | attack_8 | melee_sprinting_third | 30 | 25 | .833333 |
| SPIN 0 | spin | spam | 30 | 37 | 1.233333 |
| SPIN 1 | spin_sprint | spam_sprinting | 30 | 39 | 1.300000 |
| SHEATHE | sheathe | holster | 30 | 10 | .333333 |
| IDLE 站立 | idle | idle | 30 | 199 | 6.633333 循环 |
| IDLE 蹲姿 | crouch | crouch | 30 | 200 | 6.666667 循环 |
| IDLE 奔跑 | sprint | sprint | 36 | 20 | .555556 循环 |

`duration(IDLE, variant)` 的公开返回值是 0；表中三种 carry 长度是内部循环周期。完整权重的蹲/跑互换直接混合两条反握轨，不插入站立正握。R 的两条曲线有独立原时长，不拼接未知原生过渡，也不把多圈历史视频段当成一条原生动作。

### 状态与输入策略

- 当前玩家首次持刀为 DRAW0；同玩家再次切回，站立随机 2/3/4/5，奔跑或蹲姿随机 1/6/7/8，避免错误握向跨池。
- R：站立选 SPIN0，奔跑或蹲姿选 SPIN1；队列实际开始时按当时状态选择。没有根据名称盲接 `trans_idle_to_spam`。
- 三检视不紧邻重复上一个变体。DRAW/INSPECT/SPIN 中再按 F 或 R，最多保留一个完整后续展示，二者互换待播请求；不重置当前起势，不无限累积。
- 普通站立攻击仅随机 0/1/2；门优先 4，空中 3，蹲姿 5，跑姿随机 6/7/8。最短输入间隔 4 tick，当前攻击中只缓存一个后续攻击；伤害和方块交互由原版/服务端处理。
- 入口只衰减旧姿态相对新轨 t0 的残差：攻击 `.08s`，其他 `.13s`；不再逐帧反解屏幕刀尖。新动作保留自身原运动。
- 步相按 tick 积分并在 partial tick 内插。原生奔跑自带手臂循环，额外小幅步移仅补走路层；不在原生动作上重复叠反握旋转。Minecraft 未提供的滑索、滑铲和攀窗状态未另造入口。

## 5. Minecraft 原版手臂与材质

只使用原版 PLAYER / PLAYER_SLIM 手臂、玩家皮肤与袖层。`ARM_WIDTH=.276764`，经典臂横宽/厚约 `.069191`，细臂宽约 `.051893`；没有原作手模或独立手指，因此不能复现逐根手指夹持、张合及指腹接触。源掌位置保留，腕部仅将源旋转投影为原版前臂轴向 roll。

View 在 roll 之后按可见掌端接点求臂锚：`PALM_END=(10-8.8)×1.04/16=.078`，`PALM_DEPTH=2×ARM_WIDTH/16=.0345955`，`frameOrigin=grip-.078Y+.0345955Z`。肩锚 R `(.64,-.88,-.28)`、L `(-.58,-.90,-.28)`；左利手镜像 X 和皮肤侧，支持手被其他物品占用时不强画第二臂。

BASE 使用原色纹理和变形后的几何法线反射，写深度；CRYSTAL 用原 MER-G 晶体遮罩加色，order1，不写深度。源 normal-map/完整 PBR 未接入；这里的几何高光不等于原游戏材质。

## 6. 零粒子几何特效与当前光学时窗

**不生成点状、烟雾状或其他粒子。** 生产 FX 只有固定连续几何 WAKE/BEAM，按动作时间变换顶点、alpha 与自发光采样。没有刀体副本、历史发射器、全屏光球、完整风车光轮或刀尖大扇面。

| 组件 | 几何与挂载 |
| --- | --- |
| EDGE_WAKE | 3 条 × 8 纵段 × 4 周面＝96 quads，沿刃短焰；使用 `dorsal_slash_arc`，当前由动作姿态估计刀尖速度驱动，非原生 FX notify |
| HEAT_RAY | 12 周面 × 20 纵段＝240 quads，近根加密，末端收细；`dorsal_heat_ray` 为 32 帧流动贴图 |
| 刀尖束锚 | `joints[10]`，即 `def_c_blade_slide` 变形后的真实 TIP；方向取其变形后的 +X 并归一化，不把刃的伸缩直接乘进束长 |
| RELEASE 兼容入口 | `submitRelease` 不提交几何；releaseScale/releaseAlpha 为 0，没有离刀绿色能量体或冲击环 |

固定几何总量 336 quads，按可见状态选择提交；WAKE/BEAM 分别使用 DORSAL_WAKE/DORSAL_BEAM shader define。QUADS、无剔除、LIGHTNING 加色、反 Z GREATER_THAN_OR_EQUAL，不写深度；order2 为短沿刃焰，order3 为束。

BEAM 顶点 RGB 保存 `round(clock×4096)` 的 24 位时钟，vsh 从原始 RGB 解码，不能先乘 ColorModulator.rgb。fsh 在相邻 atlas 帧之间插值；不是 Minecraft tick 间跳换，也不依赖外部 GameTime。UV 保持局部坐标，纹理 clamp。

### 三检视时窗：动作起点后的秒数

以下均为官方视频光学对照后落盘的包络，**不是 seqdesc.events 时间**。

| 状态 | 充能/前奏 | 进入 | 主体 | 收尖/结束 |
| --- | --- | --- | --- | --- |
| INSPECT0 基础 | 不加充能，保常态晶体 | 无束 | 无束 | 无大型外焰或离刀体 |
| INSPECT1 前向 | 2.90～6.50 分层充能 | 6.50～6.73 | 6.73～7.53 附刀短束 | 7.53～7.80，之后附刀束为 0 |
| INSPECT2 朝天 | 4.50～9.60 充能；7.43 起渐显口部薄气焰 | 9.60～9.76 强束进入 | 9.76～12.80 | 12.80～13.07，之后强束为 0 |

INSPECT2 的前奏薄气焰延续至强束接替：同一个连续管体，低包络上限 `.10`，局部长度 `.32`、半径 `.045`，没有烟雾粒子逻辑。`7.43～9.60` 是可见前奏段，不是把强束提前到这一段。

源码每层 `from=chargeStart+.65i`，充能以三次 smoothstep 在强束前 `.10s` 达到目标 `.98`。常态 `Ei=.44+.018sin(1.9t-.65i)`；出束结束后 `.50s` 冷却，`finScale` 恒为 1，不另外施加文字版 1.09/1.12 膨胀；实际分片形变由原生 11 骨数据驱动。

前向/朝天束的局部目标长分别 `1.25/6.5`，目标半径 `.115/.095`，继承 `.615032` 父缩放；前 `.10s` 伸长、前 `.16s` 展宽，退出段半径收至 10%，alpha 在时窗末端归零。喷流提交强度 `.62×beamAlpha`；fsh 从实际变形后的视图坐标导数求表面法线，按朝向填充连续冰蓝内芯，再叠贴图流脊与侧缘衰减，避免只剩空心管边。

**明确缺项：** 官方前向吐息在约 7.80s 后转为离刀绿色扩散能量体；当前没有该体，不把它替换成仍粘在刀尖的蓝束，也不宣称全 FX 已一致。相机环境光、完整原材质和原生 FX 事件图未复现。

## 7. 24 条完整官方独立声音

所有产品位于 `sounds/dorsal_dagger/`，48kHz 单声道；每条保留一个完整原速官方 WAV，**不按动画长度截尾，不补动作长度静音，不加旧视频延迟**。仅双声道平均、必要衰减、3ms/6ms 边缘淡变和 Vorbis 编码；无正增益、降噪、变调、倍速或视频混音。

下表源名统一省略 `Hopscotch_Mvmt_Blade_IP_` 前缀；声音长度和第 4 节动画长度是两套独立数据。

| 事件/OGG | 官方源 WAV 后缀 | 完整声长/秒 |
| --- | --- | ---: |
| draw_0 | Draw_First_2ch_v1_01 | 3.142375 |
| draw_1 | Draw_SprintingBase_2ch_v1_02 | .994563 |
| draw_2 | Draw01_2ch_v1_02 | 1.651729 |
| draw_3 | Draw03_2ch_v1_02 | 1.837250 |
| draw_4 | Draw02_2ch_v1_03 | 2.112125 |
| draw_5 | Sprint_To_Crouch_2ch_v1_01 | 1.363813 |
| draw_6 | Draw_Sprinting01_2ch_v1_02 | 1.600000 |
| draw_7 | Draw_Sprinting03_2ch_v1_01 | 2.005667 |
| draw_8 | Draw_Sprinting02_2ch_v1_01 | 1.812500 |
| spin | Spam_2ch_v1_05 | 1.346479 |
| spin_enter | Idle_To_Spam_2ch_v1_01 | 1.044188 |
| inspect_0 | Inspect02_2ch_v1_01 | 12.130417 |
| inspect_1 | Inspect03_2ch_v1_01 | 18.219292 |
| inspect_2 | Inspect01_2ch_v1_01 | 17.666667 |
| swing0 | Melee_Idle_First_2ch_v1_02 | 1.475146 |
| swing1 | Melee_Idle_Second_2ch_v1_01 | 1.516333 |
| swing2 | Melee_Idle_Third_2ch_v1_03 | 1.491667 |
| swing3 | Melee_Jump_2ch_v1_02 | 1.491667 |
| swing4 | Melee_Door_2ch_v1_01 | 1.496292 |
| swing5 | Melee_Crouch_2ch_v1_01 | 1.559729 |
| swing6 | Melee_Sprint01_2ch_v1_01 | 1.516333 |
| swing7 | Melee_Sprint02_2ch_v1_02 | 1.476000 |
| swing8 | Melee_Sprint03_2ch_v1_01 | 1.373667 |
| sheathe | Holster_2ch_v1_04 | .263583 |

`draw_5` 的反直觉文件名由真实 DrawBase bank selector 确认，对应源索引 20405～20408 中的 take01，不是按名字猜用跑步拔刀。站/跑 SPIN 当前均使用同一完整 Spam_05 源；`spin_enter` 已注册并有完整声音资产，但没有盲接动画或播放入口。

音量 `.84`、pitch 1、无距离衰减。一般输入设置下一玩家 tick 为动作起点，`pendingSound` 到 `tickCount>=start` 才播放；DRAW 与队列衔接按当前 tick 开始。该 t0 播放安排不证明原作随机 take、事件触发点或最终听感同步。

自然动作结束回 IDLE 保留声音尾音；新动作、GUI/overlay、使用物品、睡眠、其他施法占用、死亡、丢失 owner 或切其他物品停止声音并清待播/队列。切空手允许 `.333333s` 原生 SHEATHE 与完整 `.263583s` Holster 声，不阻挡下一件物品。

## 8. 接口与验收边界

```java
DorsalDaggerMotion.sample(Clip clip, int variant, float time, float movement, float crouch, float sprint)
DorsalDaggerMotion.duration(Clip clip, int variant)
DorsalDaggerMotion.skin(Clip clip, int variant, float time, float crouch, float sprint)
DorsalDaggerSkin.submit(PoseStack poses, SubmitNodeCollector collector, float energy,
                        DorsalDaggerEffectState effects, Matrix4f[] joints)
DorsalDaggerFx.submit(PoseStack stack, SubmitNodeCollector collector, DorsalDaggerEffectState state,
                      Clip clip, int variant, float clock, Matrix4f[] joints)
```

`sample` 返回 `Sample(hand,knife,support,unfold,energy,beam)`；`skin` 返回独立的 11 个局部矩阵。DRAW/INSPECT/ATTACK/SPIN 索引分别经 floorMod 9/3/9/2。Hands 对刀姿态与比例变换后，使用同一组 joints 提交权重蒙皮和刀尖束，防止原生伸缩刃与 FX 分离。

已保存的检查依据：

- `native-skin-validation.json`、`model-calibration.json`：源 FK、模型对位、固定 bind、完整局部仿射及保存误差。
- `native-spin-sprint-validation.json`、`native-spin-sprint-runtime.json`：新增反握 R 的原关键帧、11 骨、端点和索引；原 26 份资源字节不变。
- `_work/dorsal-integration-2.33/check_playback.py`：实际 Hands 对录制桩 API 的队列、状态池、声尾/中断、下一 tick 播声及连续步相检查；Motion/渲染/声音为桩。
- `audio-validation.json`、`full-source-validation.json`、`drawbase-event-audit.json`：官方完整音源、保存解码及 24 条 OGG 精确源帧长度。

这些不是游戏客户端观感、主观试听或 FPS 结果。本次文档不记最终构建、GPU 或安装为完成；最终产物与部署由主控独立交付。原版方臂、原生事件未提取、离刀绿色能量体缺失、normal/PBR 未接入等限制保留，不能据此称动作、手指、材质、音效时机及全 FX 已完全一比一。
