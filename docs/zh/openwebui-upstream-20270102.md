# OpenWebUI 上游兼容整合（2027-01-02）

上游目标：`aa9a987fca1f20929796f159b92cbf02324f496a`（origin/master）。相对本次自动保存基线共 316 个上游提交。本次逐类筛选，将可独立复用的生产修复移植到当前 OWU；不是完整采用上游架构。

## 纳入内容

- Markdown 流式预处理、公式缓存失效、选择生命周期、分组内存限制和 JSON 宽度/缩进修正。
- HTML 预览复用及懒加载隔离、音视频播放归属/缓存/保留、视频播放期间保持屏幕唤醒。
- 可见聊天计数与 ID 轻量查询、子任务最新运行查询、维护任务独立租约、导出临时文件并发归属。
- Responses 流错误详情与空错误重试、MCP 关闭回调竞争、模型思考能力匹配。
- 不完整上下文用量展示、菜单间距、语言标签与波兰语资源；48 份资源文件共 85 处兼容翻译/品牌修正。仅替换当前默认语义兼容的翻译，保留 OWU 专属资源。

以下 25 个来源补丁纳入了生产代码（部分按现有接口手动移植，上游测试文件未纳入）：

| 上游提交 | 内容 |
| --- | --- |
| `ece7df4e7` | Add Polish localization |
| `94f94086e` | Complete Polish resources, prompt migration and German store copy |
| `f231b9c1b` | Fix remaining formal German strings and export warning |
| `d5f1bbdad` | Use supported language tags and verify region, script and fallback semantics |
| `c3bbb519c` | Restore the compact end inset for menu-free context pills |
| `6074cd30d` | Keep native context capacity visible on interrupted first prompts |
| `d67c1eaa9` | Preserve Responses stream error details and retry empty upstream failures |
| `2ffa24631` | Keep adaptive Claude and Gemini on effort controls and separate Qwen4 budget |
| `660222fef` | Avoid racing the final network callback when closing MCP transports |
| `bac7e4077` | Give each maintenance worker attempt an independent lease |
| `7a7fcb8a4` | Select one unambiguous latest run without rescanning subagent history |
| `67f8ebb2b` | Count and match visible conversations without materializing chat payloads |
| `162cd523e` | Protect active export spools from another overlapping cleanup |
| `d6c45a24c` | Reuse prepared Markdown blocks and scope formula invalidation to visible consumers |
| `c4567be0d` | Reuse mounted HTML previews without bypassing playback authorization |
| `d1de02537` | Keep the Android video surface awake only during playback |
| `772e59021` | Recheck remote playback ownership on cache hits and retain inline audio downloads |
| `6b68bcd8f` | Reduce Markdown composition state and measure long answer allocations across scroll and owner changes |
| `a7ad77db5` | Reserve composer space without packing an infinite or inverted viewport |
| `2163b6e92` | Isolate inline remote and spaced HTML previews in lazy conversation turns |
| `611c86597` | Retire stale lazy text selections and wait for the terminal Markdown parse |
| `5978dde4c` | Keep the selectable Markdown detail and its lazy selection lifetime together |
| `0f98c4b2c` | Expire drag handles when a visible row changes content type |
| `3cc916f56` | Measure tool JSON values at the root width and cap total indentation |
| `37106d21c` | Share streaming Markdown context and group closed blocks under bounded heap pressure |

## 跳过内容及原因

- Settings/Chat/Remote 所有权重构、认证接口重构及附属 UI：涉及当前 OWU 服务端投影、自动保存和原有操作组件，不能独立合入。
- Room/备份版本及存储迁移：依赖新架构；本次仅移植不改变格式的查询与临时文件修复。
- 本地推理运行环境、原生库大改和完整实例迁移：用户已暂停，保留现有运行和语音代码。
- 上游产品默认值、推广、版本和签名/构建替换：沿用 OpenWebUI 品牌、既有发布流程和永久签名。
- `fb7bd0161`、`fae6b515a` 草稿持久化/生命周期修复：依赖当前分支不存在的新草稿接口；跳过冲突部分。
- `7e5910f11` 清除最后一个提供商 URL 覆盖：当前分支已保留空对象，无需导入新设置接口。
- 仅测试、开发流程及上述架构附属改动：本次未引入；遵守用户不运行测试或模拟器的要求。

以选择性合并提交记录上游已处理的祖先关系；合并树保留经过筛选的 OWU 实现，跳过的功能不会因该合并提交而出现。原工作区此前未提交的全量合并已备份在 `codex/backup-full-upstream-20270102`，后续恢复为本次可发布代码。方案文档和原 stash 保留，不纳入发布提交。

## 本次用户修复及发布范围

保留全部会话设置自动保存、等待设置写入后再生成、条件显示高级上下文输入、模型全名换行、终端模型严格匹配、比较视图记忆及空心评价图标修复。服务端 Agent 单选限制保留，普通模型允许多选。

只执行 ARM64 Release 构建、永久签名与 Nightly 上传，不运行测试、模拟器或设备验收。
