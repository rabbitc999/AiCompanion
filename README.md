# 陪伴Ta

本地优先的 Android AI 伴侣 App：自己捏角色，接任意 OpenAI 兼容接口，像发微信一样聊天。

- 聊天记录、聊天记忆都落在本机 Room 数据库；API Key 用 Android Keystore 加密
- 除了你配置的模型服务商，没有第三方服务器参与；没有云同步、没有账号系统
- 当前版本 **1.6.1**（`versionCode 72`），个人开发中；**不打算上架任何应用商店**，通过 GitHub Releases 直接分发 APK 供下载侧载

## 能做什么

- **单聊**：流式输出、生成中可停止；时间 / 时区感知；正文 / 图片 / 文件 / 关系 / 情绪用 JSON 返回
- **角色**：人格标签、5 个强度滑块、补充设定、文字扮演长文本；男 / 女 / 自定义 / 秘密四档性别，预设头像 + 自定义上传
- **图片与画图**：多模态图片输入；模型输出的 SVG / HTML 在聊天里直接渲染，可全屏缩放，存图 / 存源文件
- **文件**：docx / xlsx / txt / md 抽正文，PDF 转图给模型看；附件预览页看全文 / 翻页 / 缩放 / 另存
- **消息**：引用、收藏、多选、重新生成、查找聊天记录（内容 / 图片 / 文件）；单聊与群聊滚动摘要
- **AI 群聊**：至少 2 个角色、人数不限 + 你同场聊天，会互相接话；@ 点名、成员作用、立场卡，轮数 / 预算 / 90 秒三道闸
- **关系与记忆**：好感度与情绪变化、关系档案、聊天记忆（可手动改写 / 删除）
- **主动消息**：WorkManager 周期检查，默认关闭
- **AI 服务**：DeepSeek / OpenAI / Gemini 等 10 家预设 + 自定义；联网搜索、模型文件解析、系统 TTS 播报
- **插件**：Lua 脚本扩展语气 / 工具 / 命令，内置我的位置和当地天气（提示词增强）、任意城市天气预报、地铁路线规划、导航、表格、联网搜索等；默认全关
- **电脑备份**：数据中心可把全部聊天数据加密备份到同一 Wi-Fi 下的电脑，也能从电脑加载最新备份；电脑端是 `tools/backup_server` 的 Rust TCP 服务
- **拍照**：聊天页相机按钮直接调系统相机拍照发给角色
- **数据与分享**：加密 `.aibackup` 导出导入、局域网分享角色 / 群设定、GitHub 版本检查、五套配色

## 快速开始

前置：Android Studio、JDK 17、Android SDK 35。

```bash
./gradlew :app:assembleDebug --offline --console=plain
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

第一次使用：消息页右上角齿轮 →「AI 服务」新建服务（填 baseUrl / 模型名 / API Key）→ 右上角「＋」新建角色 → 开始聊天。标题栏「≡」进聊天设置。

**下载安装**：本项目不打算上架 Google Play / 各应用商店 / App Store，只在 [GitHub Releases](https://github.com/rabbitc999/AiCompanion/releases) 发布 APK。手机下载后点开安装，系统提示"未知来源"时放行即可；首次安装不建议卸载旧包，直接覆盖以保留聊天数据。

没有正式 keystore 时 release 回落到 debug 签名，方便侧载升级覆盖旧包、聊天数据不丢。

## 文档

- [使用指南](doc/01-使用指南.md)：每个功能怎么用、常见问题
- [开发指南](doc/02-开发指南.md)：架构、DSH 上下文、数据模型、群聊、构建与发布
- [插件开发](doc/03-插件开发.md)：插件包格式、宿主 API、工具调用协议
- [文档索引](doc/00-索引.md) · [归档](doc/archive/)（旧笔记，可能已过时）

## 测试

```bash
JAVA_HOME="C:/Program Files/Android/Android Studio/jbr" ./gradlew :app:testDebugUnitTest --offline
python tools/test_lua_stack.py --no-configure   # LUA-HAL native/JNI + 内置插件冒烟，无需模拟器
```

单测 600+ 项，0 失败 / 5 跳过（`DeepSeekLiveTest` 无 Key 自动 skip）。

## 数据与隐私

本机目录：`databases/ac.db`（Room）、`files/avatar/`、`files/attachments/`、`files/backgrounds/`、`files/keys/`（Key 明文不落库）。

联网只发生在：调用你配置的 AI 接口、局域网分享（同一 Wi-Fi）、GitHub 版本检查（可关）。换机用 `.aibackup` 手动导，API Key 要重填。

## 许可证

本项目以 [MIT License](LICENSE) 发布，可自由使用、修改与再分发，但请保留版权与许可声明。

App 本体与内置的 `third_party/LUA-HAL/` 为同一作者（小兔糖糖_OvO / rabbitc contributors），统一使用上述 MIT 许可。其中 Lua 解析器 / 虚拟机等代码来自 Lua.org、PUC-Rio，上游版权声明按原样保留：

- `third_party/LUA-HAL/`：[LICENSE](third_party/LUA-HAL/LICENSE)
- `third_party/LUA-HAL/Tests/upstream/`：[LICENSE](third_party/LUA-HAL/Tests/upstream/LICENSE)
