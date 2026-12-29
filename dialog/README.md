# 手机上运行文字对话

内置 ARM64 JNI 库从 llama.cpp 的 b5401 源码编译，许可见 LICENSE-llama.cpp。冷启动只在收到消息时映射模型，单次生成最多 64 个词元，不调用外部工具，不合成语音。模型可能答错，不能读取或执行模组工具，也不会完全复现云端角色表现。使用 127.0.0.1 随机端口和每次启动重新生成的本机临时口令。已配置其他对话服务的存档不会被自动覆盖，原有服务不使用本地次数。

模型为 [Qwen2.5-0.5B-Instruct Q4_0](https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF)，使用 Apache 2.0 许可。模型权重单独从官方源下载，约 429 MB，校验 SHA-256 后启用。下载失败可选择先玩游戏。APK 和源码包都不内置模型。手机速度和内存会影响响应时间。

在 JDK 17、Android NDK 27.0.12077973、SDK CMake 3.22.1 环境下可重新编译。桌面测试额外需要 Gson 2.14.0 和 NanoHTTPD 2.3.1，CLASSPATH 包含这两个 jar。测试传入已下载且校验通过的 GGUF 文件会运行真实推理，省略文件时只测试本机接口和次数逻辑。

    bash dialog/build.sh android
    bash dialog/build.sh host
    classes=$(mktemp -d)
    src=FCL/src/main/java/com/tungsten/fcl/activity
    javac -d "$classes" "$src"/{ChatPlan,PlayOptions,PocketModel,DialogServer,ResourcePool}.java scripts/{CheckDialog,CheckPlayOptions}.java
    java -ea -cp "$classes:$CLASSPATH" com.tungsten.fcl.activity.CheckPlayOptions
    java -ea -cp "$classes:$CLASSPATH" -Djava.library.path=dialog/build/host com.tungsten.fcl.activity.CheckDialog /path/to/qwen.gguf

## 单人世界适配

游戏版号由已安装的 Verity JE 和 FCL 固定。用 emd 核实 Minecraft 1.20.1 对应 Java 17。Forge 47.3.19 使用设备安装的版本，和 emd 的最新版分开。该旧版没有对应的 emd 预设。独立模块只使用 Forge 事件与 Verity 的公开方法。首次在本机单人世界时提示输入方法，未开箱时调用 Verity 自带的文字回复流程；角色现身或已在背包时交回原模组处理。不会改动上游模组包。

APK 内的 songxu-dialog.jar 只包含本项目 JoinChat 类和描述文件。构建时以已安装的官方模组、Forge 和 Minecraft 的相同版本库作为编译依赖，不要将它们打入 jar。把游戏目录下的 Verity 6.0.0、Forge universal 与 client、srg client、eventbus、fmlcore、fmlloader、javafmllanguage、forgespi、mergetool-api、brigadier、authlib、guava、gson、datafixerupper、slf4j-api 等依赖放到同一临时目录，再运行

    bash dialog/forge/build.sh /path/to/dependencies
