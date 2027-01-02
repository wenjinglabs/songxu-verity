# 本地台词和可选云端对话

游戏通过本机回环地址和临时凭证访问启动器。LocalDialogue 读取最新的用户消息，优先匹配整句，其次匹配最长关键词。首次回复依照玩家选择的风格，重复问同一话题会轮换台词。玩家昵称和故事进度只保留在本次游戏的内存里。匹配不到时使用预设的引导回复。

语料文件位于 FCL/src/main/assets/verity-lines.txt。每行用竖线分隔主题、关键词和三条以上回复，关键词用英文逗号分隔。等号表示整句匹配。修改语料后需重新构建启动组件和对应的轻量安装包。

## 0.5.1 对话适配

启动时 PlayOptions.managed 先备份旧配置，再生成受管配置。ManagedConfig 只拦截 Verity 6.0.0 注册设置入口和打开配置页的操作，保留渲染回调。启动器仍提供对话和录音授权设置。

玩家授权后，ChatSession 在进入世界时创建 CloudDialogue。DialogServer 和 PhoneVoice 共用此会话。只处理匹配本机玩家的游戏输入和手机对话，不向网关发送整段模组提示词。对话服务返回中文字幕和英文台词，朗读沿用本机 Ryan。离开世界清空会话。服务未启用或调用失败时使用本机台词，失败后 30 秒内跳过云端。剧情事件仍由本机处理。

## 单人世界适配

游戏版号由已安装的 Verity JE 和 FCL 固定。用 emd 核实 Minecraft 1.20.1 对应 Java 17。Forge 47.3.19 使用设备安装的版本，和 emd 的最新版分开。该旧版没有对应的 emd 预设。独立模块使用 Forge 事件和客户端 Mixin。首次在本机单人世界时提示输入方法，未开箱时调用 Verity 自带的文字回复流程；角色现身或已在背包时交回原模组处理。不会改动上游模组包。

APK 内的 songxu-dialog.jar 只包含本项目 JoinChat、WorldVoice、StoryVoice 类及描述文件。构建时以已安装的官方模组、Forge 和 Minecraft 的相同版本库作为编译依赖，不要将它们打入 jar。把游戏目录下的 Verity 6.0.0、Forge universal 与 client、srg client、Mixin 0.8.5、eventbus、fmlcore、fmlloader、javafmllanguage、forgespi、mergetool-api、brigadier、authlib、guava、gson、datafixerupper、slf4j-api 等依赖放到同一临时目录，再运行

    bash dialog/forge/build.sh /path/to/dependencies

## 片头宽屏适配

运行 bash dialog/forge/display.sh /path/to/dependencies 可以构建 songxu-display.jar。除上述 Forge、eventbus 和 SRG client 外，依赖目录需包含 Mixin 0.8.5。打包脚本生成客户端 Mixin 清单，依赖不打入产物。IntroBackdrop 为片头填充黑色背景，PhoneScale 在启动器开启放大选项时按窗口尺寸计算界面比例。此扩展与聊天开关独立。

## 手机语音

从本机已校验的 Verity 6.0.0 模组读取 assets/verity/tts/piper.zip，单独核对 SHA-256，使用 Ryan 英文模型。本机台词的中文显示和英语发音分别来自 verity-lines.txt 和 verity-english.txt，按话题与序号对应。说话时只在内存里保留当前录音。手动听写确认发送后交给本地 DialogServer。免提须另行同意，停顿后在设备上自动处理。WorldVoice 通过带本次会话凭证的本机回环请求报告 Forge 登录、退出和预先列出的剧情事件编号。只有窗口处于前台、正在操控角色且已经进入世界时才自动监听。说话结束后释放录音设备，朗读结束后再恢复监听。

可选下载使用启动组件内的 voice-parts.txt 校验压缩分块和解压后的文件。第三方许可见 assets/voice-notices.txt、assets/COPYING.txt。语音包无需放进安装包。若需要自己构建，在 Android 项目根目录执行以下命令。需要 Android NDK 27，发布自己的分块时请配置自己的下载域名并同步新索引。

```sh
mkdir -p ../voice
cd ../voice
curl -fLO https://github.com/k2-fsa/sherpa-onnx/releases/download/v1.13.3/sherpa-onnx-v1.13.3-android.tar.bz2
curl -fLO https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-streaming-zipformer-zh-14M-2023-02-23.tar.bz2
curl -fLO https://raw.githubusercontent.com/k2-fsa/sherpa-onnx/v1.13.3/sherpa-onnx/c-api/c-api.h
shasum -a 256 -c <<'HASHES'
04acacdb5eaa41d814e7792e7906168d147af6023faa9e9caf38b2f321b4cf52  sherpa-onnx-v1.13.3-android.tar.bz2
2cbd71b640d9c37d3784f29367333a4577b0398b62e9deeed418170b081cba8b  sherpa-onnx-streaming-zipformer-zh-14M-2023-02-23.tar.bz2
587e1039cc4ee242169494f3c0ba5baecc22482341168d88d57db965e1e77fa9  c-api.h
HASHES
tar xjf sherpa-onnx-v1.13.3-android.tar.bz2
tar xjf sherpa-onnx-streaming-zipformer-zh-14M-2023-02-23.tar.bz2
cd -
bash dialog/voice.sh ../voice
python3 scripts/pack-voice.py ../voice
```

