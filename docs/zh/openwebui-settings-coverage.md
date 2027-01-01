# OpenWebUI 原生设置覆盖清单（2027-01-01 第三批）

依据实际连接的本机网页与接口：`http://127.0.0.1:8080/api/version` 返回 **0.14.3**；实际首页资源来自本机安装的 `build/_app/immutable`，设置键取自网页的英文资源 `BN8Ltgr3.js`；接口契约对照当前 `/openapi.json` 和同安装目录 `backend/open_webui/routers/{auths,users,chats}.py`、`models/users.py`。这是接口与代码覆盖核对，未操作用户账户修改服务端数据，未运行测试、模拟器或设备截图验收。

六张用户截图（181220、181427、181459、181504、181521、181527）显示：终端和 FileChange 原始字段占据主体、长命令成为标题、重复完成、列表间距大及导航浮层遮挡。截图没有版本号，无法仅凭图片确定安装包提交；任务文件指定最近发布为 `nightly-20270101-53122046094-1`，本次代码基线为 `bb2ea746`。本版从共享渲染入口及载荷识别处理这些问题，设备视觉结果仍待安装新版确认。

状态：**已覆盖**=本版有原生操作及对应数据通路；**部分覆盖**=有入口/操作但仍有缺项；**缺失**=尚未实现；**权限受限**=服务端明确按角色或权限限制；**不适用**=浏览器或 Agora 本机功能不属于此客户端。

| 设置/功能 | 本版状态 | 当前操作、接口与剩余项 |
| --- | --- | --- |
| 账户资料 | 部分覆盖 | 名称、简介、头像地址编辑：`auths/update/profile`，保留性别/生日；读取 `auths/`。下一批补图片上传、性别、生日、状态、横幅。 |
| 修改密码 | 已覆盖 / 权限受限 | `auths/update/password`；当前密码、新密码及确认。服务端认证方式可限制操作。密码从请求诊断中隐去。 |
| API Key、会话、安全/MFA | 缺失 / 权限受限 | 下一批账户安全；本版沿用既有网页登录会话。 |
| 通用偏好 | 部分覆盖 | 原生主题、语言、系统提示、模型参数沿用已适配页面；部分网页偏好仍未同步。 |
| 聊天偏好 | 部分覆盖 | 标签、后续建议、步骤折叠、跟随回复滚动经 `users/user/settings` 与 `users/user/settings/update` 同步。标签/建议写入请求 `background_tasks`；折叠与滚动同时应用到原生设置；触感反馈在“交互”同步，外观页重复入口已移除。 |
| 标题生成 | 已覆盖（客户端）/ 部分覆盖（服务端管理） | 白名单增加 `titlegen`；自动开关同步 `ui.title.auto`，保留指定模型、提示词、通知和生成结果回写。管理员系统模型配置另批适配。 |
| 数据管理 | 部分覆盖 | 白名单增加 `datacontrol` 并换成服务端页面；完整 NDJSON 流式导出 `chats/all`；归档列表、单个恢复、归档全部/恢复全部；批量操作有原生确认。下一批导入、JSON/Markdown/PDF 格式、附件管理。旧 Agora 本地备份/导入不作为服务端数据管理。 |
| 用量 | 部分覆盖 | 白名单增加 `usage` 并换成 `users/usage?days=30` 页面；累计输入/输出/总 Token、会话、近 30 天消息/活跃天数和连续使用。第二批复用 Agora 卡片、全年热力图、每日柱状图和模型/工具占比；第三批直接共用 Agora 完整用量布局与文案，恢复 7/30/90 天及全部；仅数据源和服务端支持的计数适配。输入/输出无法从完整模型计数确认时显示不可用，不伪造缓存计数。 |
| 个人记忆 | 部分覆盖 | 已有服务端记忆管理；补个性化开关及缺少的操作。 |
| 音频 | 部分覆盖 | 保留已适配原生音频页；服务端引擎、声音和权限配置下一批。 |
| 通知 | 缺失 / 部分覆盖 | 已有原生任务/标题通知；网页通知、Webhook 等未完整适配。 |
| 键盘快捷键 | 不适用 / 部分覆盖 | 浏览器快捷键不直接照搬；安卓输入偏好后续补。 |
| 关于 | 已覆盖 | 保留诊断入口；无多余每页刷新、文档和跳转按钮。 |
| 模型与工作区 | 部分覆盖 | 已有模型选择/参数、工具/函数/技能/记忆/知识库管理；下一批补工作区完整创建编辑、权限、导入导出及批量操作。 |
| 管理员设置 | 缺失 / 权限受限 | 连接、认证、用户权限、系统模型、集成、文档、音频、图像/视频、管道等按当前服务端权限后续分版适配。 |
| Agora 本机模型/Shell/MCP/自动任务 | 不适用 | 继续停用；OpenWebUI 服务端的机器、工具与任务不等同于 Agora 本机能力。 |

设置写入先读取最新值、保留无关字段，再串行合并；以服务端响应核对保存结果，拒绝时显示真实权限/接口错误。账户切换会清空旧偏好状态。没有简单放开未适配的旧页面。

## 网页 InterfaceSettings 逐字段清单

这些字段由本机 0.14.3 的 `InterfaceSettings` 定义。网页相关但当前未生效的原生控制不加入本版页面。

| 字段 | 状态 | 说明 |
| --- | --- | --- |
| `autoTags` | 已覆盖 | 已同步服务端；对应客户端设置或生成请求已接入。 |
| `autoFollowUps` | 已覆盖 | 已同步服务端；对应客户端设置或生成请求已接入。 |
| `highContrastMode` | 缺失 | 后续 Nightly 适配。 |
| `detectArtifacts` | 缺失 | 后续 Nightly 适配。 |
| `responseAutoCopy` | 缺失 | 后续 Nightly 适配。 |
| `showUsername` | 部分覆盖 | 相关原生能力已存在；网页字段的完整同步/显示待后续。 |
| `showUpdateToast` | 不适用 | 浏览器/网页更新或 iframe 专属控制。 |
| `showChangelog` | 不适用 | 浏览器/网页更新或 iframe 专属控制。 |
| `showEmojiInCall` | 缺失 | 后续 Nightly 适配。 |
| `voiceInterruption` | 缺失 | 后续 Nightly 适配。 |
| `displayMultiModelResponsesInTabs` | 缺失 | 后续 Nightly 适配。 |
| `chatFadeStreamingText` | 部分覆盖 | 相关原生能力已存在；网页字段的完整同步/显示待后续。 |
| `richTextInput` | 缺失 | 后续 Nightly 适配。 |
| `showFormattingToolbar` | 缺失 | 后续 Nightly 适配。 |
| `showInputSelections` | 缺失 | 后续 Nightly 适配。 |
| `insertPromptAsRichText` | 缺失 | 后续 Nightly 适配。 |
| `promptAutocomplete` | 缺失 | 后续 Nightly 适配。 |
| `insertSuggestionPrompt` | 缺失 | 后续 Nightly 适配。 |
| `keepFollowUpPrompts` | 缺失 | 后续 Nightly 适配。 |
| `insertFollowUpPrompt` | 缺失 | 后续 Nightly 适配。 |
| `regenerateMenu` | 缺失 | 后续 Nightly 适配。 |
| `enableMessageQueue` | 缺失 | 后续 Nightly 适配。 |
| `largeTextAsFile` | 缺失 | 后续 Nightly 适配。 |
| `copyFormatted` | 缺失 | 后续 Nightly 适配。 |
| `collapseCodeBlocks` | 部分覆盖 | 相关原生能力已存在；网页字段的完整同步/显示待后续。 |
| `renderMarkdownInUserMessages` | 缺失 | 后续 Nightly 适配。 |
| `renderMarkdownInAssistantMessages` | 缺失 | 后续 Nightly 适配。 |
| `expandDetails` | 缺失 | 后续 Nightly 适配。 |
| `collapseIntermediateSteps` | 已覆盖 | 已同步服务端；对应客户端设置或生成请求已接入。 |
| `chatHoverPreview` | 缺失 | 后续 Nightly 适配。 |
| `renderMarkdownInPreviews` | 缺失 | 后续 Nightly 适配。 |
| `chatBubble` | 缺失 | 后续 Nightly 适配。 |
| `widescreenMode` | 缺失 | 后续 Nightly 适配。 |
| `splitLargeChunks` | 缺失 | 后续 Nightly 适配。 |
| `scrollOnBranchChange` | 部分覆盖 | 相关原生能力已存在；网页字段的完整同步/显示待后续。 |
| `scrollOnResponseGeneration` | 已覆盖 | 已同步服务端；对应客户端设置或生成请求已接入。 |
| `temporaryChatByDefault` | 缺失 | 后续 Nightly 适配。 |
| `userLocation` | 缺失 | 后续 Nightly 适配。 |
| `showChatTitleInTab` | 不适用 | 浏览器/网页更新或 iframe 专属控制。 |
| `iframeSandboxAllowScripts` | 不适用 | 浏览器/网页更新或 iframe 专属控制。 |
| `iframeSandboxAllowSameOrigin` | 不适用 | 浏览器/网页更新或 iframe 专属控制。 |
| `iframeSandboxAllowForms` | 不适用 | 浏览器/网页更新或 iframe 专属控制。 |
| `iframeSandboxAllowDownloads` | 不适用 | 浏览器/网页更新或 iframe 专属控制。 |
| `stylizedPdfExport` | 缺失 | 后续 Nightly 适配。 |
| `hapticFeedback` | 已覆盖 | 已同步服务端；对应客户端设置或生成请求已接入。 |
| `ctrlEnterToSend` | 缺失 | 后续 Nightly 适配。 |
| `showFloatingActionButtons` | 缺失 | 后续 Nightly 适配。 |
| `imageCompression` | 部分覆盖 | 相关原生能力已存在；网页字段的完整同步/显示待后续。 |
| `imageCompressionInChannels` | 缺失 | 后续 Nightly 适配。 |
| `landingPageMode` | 缺失 | 后续 Nightly 适配。 |
| `chatDirection` | 部分覆盖 | 相关原生能力已存在；网页字段的完整同步/显示待后续。 |
| `machineFileDisplay` | 部分覆盖 | 相关原生能力已存在；网页字段的完整同步/显示待后续。 |
| `defaultUploadContext` | 部分覆盖 | 相关原生能力已存在；网页字段的完整同步/显示待后续。 |
| `webSearch` | 部分覆盖 | 相关原生能力已存在；网页字段的完整同步/显示待后续。 |
| `models` | 部分覆盖 | 相关原生能力已存在；网页字段的完整同步/显示待后续。 |
| `backgroundImageUrl` | 部分覆盖 | 相关原生能力已存在；网页字段的完整同步/显示待后续。 |
| `fontFamily` | 部分覆盖 | 相关原生能力已存在；网页字段的完整同步/显示待后续。 |
| `textScale` | 部分覆盖 | 相关原生能力已存在；网页字段的完整同步/显示待后续。 |
| `title` | 已覆盖 | 已同步服务端；对应客户端设置或生成请求已接入。 |
| `imageCompressionSize` | 部分覆盖 | 相关原生能力已存在；网页字段的完整同步/显示待后续。 |
| `floatingActionButtons` | 缺失 | 后续 Nightly 适配。 |

