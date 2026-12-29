# 嵩序黄豆 · Android 0.4.16 组件更新

基于 [FCL](https://github.com/FCL-Team/FoldCraftLauncher/commit/07e0ebffcbf06a9c59e70a775ef411c75b5f8ecd) 修改，保留上游 GPL 许可和版权说明。协议、运行库、首页、角色、底部导航、设置与启动检查使用 [NexioUI 0.1.7](https://github.com/HaoZai000/NexioUI)。首页和设置等页面由 AndroidX Navigation 3 管理，转场采用 Nexio 的缓动曲线，颜色跟随系统深浅模式。桌面图标保留应用标识，游戏内触控和崩溃诊断沿用 FCL。非官方发行。

## 使用

Android 10 及以上 ARM64 设备。安装后阅读协议，等待启动组件和运行库准备好，再点「开始游戏」。Android 10 需要按系统提示确认安装兼容组件。名字会自动生成，也可以点「换一个」或自己改。启动器竖屏显示，保留手机状态栏和底部导航栏。只有进入游戏后才切成横屏全屏。只提供新建离线角色入口。请使用有权使用的游戏账号和资源。

0.4.16 适用于已安装 0.4.15 的 Android 11 及以上手机。连接不计流量的 Wi-Fi 打开首页，组件准备好后下次冷启动生效。「设置 → 主题」中的明暗模式和页面插画选择器都采用底部导航栏的宽度比例并居中，大字体下会为文字适当加宽。Android 10 继续使用原组件。

进入新版组件后，默认首页显示湖边笑脸，游戏准备页显示书中世界。之前手动固定过插画的用户可到「设置 → 主题 → 页面插画」改回「按页面」。桌面和启动页使用同一张黑底黄脸图标。底部使用 NexioUI 导航栏，可切换「首页」「怎么玩」「设置」。切换角色和游戏进度在首页内，开源声明在「怎么玩」内，主题、对话和软件更新在设置内。进入这些二级页面后会隐藏底栏，返回即可回到原来的一级页面。设置里可以开关对话、选回复时机和说话风格，修改会自动保存，下次进入游戏时生效。

启动时自动应用适合低配手机的画面设置，视距为 3 个区块，模拟距离为 5 个区块，减少粒子、云层和阴影。渲染分辨率随屏幕大小调整，关闭垂直同步，游戏帧率设为不限。实际帧率受手机硬件、散热和系统限制。横屏游戏和触控区一起避开挖孔和刘海。

## 好友联机（试用）

两台手机使用同版，取不同的名字。在首页选择「好友联机」，选择创建房间或填写好友发来的邀请码，确认后回首页点「开始联机」。首次会按需下载约 4 MB，系统可能提示 VPN 授权，会影响其他 VPN 连接。只有信任的好友才适合共享世界和邀请码。

1. 房主进入单人世界，点 Esc → 对局域网开放，确认开启。等邀请码弹出后复制给好友。
2. 好友使用邀请码启动，连好后在游戏里选「多人游戏」，刷新后进入陶瓦联机大厅。
3. 游戏侧栏「功能 → 联机菜单」可以查看状态或断开。房主关闭房间会让其他人断开。每次退出游戏都结束本次联机。

联机使用 [陶瓦](https://github.com/burningtnt/Terracotta) 和 EasyTier。模组剧情、对话及不同网络下的多人兼容性尚未做双机验证。建议先用新世界试用。

## 和 Verity 聊天

本机对话默认开启，不需要登录，没有次数限制。进入单人世界后点「聊天」，用「键盘」输入，再点「确认」。可以试试「我叫小禾」「我叫什么」「天黑了怎么办」「讲个故事」「继续」。回复来自内置语料，范围有限，不能替你操作游戏。名字只在本次对话中记住。可在「设置」选择回复时机和风格。

详见[文字对话](dialog/README.md)。

## 软件更新

从 0.3.0 或更早版本升级，请直接覆盖安装，保留角色和存档。0.3.1 起在打开首页时检查新版，0.4.4 起点「开始游戏」时也会检查。选择「下次再说」后，半小时内不会再次自动提示。连接不计流量的 Wi-Fi 时自动准备更新，其他网络会先询问。点击「安装更新」后按手机提示操作。也可以在设置底部点「检查更新」。检查失败可继续玩游戏。首次检查遇到网络错误时自动重试一次。点开始游戏最多等待 4 秒，超时后检查会继续。返回应用时若系统尚未安装新版，会提示继续安装。更新后的首次首页会显示实际版本号。

请直接覆盖安装，保留存档。新版会优先复用匹配的旧启动组件，只下载变化的部分。如果旧文件无法复用，需要分项下载启动组件。使用流量时，增量更新失败后会再次询问。

0.4.6 起，应用本身也能识别后续版本提供的增量安装包。合并后仍会核对完整安装包的大小、摘要、版本和应用签名，安装必须由用户确认。

下载清单位于 https://dl.ggaag.com/verity/latest.json 。主程序仅接受指定版本目录的 ARM64 安装包。安装前会核对大小、SHA-256、应用标识、版本和签名。发布使用原测试版的本机证书，关闭调试功能。自建签名不同，无法覆盖其他签名的版本。

## 下载说明

安装包小于 2 MB。启动组件和约 62 MB 的运行库由嵩序下载站通过 Cloudflare 提供。进入游戏还要准备游戏本体、Forge、资源文件和约 259 MB 的模组。Minecraft 和模组从原站或既有镜像下载。语料随启动组件提供。建议连接 Wi-Fi，留出 4 GB 空间。

下载开始后可以回到桌面或切到其他应用。在 Android 13 及以上版本，首次下载时会询问是否允许通知。允许后可在通知栏查看进度并点按返回，拒绝也能继续下载。启动组件、运行库、游戏和模组的下载使用前台服务。应用退到后台时，下载完成后等你回来再打开下一个界面。强制停止、从最近任务里关闭应用或系统省电限制可能中断任务，重新打开后可以继续准备文件。

下载、校验和解压分别显示当步的进度，百分比会随步骤重新计算。无法预知总量时，显示当前任务名和动态进度条。有明确总量时显示已下载大小、百分比和预计剩余时间。网络恢复后自动继续。速度和预计时间会随网络状况变化。启动组件分成 11 项，运行环境分成 6 项。列表显示名称、大小和当前进度，最多同时下载 3 项。启动组件每块最大 512 KiB，运行库按 4 MiB 分块。已安装的运行文件会先校验，只补有缺失或损坏文件的分包。支持续传的下载会保留未完成的分块，校验通过后再使用文件。不支持分段的来源可能需要重新下载当前文件。游戏的小文件单独保存，重试时复用已有资源。再次打开会核对本机文件。

Android 11 及以上从 0.4.12 开始支持兼容启动组件的独立更新。首次需要确认覆盖安装。连接不计流量的 Wi-Fi 后，启动器在运行期间可以准备签名组件，下次冷启动时切换。如果未能进入首页，下次冷启动退回已知可用版本。Android 10、启动器底座、权限和系统组件的变化仍需确认安装。本版通过官网下载，未上架应用商店。

固定版本为 Minecraft 1.20.1、Forge 47.3.19、Verity JE 6.0.0、GeckoLib 4.8.6、YACL 3.6.6。默认从 Modrinth 准备 [FerriteCore 6.0.1](https://modrinth.com/mod/ferrite-core/version/DG5Fn9Sz) 和 [ModernFix 5.29.2](https://modrinth.com/mod/modernfix/version/GFNpglP1)，校验后再安装。优化模组下载失败会跳过，下次启动再尝试。含惊吓元素。默认使用本机文字对话。已配过其他服务的玩家将保留原设置。

包名 cn.songxu.verity.debug。默认存档在应用内部 files/.minecraft/versions/Verity-6.0.0/saves，卸载或清除数据前请备份。

## 素材

两幅黄豆插画保存在 Cloudflare R2 的 verity/art/v2/ 目录。首次联网时先显示一张完整的小图，再平滑过渡到中图和高清图。两幅图各有 180、480、1080 像素宽的三个版本，全部下载约 237 KB。插画单独保存在应用私有目录，切页复用已加载的图片和下载任务。手机会优先显示缓存中最清晰的版本。首次离线或网络不稳定时，加载插画不会阻塞游戏。安装包和源码均不附带 Verity 模组的原版图像、音视频或模型。

## 构建

轻量包与动态启动组件均启用 R8 和资源压缩，发布包仅保留 arm64-v8a 原生库。FCL/verity-r8.pro 保留跨进程入口、原生回调和读取存档设置所需的类名与字段。插画地址与校验值在 shared 模块的 ArtStore.kt 中。

使用 JDK 21 运行构建工具，保留 Java 17 编译目标。需 Android SDK 36 和 37.2、NDK 27.0.12077973、CMake 3.22.1。源码压缩包先按 BUILD.md 恢复未修改的上游预编译依赖。配置 ANDROID_HOME 后在项目根目录运行以下命令。

    bash gradlew :Starter:assembleRelease -Darch=arm64 --max-workers=3

### 游戏与模组的分块索引

对 Minecraft 1.20.1 客户端和 Verity 6.0.0 原文件按 4 MiB 的固定边界生成 SHA-256 索引。使用支持分段的来源时，客户端按块检查和重试，合并后仍核对原文件。文件里的画面、音效、语音、模型等项目按各自占用的压缩字节显示进度，多个项目可共用同一块。普通下载线路不支持分段时使用文件级进度。此次不托管游戏和模组文件。

索引随源码提供。需要重新生成时，使用本机对应版本文件。

    python3 scripts/archive-index.py /path/to/client-1.20.1.jar /path/to/verity-6.0.0.jar

### 分项下载

运行 python3 scripts/pack-runtime.py ../runtime.zip ../runtime-parts 生成运行环境分包并更新 RuntimeIndex.java。更换运行文件后，在构建前执行。启动分包由 pin-engine.py 在构建中自动生成。将 ../runtime-parts 和 Starter/build/generated/engine/blocks 中本次索引列出的 .bin 文件放在下载站的 verity/parts/v1/，要求支持 HTTP Range。文件名为内容的 SHA-256。自建站点可在 ComponentFiles.java 修改地址。

启动分包按已签名 APK 内的文件边界切分，所有分包合并后会校验完整 APK 和签名。运行环境分包可独立解压，文件逐个核对后安装。

### 生成增量包

准备以前发给用户的已签名启动组件，按 engine-0.4.5.apk 这样的格式命名，放在项目外的目录。传入目录后，构建会生成增量包并将适用的旧版本与校验值写入轻量安装包。未传目录时保留全量安装流程。

    bash gradlew :Starter:assembleRelease -Darch=arm64 -PverityDeltaBases=../bases --max-workers=3

从 Starter/build/generated/engine/deltas/engine.json 读取本次生成的清单。将其中列出的 engine-<sha256>.vdp 放入对应 releases/<版本>/ 目录。轻量安装包签名后也可以生成增量包。以下命令以 0.4.6 为旧版本。

    python3 -B scripts/verity_delta.py ../updates Verity-0.4.12.apk Verity-0.4.6.apk

将生成的 Verity-<sha256>.vdp 放在完整轻量包同一发布目录，核对 Verity-0.4.12-deltas.json 的 targetSha256 与完整包一致，将 starterDeltas 字段并入最新版本清单。0.4.5 客户端会忽略这个新字段。先核对各增量包能还原出完全相同的签名文件，再更新清单。应用不从增量包读取路径，也不执行其中的内容。

独立测试会联网下载约 260 MB，检查损坏修复、离线复用和存档保留。

    classes=$(mktemp -d)
    javac -d "$classes" scripts/Verify.java shared/src/main/java/cn/songxu/download/*.java FCL/src/main/java/com/tungsten/fcl/activity/VerityMods.java FCL/src/main/java/com/tungsten/fcl/activity/ResourcePool.java
    java -cp "$classes" Verify

## 独立更新启动组件

保留原版签名组件和配套的 Starter/build/generated/engine/java/cn/songxu/start/EngineInfo.java。为新的兼容组件递增版本号和版本名。保持底座接口、清单、资源标识和签名兼容。自建渠道要在构建底座前把 EngineChannel.kt 的公钥换成自己的 P-256 公钥，私钥仅保存在发布机。

    python3 -B scripts/engine-channel.py base.apk base-EngineInfo.java target.apk target-EngineInfo.java "$VERITY_CHANNEL_KEY" 0.4.12.json

可在命令末尾追加一个独立输出目录，按签名原包中相同的字节区间复用数据，并把需上传的分块写到该目录。按底座版本生成清单。先将新分块按摘要上传到 verity/parts/v1/，再将签名清单上传到 verity/channel/v1/0.4.12.json，禁用清单缓存。原版和目标相同会生成初始清单。客户端验证签名和分块，复用原版中相同的数据，并校验合并后的整包、应用身份和签名。新底座仍从 latest.json 发布。

## 可选联机组件

使用 Android NDK 27.0.12077973 的 llvm-strip 将 FCL 对应提交的 ARM64 原生库按以下方式处理。输出的分块按文件名上传至 verity/parts/v1/。脚本更新 RoomParts.kt，须在构建前运行。联机库不随轻量包或启动组件打包。加载前校验文件权限、长度与 SHA-256。

    llvm-strip --strip-unneeded -o ../libterracotta.so Terracotta/src/main/jniLibs/arm64-v8a/libterracotta.so
    python3 scripts/pack-terracotta.py ../libterracotta.so ../room-parts