## 0.4.21 性能适配

客户端扩展仍以 Forge 47.3.19、Minecraft 1.20.1 的 SRG 名称和 Verity JE 6.0.0 为目标。构建 display.sh 时依赖目录需包含 Verity 6.0.0。IntroBlit 只替换片头画面的绘制资源，复用一张动态纹理，在单独线程预读下一帧。低档设备由启动器设置 songxu.compactEffects，缩放到 960 × 540 后上传。首次解码仍读取原始图片。关闭片头时回收专用资源。解码失败则回到原版绘制。

LightTick 在每帧光束更新后检查是否需要重算区段。连续样本使用相同的中心块时提前退出，灯光改变后沿用原模组的区段合并与刷新。低档设备在光束数量不变时将重算间隔调到 75 毫秒，其他设备维持 50 毫秒。排查问题时可分别加 -Dsongxu.disableLightCache=true 和 -Dsongxu.disableIntroStream=true 关闭对应优化。

中文免提识别器只由 OfflineVoice 线程持有。每段录音使用独立识别流。空闲时回收，关麦、离开世界、后台和系统内存压力也会触发清理。语音桥与 voice-parts.txt 必须来自同一次构建，旧的普通话模型和 Ryan 文件可以复用。

## 0.4.22 角色渲染

构建仍用 display.sh，依赖目录还需游戏使用的 JOML。SphereDraw 只接管 16 × 16 的脸和牙齿，复用局部位置、纹理坐标和法线。原有颜色、光照、变换和顶点顺序保留。其他尺寸继续由 Verity 绘制。

DemonDraw 根据镜头距离选择网格。在普通视野下，靠近至 24、12、6 格时依次提高精度，远离至 6.5、13、26 格后才切换至更低一档，防止边界反复切换。放大视野内的角色时等效距离缩短。近景、打开界面、生成期间或格式不符时沿用原网格。每个网格缓存只启动一个低优先级线程，按骨骼收缩短边，锁定边界并检查三角形朝向与纹理接缝。所有骨骼准备好后同时生效，退出世界释放。三档额外网格数据约 2.2 MB，来源是运行时已加载的模型。

调试时可分别用 JVM 参数 `-Dsongxu.disableSphereCache=true` 和 `-Dsongxu.disableDemonLod=true` 恢复对应的原始渲染路径。用相同视角对照近景表情和牙齿、变身、远近切换与望远镜，帧率以设备实测为准。

## 0.4.23 主动搭话和剧情声音

本地单人世界第一次在黄豆附近发现玩家时，把剩余的空闲聊天计时器限制在 600 个游戏刻内。后续沿用模组自己的条件和间隔。StoryVoice 仅匹配 Verity 6.0.0 的 13 条固定事件，在原生朗读关闭且本地会话生效时传递事件编号。普通聊天只走 DialogServer，避免重复发声。不会转交任意网络消息。

PhoneVoice 在当前世界的前台会话内最多暂存三句，过滤两秒内相邻重复以及等待超过二十秒的台词。玩家正在讲话时优先听完并回复。空闲时释放录音器再播报，结束后延迟 350 毫秒恢复免提。切后台、关麦和离开世界清空待播队列。

## 游戏内邀请与语音提示

启动器确认创建后，前台会话准备好时才发送 publish。RoomAuto 等首个单人世界加载完成后尝试开放一次，不自动开启作弊。访客仅在标题页收到 join 后连接 127.0.0.1 上的本地游戏端口一次。取消连接或离开该世界不重复执行。ready 仅用于邀请页面显示号码。断开中继后请退出世界以关闭局域网。

安卓端继续负责联机、VPN、麦克风授权、识别和播放。启动参数 songxu.hud 指向私有缓存里的临时文件，文件只含本机端口和随机凭证。HudServer 只监听 127.0.0.1，验证后发送联机方式、状态、房主号码、语音状态和字幕，空闲时每三秒检查连接。HudLink 在后台接收，连接丢失后清空数据。普通界面隐藏时、暂停菜单内和聊天面板打开时不重复绘制字幕。需要再次查看联机信息时可以使用安卓侧栏。

按原有流程用 JDK 17 和 Forge 47.3.19 对应的 SRG 依赖执行 display.sh。下列命令可在仓库根目录单独测试本机通信，不需要启动游戏。

```sh
javac --release 17 -d dialog/build/hud-test FCL/src/main/java/com/tungsten/fcl/activity/HudServer.java FCL/src/main/java/com/tungsten/fcl/activity/RoomEndpoint.java dialog/forge/HudLink.java dialog/test/Hud*.java
java -cp dialog/build/hud-test com.tungsten.fcl.activity.HudBridgeTest
```
