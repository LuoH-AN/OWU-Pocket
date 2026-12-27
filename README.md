# OWU Pocket

**基于 Agora 的原生安卓客户端，专用于 Open WebUI。**

连接已有 OWU，直接打开和继续网页端对话。手机端不附带 Python 服务，也不需要部署额外后端。
默认连接 Termux 中运行的 `http://127.0.0.1:8080`。

[APK 构建与验证](https://github.com/LuoH-AN/OWU-Pocket/actions/workflows/owu.yml) · [客户端源码与适配说明](owu/README.md) · [Agora 原始项目说明](README.agora.md)

## 使用

1. 保持你已有的 Open WebUI 服务运行。
2. 安装 GitHub Actions 生成的 **OWU-Pocket-APK** 中的 APK。
3. 打开 OWU Pocket，确认地址，用自己的 OWU 邮箱和密码登录；也支持 OWU 用户 API Key。
4. 选择模型并发送消息，或从侧栏打开网页端已有聊天。

连接电脑或服务器时，填写手机可访问的 OWU 地址。`localhost` 指向手机本身。

## 功能

| 能力 | 行为 |
| --- | --- |
| 原生聊天 | Compose 界面、Markdown、代码、复制和图片预览 |
| OWU 历史 | 读取、续聊、重命名、置顶和归档；服务端保存记录 |
| 消息分支 | 编辑问题创建分支、重新生成、切换已有分支 |
| 流式回复 | Socket.IO 运行和进度，SSE 备用传输，停止与断线恢复 |
| 文件和知识库 | 上传附件、选择 OWU 知识库和联网搜索 |
| 工具交互 | 展示服务端思考和工具；原生确认、拒绝和回答问题 |
| 机器模型 | 读取 OWU 的 machine 模型，连接已有终端 Agent |

优先适配本机 Open WebUI **0.14.3** 的聊天、Run 和 machine 接口。
其他版本的扩展协议需另行验证。MFA / OAuth 暂未提供原生登录流程，可使用具备相应权限的 OWU API Key。
最近打开的聊天和登录凭据通过 Android Keystore 加密缓存；离线时可读缓存，修改需要连接 OWU。

## 构建与验证

全部构建在 [GitHub Actions](.github/workflows/owu.yml) 执行。
独立 `owu` 应用复用 Agora 的模型、展示组件及森林色彩主题，避免打包不需要的本地推理和 shell 运行环境。
CI 包含协议单元测试、Android Lint、APK 构建，以及隔离模拟服务上的安卓登录、续聊和工具问答验证。
模拟服务不访问真实模型或用户账号。

## 来源与许可

[Agora](https://github.com/newo-ether/Agora) 原始代码、历史和版权声明保留在仓库中。
OWU Pocket 是独立修改版，采用 [GPL-3.0](LICENSE)，不代表 Agora 或 Open WebUI 官方产品。
