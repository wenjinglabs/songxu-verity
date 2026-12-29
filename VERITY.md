# 嵩序 Verity · Android 0.3.2 测试版

基于 [FCL](https://github.com/FCL-Team/FoldCraftLauncher/commit/07e0ebffcbf06a9c59e70a775ef411c75b5f8ecd) 修改，保留上游 GPL 许可和版权说明。协议、运行库、首页、角色、键位选择、设置与启动检查使用 [NexioUI 0.1.7](https://github.com/HaoZai000/NexioUI)。游戏内触控和崩溃诊断沿用 FCL。非官方发行。

## 使用

Android 10 及以上 ARM64 设备。安装后阅读协议，等待运行库下载完成，点「开始游戏」。名字会自动生成，也可以点「换一个」或自己改。安装期间保持前台，进入游戏时自动横屏。只提供新建离线角色入口。请使用有权使用的游戏账号和资源。

设置里可以选画质和流畅度、调转身速度和按键深浅、打开自动跳跃，以及选 Verity 的回复时机和说话风格。修改自动保存，下次进入游戏时生效。

## 和 Verity 聊天

第一次启动自动下载约 429 MB 的对话包。进入单人世界后，点「聊天」，用「键盘」输入消息，再点「确认」。在默认的本机对话模式下，无需先打开纸箱。

每天免费聊 20 次。打开「设置 → Verity 对话设置」，点剩余次数可以免费体验 24 小时会员，每天共 200 次，不收款。每天北京时间零点刷新，Verity 主动搭话不计次。测试版额度保存在本机。

详见[文字对话](dialog/README.md)。

## 软件更新

从 0.3.0 或更早版本升级，请直接覆盖安装，保留角色和存档。0.3.1 起在打开首页时检查新版。连接不计流量的 Wi-Fi 时自动准备更新，其他网络会先询问。点击「安装更新」后按手机提示操作。也可以在设置底部点「检查更新」。检查失败可继续玩游戏。

下载清单位于 https://dl.ggaag.com/verity/latest.json 。主程序仅接受指定版本目录的 ARM64 安装包。安装前会核对大小、SHA-256、应用标识、版本和签名。发布使用原测试版的本机证书，关闭调试功能。自建签名不同，无法覆盖其他签名的版本。

首次需能访问 GitHub 原始文件、Minecraft 资源源站或镜像和 Modrinth。运行库 29 个文件，约 61 MB，最多 6 个线程。使用 Java 8 安装 Forge，Java 17 运行游戏。FCL 并发安装游戏资源。三个模组约 259 MB，同时下载，运行库和模组均校验 SHA-512。服务器支持 HTTP Range 时可续传。APK 保留启动器代码、原生渲染库与控制配置。

固定版本为 Minecraft 1.20.1、Forge 47.3.19、Verity JE 6.0.0、GeckoLib 4.8.6、YACL 3.6.6。含惊吓元素。默认使用本机文字对话。已配过其他服务的玩家将保留原设置。

包名 cn.songxu.verity.debug。默认存档在应用内部 files/.minecraft/versions/Verity-6.0.0/saves，卸载或清除数据前请备份。

## 素材

Verity JE 的模组清单和 Modrinth 许可均标为 All Rights Reserved。启动器仅从本机安装的模组读取 icon.png 用于识别该模组。APK 和源码包没有另附模组图像、音视频或模型。物品、实体、情绪条贴图和 248 帧开场图片未用于发行。对外使用素材前请取得作者许可。

## 构建

使用 JDK 21 运行构建工具，保留 Java 17 编译目标。需 Android SDK 36 和 37.2、NDK 27.0.12077973、CMake 3.22.1。源码压缩包先按 BUILD.md 恢复未修改的上游预编译依赖。配置 ANDROID_HOME 后在项目根目录运行以下命令。

    bash gradlew :FCL:assemblePreview -Darch=arm64 --max-workers=3

独立测试会联网下载约 260 MB，检查损坏修复、离线复用和存档保留。

    classes=$(mktemp -d)
    javac -d "$classes" scripts/Verify.java FCL/src/main/java/com/tungsten/fcl/activity/VerityMods.java FCL/src/main/java/com/tungsten/fcl/activity/ResourcePool.java
    java -cp "$classes" Verify
