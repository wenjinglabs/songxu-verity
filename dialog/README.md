# 在手机上使用内置台词

游戏通过本机回环地址和临时凭证访问启动器。LocalDialogue 读取最新的用户消息，优先匹配整句，其次匹配最长关键词。首次回复依照玩家选择的风格，重复问同一话题会轮换台词。玩家昵称和故事进度只保留在本次游戏的内存里。匹配不到时使用预设的引导回复。

语料文件位于 FCL/src/main/assets/verity-lines.txt。每行用竖线分隔主题、关键词和三条以上回复，关键词用英文逗号分隔。等号表示整句匹配。修改语料后需重新构建启动组件和对应的轻量安装包。

## 单人世界适配

游戏版号由已安装的 Verity JE 和 FCL 固定。用 emd 核实 Minecraft 1.20.1 对应 Java 17。Forge 47.3.19 使用设备安装的版本，和 emd 的最新版分开。该旧版没有对应的 emd 预设。独立模块只使用 Forge 事件与 Verity 的公开方法。首次在本机单人世界时提示输入方法，未开箱时调用 Verity 自带的文字回复流程；角色现身或已在背包时交回原模组处理。不会改动上游模组包。

APK 内的 songxu-dialog.jar 只包含本项目 JoinChat 类和描述文件。构建时以已安装的官方模组、Forge 和 Minecraft 的相同版本库作为编译依赖，不要将它们打入 jar。把游戏目录下的 Verity 6.0.0、Forge universal 与 client、srg client、eventbus、fmlcore、fmlloader、javafmllanguage、forgespi、mergetool-api、brigadier、authlib、guava、gson、datafixerupper、slf4j-api 等依赖放到同一临时目录，再运行

    bash dialog/forge/build.sh /path/to/dependencies

## 片头宽屏适配

运行 bash dialog/forge/display.sh /path/to/dependencies 可以构建 songxu-display.jar。除上述 Forge、eventbus 和 SRG client 外，依赖目录需包含 Mixin 0.8.5。打包脚本生成客户端 Mixin 清单，依赖不打入产物。IntroBackdrop 为片头填充黑色背景，PhoneScale 在启动器开启放大选项时按窗口尺寸计算界面比例。此扩展与聊天开关独立。

## 手机语音

PhoneVoice 在 Android 游戏界面中只使用设备端听写和离线中文朗读，发给本地 DialogServer 的文字与游戏对话共用一个 LocalDialogue 实例。无需修改 Verity 原始模组。
