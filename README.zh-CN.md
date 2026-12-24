<p align="center"><img src="assets/app-icon.svg" alt="DSH Mobile Mesh Logo" width="180"></p>
<h1 align="center">DSH Mobile Mesh</h1>
<p align="center"><a href="README.md">English</a> · <b>中文</b> · <a href="README.hi.md">हिन्दी</a> · <a href="README.es.md">Español</a> · <a href="README.fr.md">Français</a> · <a href="README.ar.md">العربية</a> · <a href="README.bn.md">বাংলা</a> · <a href="README.pt.md">Português</a> · <a href="README.ru.md">Русский</a> · <a href="README.ur.md">اردو</a> · <a href="README.th.md">ไทย</a></p>

## 功能特性

DSH Mobile Mesh 是 [DeepSeek Harness](https://github.com/deepseek-ai/deepseek-harness) 的非官方 Android 远程控制端。Agent、Shell、文件和工作区继续运行在安装 DeepSeek Harness 的服务器上。

- 查看工作区、会话、历史消息和实时回复。
- 查看工具结果，发送文字、图片和文件；代码文件按页读取并按可见区域高亮，常见配置、标记和样式文件也支持着色。
- 管理目标、计划、待办、审批、提问、任务、工作流和子代理。
- 切换模型、预设和技能，执行 DeepSeek Harness 斜杠命令。
- 搜索会话、查看轨迹和用量、导出日志并接收通知。
- 在主机上启用 **变更请求与工作树** 插件后，可从会话聊天页顶部打开变更视图，比较分支或提交，针对具体 diff 行添加评论并填入输入框，查看已绑定的变更请求，并在新的工作树中启动会话。

### Mesh 连接

App 在 Android 内置运行 ZeroTier/libzt 或 Tailscale/tsnet 用户态网络，将 DeepSeek Harness 原生 HTTP/WebSocket 接口转发到手机。DeepSeek Harness 无需修改启动方式或安装插件，也不需要 Android 系统级 VPN。直连、ZeroTier 和 Tailscale 都可以叠加 SSH 转发，让 DeepSeek Harness 保持监听 127.0.0.1。

![DSH Mobile Mesh 连接流程](assets/mesh-connection-zh-CN.svg)

## 使用方法

1. 在服务器上按官方方式启动 DeepSeek Harness：`dsh web`。
2. 使用 ZeroTier 或 Tailscale 前，先在运行 DeepSeek Harness 的服务器上部署并登录对应节点：安装 [ZeroTier](https://www.zerotier.com/download/) 并加入与 App 相同的网络，或安装 [Tailscale](https://tailscale.com/docs/install) 并登录同一 Tailnet。
3. 从 [GitHub Releases](https://github.com/sorsama/deepseek-harness-mobile/releases) 下载并安装最新 APK。
4. 在 App 中选择直连、ZeroTier 或 Tailscale；SSH 是三者都可以叠加的可选传输层。
5. 按提示输入 DeepSeek Harness 启动令牌。

## 安全提示

DeepSeek Harness 可以在主机上执行命令和读写文件。请优先使用 ZeroTier、Tailscale 或 SSH，不要将未保护的 DeepSeek Harness 端口暴露到公网，并保护启动令牌、SSH 密钥和 Mesh 身份数据。

## 兼容版本与协议基线

当前兼容至 DeepSeek Harness `v0.4.0-alpha.1`（`e018ed8b99`）。

Harness 0.4.0-alpha.1 新增已保存的工作区环境（`workspace/updateEnvironment`、`workspace/checkResources` 及环境 follow 帧）、`session/resumeQueue`、在 follow 头中携带工作目录、独立的 `worktreeUi` 命名空间、`agentPresets/label`、可选任务描述、计划任务的 Workspace 目标，以及模型目录中的辅助模型偏好。仅当 `workspace/follow` 与 `models/catalog` 返回对应结构时，App 才编辑工作区文件夹并显示辅助模型选项；否则旧 Host 保留仅改名的编辑、隐藏辅助模型区，并在 `worktreeUi/follow` 明确缺失时继续使用旧 `forgePanel` 工作树方法。恢复队列是用户触发的操作，未提供该路由时明确报告不支持，不会用变更调用探测。计划任务会显示 Host 返回的 Workspace，但在没有安全能力探测前不会发送新的 `workspaceId`；事务记录中不显示 `environment/change` 事件。

设置 → Webhook 页面管理 Host 公开的 `@deepseek-ai/dsh-webhook-github` 适配器：编辑其已发布的配置、切换受管 profile 中的条目启停，并通过 Host 凭据 API 保存或清除签名密钥。Webhook 规则仍是 Host profile 中的模块，因为 Harness 没有规则增删查或投递历史 API。

App 不按版本号假定能力，而是在连接时探测 Host 的接口，据此判断某项能力是否可用、该用哪一代接口，并继续兼容旧 Host。

Harness 0.2.3 把模型目录和原生桌面相关路由移出了 `session` 命名空间；客户端先请求新路由，只有 Host 返回 404 时才回退到旧路由写法。

Harness 0.3.0 把 `rewind` 来源的会话当作普通会话列出，发布 `agentPresetSelectable` 让预设选择跟随 Host 规则，并支持把终端交还给智能体。

Harness 0.3.0-rc.2 为阻塞式提问加入了由 Host 持有的超时（请求上的 `timeout` 句柄，通过 `userQuestions/watchTimeout` 观察、`userQuestions/holdTimeout` 取消），并把侧边会话的创建从 `session/fork` 移到了单独的 `sidechat` 插件。

App 兼容可选 `client-ui-exec-host` bundle 的两代接口。0.3.0-rc.3 及更早的 Host 允许为新会话的工具调用选择一台已注册的执行主机；从 0.3.0-rc.4 起改为按工作区组织：选择主机上的目录时会创建对应的远端工作区，并在其中启动会话，之后主机只读显示且不可切换。SSH 连接与远端执行服务由 Host 负责，未启用该 bundle 的 Host 只是隐藏这个选项。

插件管理页还会列出官方连接器，并在 Host 启用实验性的 Connectors 插件时管理自定义 MCP 服务器、从其他工具导入配置并显示连接器账号；授权页通过同样的 Host Web 代理在 app 内打开，Host 未提供这些服务时相关入口会隐藏。

Host 启用官方 `@deepseek-ai/dsh-timeline` 插件后，app 读取其 `timeline` 会话投影：在「对话 / 轨迹」旁显示「时间线」入口，并在输入框上方悬浮显示当前任务树的分段进度条；Host 未发布该投影时两者都会隐藏。

App 设置中的「远程连接」与 Host 的 `remoteConnection` 插件同步：提供带 token 的访问地址与复制链接、二维码登录、配对申请审批和设备管理；未组合该插件的旧 Host 会显示为不可用。App 在连接成功时和打开内置 Web 页面前调用 `remoteConnection/loginUrl` 刷新保存的进程启动 token，使 Web 页始终使用当前 token 打开；旧 Host 没有该路由时继续使用已保存的 token。App 自身的连接登录支持启动 token、经已登录设备批准的配对码，以及扫描登录二维码。

插件页的内置插件设置现在会在 Host 提供 `ui-cua` 条目时显示「自动电脑操作」设置项及启用与偏好开关，并加入子智能体默认模型路由，以及带按能力计费的「网页搜索与获取」提供方选择；没有提供方列表的旧 Host 仍使用 API 模式搜索开关。Bundle 设置也会显示已支持的插件配置页：时间线设置、Forge 的 worktree 与 GitHub/GitLab 主机列表、思维链翻译服务选择、语音输入的服务/语言/准备控制，以及朗读音色选择。只有 Host 提供对应设置命名空间或 Remote 时，该配置区才会显示。App 尚未支持自动电脑操作的原生权限面板、语音输入的麦克风设置、朗读试听、IM 机器人页和开发者 Inspector 行。

## 参考

- [DeepSeek Harness](https://github.com/deepseek-ai/deepseek-harness)
- [OpenCode Mobile Mesh](https://github.com/chliny/opencode-mobile-mesh)
- [DeepSeek Harness Mobile](https://github.com/sorsama/deepseek-harness-mobile)

## 许可证

[MIT License](LICENSE)。DeepSeek Harness 及其品牌归各自权利人所有；本项目是独立的社区项目。
