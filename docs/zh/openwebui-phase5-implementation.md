# 第五阶段：工具、函数、技能与 MCP Apps

沿用第四阶段资源列表、设置行、菜单、底部弹层和应用生命周期保存队列，按本机 OpenWebUI 0.14.3 的路由扩展；保留第三、第四阶段、HTML 预览、原生语音和临时聊天。

- 工具与函数支持全局 Valves、个人 UserValves；读取服务端 schema，提供布尔、枚举、数值、文本与 JSON 编辑，已有值直接保存。参数和连接凭据不进入请求日志正文。
- 工具与技能复用访问授权编辑器。更新使用独立 access/update 路由；函数遵循服务端管理员管理规则，没有虚构函数授权接口。函数可切换全局应用。
- URL 安装先加载并供用户确认创建。工具/函数 JSON 包逐项选择创建、替换或跳过，展示真实结果；技能调用 multipart import/preview 和 import，支持 JSON、ZIP、.skill，重复项可改 ID/名称或明确替换。替换带预览版本号，已成功项目再次导入时跳过。
- 工具/函数导出服务端 JSON，函数含 Valves；技能导出 JSON 或 ZIP 包。服务端导入导出权限保留。
- 版本历史分页，查看快照、选择两版本差异，技能可查看逐文件文本差异；明确操作切换当前版本或删除非当前历史。技能切换与编辑都带 expected_version_id，冲突由服务端返回，不覆盖较新版本。
- 技能在原资源编辑器中增加多文件选择、增删、改名/移动和上传。按确定版本读取文件，二进制以 base64 保留；SKILL.md 继续作为入口，编辑直接保存。
- 聊天工具弹层增加技能多选，与 tool_ids/filter_ids 共用当前会话保存队列，生成提交 skill_ids。临时聊天只维护临时状态。
- 原 MCP 设置入口改为 OpenWebUI MCP/OpenAPI 连接页：管理员创建/修改/删除、检查连接；读写时保留其他连接与未知选项。普通账户仅查看可访问的服务端工具。现有 OAuth 配置字段保留，连接认证失败显示服务端结果。
- 消息中的 mcp_app 结果显示可打开卡片，含流式及恢复后的结果。App 文档在隔离 iframe 中运行，采用服务端 CSP，不向文档提供认证凭据；tools/call、resources/read、resources/list 通过原 binding 由服务端重新鉴权。支持初始化、工具输入/结果通知、模型上下文更新；打开链接和填入聊天输入框需用户操作。

只执行必要的 ARM64 Release 构建、永久签名与 Nightly 发布；不运行测试、模拟器或额外验证工作流，未进行设备体验验收。暂停的本地运行及完整迁移保持暂停，未提交规划/交接文档和原 stash 保留。

## 发布

- 构建提交：`145ff6a23b3d3527b059ddb58ca42a1f3866f6d2`；主体实现 `718282dc5`，编译修复 `5a90b50f4`。
- [Release 构建 53244434277](https://github.com/LuoH-AN/OWU-Pocket/actions/runs/53244434277) 成功；永久签名密钥恢复、APK 构建与发布步骤均为 success。测试、验证构建和测试报告上传步骤为 skipped。
- Nightly：[`nightly-20270102-53244434277-1`](https://github.com/LuoH-AN/OWU-Pocket/releases/tag/nightly-20270102-53244434277-1)。
- [ARM64 APK 直链](https://github.com/LuoH-AN/OWU-Pocket/releases/download/nightly-20270102-53244434277-1/Open-Web-UI-nightly-20270102-53244434277-1-arm64-v8a.apk)。GitHub 资产状态 uploaded，大小 70,867,092 字节。

未提交的原路线图、规划/交接文档及 `pre-upstream-20270101 local OWU planning docs` stash 保留；没有启动子代理、测试、模拟器或额外验证工作流。
