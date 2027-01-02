# 第八阶段：机器与运行环境，以及语音和媒体界面优化

依据本机 OpenWebUI 0.14.3 的 `machines.py`、`templates.py`、`runtimes.py`、`ollama.py` 和 Tether v2 协议实施。原路线图第八阶段保持完整范围，手机内独立 OpenWebUI + PostgreSQL/pgvector 与完整实例迁移继续暂停。

- 设置新增“机器与运行环境”，连接管理与 Agora 原 SSH/沙箱设置同时保留。SSH 分步探测主机、显示指纹供确认、生成服务端公钥、用一次性密码或私钥授权，再创建机器。服务端本地机器指的是 OpenWebUI 所在计算机。已有连接通过真实 verify 接口校验；维护使用 managed 升级、依赖安装、配置、重启、日志与卸载路由。列表读取真实 status/version/error，安装中轮询配置，并消费 machines:progress、runtimes:progress 与 machines:changed 事件，不伪造百分比或完成状态。
- 文件浏览、搜索、目录边界、文本编辑、新建、移动重命名、上传下载、文件/目录 ZIP 归档、复制与删除都使用真实机器代理。二进制复制经本机缓存流式下载后上传，不把文件当文本。单文件上传/复制本机上限 256 MiB。机器和聊天选择在打开操作时固定，账户改变后拒绝旧目标操作；文档选择器回调保留原发起目标。账户、SSH 凭据、机器密钥、文件内容与日志不写入请求诊断报告。
- 聊天“工具”中的当前机器可以打开文件与交互终端，带原服务器会话 ID；设置中的维护终端独立于聊天。原生 VT 视图支持光标、擦除、滚动区域、替代屏幕、颜色、软硬键盘、方向键、Tab、Esc、Ctrl+C 和尺寸变化；WebSocket 使用实际首消息认证。关闭弹层断开显示，“结束会话”调用远端 DELETE；中断不自动重放命令。
- Tether v2 为用户明确选择的已有 Open Terminal 提供原生逆向连接，真实 hello/ready 认证、HTTP/WebSocket 转发、序列检查、接收窗口、发送额度和有界队列。地址与密钥只留在手机内存，连接绑定当前账户，此页打开期间工作；不启用暂停的手机内独立后端。连接变化或失败关闭本机转发，提示进行中操作结果可能未知；不自动重复有副作用请求。
- 运行时支持服务端本地或 SSH 目标探测，可用 offer 决定安装类型和端口，安装 llama.cpp / Ollama。启停、更新、重启、卸载都走真实接口。日志消费 NDJSON 并随弹层关闭取消请求，本机保留最近 128 KiB。llama.cpp 通过 Hugging Face 仓库和 GGUF stem 下载，查看安装模型及 GGUF 信息，删除与停止下载；runtimes:pull 展示实际下载字节数与 done/error 状态。Ollama 根据运行时 URL 匹配服务端当前连接索引，消费真实 pull 流，未收到 success 不声称成功；停止本机等待提示远端下载可能继续。
- 模板创建、编辑、当前/全部实例、启动、停止、重启、重置和删除走真实模板接口。读写权限和范围由服务端校验，使用指定用户、聊天和模型上下文，不将无权限状态展示为成功。
- 第七阶段媒体主界面用操作 chips、模型、描述和主按钮；参数和参考文件聚合到 Agora SmoothBottomSheet。文件卡片支持选择/替换与清除，图片背景逐步展示。参数与模型直接保存，重置参数保留模型。文件选择器拒绝账户/聊天/操作变化后的旧回调。新任务等待时保留上一批已保存文件，生成任务与最近结果分开显示；保存失败先重试已有文件再开始新任务，保留失败结果的保存重试，不重复生成；可从已有生成文件直接打开原媒体查看器，即使保存失败也能查看。声音主卡片和独立名称/语言弹层，声音直接保存；字幕使用原生对话框。OpenAI/OpenRouter 视频首图及 ComfyUI 输入映射限制继续明确，停止等待不声称取消供应商任务。

保留第一至第七阶段、Agora 系统/本地/云端 STT/TTS、账户隔离、普通模型多选 / Agent 单选、回答比较、HTML 预览、临时聊天、原媒体查看器与保存链路。本版未实施 Realtime WebSocket 语音桥。

按用户约束，不运行测试、模拟器、额外验证工作流或子代理；只执行必要签名 ARM64 Release 编译与 Nightly 交付，`skip_tests=true`、`verify_only=false`。发布完成后补充构建与 APK 记录。不宣称设备体验验收。

## 发布

- 主体实现：`748683e89`；最终构建提交：`764edd38da109c62bfea407328c92954a2495cea`。
- [Release 构建 53272529928](https://github.com/LuoH-AN/OWU-Pocket/actions/runs/53272529928) 为 success；永久签名密钥恢复、ARM64 APK 编译与 Nightly 发布成功。测试、验证构建和测试报告均为 skipped。
- Nightly：[`nightly-20270102-53272529928-1`](https://github.com/LuoH-AN/OWU-Pocket/releases/tag/nightly-20270102-53272529928-1)，递增版本 `20270102.83.1`，版本号 `1083`。
- [永久签名 ARM64 APK](https://github.com/LuoH-AN/OWU-Pocket/releases/download/nightly-20270102-53272529928-1/Open-Web-UI-nightly-20270102-53272529928-1-arm64-v8a.apk)，GitHub 资产为 uploaded，大小 71,138,636 字节；发布目标与最终构建提交一致。

只推送 owu。原未提交路线图、未跟踪规划/交接文件与 `pre-upstream-20270101 local OWU planning docs` stash 保留。未运行测试、模拟器或额外验证工作流，未进行设备体验验收；暂停的手机内独立 OpenWebUI 与完整迁移项目继续暂停。