## 实际网页设置目录与操作清单

下表完整列出实际网页个人/管理员设置的说明键（包含高级选项）。管理员项即使有权限也仍需原生实现；本版未核实当前账户的管理员权限，不能把入口不存在全部归因于权限。

| 网页设置键 | 网页说明 | 覆盖 |
| --- | --- | --- |
| `settings.admin.audio.additionalParameters.description` | Enter additional OpenAI-compatible TTS request parameters as JSON. | 缺失 / 权限受限 |
| `settings.admin.audio.mistralSttModel.description` | Leave empty to use the default model (voxtral-mini-latest). | 缺失 / 权限受限 |
| `settings.admin.audio.requestFormat.description` | Select how audio is sent to the OpenAI-compatible endpoint. | 缺失 / 权限受限 |
| `settings.admin.audio.responseSplitting.description` | Control how message text is split for TTS requests. 'Punctuation' splits into sentences, 'paragraphs' splits into paragraphs, and 'none' keeps the message as a single string. | 缺失 / 权限受限 |
| `settings.admin.audio.speechToTextEngine.description` | Choose the transcription provider used for audio input. | 缺失 / 权限受限 |
| `settings.admin.audio.sttModel.description` | Leave model field empty to use the default model. | 缺失 / 权限受限 |
| `settings.admin.audio.sttWhisperModel.description` | Open WebUI uses faster-whisper internally. | 缺失 / 权限受限 |
| `settings.admin.audio.supportedMimeTypes.description` | Comma-separated audio or video MIME types accepted for upload. | 缺失 / 权限受限 |
| `settings.admin.audio.textToSpeechEngine.description` | Choose the speech provider used for assistant audio output. | 缺失 / 权限受限 |
| `settings.admin.audio.ttsModel.description` | Open WebUI uses SpeechT5 and CMU Arctic speaker embeddings. | 缺失 / 权限受限 |
| `settings.admin.audio.useChatCompletionsApi.description` | Use /v1/chat/completions endpoint instead of /v1/audio/transcriptions for potentially better accuracy. | 缺失 / 权限受限 |
| `settings.admin.authentication.adminContactEmail.description` | Email shown in the pending account overlay. | 缺失 / 权限受限 |
| `settings.admin.authentication.adminDetails.description` | Show admin contact details while an account waits for approval. | 缺失 / 权限受限 |
| `settings.admin.authentication.adminRoles.description` | Provider roles that grant admin access. | 缺失 / 权限受限 |
| `settings.admin.authentication.allowedDomains.description` | Email domains allowed to sign in with OAuth. | 缺失 / 权限受限 |
| `settings.admin.authentication.allowedEndpoints.description` | Comma-separated API paths that API keys can access. | 缺失 / 权限受限 |
| `settings.admin.authentication.allowedRoles.description` | Provider roles allowed to sign in. | 缺失 / 权限受限 |
| `settings.admin.authentication.apiKeyEndpointRestrictions.description` | Limit API keys to configured endpoints. | 缺失 / 权限受限 |
| `settings.admin.authentication.apiKeys.description` | Allow users to create API keys for programmatic access. | 缺失 / 权限受限 |
| `settings.admin.authentication.applicationDn.description` | Bind DN used for directory search. To search as the person signing in, use %s for their username, e.g. %s@example.com. The Application DN Password is then not used. | 缺失 / 权限受限 |
| `settings.admin.authentication.applicationDnPassword.description` | Password for the bind DN. | 缺失 / 权限受限 |
| `settings.admin.authentication.attributeForMail.description` | LDAP attribute used as the user email address. | 缺失 / 权限受限 |
| `settings.admin.authentication.attributeForUsername.description` | LDAP attribute used as the username. | 缺失 / 权限受限 |
| `settings.admin.authentication.autoRedirect.description` | Send users directly to the OAuth provider from the sign-in page. | 缺失 / 权限受限 |
| `settings.admin.authentication.blockedGroups.description` | Provider groups blocked from signing in. | 缺失 / 权限受限 |
| `settings.admin.authentication.browserSessionMaxAge.description` | How long users can stay signed in to the browser, even while active. Use s, m, h, d or w. Set -1 or 0 to use SESSION_MAX_AGE. | 缺失 / 权限受限 |
| `settings.admin.authentication.certificatePath.description` | Certificate file used for TLS verification. | 缺失 / 权限受限 |
| `settings.admin.authentication.ciphers.description` | TLS cipher list for LDAP connections. | 缺失 / 权限受限 |
| `settings.admin.authentication.clientId.description` | OAuth client identifier from the provider. | 缺失 / 权限受限 |
| `settings.admin.authentication.clientSecret.description` | OAuth client secret from the provider. | 缺失 / 权限受限 |
| `settings.admin.authentication.defaultEmailDomain.description` | Uses username@domain when the LDAP email attribute is empty. Leave empty to disable. Signs in to an existing account with that email; use a domain you control. | 缺失 / 权限受限 |
| `settings.admin.authentication.defaultGroup.description` | Group assigned to new users by default. | 缺失 / 权限受限 |
| `settings.admin.authentication.defaultUserRole.description` | Role assigned to new users when they create an account. | 缺失 / 权限受限 |
| `settings.admin.authentication.emailClaim.description` | Claim used as the user email address. | 缺失 / 权限受限 |
| `settings.admin.authentication.enableGroupCreation.description` | Create missing groups from LDAP groups. | 缺失 / 权限受限 |
| `settings.admin.authentication.enableGroupManagement.description` | Map LDAP groups to Open WebUI groups. | 缺失 / 权限受限 |
| `settings.admin.authentication.enableOauthGroupCreation.description` | Create missing groups from OAuth claims. | 缺失 / 权限受限 |
| `settings.admin.authentication.enableOauthGroupManagement.description` | Map OAuth claims to Open WebUI groups. | 缺失 / 权限受限 |
| `settings.admin.authentication.groupAttribute.description` | LDAP attribute containing the user group memberships. | 缺失 / 权限受限 |
| `settings.admin.authentication.groupClaim.description` | Claim containing provider groups. | 缺失 / 权限受限 |
| `settings.admin.authentication.host.description` | LDAP server hostname or IP address. | 缺失 / 权限受限 |
| `settings.admin.authentication.label.description` | Display name for this LDAP connection. | 缺失 / 权限受限 |
| `settings.admin.authentication.ldap.description` | Allow users to authenticate with an LDAP directory. | 缺失 / 权限受限 |
| `settings.admin.authentication.loginForm.description` | Show email and password sign-in on the login page. Set up SSO or LDAP before disabling. Disabling also blocks local sign-ups; password API access is unchanged. | 缺失 / 权限受限 |
| `settings.admin.authentication.mergeAccountsByEmail.description` | Link OAuth sign-ins to existing accounts with the same email. | 缺失 / 权限受限 |
| `settings.admin.authentication.newSignUps.description` | Allow new users to create accounts. | 缺失 / 权限受限 |
| `settings.admin.authentication.oauthOidc.description` | Allow users to authenticate with an OAuth / OIDC provider. | 缺失 / 权限受限 |
| `settings.admin.authentication.oauthSignup.description` | Allow users to create accounts through OAuth. | 缺失 / 权限受限 |
| `settings.admin.authentication.pendingUserOverlayContent.description` | Custom message shown while an account waits for approval. | 缺失 / 权限受限 |
| `settings.admin.authentication.pendingUserOverlayTitle.description` | Custom title shown while an account waits for approval. | 缺失 / 权限受限 |
| `settings.admin.authentication.pictureClaim.description` | Claim used as the profile picture URL. | 缺失 / 权限受限 |
| `settings.admin.authentication.port.description` | LDAP server port. | 缺失 / 权限受限 |
| `settings.admin.authentication.providerName.description` | Display name shown for the OAuth provider. | 缺失 / 权限受限 |
| `settings.admin.authentication.providerUrl.description` | OpenID discovery URL for this provider. | 缺失 / 权限受限 |
| `settings.admin.authentication.redirectUri.description` | Callback URI registered with the provider. | 缺失 / 权限受限 |
| `settings.admin.authentication.roleMapping.description` | Map OAuth claims to Open WebUI roles. | 缺失 / 权限受限 |
| `settings.admin.authentication.rolesClaim.description` | Claim containing provider roles. | 缺失 / 权限受限 |
| `settings.admin.authentication.scopes.description` | OAuth scopes requested during sign-in. | 缺失 / 权限受限 |
| `settings.admin.authentication.searchBase.description` | Base DN used when searching for users. | 缺失 / 权限受限 |
| `settings.admin.authentication.searchFilters.description` | LDAP filter used to match signing-in users. | 缺失 / 权限受限 |
| `settings.admin.authentication.subClaim.description` | Claim used as the stable user identifier. | 缺失 / 权限受限 |
| `settings.admin.authentication.tls.description` | Use TLS when connecting to the LDAP server. | 缺失 / 权限受限 |
| `settings.admin.authentication.updateEmail.description` | Refresh the account email from OAuth on sign-in. | 缺失 / 权限受限 |
| `settings.admin.authentication.updateName.description` | Refresh the account name from OAuth on sign-in. | 缺失 / 权限受限 |
| `settings.admin.authentication.updatePicture.description` | Refresh the profile picture from OAuth on sign-in. | 缺失 / 权限受限 |
| `settings.admin.authentication.usernameClaim.description` | Claim used as the display name. | 缺失 / 权限受限 |
| `settings.admin.authentication.validateCertificate.description` | Verify the LDAP server certificate when TLS is enabled. | 缺失 / 权限受限 |
| `settings.admin.codeExecution.codeExecutionEngine.description` | Choose the runtime used for generated code blocks. | 缺失 / 权限受限 |
| `settings.admin.codeExecution.codeExecutionJupyterAuth.description` | Select how Open WebUI authenticates with the Jupyter server. | 缺失 / 权限受限 |
| `settings.admin.codeExecution.codeExecutionJupyterAuthPassword.description` | Credentials used to authenticate with the Jupyter server. | 缺失 / 权限受限 |
| `settings.admin.codeExecution.codeExecutionJupyterTimeout.description` | Maximum runtime in seconds before execution is stopped. | 缺失 / 权限受限 |
| `settings.admin.codeExecution.codeExecutionJupyterUrl.description` | Connect code execution to a Jupyter server endpoint. | 缺失 / 权限受限 |
| `settings.admin.codeExecution.codeInterpreterEngine.description` | Choose the runtime used by the code interpreter tool. | 缺失 / 权限受限 |
| `settings.admin.codeExecution.codeInterpreterJupyterAuth.description` | Select how Open WebUI authenticates with the Jupyter server. | 缺失 / 权限受限 |
| `settings.admin.codeExecution.codeInterpreterJupyterAuthPassword.description` | Credentials used to authenticate with the Jupyter server. | 缺失 / 权限受限 |
| `settings.admin.codeExecution.codeInterpreterJupyterTimeout.description` | Maximum runtime in seconds before execution is stopped. | 缺失 / 权限受限 |
| `settings.admin.codeExecution.codeInterpreterJupyterUrl.description` | Connect code interpreter to a Jupyter server endpoint. | 缺失 / 权限受限 |
| `settings.admin.codeExecution.codeInterpreterPromptTemplate.description` | Leave empty to use the default prompt, or enter a custom prompt. | 缺失 / 权限受限 |
| `settings.admin.codeExecution.enableCodeExecution.description` | Allow models to run generated code and return execution results. | 缺失 / 权限受限 |
| `settings.admin.codeExecution.enableCodeInterpreter.description` | Allow models to use the code interpreter tool during chats. | 缺失 / 权限受限 |
| `settings.admin.connections.cacheBaseModelList.description` | Base Model List Cache speeds up access by fetching base models only at startup or on settings save—faster, but may not show recent base model changes. | 缺失 / 权限受限 |
| `settings.admin.connections.manageOllamaApiConnections.description` | Trouble accessing Ollama? | 缺失 / 权限受限 |
| `settings.admin.connections.ollamaApi.description` | Turn all Ollama connections on or off. Each connection can also be turned off on its own. | 缺失 / 权限受限 |
| `settings.admin.connections.openaiApi.description` | Turn all OpenAI-compatible connections on or off. Each connection can also be turned off on its own. | 缺失 / 权限受限 |
| `settings.admin.db.allChats.description` | Download every user's chat history as JSON. | 缺失 / 权限受限 |
| `settings.admin.db.database.description` | Download the application database when supported. | 缺失 / 权限受限 |
| `settings.admin.db.exportConfig.description` | Download the current admin configuration as JSON. | 缺失 / 权限受限 |
| `settings.admin.db.importConfig.description` | Import admin configuration from a JSON export file. | 缺失 / 权限受限 |
| `settings.admin.db.users.description` | Download all users as CSV. | 缺失 / 权限受限 |
| `settings.admin.documents.additionalConfig.description` | JSON options passed to Marker for advanced parsing behavior. | 缺失 / 权限受限 |
| `settings.admin.documents.allowedFileExtensions.description` | Comma-separated upload extensions. Leave empty for all file types. | 缺失 / 权限受限 |
| `settings.admin.documents.apiMode.description` | Choose the local or cloud MinerU API mode. | 缺失 / 权限受限 |
| `settings.admin.documents.apiTimeout.description` | Maximum time in seconds to wait for MinerU API responses. | 缺失 / 权限受限 |
| `settings.admin.documents.apiToken.description` | API token sent to PaddleOCR-vl. | 缺失 / 权限受限 |
| `settings.admin.documents.apiUrl.description` | MinerU API endpoint for the selected mode. | 缺失 / 权限受限 |
| `settings.admin.documents.asyncEmbeddingProcessing.description` | Run embedding tasks concurrently to speed up processing. | 缺失 / 权限受限 |
| `settings.admin.documents.azureopenaikey.description` | Azure OpenAI API key. | 缺失 / 权限受限 |
| `settings.admin.documents.azureopenaiurl.description` | Azure OpenAI endpoint used for embeddings. | 缺失 / 权限受限 |
| `settings.admin.documents.bm25Weight.description` | Balance semantic and lexical weighting for hybrid search. | 缺失 / 权限受限 |
| `settings.admin.documents.bypassEmbeddingAndRetrieval.description` | Inject the entire content as context for comprehensive processing. | 缺失 / 权限受限 |
| `settings.admin.documents.chunkMinSizeTarget.description` | Merge chunks smaller than this threshold when possible. Set to 0 to disable merging. | 缺失 / 权限受限 |
| `settings.admin.documents.chunkOverlap.description` | Overlap preserved between neighboring chunks. | 缺失 / 权限受限 |
| `settings.admin.documents.chunkSize.description` | Maximum size for each text chunk. | 缺失 / 权限受限 |
| `settings.admin.documents.contentExtractionEngine.description` | Choose how uploaded documents are parsed before indexing. | 缺失 / 权限受限 |
| `settings.admin.documents.datalabMarkerApiBaseUrl.description` | Datalab Marker service endpoint used for document parsing. | 缺失 / 权限受限 |
| `settings.admin.documents.datalabMarkerApiKey.description` | API key used to authenticate with Datalab Marker. | 缺失 / 权限受限 |
| `settings.admin.documents.disableImageExtraction.description` | Do not extract images from PDFs during Marker processing. | 缺失 / 权限受限 |
| `settings.admin.documents.doclingApiKey.description` | API key sent to Docling. | 缺失 / 权限受限 |
| `settings.admin.documents.doclingApiTimeout.description` | Maximum time in seconds to wait for Docling to convert a file. | 缺失 / 权限受限 |
| `settings.admin.documents.doclingParams.description` | Additional Docling parameters in JSON format. | 缺失 / 权限受限 |
| `settings.admin.documents.doclingServerUrl.description` | Docling service endpoint used for parsing. | 缺失 / 权限受限 |
| `settings.admin.documents.documentIntelligenceKey.description` | Credential used for Document Intelligence. | 缺失 / 权限受限 |
| `settings.admin.documents.documentIntelligenceModel.description` | Model name used by Document Intelligence. | 缺失 / 权限受限 |
| `settings.admin.documents.documentLoaderUrl.description` | External service endpoint used to load document content. | 缺失 / 权限受限 |
| `settings.admin.documents.embeddingBatchSize.description` | Number of items processed per embedding batch. | 缺失 / 权限受限 |
| `settings.admin.documents.embeddingConcurrentRequests.description` | Maximum concurrent embedding requests. Set to 0 for unlimited. | 缺失 / 权限受限 |
| `settings.admin.documents.embeddingContentPrefix.description` | Prepended to content before embedding. Include any required trailing spaces. Reindex existing data after changing this. | 缺失 / 权限受限 |
| `settings.admin.documents.embeddingModel.description` | Model used to generate embeddings. Reindex knowledge after changing this. | 缺失 / 权限受限 |
| `settings.admin.documents.embeddingModelEngine.description` | Provider used to generate document embeddings. | 缺失 / 权限受限 |
| `settings.admin.documents.embeddingQueryPrefix.description` | Prepended to search queries before embedding. Include any required trailing spaces. | 缺失 / 权限受限 |
| `settings.admin.documents.endpoint.description` | Document Intelligence endpoint used for parsing. | 缺失 / 权限受限 |
| `settings.admin.documents.enrichHybridSearchText.description` | Add filenames, titles, sections, and snippets to improve lexical recall. | 缺失 / 权限受限 |
| `settings.admin.documents.externalDocumentLoaderApiKey.description` | API key sent to the external document loader. | 缺失 / 权限受限 |
| `settings.admin.documents.fileExtensions.description` | Comma-separated extensions MinerU should handle. | 缺失 / 权限受限 |
| `settings.admin.documents.forceOcr.description` | Run OCR on all PDF pages, even pages with embedded text. | 缺失 / 权限受限 |
| `settings.admin.documents.formatLines.description` | Format lines to detect inline math and styles. | 缺失 / 权限受限 |
| `settings.admin.documents.fullContextMode.description` | Include complete documents regardless of the full text threshold. | 缺失 / 权限受限 |
| `settings.admin.documents.fullTextCharThreshold.description` | Include the complete extracted text of each uploaded file up to this character count. Only larger files switch to retrieval; text is never truncated at this threshold. Set to 0 to always use retrieval. Explicit full-context selections still take priority. | 缺失 / 权限受限 |
| `settings.admin.documents.fullTextThresholdType.description` | Choose how file size is measured. | 缺失 / 权限受限 |
| `settings.admin.documents.fullTextTokenThreshold.description` | Include the complete extracted text of each uploaded file up to this token count. Only larger files switch to retrieval; text is never truncated at this threshold. Set to 0 to always use retrieval. Explicit full-context selections still take priority. Counts are approximate for models that use another tokenizer. | 缺失 / 权限受限 |
| `settings.admin.documents.googleDrive.description` | Allow Google Drive as a document source. | 缺失 / 权限受限 |
| `settings.admin.documents.headers.description` | Additional JSON headers sent to the external document loader. | 缺失 / 权限受限 |
| `settings.admin.documents.hybridSearch.description` | Combine semantic and keyword retrieval. | 缺失 / 权限受限 |
| `settings.admin.documents.imageCompressionHeight.description` | Height in pixels to compress images to. Leave empty for no compression. | 缺失 / 权限受限 |
| `settings.admin.documents.imageCompressionWidth.description` | Width in pixels to compress images to. Leave empty for no compression. | 缺失 / 权限受限 |
| `settings.admin.documents.knowledgeMaxCount.description` | Maximum total files per knowledge base. Leave empty for no limit. | 缺失 / 权限受限 |
| `settings.admin.documents.knowledgeMaxSize.description` | Maximum file size in MB per knowledge base. Leave empty for no limit. | 缺失 / 权限受限 |
| `settings.admin.documents.knowledgeMaxUploadCount.description` | Maximum files per upload batch. Leave empty for no limit. | 缺失 / 权限受限 |
| `settings.admin.documents.markdownHeaderTextSplitter.description` | Split documents by markdown headers before character or token splitting. | 缺失 / 权限受限 |
| `settings.admin.documents.maxUploadCount.description` | Maximum number of files that can be used at once in chat. | 缺失 / 权限受限 |
| `settings.admin.documents.maxUploadSize.description` | Maximum file size in MB. Leave empty for unlimited. | 缺失 / 权限受限 |
| `settings.admin.documents.mineruApiKey.description` | API key used for MinerU cloud mode. | 缺失 / 权限受限 |
| `settings.admin.documents.mineruParams.description` | Advanced MinerU parsing parameters in JSON format. | 缺失 / 权限受限 |
| `settings.admin.documents.mistralOcrApiBaseUrl.description` | Mistral OCR service endpoint. | 缺失 / 权限受限 |
| `settings.admin.documents.mistralOcrApiKey.description` | API key sent to Mistral OCR. | 缺失 / 权限受限 |
| `settings.admin.documents.mistralOcrParams.description` | Additional Mistral OCR request parameters in JSON format, such as the model. | 缺失 / 权限受限 |
| `settings.admin.documents.ollamakey.description` | Optional API key for Ollama requests. | 缺失 / 权限受限 |
| `settings.admin.documents.ollamaurl.description` | Ollama endpoint used for embeddings. | 缺失 / 权限受限 |
| `settings.admin.documents.onedrive.description` | Allow OneDrive as a document source. | 缺失 / 权限受限 |
| `settings.admin.documents.openaikey.description` | API key for embedding requests. | 缺失 / 权限受限 |
| `settings.admin.documents.openaiurl.description` | OpenAI-compatible embeddings endpoint. | 缺失 / 权限受限 |
| `settings.admin.documents.outputFormat.description` | Text output format returned by Marker. | 缺失 / 权限受限 |
| `settings.admin.documents.paddleocrVlBaseUrl.description` | PaddleOCR-vl service endpoint. | 缺失 / 权限受限 |
| `settings.admin.documents.paginate.description` | Separate output by page with page markers. | 缺失 / 权限受限 |
| `settings.admin.documents.pdfExtractImagesOcr.description` | Extract images from PDFs so OCR can process image-only pages. | 缺失 / 权限受限 |
| `settings.admin.documents.pdfLoaderMode.description` | Page mode creates one document per page. Single mode keeps pages together for chunking across boundaries. | 缺失 / 权限受限 |
| `settings.admin.documents.ragExternalRerankerApiKey.description` | API key sent to the external reranker. | 缺失 / 权限受限 |
| `settings.admin.documents.ragExternalRerankerUrl.description` | External reranker endpoint, or the Decisions API base URL. | 缺失 / 权限受限 |
| `settings.admin.documents.ragTemplate.description` | Prompt template used when retrieved context is injected. | 缺失 / 权限受限 |
| `settings.admin.documents.reindexVectors.description` | Rebuild memory, knowledge, and file vectors with the current embedding model. | 缺失 / 权限受限 |
| `settings.admin.documents.relevanceThreshold.description` | Only return documents with a score greater than or equal to this value. Negative values are valid for rerankers that return raw scores outside the 0 to 1 range. | 缺失 / 权限受限 |
| `settings.admin.documents.rerankingBatchSize.description` | Number of results processed per reranking batch. | 缺失 / 权限受限 |
| `settings.admin.documents.rerankingEngine.description` | Provider used to rerank hybrid search results. | 缺失 / 权限受限 |
| `settings.admin.documents.rerankingModel.description` | Model used to rerank retrieved results. | 缺失 / 权限受限 |
| `settings.admin.documents.resetUploadDirectory.description` | Delete uploaded files from the upload directory. | 缺失 / 权限受限 |
| `settings.admin.documents.resetVectorStorageKnowledge.description` | Clear vector storage and knowledge indexing data. | 缺失 / 权限受限 |
| `settings.admin.documents.skipCache.description` | Skip cached Marker results and rerun inference. | 缺失 / 权限受限 |
| `settings.admin.documents.stripExistingOcr.description` | Remove existing OCR text and rerun OCR when Force OCR is off. | 缺失 / 权限受限 |
| `settings.admin.documents.supportedMediaMimeTypes.description` | Media upload MIME types the content extraction engine may process. | 缺失 / 权限受限 |
| `settings.admin.documents.textSplitter.description` | Choose how extracted text is split before indexing. | 缺失 / 权限受限 |
| `settings.admin.documents.tikaServerUrl.description` | Tika server endpoint used for content extraction. | 缺失 / 权限受限 |
| `settings.admin.documents.tikaServerVersion.description` | Select the Tika server API version. | 缺失 / 权限受限 |
| `settings.admin.documents.tokenizerModel.description` | Tokenizer model used for transformer token splitting. | 缺失 / 权限受限 |
| `settings.admin.documents.topK.description` | Maximum number of chunks passed to the model. With hybrid search, also the number of candidates retrieved per query for the reranker. | 缺失 / 权限受限 |
| `settings.admin.documents.topKReranker.description` | Maximum number of chunks kept per query after reranking and passed to the model. | 缺失 / 权限受限 |
| `settings.admin.documents.useBase64.description` | Send PDFs as base64 data URLs instead of uploading first. | 缺失 / 权限受限 |
| `settings.admin.documents.useLlm.description` | Use an LLM to improve tables, forms, math, and layout detection. | 缺失 / 权限受限 |
| `settings.admin.documents.vectorDatabase.description` | Browse the collections and chunks stored in the vector database. | 缺失 / 权限受限 |
| `settings.admin.documents.version.description` | Azure OpenAI API version. | 缺失 / 权限受限 |
| `settings.admin.general.apps.description` | Allow admins to connect external apps to Open WebUI. | 缺失 / 权限受限 |
| `settings.admin.general.artifacts.description` | Allow users to save, share and reuse pages and small apps that models build. | 缺失 / 权限受限 |
| `settings.admin.general.automationCodeTimeout.description` | Seconds a code automation may run each time, not counting time spent waiting on tools. A scheduled run also stops before its next run is due. | 缺失 / 权限受限 |
| `settings.admin.general.automationWebhooks.description` | Allow automations to be started by a webhook URL. Anyone with the URL can start the automation and send it text. | 缺失 / 权限受限 |
| `settings.admin.general.automations.description` | Allow users to create and run automations. | 缺失 / 权限受限 |
| `settings.admin.general.calendar.description` | Allow users to access calendar features. | 缺失 / 权限受限 |
| `settings.admin.general.calendarCaldav.description` | Allow users to connect calendars on a CalDAV server, such as iCloud, Fastmail or Nextcloud. Changes go both ways. | 缺失 / 权限受限 |
| `settings.admin.general.calendarPublishing.description` | Allow users to publish a calendar as an iCal link. Anyone with the link can see its events. | 缺失 / 权限受限 |
| `settings.admin.general.calendarSubscriptions.description` | Allow users to subscribe to calendars from an iCal link. The server fetches the link in the background. | 缺失 / 权限受限 |
| `settings.admin.general.canvas.description` | Allow users to draw shared whiteboards of boxes, arrows and ink that models can read and edit. | 缺失 / 权限受限 |
| `settings.admin.general.channels.description` | Allow users to use channels for shared conversations. | 缺失 / 权限受限 |
| `settings.admin.general.comments.description` | Allow users to comment on workspace items, notes, and chats they can access. | 缺失 / 权限受限 |
| `settings.admin.general.communitySharing.description` | Allow users to share chats with the Open WebUI community. | 缺失 / 权限受限 |
| `settings.admin.general.encryptedChannels.description` | Allow temporary end-to-end encrypted chats in direct messages and private groups. Messages are not saved. | 缺失 / 权限受限 |
| `settings.admin.general.events.webhooks.description` | Send product events as JSON to external services. Chat destinations receive readable messages. | 缺失 / 权限受限 |
| `settings.admin.general.folderMaxFileCount.description` | Maximum number of files allowed per folder. | 缺失 / 权限受限 |
| `settings.admin.general.folders.description` | Allow users to organize chats into folders. | 缺失 / 权限受限 |
| `settings.admin.general.help.description` | Discover how to use Open WebUI and seek support from the community. | 缺失 / 权限受限 |
| `settings.admin.general.memories.description` | Allow users to save memories for more personalized responses. | 缺失 / 权限受限 |
| `settings.admin.general.memorySystemContext.description` | Include saved memories in the system context. | 缺失 / 权限受限 |
| `settings.admin.general.messageRating.description` | Let users rate assistant responses. | 缺失 / 权限受限 |
| `settings.admin.general.modelResponseMode.description` | Choose where model responses to root-level channel mentions are posted. | 缺失 / 权限受限 |
| `settings.admin.general.notes.description` | Allow users to create and manage notes. | 缺失 / 权限受限 |
| `settings.admin.general.notifications.description` | Enable in-app notifications for all users. Webhook delivery is configured separately. | 缺失 / 权限受限 |
| `settings.admin.general.responseWatermark.description` | Append a watermark to assistant responses when configured. | 缺失 / 权限受限 |
| `settings.admin.general.skillContentMaxChars.description` | Maximum characters per skill read. Longer instructions open as a preview. Leave empty to use the default. | 缺失 / 权限受限 |
| `settings.admin.general.skillLazyLoading.description` | Load selected and model-attached skills when needed instead of including instructions upfront. Explicit skill mentions still load immediately. Requires built-in skill tools; otherwise instructions load upfront. | 缺失 / 权限受限 |
| `settings.admin.general.skillPreviewMaxChars.description` | Characters shown when instructions exceed the read limit. Cannot exceed that limit. Leave empty to use the default. | 缺失 / 权限受限 |
| `settings.admin.general.tasks.description` | Allow users to track work as tasks in folders and hand it to models and agents. | 缺失 / 权限受限 |
| `settings.admin.general.teams.description` | Allow users to form teams and share items with them. | 缺失 / 权限受限 |
| `settings.admin.general.tether.description` | Allow users to connect their computers with the Tether desktop app. | 缺失 / 权限受限 |
| `settings.admin.general.toolOutputMaxChars.description` | Maximum characters of a tool result sent to the model. Longer results are cut off. With a machine connected, results from tools outside it are saved there in full. Leave empty for no limit. | 缺失 / 权限受限 |
| `settings.admin.general.toolSandbox.description` | Run workspace tools in a sandbox instead of the server process. Sandboxed tools can import only standard modules and reach the network through http_request, so tools that import other packages stop working. | 缺失 / 权限受限 |
| `settings.admin.general.toolSandboxEngine.description` | Where sandboxed tools run. Monty runs each call in a separate worker process with no file or network access of its own. | 缺失 / 权限受限 |
| `settings.admin.general.translations.uiTranslations.description` | Replace interface text for everyone, per language. Use the original English text as the key. | 缺失 / 权限受限 |
| `settings.admin.general.userStatus.description` | Show user status information in the app. | 缺失 / 权限受限 |
| `settings.admin.general.userWebhooks.description` | Allow users to configure webhooks from their account. | 缺失 / 权限受限 |
| `settings.admin.general.viewChatMaxChars.description` | Maximum characters returned when a model reads a previous chat. The newest messages are kept. Leave empty for no limit. | 缺失 / 权限受限 |
| `settings.admin.general.webuiUrl.description` | Enter the public URL of your WebUI. This URL will be used to generate links in the notifications. | 缺失 / 权限受限 |
| `settings.admin.images.defaultEditModel.description` | Used for edits when the chat or model doesn't pick an image model that can edit. | 缺失 / 权限受限 |
| `settings.admin.images.defaultGenerationModel.description` | Used when the chat or model doesn't pick an image model. | 缺失 / 权限受限 |
| `settings.admin.images.imageEdit.description` | Allow users to edit existing images. | 缺失 / 权限受限 |
| `settings.admin.images.imageGeneration.description` | Allow users to generate images from prompts. | 缺失 / 权限受限 |
| `settings.admin.interface.autocompleteGeneration.description` | Suggest completions while users type chat messages. | 缺失 / 权限受限 |
| `settings.admin.interface.autocompleteGenerationInputMaxLength.description` | Limit how much draft text is sent for suggestion generation. | 缺失 / 权限受限 |
| `settings.admin.interface.autocompleteGenerationPrompt.description` | Guides inline completions while users type a message. | 缺失 / 权限受限 |
| `settings.admin.interface.contextCompaction.description` | Summarize older chat history when the conversation context grows large. | 缺失 / 权限受限 |
| `settings.admin.interface.contextCompactionModel.description` | Choose a dedicated model for context compaction summaries. Current Model follows the active chat model. | 缺失 / 权限受限 |
| `settings.admin.interface.contextCompactionPrompt.description` | Controls how older messages are rewritten into a running summary. | 缺失 / 权限受限 |
| `settings.admin.interface.followUpGeneration.description` | Show suggested next questions after assistant responses. | 缺失 / 权限受限 |
| `settings.admin.interface.followUpGenerationPrompt.description` | Guides the suggestions shown after an assistant response. | 缺失 / 权限受限 |
| `settings.admin.interface.imagePromptGenerationPrompt.description` | Rewrites user intent into an image-generation prompt. | 缺失 / 权限受限 |
| `settings.admin.interface.programmaticToolCalling.description` | Let the model write a short program that calls its tools, so only the program's output returns to the chat. Saves tokens and model calls when a task needs many tool calls. | 缺失 / 权限受限 |
| `settings.admin.interface.programmaticToolCallingTimeout.description` | Seconds a program may run, not counting time spent waiting on tools. | 缺失 / 权限受限 |
| `settings.admin.interface.promptTemplate.description` | Defines the behavior used for spoken conversations. | 缺失 / 权限受限 |
| `settings.admin.interface.queryGenerationPrompt.description` | Shared prompt for retrieval and web-search query rewriting. | 缺失 / 权限受限 |
| `settings.admin.interface.retainedMessages.description` | Percentage of recent messages to keep after older messages are summarized. | 缺失 / 权限受限 |
| `settings.admin.interface.retrievalQueryGeneration.description` | Rewrite user requests for knowledge retrieval. | 缺失 / 权限受限 |
| `settings.admin.interface.systemModel.description` | Choose fallback models for system background tasks. Current Model follows the active chat model. | 缺失 / 权限受限 |
| `settings.admin.interface.tagsGeneration.description` | Create chat tags from conversation content. | 缺失 / 权限受限 |
| `settings.admin.interface.tagsGenerationPrompt.description` | Controls how chat tags are inferred. | 缺失 / 权限受限 |
| `settings.admin.interface.taskModel.description` | Default uses the System Model, or the chat model when none is set. | 缺失 / 权限受限 |
| `settings.admin.interface.titleGeneration.description` | Allow automatic names for new chats. | 缺失 / 权限受限 |
| `settings.admin.interface.titleGenerationPrompt.description` | Shapes the short label generated for each chat. | 缺失 / 权限受限 |
| `settings.admin.interface.tokenCap.description` | Model-specific context compaction thresholds cannot exceed this token limit. | 缺失 / 权限受限 |
| `settings.admin.interface.tokenThreshold.description` | Older messages are summarized when estimated context exceeds this token limit. | 缺失 / 权限受限 |
| `settings.admin.interface.toolCallLabels.description` | Ask the model to include short labels for running and completed tool calls. | 缺失 / 权限受限 |
| `settings.admin.interface.toolPermissions.description` | Show tool permission choices in the chat input menu. | 缺失 / 权限受限 |
| `settings.admin.interface.toolPermissionsAuto.description` | Enable Auto and use it by default when no permission mode is selected. Existing explicit choices are preserved. | 缺失 / 权限受限 |
| `settings.admin.interface.toolPermissionsAutoPrompt.description` | Instructions for deciding which tool calls need approval. Used by both engines. Leave empty to use the default policy. | 缺失 / 权限受限 |
| `settings.admin.interface.toolPermissionsDecisionsThreshold.description` | Ask at or above this probability (0–1). | 缺失 / 权限受限 |
| `settings.admin.interface.toolPermissionsDecisionsUrl.description` | Include /v1 when required. | 缺失 / 权限受限 |
| `settings.admin.interface.toolSearch.description` | Leave large tool definitions out of the request and let the model look them up on demand. Reduces prompt size when many tools are enabled. | 缺失 / 权限受限 |
| `settings.admin.interface.toolSearchAlwaysLoaded.description` | Comma-separated tool names or glob patterns that are never deferred. | 缺失 / 权限受限 |
| `settings.admin.interface.toolSearchDecisionsPrompt.description` | Instructions used to score each tool’s relevance. The search query and tool definition are supplied automatically. Leave empty to use the default. | 缺失 / 权限受限 |
| `settings.admin.interface.toolSearchDecisionsThreshold.description` | Minimum relevance probability (0–1). | 缺失 / 权限受限 |
| `settings.admin.interface.toolSearchDecisionsUrl.description` | Include /v1 when required. | 缺失 / 权限受限 |
| `settings.admin.interface.toolSearchDeferBuiltinTools.description` | Defer built-in tools like other tools. When off, built-in tools are always sent in full. | 缺失 / 权限受限 |
| `settings.admin.interface.toolSearchEmbeddings.description` | Uses the Documents embedding model: {{model}}. Multilingual matching depends on this model. | 缺失 / 权限受限 |
| `settings.admin.interface.toolSearchEngine.description` | Choose how tools are matched to a search. Only the selected engine runs. | 缺失 / 权限受限 |
| `settings.admin.interface.toolSearchListTools.description` | List deferred tools in the system prompt so models know what to search for. The prompt cache is reset whenever the set of deferred tools changes. | 缺失 / 权限受限 |
| `settings.admin.interface.toolSearchStructuredOutputsModel.description` | Connected model that scores each tool with a structured-output response, through its existing connection. | 缺失 / 权限受限 |
| `settings.admin.interface.toolSearchThreshold.description` | Tools whose definition is longer than this many characters are deferred. | 缺失 / 权限受限 |
| `settings.admin.interface.toolsFunctionCallingPrompt.description` | Guides how the assistant formats tool and function calls. | 缺失 / 权限受限 |
| `settings.admin.interface.visibility.description` | Choose which controls appear for users. Hiding a control keeps its current setting and underlying feature available. Administrators always see available controls. | 缺失 / 权限受限 |
| `settings.admin.interface.visualizationPrompt.description` | Tool description sent to the model for the Visualizations built-in tool. Controls when and how it draws. Leave empty to use the default. | 缺失 / 权限受限 |
| `settings.admin.interface.voiceModePrompt.description` | Apply voice-specific instructions while voice mode is active. | 缺失 / 权限受限 |
| `settings.admin.interface.webSearchQueryGeneration.description` | Rewrite user requests into web-search queries. | 缺失 / 权限受限 |
| `settings.admin.models.builtinTools.artifacts.description` | Find, build and change saved pages and small apps | 缺失 / 权限受限 |
| `settings.admin.models.builtinTools.automations.description` | Create and manage scheduled automations | 缺失 / 权限受限 |
| `settings.admin.models.builtinTools.calendar.description` | List calendars, search, create, update, and delete calendar events | 缺失 / 权限受限 |
| `settings.admin.models.builtinTools.canvas.description` | Find, read, draw on and change canvases | 缺失 / 权限受限 |
| `settings.admin.models.builtinTools.channels.description` | Search channels and channel messages | 缺失 / 权限受限 |
| `settings.admin.models.builtinTools.chats.description` | Search and browse chat history | 缺失 / 权限受限 |
| `settings.admin.models.builtinTools.codeInterpreter.description` | Execute code | 缺失 / 权限受限 |
| `settings.admin.models.builtinTools.files.description` | List, search, and read files attached to the current chat | 缺失 / 权限受限 |
| `settings.admin.models.builtinTools.imageGeneration.description` | Generate and edit images | 缺失 / 权限受限 |
| `settings.admin.models.builtinTools.knowledge.description` | Browse and query knowledge bases | 缺失 / 权限受限 |
| `settings.admin.models.builtinTools.memory.description` | Search and manage user memories | 缺失 / 权限受限 |
| `settings.admin.models.builtinTools.models.description` | Create and edit workspace models from chat | 缺失 / 权限受限 |
| `settings.admin.models.builtinTools.notes.description` | Search, view, and manage user notes | 缺失 / 权限受限 |
| `settings.admin.models.builtinTools.notifications.description` | Send notifications to configured webhook targets | 缺失 / 权限受限 |
| `settings.admin.models.builtinTools.skills.description` | Find and load skill instructions on demand | 缺失 / 权限受限 |
| `settings.admin.models.builtinTools.subagents.description` | Delegate focused work to parallel subagents | 缺失 / 权限受限 |
| `settings.admin.models.builtinTools.tasks.description` | Find, read, create and update tasks in folders | 缺失 / 权限受限 |
| `settings.admin.models.builtinTools.time.description` | Get current time and perform date/time calculations | 缺失 / 权限受限 |
| `settings.admin.models.builtinTools.todos.description` | Break down complex requests into trackable steps | 缺失 / 权限受限 |
| `settings.admin.models.builtinTools.tools.description` | Create Python workspace tools from chat | 缺失 / 权限受限 |
| `settings.admin.models.builtinTools.userInput.description` | Pause a response to ask the user a clarifying question | 缺失 / 权限受限 |
| `settings.admin.models.builtinTools.users.description` | Search the user directory to resolve @mentions | 缺失 / 权限受限 |
| `settings.admin.models.builtinTools.videoGeneration.description` | Generate videos | 缺失 / 权限受限 |
| `settings.admin.models.builtinTools.visualizations.description` | Render interactive diagrams, charts, and explainers inside chat | 缺失 / 权限受限 |
| `settings.admin.models.builtinTools.webSearch.description` | Search the web and fetch URLs | 缺失 / 权限受限 |
| `settings.admin.models.capabilities.audioInput.description` | Model accepts audio inputs | 缺失 / 权限受限 |
| `settings.admin.models.capabilities.builtinTools.description` | Automatically inject system tools in native function calling mode (e.g., timestamps, memory, chat history, notes, etc.) | 缺失 / 权限受限 |
| `settings.admin.models.capabilities.citations.description` | Displays citations in the response | 缺失 / 权限受限 |
| `settings.admin.models.capabilities.codeInterpreter.description` | Model can execute code and perform calculations | 缺失 / 权限受限 |
| `settings.admin.models.capabilities.fileContext.description` | Automatically inject file content into the conversation. Defaults to off in native mode so the model reads files through tools, and on in legacy mode. | 缺失 / 权限受限 |
| `settings.admin.models.capabilities.fileUpload.description` | Model accepts file inputs | 缺失 / 权限受限 |
| `settings.admin.models.capabilities.followUpGeneration.description` | Suggests next questions after each response | 缺失 / 权限受限 |
| `settings.admin.models.capabilities.imageGeneration.description` | Model can generate images based on text prompts | 缺失 / 权限受限 |
| `settings.admin.models.capabilities.memory.description` | Inject stored memories into conversation context | 缺失 / 权限受限 |
| `settings.admin.models.capabilities.statusUpdates.description` | Displays status updates (e.g., web search progress) in the response | 缺失 / 权限受限 |
| `settings.admin.models.capabilities.tagsGeneration.description` | Creates chat tags from the conversation | 缺失 / 权限受限 |
| `settings.admin.models.capabilities.terminal.description` | Model can use the selected machine to run commands and manage files | 缺失 / 权限受限 |
| `settings.admin.models.capabilities.titleGeneration.description` | Names new chats automatically | 缺失 / 权限受限 |
| `settings.admin.models.capabilities.usage.description` | Sends `stream_options: { include_usage: true }` in the request. Supported providers will return token usage information in the response when set. | 缺失 / 权限受限 |
| `settings.admin.models.capabilities.videoGeneration.description` | Model can generate videos based on text prompts | 缺失 / 权限受限 |
| `settings.admin.models.capabilities.videoInput.description` | Model accepts video inputs | 缺失 / 权限受限 |
| `settings.admin.models.capabilities.vision.description` | Model accepts image inputs | 缺失 / 权限受限 |
| `settings.admin.models.capabilities.webSearch.description` | Model can search the web for information | 缺失 / 权限受限 |
| `settings.admin.models.defaultFeatures.codeInterpreter.description` | Model can execute code and perform calculations | 缺失 / 权限受限 |
| `settings.admin.models.defaultFeatures.imageGeneration.description` | Model can generate images based on text prompts | 缺失 / 权限受限 |
| `settings.admin.models.defaultFeatures.webSearch.description` | Model can search the web for information | 缺失 / 权限受限 |
| `settings.admin.models.routerModels.conditions.description` | Plain-language conditions, all scored in one call. The most likely one wins if it reaches the threshold. | 缺失 / 权限受限 |
| `settings.admin.models.routerModels.decisions.description` | Scores conditions. Called at most once per request, and skipped when a pattern matches. | 缺失 / 权限受限 |
| `settings.admin.models.routerModels.default.description` | Used when no pattern or condition matches. First always picks the top model; Random picks one at random and hides it until rated. | 缺失 / 权限受限 |
| `settings.admin.models.routerModels.description` | Send each request to a model based on routes you set. | 缺失 / 权限受限 |
| `settings.admin.models.routerModels.patterns.description` | Regular expressions checked first, against the conversation. The first match wins, with no Decisions API call. | 缺失 / 权限受限 |
| `settings.admin.pipelines.pipeline.description` | Select an installed pipeline to configure or remove. | 缺失 / 权限受限 |
| `settings.admin.pipelines.pipelineUrl.description` | Select the Pipelines server to manage. | 缺失 / 权限受限 |
| `settings.admin.pipelines.uploadPipeline.description` | Upload a local Python pipeline file to the selected server. | 缺失 / 权限受限 |
| `settings.admin.subagents.maxBackground.description` | How many subagents can run in the background at once. Leave empty for no limit. | 缺失 / 权限受限 |
| `settings.admin.subagents.maxConcurrent.description` | How many subagents can run at the same time. Leave empty for no limit. | 缺失 / 权限受限 |
| `settings.admin.subagents.maxIterations.description` | How many tool loops each subagent can run. Leave empty for no limit. | 缺失 / 权限受限 |
| `settings.admin.subagents.maxOutput.description` | Longest result, in characters, a subagent can return. Leave empty for no limit. | 缺失 / 权限受限 |
| `settings.admin.subagents.models.description` | Default models subagents can run on. A model can set its own list instead. Users must have access to them. Leave empty to use the current model. | 缺失 / 权限受限 |
| `settings.admin.subagents.systemPrompt.description` | Leave empty for the built-in default. | 缺失 / 权限受限 |
| `settings.admin.videos.defaultVideoModel.description` | Used when the chat or model doesn't pick a video model. | 缺失 / 权限受限 |
| `settings.admin.videos.videoGeneration.description` | Allow users to generate videos from prompts. | 缺失 / 权限受限 |
| `settings.admin.web.bypassEmbeddingAndRetrieval.description` | Inject the entire content as context for comprehensive processing. | 缺失 / 权限受限 |
| `settings.admin.web.bypassWebLoader.description` | Use search results without fetching page contents. | 缺失 / 权限受限 |
| `settings.admin.web.concurrentRequests.description` | Limit parallel web loader requests. | 缺失 / 权限受限 |
| `settings.admin.web.domainFilterList.description` | Restrict or exclude domains using a comma-separated list. | 缺失 / 权限受限 |
| `settings.admin.web.fetchUrlContentLengthLimit.description` | Maximum characters to return from fetched URLs. Leave empty for no limit. | 缺失 / 权限受限 |
| `settings.admin.web.maxContentLength.description` | Maximum characters per Exa search result. Leave empty for no limit. | 缺失 / 权限受限 |
| `settings.admin.web.searchLimits.description` | Control result volume and parallel search requests. | 缺失 / 权限受限 |
| `settings.admin.web.searchResultCount.description` | Limit concurrent search queries. 0 = unlimited (default). Set to 1 for sequential execution (recommended for APIs with strict rate limits like Brave free tier). | 缺失 / 权限受限 |
| `settings.admin.web.timeout.description` | Maximum time to wait while loading web content. | 缺失 / 权限受限 |
| `settings.admin.web.trustProxyEnvironment.description` | Use proxy environment variables to fetch page contents. | 缺失 / 权限受限 |
| `settings.admin.web.verifySslCertificate.description` | Validate SSL certificates when fetching web content. | 缺失 / 权限受限 |
| `settings.admin.web.webLoaderEngine.description` | Choose how web result pages are fetched and read. | 缺失 / 权限受限 |
| `settings.admin.web.webSearch.description` | Allow users to search the web from chats. | 缺失 / 权限受限 |
| `settings.admin.web.webSearchConfirmation.description` | Require users to confirm before using Web Search. | 缺失 / 权限受限 |
| `settings.admin.web.webSearchConfirmationContent.description` | Message shown before web search runs. | 缺失 / 权限受限 |
| `settings.admin.web.webSearchEngine.description` | Choose the provider used for web search queries. | 缺失 / 权限受限 |
| `settings.admin.web.youtubeLanguage.description` | Preferred transcript language codes, separated by commas. | 缺失 / 权限受限 |
| `settings.admin.web.youtubeProxyUrl.description` | Proxy URL used for Youtube loader requests. | 缺失 / 权限受限 |
| `settings.personal.about.seeWhatSNew.description` | View the installed version and check release updates. | 已覆盖 / 不适用（网页社区链接） |
| `settings.personal.account.apiKey.description` | Create, copy, or rotate your API key. | 部分覆盖（资料/密码已接入） |
| `settings.personal.account.bio.description` | Add optional profile context visible where profiles are shown. | 部分覆盖（资料/密码已接入） |
| `settings.personal.account.birthDate.description` | Set the birth date saved with your profile. | 部分覆盖（资料/密码已接入） |
| `settings.personal.account.changePassword.description` | Update the password used for email and password sign-in. | 部分覆盖（资料/密码已接入） |
| `settings.personal.account.gender.description` | Choose the gender value stored on your profile. | 部分覆盖（资料/密码已接入） |
| `settings.personal.account.name.description` | Set the display name shown across your account. | 部分覆盖（资料/密码已接入） |
| `settings.personal.account.secrets.description` | Show or hide sensitive account secrets. | 部分覆盖（资料/密码已接入） |
| `settings.personal.audio.allowNonLocalVoices.description` | Include voices that are not provided by a local speech service. | 部分覆盖 |
| `settings.personal.audio.autoPlaybackResponse.description` | Play assistant responses aloud automatically. | 部分覆盖 |
| `settings.personal.audio.browserVoice.description` | Choose the browser voice used for speech output. | 部分覆盖 |
| `settings.personal.audio.instantAutoSendAfterVoiceTranscription.description` | Send transcribed voice input immediately after speech recognition finishes. | 部分覆盖 |
| `settings.personal.audio.kokoroJsDtype.description` | Select the local model precision used by Kokoro.js. | 部分覆盖 |
| `settings.personal.audio.kokoroVoice.description` | Choose the Kokoro.js voice used for speech output. | 部分覆盖 |
| `settings.personal.audio.language.description` | Set a speech recognition language or leave it blank to detect automatically. | 部分覆盖 |
| `settings.personal.audio.serviceVoice.description` | Choose the configured text-to-speech service voice. | 部分覆盖 |
| `settings.personal.audio.speechPlaybackSpeed.description` | Adjust how quickly spoken responses are played. | 部分覆盖 |
| `settings.personal.audio.speechToTextEngine.description` | Choose the engine used to transcribe voice input. | 部分覆盖 |
| `settings.personal.audio.textToSpeechEngine.description` | Choose the engine used to read assistant responses aloud. | 部分覆盖 |
| `settings.personal.dataControls.archiveAllChats.description` | Move every chat into the archive after confirmation. | 部分覆盖（导出/归档已接入） |
| `settings.personal.dataControls.deleteAllChats.description` | Permanently delete every chat after confirmation. | 部分覆盖（导出/归档已接入） |
| `settings.personal.dataControls.exportChats.description` | Download your chat history as a JSON export. | 部分覆盖（导出/归档已接入） |
| `settings.personal.dataControls.importChats.description` | Import chat history from a JSON export file. | 部分覆盖（导出/归档已接入） |
| `settings.personal.dataControls.manageFiles.description` | Open the file manager for uploaded files. | 部分覆盖（导出/归档已接入） |
| `settings.personal.dataControls.sharedChats.description` | Review and manage chats you have shared. | 部分覆盖（导出/归档已接入） |
| `settings.personal.general.language.description` | Choose the language used for interface text. | 部分覆盖（原生已有相关页） |
| `settings.personal.general.modelParameters.description` | Show or hide custom generation parameters. | 部分覆盖（原生已有相关页） |
| `settings.personal.general.parameters.contextCompactionThreshold.description` | Set a model-specific context compaction token threshold. When set, this overrides the global threshold up to the global cap. | 部分覆盖（原生已有相关页） |
| `settings.personal.general.parameters.functionCalling.description` | Native mode (default) leverages the model's built-in tool-calling capabilities. Legacy mode works with a wider range of models by calling tools once before execution via prompt injection. | 部分覆盖（原生已有相关页） |
| `settings.personal.general.parameters.ollama.description` | This option enables or disables the use of the reasoning feature in Ollama, which allows the model to think before generating a response. When enabled, the model can take a moment to process the conversation context and generate a more thoughtful response. | 部分覆盖（原生已有相关页） |
| `settings.personal.general.parameters.reasoningEffort.description` | Constrains effort on reasoning for reasoning models. Only applicable to reasoning models from specific providers that support reasoning effort. | 部分覆盖（原生已有相关页） |
| `settings.personal.general.parameters.seed.description` | Sets the random number seed to use for generation. Setting this to a specific number will make the model generate the same text for the same prompt. | 部分覆盖（原生已有相关页） |
| `settings.personal.general.parameters.stopSequence.description` | Sets the stop sequences to use. When this pattern is encountered, the LLM will stop generating text and return. Multiple stop patterns may be set by specifying multiple separate stop parameters in a modelfile. | 部分覆盖（原生已有相关页） |
| `settings.personal.general.parameters.streamChatResponse.description` | When enabled, the model will respond to each chat message in real-time, generating a response as soon as the user sends a message. This mode is useful for live chat applications, but may impact performance on slower hardware. | 部分覆盖（原生已有相关页） |
| `settings.personal.general.parameters.streamDeltaChunkSize.description` | The stream delta chunk size for the model. Increasing the chunk size will make the model respond with larger pieces of text at once. | 部分覆盖（原生已有相关页） |
| `settings.personal.general.parameters.temperature.description` | The temperature of the model. Increasing the temperature will make the model answer more creatively. | 部分覆盖（原生已有相关页） |
| `settings.personal.general.sections.systemPrompt.description` | Set the default system prompt for new chats. | 部分覆盖（原生已有相关页） |
| `settings.personal.general.theme.description` | Choose the color theme used by the interface. | 部分覆盖（原生已有相关页） |
| `settings.personal.general.themeColors.description` | Pick a background and text color for the current mode. The rest of the palette is mixed from them. | 部分覆盖（原生已有相关页） |
| `settings.personal.interface.accessibilityMode.description` | Enable accessibility-focused visual enhancements. | 缺失 |
| `settings.personal.interface.allowUserLocation.description` | Share your current location with features that can use it. | 缺失 |
| `settings.personal.interface.allowVoiceInterruptionInCall.description` | Let speech interrupt the assistant during a voice call. | 缺失 |
| `settings.personal.interface.alwaysCollapseCodeBlocks.description` | Collapse code blocks by default. | 缺失 |
| `settings.personal.interface.alwaysExpandDetails.description` | Open detail blocks by default. | 缺失 |
| `settings.personal.interface.autoCopyResponseToClipboard.description` | Copy the latest assistant response when it completes. | 缺失 |
| `settings.personal.interface.chatBackgroundImage.description` | Upload or reset the image shown behind chat content. | 缺失 |
| `settings.personal.interface.chatBubbleUi.description` | Render messages in compact bubble containers. | 缺失 |
| `settings.personal.interface.chatDirection.description` | Choose automatic, left-to-right, or right-to-left text flow. | 缺失 |
| `settings.personal.interface.chatHoverPreviews.description` | Show a floating preview of recent messages when hovering a chat in the sidebar. | 缺失 |
| `settings.personal.interface.chatTagsAutoGeneration.description` | Generate tags for chats automatically. | 缺失 |
| `settings.personal.interface.collapseIntermediateSteps.description` | When a reply with tool calls finishes, fold its steps into one row above the final answer. | 已覆盖 |
| `settings.personal.interface.compressImagesInChannels.description` | Apply image compression to channel uploads too. | 缺失 |
| `settings.personal.interface.copyFormattedText.description` | Copy rich formatted content instead of plain text. | 缺失 |
| `settings.personal.interface.defaultUploadMode.description` | Attach files with full content or focused retrieval by default. | 缺失 |
| `settings.personal.interface.displayChatTitleInTab.description` | Use the active chat title as the browser tab title. | 缺失 |
| `settings.personal.interface.displayEmojiInCall.description` | Show emoji feedback in the call interface. | 缺失 |
| `settings.personal.interface.displayMultiModelResponsesInTabs.description` | Group multi-model responses into tabs. | 缺失 |
| `settings.personal.interface.displayTheUsernameInsteadOfYouInTheChat.description` | Show your username label instead of You in chat bubbles. | 缺失 |
| `settings.personal.interface.enableMessageQueue.description` | Queue outgoing messages instead of interrupting active responses. | 缺失 |
| `settings.personal.interface.enterKeyBehavior.description` | Choose whether Enter sends immediately or uses Ctrl+Enter. | 缺失 |
| `settings.personal.interface.fadeEffectForStreamingText.description` | Fade streaming text as it arrives. | 缺失 |
| `settings.personal.interface.followUpAutoGeneration.description` | Generate suggested follow-up prompts after responses. | 缺失 |
| `settings.personal.interface.fontFamily.description` | Use a local font family for the app interface. | 缺失 |
| `settings.personal.interface.iframeSandboxAllowDownloads.description` | Allow downloads inside sandboxed iframes. | 缺失 |
| `settings.personal.interface.iframeSandboxAllowForms.description` | Allow forms inside sandboxed previews. | 缺失 |
| `settings.personal.interface.iframeSandboxAllowSameOrigin.description` | Allow previews to access same-origin browser APIs inside the sandbox. | 缺失 |
| `settings.personal.interface.iframeSandboxAllowScripts.description` | Allow scripts inside sandboxed iframes. | 缺失 |
| `settings.personal.interface.insertFollowUpPromptToInput.description` | Insert selected follow-up prompts directly into the composer. | 缺失 |
| `settings.personal.interface.insertPromptAsRichText.description` | Paste inserted prompts as rich text when possible. | 缺失 |
| `settings.personal.interface.insertSuggestionPromptToInput.description` | Place selected suggestion text into the composer. | 缺失 |
| `settings.personal.interface.keepFollowUpPromptsInChat.description` | Keep generated follow-up prompts visible in the chat. | 缺失 |
| `settings.personal.interface.landingPageMode.description` | Choose whether the app opens to the default home or chat view. | 缺失 |
| `settings.personal.interface.machineFileDisplay.description` | Choose where display_file results from the machine appear by default. | 缺失 |
| `settings.personal.interface.openPreviewsAutomatically.description` | Open a preview beside the chat when a model writes a page. | 缺失 |
| `settings.personal.interface.pasteLargeTextAsFile.description` | Convert long pasted text into a file attachment. | 缺失 |
| `settings.personal.interface.promptAutocompletion.description` | Suggest completions while composing prompts. | 缺失 |
| `settings.personal.interface.regenerateMenu.description` | Show the regenerate action menu for assistant responses. | 缺失 |
| `settings.personal.interface.renderMarkdownInAssistantMessages.description` | Format Markdown syntax in assistant responses. | 缺失 |
| `settings.personal.interface.renderMarkdownInPreviews.description` | Format Markdown in previews and compact content surfaces. | 缺失 |
| `settings.personal.interface.renderMarkdownInUserMessages.description` | Format Markdown syntax in your own messages. | 缺失 |
| `settings.personal.interface.responseAutoScroll.description` | Follow assistant responses as they are generated. | 缺失 |
| `settings.personal.interface.richTextInputForChat.description` | Use the rich composer instead of a plain textarea. | 缺失 |
| `settings.personal.interface.scrollOnBranchChange.description` | Scroll to the active branch when switching response branches. | 缺失 |
| `settings.personal.interface.showFilesOnTerminalSelect.description` | Open the file browser after selecting a terminal. | 缺失 |
| `settings.personal.interface.showFormattingToolbar.description` | Show formatting controls in the rich text composer. | 缺失 |
| `settings.personal.interface.showInputSelections.description` | Show selected tools, skills, filters, and capabilities beside the + menu. Hiding them preserves your selections. | 缺失 |
| `settings.personal.interface.stylizedPdfExport.description` | Use styled formatting when exporting chats to PDF. | 缺失 |
| `settings.personal.interface.temporaryChatByDefault.description` | Start new chats as temporary unless changed. | 缺失 |
| `settings.personal.interface.titleAutoGeneration.description` | Generate chat titles automatically from conversation content. | 缺失 |
| `settings.personal.interface.toastNotificationsForNewUpdates.description` | Show update toasts to admins when new versions are available. | 缺失 |
| `settings.personal.interface.webSearchInChat.description` | Set web search availability for new chats. | 缺失 |
| `settings.personal.interface.widescreenMode.description` | Use a wider chat layout on large displays. | 缺失 |
| `settings.personal.notifications.notificationSound.description` | Play a sound when a response is ready. | 缺失 |
| `settings.personal.notifications.soundStyle.description` | Choose a sound and use the play button to preview it. | 缺失 |
| `settings.personal.personalization.memory.description` | You can personalize your interactions with LLMs by adding memories through the 'Manage' button below, making them more helpful and tailored to you. | 部分覆盖（记忆管理） |
| `settings.personal.personalization.noResultsFound.description` | Memories accessible by LLMs will be shown here. | 部分覆盖（记忆管理） |
| `settings.personal.shortcuts.acceptAutocomplete.description` | Accept the suggested completion, or jump to the next variable in a prompt. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.addPrompt.description` | Type / to insert one of your saved prompts. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.allowToolCall.description` | Approve the pending tool call. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.attachFile.description` | Type # to attach a file or document from your knowledge. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.clearInputSelections.description` | Remove the model override, deselect tools and filters, and turn off web search, image generation, and code interpreter. Only active when the chat input is in focus. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.closeModal.description` | Close the open dialog. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.closeTab.description` | Close the active side panel tab. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.copyLastCodeBlock.description` | Copy the last code block to the clipboard. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.copyLastResponse.description` | Copy the last response to the clipboard. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.deleteChat.description` | Delete the current chat. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.denyToolCall.description` | Reject the pending tool call. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.enableKeyboardShortcuts.description` | When disabled, keyboard shortcuts will not trigger any actions. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.focusInput.description` | Move the cursor to the chat input. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.generateMessagePair.description` | Add your message and a model response to the chat as a new pair. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.navigateChatDown.description` | Go to the chat below the current one in the sidebar. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.navigateChatUp.description` | Go to the chat above the current one in the sidebar. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.navigatePromptHistoryUp.description` | Edit the last message you sent. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.newBrowser.description` | Open a new browser in a side panel tab. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.newCanvas.description` | Create a canvas and open it in a new tab. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.newChat.description` | Start a new chat. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.newChatTab.description` | Open a new chat in a side panel tab. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.newFile.description` | Create a new file in a side panel tab. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.newNote.description` | Create a note and open it in a new tab. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.newTemporaryChat.description` | Start a new chat that isn't saved to your history. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.newTerminal.description` | Open a new terminal in a side panel tab. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.nextTab.description` | Switch to the next side panel tab. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.openComments.description` | Open the Comments tab in the side panel. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.openDesktop.description` | Open the Desktop tab for the connected machine. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.openFiles.description` | Open the Files tab in the side panel. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.openGit.description` | Open the Git tab for the current repository. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.openModelSelector.description` | Open the model selector to switch models. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.openSettings.description` | Open settings. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.prevTab.description` | Switch to the previous side panel tab. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.preventFileCreation.description` | Paste long text into the message instead of attaching it as a file. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.quickOpen.description` | Find and open a file in the side panel. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.regenerateResponse.description` | Generate a new version of the last response. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.search.description` | Search your chats. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.showShortcuts.description` | Show all keyboard shortcuts. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.stopGenerating.description` | Stop the response that's being generated. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.talkToModel.description` | Type @ to send your message to a different model. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.toggleControls.description` | Show or hide the side panel next to the chat. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.toggleDictation.description` | Start or stop voice dictation in the chat input. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.toggleMute.description` | Mute or unmute your microphone. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.toggleSidebar.description` | Show or hide the sidebar. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.toggleSplit.description` | Switch the side panel between full width and split view. | 不适用（网页快捷键） |
| `settings.personal.shortcuts.voiceNote.description` | Record a voice note in a side panel tab. | 不适用（网页快捷键） |

## 发布与后续批次

第一批随工具展示修复直接构建、永久签名、发布 ARM64 Nightly。发布 workflow 为 `owu.yml`，参数 `verify_only=false`、`skip_tests=true`；发布对象为 `LuoH-AN/OWU-Pocket` 的 `owu` remote。

第二批完成用量可视化、图标语义区分和自适应设置间距；下一批优先会话导入与更多导出格式和更多账户/聊天偏好，然后补工作区完整管理；管理员连接、权限、系统模型和服务端配置按实际接口分批推进。本版从大报告仅定向读取接口和错误片段；确认 `usage/daily` 有成功响应，另有 `unexpected end of stream`。对 GET 连接中断重试一次，页面加载错误提供原生重试操作；写入请求不重放。

每版更新本清单与 `.github/owu-nightly-notes.md`。
