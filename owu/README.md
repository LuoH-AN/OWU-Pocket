# OWU Pocket

基于 Agora 的 Kotlin / Jetpack Compose 原生安卓客户端，专用于已有的 Open WebUI 服务。
默认连接手机 Termux 上的 `http://127.0.0.1:8080`，不附带或启动 Python 后端。

支持邮箱密码或 OWU 用户 API Key 登录、模型和机器选择、服务端聊天列表与接续、
Socket.IO 流式回复、断线后重新读取服务端记录、停止、编辑分支、重新生成、置顶、
重命名、归档、文件上传、知识库选择、联网搜索、工具进度和确认。

优先适配本机 OWU 0.14.3 的聊天 / Run / machine 接口。OpenAI 兼容 SSE 用作无 Socket.IO 时的备用传输。
其他 OWU 版本需要逐项验证聊天、工具和机器协议；机器与 Run 扩展不保证跨版本一致。
只有完整登录或获准访问相应接口的 API Key 才能操作远端聊天、文件、工具和知识库。

## 使用

1. 保持已有 OWU 服务运行。
2. 安装 GitHub Actions 生成的 APK，打开 OWU Pocket。
3. 确认服务地址，使用自己的 OWU 邮箱和密码登录。
4. 选择模型，直接发送消息或从侧栏打开已有聊天。

连接电脑时填写手机可访问的电脑地址。`localhost` 指向当前手机。
登录凭据与最近 30 个打开的对话缓存使用 Android Keystore AES-GCM 加密，退出登录时删除。
服务端是聊天记录的权威来源；离线时仅显示已缓存记录，不排队提交修改。
单个附件上限 32 MiB。服务端工具由 OWU 执行；本客户端不运行 Agora 本地 Agent 工具。
需要 MFA / SSO 的账号可以使用自己的 OWU API Key；暂未提供原生 MFA / OAuth 流程。

## 构建与验证

所有构建和 Android 验证通过 `.github/workflows/owu.yml` 在 GitHub Actions 执行。
`-PowuOnly` 只包含 OWU 和 Agora 的共享展示模块，不构建 llama.cpp / PRoot / sherpa-onnx。
测试覆盖消息分支、结构化输出、工具待确认、SSE、鉴权错误以及模拟安卓端登录和聊天。
APK 使用 Actions 缓存中的开发签名，可安装；正式分发前应配置长期保管的发布签名。

## 来源与许可

Agora: https://github.com/newo-ether/Agora ，GPL-3.0。
复用 `core:model`、`core:presentation` 和 Agora 的森林色彩主题。
OWU Pocket 是独立修改版，名称与图标不代表 Agora 或 Open WebUI 官方产品。
完整源代码和原始版权、许可保留在此仓库，新增代码同样使用 GPL-3.0。
