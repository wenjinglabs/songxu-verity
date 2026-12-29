# Verity 0.4.6 Android 版源代码

此包包含修改后的启动器源码、本地语料库和游戏对话扩展源码。授权和上游信息见 LICENSE 和 VERITY.md。未变更的预编译依赖从 FCL 指定提交恢复，脚本会逐个核对 SHA-256。需要本机准备好 Git、Python 3、JDK 21、Android SDK 和 NDK。

    git clone https://github.com/FCL-Team/FoldCraftLauncher.git ../FCL-upstream
    git -C ../FCL-upstream checkout 07e0ebffcbf06a9c59e70a775ef411c75b5f8ecd
    python3 restore-dependencies.py ../FCL-upstream
    bash gradlew :Starter:assembleRelease -Darch=arm64 --max-workers=3

轻量安装包在 Starter/build/outputs/apk/release/ 下。构建任务会先编译 FCL 组件，并将本次生成的组件和原生库校验值写入轻量包。本机自建的组件与正式发布的签名、摘要不同。测试时使用自己的 HTTPS 地址，将 Starter 下 Engine.java 的 URL 指向自己托管的同一次构建的 FCL/build/outputs/apk/preview/FCL-preview-0.4.6-arm64-v8a.apk。保持原有摘要和同签名检查。安装时只需安装 Starter。Android 10 会提示用系统安装同签名的兼容组件。

需要重建运行库压缩包时，运行 python3 scripts/pack-runtime.py runtime-arm64-v1.zip。内置语料为 FCL/src/main/assets/verity-lines.txt。仓库未包含任何游戏本体、模组包或模型权重。

离线测试并发下载、续传、损坏恢复和错误区间拒绝，使用以下命令。

    classes=$(mktemp -d)
    javac -d "$classes" shared/src/main/java/cn/songxu/download/*.java scripts/CheckParallel.java
    java -cp "$classes" CheckParallel

使用构建机器独立的 Android 签名。自建版本无法覆盖其他签名的版本。对话组件的重建方式见 dialog/README.md。
