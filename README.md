# Open Web UI · Android

基于 Agora 原应用的 Open Web UI 安卓客户端。聊天界面、侧栏、设置、主题、字体和动画保留 Agora 原版实现，应用名称和图标使用 Open Web UI。

[下载 APK](https://github.com/LuoH-AN/OWU-Pocket/releases/latest) · [构建 APK](https://github.com/LuoH-AN/OWU-Pocket/actions/workflows/owu.yml) · [Agora 原始说明](README.agora.md) · [GPL-3.0](LICENSE)

首次安装会在原有“提供商”页面加入 **Open Web UI**，默认地址 `http://127.0.0.1:8080`。填写 OWU 用户自己的 API Key，点击原来的获取模型操作。对于要求人类会话的新版本 OWU，应用会打开 OWU 自己的登录授权页；在浏览器里登录并允许 **Open Web UI Android** 后返回应用即可使用。连接电脑时填写手机可访问的 OWU 地址。

API Key 可以访问模型接口，但不一定能访问 `/api/v1/auths/` 或建立已认证的 Socket.IO 会话。应用通过 OWU 原生会话的 PKCE 授权与刷新接口处理这一区别，登录凭据加密保存，原有设置页和聊天界面不改动。服务端需要允许原生 Bearer 会话；应用不会修改服务端权限配置。

OWU 服务端保存聊天与运行，原版 Agora 界面显示远端聊天、分支、回复、思考、工具和用户问题。移动端的重命名、置顶、删除和停止操作会提交到 OWU。OWU 的提示词、记忆和技能进入原来的相应页面；附件上传给 OWU，已有聊天的知识库与工具配置随聊天继续使用。机器模型来自 OWU 的 machine 接口。

本机目标版本是 Open WebUI 0.14.3。服务需保持运行；应用不打包 Python 后端。与 OWU 连接、权限和数据有关的适配位于 `app/src/main/java/com/newoether/agora/owu`，原 UI 源码由 CI 与 Agora 基线自动比较。

所有编译、协议测试和模拟器界面验证均在 GitHub Actions 执行。应用 ID 为 `io.github.luohan.openwebui`，可与原 Agora 共存。当前 APK 使用开发签名。

本项目是独立修改版，保留 Agora 原始源码、历史和许可，不代表 Agora 或 Open WebUI 官方产品。
