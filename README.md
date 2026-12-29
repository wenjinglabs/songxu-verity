# 嵩序 Verity

在 Android 手机上玩 Verity 模组的非官方启动器。打开后点「开始游戏」，软件会准备需要的文件，在进入游戏时自动切成横屏。

[下载 Android 0.4.12 轻量测试版（小于 2 MB）](https://dl.ggaag.com/verity/releases/0.4.12/Verity-0.4.12.apk) · [使用说明](VERITY.md) · [反馈问题](https://github.com/wenjinglabs/songxu-verity/issues)

## 第一次玩

需要 Android 10 或更高版本和 ARM64 处理器。第一次打开先下载启动组件和运行库，点「开始游戏」再准备游戏和模组。建议使用 Wi-Fi，留出 4 GB 空间。游戏包含惊吓画面。

- 进度页按名称列出画面、声音和触控等组件的大小与进度，可以暂停和继续下载。网络恢复后会自动重试。
- 首页和进度页的插画会逐渐变清晰，下载后缓存在本机。
- 内置本机对话，不用登录，不限次数。可以试试「我迷路了」「讲个故事」「继续」。
- 名字会自动生成，点「换一个」可以重选。
- 进入「单人游戏」，创建或选择一个世界。
- 想聊天时，点「聊天」和「键盘」，输入消息后确认。
- 默认使用低配画面，游戏帧率设为不限。在「设置」里可以调整 Verity 的对话和检查更新。

## 更新和存档

0.3.0 和更早版本需要手动覆盖安装一次。0.3.1 起会检查新版，0.4.4 起点「开始游戏」也会检查。在不计流量的 Wi-Fi 下自动准备更新，安装前由你确认。在「设置 → 软件更新」里也能手动检查更新。请保留旧应用直接升级，卸载会影响本机存档。0.4.6 开始优先下载变化的部分，找不到匹配的旧启动文件时会分项下载。

安装 0.4.12 后，Android 11 及以上可在不计流量的 Wi-Fi 下自动准备兼容的启动组件，下一次冷启动生效。底座更新仍需确认安装。插画单独缓存，切换页面可以继续加载。

## 源码和许可

此仓库提供 Android 客户端源码。每版对应一个 Git 标签。本版为 [v0.4.12](https://github.com/wenjinglabs/songxu-verity/tree/v0.4.12)。按 [构建说明](BUILD.md) 恢复未改变的上游二进制依赖后即可构建。本地对话与游戏适配层见 [dialog](dialog/README.md)。

基于 [Fold Craft Launcher](https://github.com/FCL-Team/FoldCraftLauncher/commit/07e0ebffcbf06a9c59e70a775ef411c75b5f8ecd) 修改，遵循 [GPL-3.0](LICENSE)。2026 年 12 月 29 日，嵩序科技修改了启动流程、界面、触控配置、资源处理、对话和更新功能。使用 [NexioUI](https://github.com/HaoZai000/NexioUI) 组件。原项目署名及相关说明保留于 [上游文档](docs/upstream/README.md)。

本项目与 Mojang、Microsoft 和 Verity 模组作者没有官方关联。请自行取得使用游戏和模组所需的授权。仓库不包含 Minecraft 游戏本体、Verity 模组包或对话模型。第三方组件和内容的权利归各自的权利人所有。
