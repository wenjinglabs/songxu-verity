# Verity 0.3.2 Android 版源代码

此包包含修改后的启动器源码、原生对话适配层和游戏对话扩展源码。授权和上游信息见 LICENSE 和 VERITY.md。未变更的预编译依赖从 FCL 指定提交恢复，脚本会逐个核对 SHA-256。需要本机准备好 Git、Python 3、JDK 21、Android SDK 和 NDK。

    git clone https://github.com/FCL-Team/FoldCraftLauncher.git ../FCL-upstream
    git -C ../FCL-upstream checkout 07e0ebffcbf06a9c59e70a775ef411c75b5f8ecd
    python3 restore-dependencies.py ../FCL-upstream
    bash gradlew :FCL:assemblePreview -Darch=arm64 --max-workers=3

使用构建机器独立的 Android 签名。自建版本无法覆盖其他签名的版本。对话组件的重建方式见 dialog/README.md。
