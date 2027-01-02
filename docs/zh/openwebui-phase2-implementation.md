# 第二阶段实施记录

对照本机部署的 OpenWebUI 0.14.3 backend、build/_app/immutable 中实际网页代码实施。

| 能力 | 服务端协议与原生入口 |
| --- | --- |
| 编辑与重新生成 | 用户编辑由原生编辑服务创建 USER sibling，通过 completion.user_message 和 parentId 创建服务端分支；重新生成复用已保存用户 ID，由 insert_chat_turn 保留现有用户内容并追加回答。回答编辑写入新的 assistant 节点，旧 annotation/feedbackId 不复制，工具输出保留。 |
| 分支同步 | 与网页 qi/hu 相同，以 /api/v1/chats/{id} 写 history.currentId。只提交选择，不用陈旧全量历史覆盖当前生成；服务器合并历史并返回确认。/view 是私有面板布局，不存分支，不覆盖网页布局。 |
| 临时聊天 | temporary:{socketId}:{uuid}；completion 建立会话，/runs/resume 恢复实时 snapshot，/runs/cancel 取消。无 /chats/new 或普通聊天写入。临时 Room 投影在离开及下次启动删除，不出现在普通抽屉。 |
| 多模型 | /chats/{id} 的 models、user_message.models、一次 completion.message_ids 列表。跟踪各回答 ID，主回答继续原生流，比较弹层查看全部快照，全部结束后等待本地 live run 释放再投影服务端图。使用现有会话生成参数和服务端模型配置。 |
| 已读与反馈 | 服务端 last_read_at 投影原生未读点；可见的未读聊天发送 events:chat last_read_at；/chats/{id}/unread 用于长按菜单。反馈使用 /evaluations/feedback（已有 ID 时更新）并保存 annotation/feedbackId；包括 sibling_model_ids、meta、snapshot。 |

保留账号切换检查、owned/live run 投影保护、服务端错误提示和取消语义。临时聊天不保存反馈，账号权限决定可用操作。

本次按授权不运行测试、模拟器或额外验证工作流。只进行必要的 Release 编译、签名、发布及资产确认；无设备验收结果。暂停的本地运行、迁移和语音来源方案仍为未提交文档。

## Nightly 55 后的界面修正

用户反馈模型选择风格不一致、比较回答不好用、点赞图标不应填充，并提供近似英文报错。已在实际服务端 main.py 中核实报错为 `Use one agent at a time in a conversation`，条件是 message_ids 包含 Agent 且不满足仅一个 Agent 的请求。客户端不修改这项服务端限制：普通模型保持多选，Agent 的非法组合在选择、保存、发送前处理，并允许清理旧版本保存的组合。

模型选择使用原菜单和 ComposerModelMenuItem；比较支持历史问题、单回答切换、两回答独立滚动与复制，窄屏上下、宽屏左右，保留原生消息和工具组件。点赞和点踩使用 Outlined 图标，已选择只改变颜色。比较专用弹层初始展开，原有弹层默认不变。

## 会话设置直接保存（2027-01-02）

用户要求所有会话设置和选择项直接保存，并澄清上下文问题指高级设置里的输入框。模型、终端、目录、工具、函数、知识库、生成参数、工作区/文件夹、比较配置、反馈和模型显示名均取消二次保存。应用级写入按账户和会话串行，避免弹层关闭取消任务。数字输入短暂防抖，关闭时提交有效的最终值。

高级上下文输入和滑块只在显式选择自定义模式后显示。模型页面名称完整换行，次要操作收进单个菜单；终端模型依据实际元数据和 ID 严格匹配已选择终端，切换清理旧作用域列表。标题模型选择也跟随作用域。

用户随后授权尽量合并兼容上游修复。已筛选更新后的 origin/master aa9a987fc（316 个提交），移植 25 项生产补丁及兼容翻译，并记录选择性合并；具体来源和跳过原因见 `openwebui-upstream-20270102.md`。此前未完成的全量合并保存到备份分支，主工作区恢复本次代码；未提交方案文档及 stash 保留。仍不运行测试、模拟器或额外验证工作流。
