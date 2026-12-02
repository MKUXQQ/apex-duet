# 万蒂奇音效

当前开发资源包含 12 段 44.1 kHz 单声道 Ogg Vorbis，来源是本机安装的 Apex Legends 音频库。选角语音使用官方普通话录音；拔枪、收枪、开镜、开火、枪机、标记、艾科和口哨音效使用游戏原始音效。音频事件由本模组触发和混合，不是原游戏的完整事件混音。

这些提取素材仅用于本机私用构建。不要公开上传或再分发包含这些素材的 JAR 或资源包。

## 私人替换包

有自己录制且有权使用、或已获许可的音频时，可使用 `bake_vantage_audio.py --pack` 制作独立资源包。只替换提供的声音，未替换的继续使用 JAR 内置音效；不修改游戏安装文件，也不向任何服务器上传。

| 文件名（扩展名可选 `.wav`、`.flac`、`.mp3`、`.m4a`、`.ogg`） | 触发时机 |
| --- | --- |
| `select` | 选用万蒂奇 |
| `rifle_draw`、`rifle_holster` | 拔出、收起大招狙击枪 |
| `rifle_ads`、`spot` | 开镜、成功标记 |
| `rifle_fire`、`rifle_bolt` | 枪响、枪机复位 |
| `echo_deploy`、`echo_recall` | 部署、召回艾克 |
| `echo_launch`、`echo_double_jump` | 背包点火、主动二段推进 |
| `echo_whistle` | 抵达艾克时的哨声 |

例如，素材目录中只有 `rifle_fire.wav` 和 `select.ogg`，便只会生成这两项替换。提供 Python 3.10+ 和 FFmpeg，从 `fabric-26.3` 运行：

```powershell
python tools/bake_vantage_audio.py --pack "D:\我的音频" "D:\万蒂奇个人音效.zip" --ffmpeg "D:\工具\ffmpeg.exe"
```

在 Minecraft 26.3 资源包界面启用生成的 ZIP，并将它放在可能替换同一声音的资源包之上。输出文件必须为新文件。手动制作时，单声道 Ogg Vorbis 的路径是 `assets/apexduet/sounds/vantage/<文件名>.ogg`；本模组已有对应的声音注册，无需自行编写 `sounds.json`。

## 重新生成原创音效

除上述依赖外，生成原创拟音需要 NumPy。Windows 用已安装的中文系统语音生成终端播报，其他系统可通过 `--voice 文件.wav` 提供原创新录音。运行 `python tools/bake_vantage_audio.py --ffmpeg <路径>` 会重新渲染开发工程的 12 个声音文件，不会启动或更改已安装的游戏。
