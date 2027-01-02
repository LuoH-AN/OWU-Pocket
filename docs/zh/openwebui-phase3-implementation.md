# 第三阶段实施记录

对照本机 OpenWebUI 0.14.3 的 routers/chats.py、routers/users.py、models/chats.py 和 models/chat_messages.py 实施。服务端仍是数据主来源，Room 是原生投影。

| 能力 | 实现与入口 |
| --- | --- |
| JSON/NDJSON 导入 | 设置 → 数据管理 → 导入聊天。预览数组、单会话、chats 包装或逐行对象；检查图 ID、父子关系、currentId 和循环。保留原始未知字段、来源、文件、变量、时间和标签，单会话 POST /api/v1/chats/import。服务端创建新的会话 ID，消息 ID 不变；已确认结果单独记录，失败提示已完成数量与不确定提交。 |
| 逐会话导出 | 聊天菜单 → 导出会话。JSON 从 /chats/{id} 取完整原始图；Markdown 包含当前分支与其他历史，输出消息 ID、父 ID、模型、来源和结构化工具输出；PDF 使用 Android PdfDocument、StaticLayout 分页 Unicode 文本。临时聊天只从当前快照导出，不调用普通持久化接口。安卓分享面板保存/分享文件。 |
| 附件与来源 | JSON 与导入保持原字段；Markdown/PDF 保留引用元数据和附件 URL。缓存按 endpoint+凭据摘要隔离，下载失败保留 unavailable 附件和错误。直播、历史和比较统一 CitationRecord 转换，保留 URL、文件 ID、页码和摘录。 |
| 日期统计与导出 | 保留原 SettingsUsageContent 完整布局，加入起止日期。按账号 timezone 的整日起止秒请求 /users/usage?start_date=&end_date=；预设周期可恢复。导出所选日期原始 JSON，另以 /chats/stats/export?stream=true 导出全部聊天统计 NDJSON，明确全部统计不冒充日期过滤。 |
| 模型/工具明细 | 点击原统计图例进入弹层，显示服务端汇总，再扫描 /chats/all 的可访问完整聊天历史，按消息时间、作者和模型/工具名称过滤，保留会话/消息 ID、原回答和调用名。弹层可导出所选模型/工具的汇总及匹配历史 JSON。服务端个人用量没有事件流水接口，历史明细不宣称与计费流水相同。 |
| 统一模型选择 | 删除右上角 OwuAnswerModelsMenu；底部 ComposerModelSelector 原菜单支持多选勾选、完整名称、保存状态和真实错误。ChatViewModel.currentActiveModel 与 selectedAnswerModels 依据服务端 models 和当前会话，发送等待自动保存完成；requestModels 使用相同选择。Agent 非法组合仍自动切换到单模型。 |
| 比较 | 继续围绕实际问题的 assistant 子节点，用原 MessageItem 渲染，两回答独立滚动/复制，窄屏上下、宽屏左右；保留问题与回答选择自动保存。修正数组形式用户内容、缺少 done 的历史消息误判生成中和失败文本。 |
| HTML 预览修复 | 原代码将预览资格绑定 LocalShellMarkdownMedia，远端聊天或比较没有该本地组件时入口消失。移除无必要的资格依赖；完成的 html/htm/text/html 代码块默认使用原 HtmlPreviewBrowser，保留流式完整 fence 检查、源码/全屏/保存/分享和原有资源隔离。 |

导入预览上限 12 MiB、2000 个会话、单会话 20000 条消息；超过时明确要求拆分。单条会话逐一提交，连接中断时服务端可能已接收，提示先检查最后一个会话，避免盲目重试。附件字节不包含在聊天 JSON，跨服务器文件不存在或权限不符时真实提示。导入仅交换聊天，不实施暂停的完整实例迁移。

用量服务端汇总可能只包含最常用模型和工具，不能伪造缺失的输入/输出分布。明细扫描临时文件上限 256 MiB，单会话 16 MiB，最多展示 2000 条并显示总匹配数；无时间戳或无工具名的项目无法匹配。统计权限错误按服务端原错误显示。PDF 为原生文本样式，不复刻网页样式或嵌入附件图片。

构建与发布沿用 owu remote 的 .github/workflows/owu.yml，workflow_dispatch 设置 verify_only=false、skip_tests=true。保留永久签名和递增版本号；不运行测试、模拟器或额外验证工作流，不宣称完成设备验收。原未提交规划文档和 stash 保留，暂停的本地运行与完整迁移继续暂停。
