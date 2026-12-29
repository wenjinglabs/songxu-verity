# 嵩序 Verity · Android 0.4.2 轻量测试版

基于 [FCL](https://github.com/FCL-Team/FoldCraftLauncher/commit/07e0ebffcbf06a9c59e70a775ef411c75b5f8ecd) 修改，保留上游 GPL 许可和版权说明。协议、运行库、首页、角色、键位选择、设置与启动检查使用 [NexioUI 0.1.7](https://github.com/HaoZai000/NexioUI)。首页和设置等页面由 AndroidX Navigation 3 管理，转场采用 Nexio 的缓动曲线，颜色跟随系统深浅模式。桌面图标保留应用标识，游戏内触控和崩溃诊断沿用 FCL。非官方发行。

## 使用

Android 10 及以上 ARM64 设备。安装后阅读协议，等待启动组件和运行库准备好，再点「开始游戏」。Android 10 需要按系统提示确认安装兼容组件。名字会自动生成，也可以点「换一个」或自己改。安装期间保持前台，进入游戏时自动横屏。只提供新建离线角色入口。请使用有权使用的游戏账号和资源。

设置里可以选画质和流畅度、调转身速度和按键深浅、打开自动跳跃，以及选 Verity 的回复时机和说话风格。修改自动保存，下次进入游戏时生效。

## 和 Verity 聊天

本机对话默认开启，不需要登录，没有次数限制。进入单人世界后点「聊天」，用「键盘」输入，再点「确认」。可以试试「我叫小禾」「我叫什么」「天黑了怎么办」「讲个故事」「继续」。回复来自内置语料，范围有限，不能替你操作游戏。名字只在本次对话中记住。可在「设置 → Verity 对话设置」选择回复时机和风格。

详见[文字对话](dialog/README.md)。

## 软件更新

从 0.3.0 或更早版本升级，请直接覆盖安装，保留角色和存档。0.3.1 起在打开首页时检查新版。连接不计流量的 Wi-Fi 时自动准备更新，其他网络会先询问。点击「安装更新」后按手机提示操作。也可以在设置底部点「检查更新」。检查失败可继续玩游戏。

下载清单位于 https://dl.ggaag.com/verity/latest.json 。主程序仅接受指定版本目录的 ARM64 安装包。安装前会核对大小、SHA-256、应用标识、版本和签名。发布使用原测试版的本机证书，关闭调试功能。自建签名不同，无法覆盖其他签名的版本。

## 下载说明

安装包小于 2 MB。启动组件约 49 MB，运行库约 62 MB，由嵩序下载站通过 Cloudflare 提供。进入游戏还要准备游戏本体、Forge、资源文件和约 259 MB 的模组。Minecraft 和模组从原站或既有镜像下载。语料随启动组件提供。建议连接 Wi-Fi，留出 4 GB 空间。

每一步显示该步骤的进度。有明确总量时显示已下载大小、百分比和预计剩余时间。网络恢复后自动继续。速度和预计时间会随网络状况变化。启动组件、运行库和 Verity 主模组按 4 MiB 分块，最多 8 路并发。支持续传的下载会保留未完成的分块，校验通过后再使用文件。不支持分段的来源可能需要重新下载当前文件。游戏的小文件单独保存，重试时复用已有资源。再次打开会核对本机文件。

Android 11 及以上通过系统提供的应用组件工厂和资源加载接口读取本版签名组件。组件地址由安装包中固定的 SHA-256 确定，下载后核对包名、版本、签名及完整性。组件和原生库保存在应用内部，不接受网络下发的任意代码。升级组件必须更新轻量包。本版通过官网下载，未上架应用商店。

固定版本为 Minecraft 1.20.1、Forge 47.3.19、Verity JE 6.0.0、GeckoLib 4.8.6、YACL 3.6.6。含惊吓元素。默认使用本机文字对话。已配过其他服务的玩家将保留原设置。

包名 cn.songxu.verity.debug。默认存档在应用内部 files/.minecraft/versions/Verity-6.0.0/saves，卸载或清除数据前请备份。

## 素材

Verity JE 的模组清单和 Modrinth 许可均标为 All Rights Reserved。首页展示模组开场的一张静帧。优先使用已校验的缓存或已安装的模组。首次打开首页时若没有本地文件，会从 Modrinth 的原版模组中分段读取约 656 KB，并核对 SHA-256。无法取得封面时显示 Nexio 图标，可以直接开始游戏。APK 和源码包没有另附模组图像、音视频或模型。对外使用素材前请取得作者许可。

## 构建

使用 JDK 21 运行构建工具，保留 Java 17 编译目标。需 Android SDK 36 和 37.2、NDK 27.0.12077973、CMake 3.22.1。源码压缩包先按 BUILD.md 恢复未修改的上游预编译依赖。配置 ANDROID_HOME 后在项目根目录运行以下命令。

    bash gradlew :Starter:assembleRelease -Darch=arm64 --max-workers=3

独立测试会联网下载约 260 MB，检查损坏修复、离线复用和存档保留。

    classes=$(mktemp -d)
    javac -d "$classes" scripts/Verify.java shared/src/main/java/cn/songxu/download/*.java FCL/src/main/java/com/tungsten/fcl/activity/VerityMods.java FCL/src/main/java/com/tungsten/fcl/activity/ResourcePool.java
    java -cp "$classes" Verify
