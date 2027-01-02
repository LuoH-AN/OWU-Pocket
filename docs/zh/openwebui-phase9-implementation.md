# 第九阶段：协作与内容工作区

按原路线图第九阶段完整范围实施；协议依据本机 OpenWebUI 0.14.3 的 channels、teams、notes、canvases、artifacts、apps 路由与模型，以及 socket/main.py 的实际事件和文档保存行为。独立的手机内后端、数据库和完整迁移继续暂停，未停止或迁移 Termux OpenWebUI。

- 设置新增“协作与内容工作区”，以频道、团队、笔记、画布、Artifact 和应用为内容入口，复用 Agora 折叠标题、卡片、原生对话框和 SmoothBottomSheet。列表搜索和内容分页；服务器禁用功能、权限不足、连接失败和保存失败均显示实际错误，已有内容和错误独立保留，提供重试。
- 频道与私信：实际 GET users/{user_id} 私信路由、管理员标准频道、群组和多人私信创建；消息、回复、线程分页、编辑、删除、表情增删和消息置顶。独立消费 events:channel 与重连事件，读取频道后发 last_read_at；断线提示和手动刷新。成员搜索分页、添加和移除、静音、权限、邀请和移除已安装应用，以及应用消息按钮调用。附件使用原生文件选择器、服务端上传与下载，媒体复用原查看器，单文件上传上限 32 MiB。
- 团队：我的、可加入与已归档列表；创建、加入、离开、成员搜索分页、添加和移除、所有者/成员角色直接保存；名称、标识、描述、私密性，以及团队设置、成员管理、置顶管理的最低角色设置；子团队创建、归档、恢复和删除。仅使用真实 owner/member 角色，服务端仍检查最后所有者、祖先所有权与成员权限。资源权限弹层补充 team 主体。
- 笔记：多页面阅读与 Markdown 编辑/预览，新增、重命名、复制分支、移动、排序和删除页面；写入携带 page_revision，页面结构操作携带 pages_revision 和固定新页面 ID。HTTP 路由拒绝 page_generation，客户端遵循该限制，服务端负责结束旧协作文档。历史快照查看与恢复、关联笔记、关联聊天列表及新建聊天，聊天投影仍进入原 Agora 聊天链路；笔记置顶、重命名、权限和删除。
- 画布：原生位置预览、缩放和平移、元素选择，文字/关联内容编辑、坐标与颜色、原生绘画、连线添加与删除、改名、权限与删除；关联对象状态从 refs 获取。HTTP update 只改名，元素使用实际 ydoc:document:join/state/update/leave 协议。打包 Yjs 13.6.27 和 lib0（MIT 许可随资产附带），仅在无网络、无文件访问的内部 WebView 中编码 CRDT；画面与编辑均是 Compose。从服务端种子合并其他成员更新，仅修改目标元素，旧元素改变时拒绝覆盖；flush 返回 ok 后读取服务端已保存元素，确认真实结果。断线和保存未确认时不声称完成。
- Artifact：源文件新增、读取、编辑、上传、删除和保存下载，带 expected_version_id 防止覆盖新版；上传先保存服务器文件，再用真实 put/source 操作加入作品，失败可继续重试。作品必须保留 index.html，约束由服务端检查。源文件读取通过当前账户的签名 view 路由，移除服务端注入的运行脚本并比对原文件 hash，避免把预览脚本写回源文件。原有 HTML 预览可查看正在编辑的 HTML。作品完整预览使用实际双层 sandbox iframe、签名文件地址、MessageChannel 与 openwebui.get/set/watch/call 协议；浏览器不接收账户 Bearer Token，工具限制依服务端授权，非只读调用用原生确认框。状态按键保存/删除，预览截图上传带当前 version_id，读取历史并通过 expected_version_id 恢复版本；权限、改名和删除保留服务器真实结果。
- 应用：管理员读取 manifest/preview，审阅应用身份、说明和请求 scopes，选择授权功能及用户/组/团队访问权限，然后通过真实 POST apps 安装；安装和连接分开显示，连接走 POST connect。启用/停用、重新连接、授权功能直接保存、更新清单后重新审阅 scopes、权限与卸载使用实际路由。普通用户查看服务器允许的应用及其真实连接状态；未伪造连接成功。

所有请求、编辑、异步文件选择与实时文档绑定打开时的 API 实例和资源；切换账户后旧操作拒绝投递。频道、团队、笔记、画布、作品、应用正文及安装密钥不写入请求诊断报告。

保留第一至第八阶段、Agora 系统/本地/云端 STT/TTS、账户与凭据隔离、生成期间账户保护、普通模型多选/Agent 单选、回答比较、HTML 预览、临时聊天、分支同步与服务端文件保存。语音仍是 STT/TTS 和原生聊天链路；视频停止本机等待不代表远端取消；Tether 仍仅在页面打开期间转发已有 Open Terminal。

按用户要求，不运行测试、模拟器、额外验证工作流或子代理；仅执行必要 ARM64 Release 编译修复、永久签名、Nightly 发布及资产确认。未宣称设备体验验收。只推送 owu；原规划、交接文件、未提交路线图和 stash 保留。本次发布完成后补充构建和 APK 记录。

## 发布

- 主体实现：`8f1dc1f57`；最终构建提交：`5e21fdadbd67d916092ea4ccdfbc9a50f30941ff`。
- [Release 构建 53277146438](https://github.com/LuoH-AN/OWU-Pocket/actions/runs/53277146438) 为 success，完成永久签名 ARM64 Release 和 Nightly 发布。`skip_tests=true`、`verify_only=false`，测试、验证构建与测试报告均跳过。首轮编译的三处 SmoothBottomSheet 参数缺失已修复。
- Nightly：[`nightly-20270102-53277146438-1`](https://github.com/LuoH-AN/OWU-Pocket/releases/tag/nightly-20270102-53277146438-1)，递增版本 `20270102.85.1`，版本号 `1085`。
- [永久签名 ARM64 APK](https://github.com/LuoH-AN/OWU-Pocket/releases/download/nightly-20270102-53277146438-1/Open-Web-UI-nightly-20270102-53277146438-1-arm64-v8a.apk)，GitHub 资产状态 `uploaded`，大小 71,306,010 字节。发布目标与最终构建提交一致，包含本阶段全部最终代码修改。

只推送 owu。原路线图未提交修改、全部未跟踪规划/交接文件与 `pre-upstream-20270101 local OWU planning docs` stash 保留。未运行测试、模拟器、额外验证工作流或子代理，未进行设备体验验收；本地运行及完整迁移方案继续暂停。
