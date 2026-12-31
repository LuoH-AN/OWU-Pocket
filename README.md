# Open Web UI · Android

基于 Agora 原应用的 Open Web UI 安卓客户端。聊天消息、主题、字体和动画沿用 Agora 原版实现，侧栏和设置针对 OWU 调整，应用名称和图标使用 Open Web UI。

[下载 APK](https://github.com/LuoH-AN/OWU-Pocket/releases/latest) · [构建 APK](https://github.com/LuoH-AN/OWU-Pocket/actions/workflows/owu.yml) · [Agora 原始说明](README.agora.md) · [GPL-3.0](LICENSE)

首次安装会在原有“提供商”页面加入 **Open Web UI**，默认地址 `http://127.0.0.1:8080`。填写 OWU 用户自己的 API Key，点击原来的获取模型操作。对于要求人类会话的新版本 OWU，应用会打开 OWU 自己的登录授权页；在浏览器里登录并允许 **Open Web UI Android** 后返回应用即可使用。连接电脑时填写手机可访问的 OWU 地址。

API Key 可以访问模型接口，但不一定能访问 `/api/v1/auths/` 或建立已认证的 Socket.IO 会话。应用通过 OWU 原生会话的 PKCE 授权与刷新接口处理这一区别，登录凭据加密保存，登录配置沿用原有提供商编辑器。服务端需要允许原生 Bearer 会话；应用不会修改服务端权限配置。

OWU 服务端保存聊天与运行，原版 Agora 界面显示远端聊天、分支、回复、思考、工具和用户问题。移动端的重命名、置顶、删除和停止操作会提交到 OWU。OWU 的提示词、记忆和技能进入原来的相应页面；附件上传给 OWU，已有聊天的知识库与工具配置随聊天继续使用。机器模型来自 OWU 的 machine 接口。

本机目标版本是 Open WebUI 0.14.3。服务需保持运行；应用不打包 Python 后端。与 OWU 连接、权限和数据有关的适配位于 `app/src/main/java/com/newoether/agora/owu`，消息呈现、主题和动画源码由 CI 与 Agora 基线自动比较。

侧栏按“置顶会话 → 文件夹分组 → 未分组会话”显示，新建聊天和新建分组位于顶部。支持嵌套分组、展开折叠、新建、重命名、移动与移出会话；搜索结果显示分组路径。分组操作通过 OWU 原生接口执行，导航缓存和折叠状态按服务地址及用户隔离。删除分组前会提示：子分组和关联资源将被清理，会话保留并移至未分组。

这是 OWU 专用客户端。设置保留连接、模型、提示词、回复参数、上下文、语音、用户交互、记忆、技能、外观和语言；工具与机器由 OWU 服务端管理。Agora 本机 WebUI、代理、本地模型、远程会话、设备直连同步、手机控制、Shell／沙箱、本地 MCP 和自动任务入口已移除，相关启动和计划执行路径已停用。升级会停用旧的代理、自动任务和自动备份设置；已有凭据及本地数据仍保留。

GitHub Actions 仅编译 ARM64 APK，功能测试由用户手动完成。应用 ID 为 `io.github.luohan.openwebui`，可与原 Agora 共存。当前 APK 使用开发签名。

本项目是独立修改版，保留 Agora 原始源码、历史和许可，不代表 Agora 或 Open WebUI 官方产品。
