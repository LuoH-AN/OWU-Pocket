# 第七阶段：语音与生成媒体

按原路线图第七阶段实施，协议依据本机实际 OpenWebUI 0.14.3 的 audio、images、videos 路由。复用 Agora 原生语音控制器、设置行、弹层、消息图和媒体查看器。

- Agora 原有系统、本地、云端 STT/TTS 配置和执行路径全部保留。在原识别器与朗读来源列表中新增明确可选的 OpenWebUI 来源，绑定服务器和账户；不把服务端供应商密钥复制到手机，直接使用第六阶段原生登录会话。语音来源不匹配当前账户时拒绝请求。录音、语音通话、朗读与生成媒体期间保留账户切换/退出保护，账户变化时停止旧语音并清理旧媒体任务状态。
- STT 使用 `/api/v1/audio/transcriptions` 的 multipart file 和可选 language；TTS 消费 `/api/config`、`/api/v1/audio/models`、`/api/v1/audio/voices`，通过 `/api/v1/audio/speech` 获取并播放音频文件。声音在原生弹层中选择，直接保存；实际服务端会覆盖朗读模型，原生不提供虚假的模型切换。
- 语音聊天复用 `VoiceChatController`、`VoiceChatSpeechQueue`、原生 VAD、双阶段打断、摄像头/屏幕和模型聊天链路。语音栏显示识别话语和朗读句子，通话设置可关闭字幕。字幕为句子级，不宣称逐字时间对齐。已有播放器的编码音频也支持暂停、恢复和停止。本版使用 STT/TTS 服务与原生会话链路，没有启用 OpenWebUI Realtime WebSocket 桥，也不把它标为已适配。
- “图片与视频”进入现有多模态设置分组和聊天菜单；Agora 原图像生成设置仍可进入。图片模型按服务端 `image_generation` / `image_edit` 能力筛选，保留连接器限定的模型 ID。支持生成描述、尺寸、数量、步数、负面提示词，以及编辑原图、多图、背景和 PNG 蒙版。蒙版检查为与首张原图同尺寸 PNG，透明区域用于编辑。参考文件用现有账户上传接口保存到服务端。
- 视频使用真实 `/api/v1/videos/models`、`/generations`，提供模型、描述、秒数、尺寸以及图片、视频、音频参考输入。按实际后端说明 OpenAI / OpenRouter 仅使用首图，多图、视频和音频依赖 ComfyUI 工作流的输入映射；普通账户模型列表不公开连接器类型，因此不根据模型名称猜测能力。显示实际等待时长、保存、成功、失败与超时，不伪造百分比。停止本机等待取消本机 HTTP 请求，明确提示供应商任务可能继续；不声称存在独立任务查询或供应商取消接口。
- 生成必须从已经发送消息的聊天进入，结果接入当前消息分支和原账户映射，保存为服务端聊天中的用户请求、回答和 files。保存失败可重试已有文件，用稳定消息 ID 避免重复插入或重新生成；生成失败、空结果、类型不符和保存失败分别保留真实状态。临时聊天只加入本机临时图，不创建持久服务端聊天。图片沿用全屏查看；视频沿用原媒体查看器和播放器，附件下载流式落盘，视频本机缓存上限为 256 MiB。
- 模型多选 / Agent 单选、回答比较、HTML 预览及第一至第六阶段账户、聊天、工作区能力保留。未实施暂停的本地运行与完整迁移，未全量合并上游。

按用户要求不运行测试、模拟器、额外验证工作流或子代理；只运行必要 ARM64 Release 编译、编译修复、永久签名与 Nightly 交付，`skip_tests=true`、`verify_only=false`。不宣称设备体验验收。只推送 owu，原未提交路线图、规划/交接文件与 stash 保留。

## 发布

- 主体实现：`57ceab471`；最终构建提交：`e6b48b6b6ea371706bf8feae2635bc8c14427602`。
- [Release 构建 53267308579](https://github.com/LuoH-AN/OWU-Pocket/actions/runs/53267308579) 成功，永久签名密钥恢复、ARM64 APK 编译、Nightly 发布均为 success；测试、验证构建和测试报告上传均为 skipped。
- Nightly：[`nightly-20270102-53267308579-1`](https://github.com/LuoH-AN/OWU-Pocket/releases/tag/nightly-20270102-53267308579-1)，递增版本 `20270102.77.1`、版本号 `1077`。
- [永久签名 ARM64 APK](https://github.com/LuoH-AN/OWU-Pocket/releases/download/nightly-20270102-53267308579-1/Open-Web-UI-nightly-20270102-53267308579-1-arm64-v8a.apk)，GitHub 资产状态为 uploaded，大小 71,047,084 字节，发布目标与最终构建提交一致。

原未提交路线图、未跟踪规划/交接文件和 `pre-upstream-20270101 local OWU planning docs` stash 保留；只推送 owu。未运行测试、模拟器或额外验证工作流，未进行设备体验验收；暂停的本地运行与完整迁移继续暂停。
