<p align="center">
  <img src="assets/app-icon.svg" alt="DSH Mobile Mesh logo" width="180">
</p>

<h1 align="center">DSH Mobile Mesh</h1>

<p align="center">
  Remote-control <b>DeepSeek Harness</b> from Android.
  <br>
  Connect through an app-private Mesh network without changing the <b>DeepSeek Harness</b> server or installing a plugin.
</p>

<p align="center">
  <b>English</b> ·
  <a href="README.zh-CN.md">中文</a> ·
  <a href="README.hi.md">हिन्दी</a> ·
  <a href="README.es.md">Español</a> ·
  <a href="README.fr.md">Français</a> ·
  <a href="README.ar.md">العربية</a> ·
  <a href="README.bn.md">বাংলা</a> ·
  <a href="README.pt.md">Português</a> ·
  <a href="README.ru.md">Русский</a> ·
  <a href="README.ur.md">اردو</a> ·
  <a href="README.th.md">ไทย</a>
</p>

<p align="center">
  <img alt="Android 8.0+" src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=flat-square">
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-2.x-7F52FF?style=flat-square&logo=kotlin&logoColor=white">
  <a href="LICENSE"><img alt="License" src="https://img.shields.io/badge/license-MIT-blue?style=flat-square"></a>
</p>

## Features

DSH Mobile Mesh is an unofficial Android remote for [DeepSeek Harness](https://github.com/deepseek-ai/deepseek-harness). The Agent, shell, files, and workspace continue running on the computer where DeepSeek Harness is installed; the phone provides the control surface.

- Browse workspaces, sessions, and history with streaming replies.
- Inspect Markdown, reasoning, terminal, file, search, web, and diff results. Code files load in pages with viewport-lazy syntax highlighting; common configuration, markup, and stylesheet formats are also colored.
- Send text, images, and file attachments.
- Manage goals, plans, todos, approvals, user questions, jobs, workflows, and subagents.
- With the **Change requests & worktrees** plugin enabled on the Host, open the changes view from the session chat header, compare a branch or commits, add line comments from a diff to the composer, review bound change requests, and start a Session in a new worktree.
- Select models, Agent presets, and skills, and run DeepSeek Harness slash commands.
- Search sessions, inspect trajectories and usage, export session logs, and receive completion notifications.
- Use light, dark, or system themes and the same language set as the app.

### Mesh connection

The app embeds ZeroTier/libzt or Tailscale/tsnet userspace networking on Android and forwards the native HTTP/WebSocket interface of DeepSeek Harness to the phone. DeepSeek Harness needs no launch-mode changes or plugin, and no Android system VPN is required. SSH forwarding can be layered on Direct, ZeroTier, or Tailscale, allowing DeepSeek Harness to keep listening on `127.0.0.1`.

![DSH Mobile Mesh connection flow](assets/mesh-connection-en.svg)

## Usage

### 1. Start DeepSeek Harness

Start DeepSeek Harness on the server or computer using its normal command:

```bash
dsh web
```

DeepSeek Harness may keep its default `127.0.0.1:3080` listener. When using ZeroTier or Tailscale, first install and sign in to the corresponding network client on the server or computer where DeepSeek Harness runs, then make sure that node can reach DeepSeek Harness:

- [Install ZeroTier](https://www.zerotier.com/download/) and join the same ZeroTier network as the app.
- [Install Tailscale](https://tailscale.com/docs/install) and sign in to the same Tailnet as the app.

For direct Mesh access, make sure the server is reachable through the selected ZeroTier network or Tailnet.

### 2. Install the app

Download the latest APK from [GitHub Releases](https://github.com/sorsama/deepseek-harness-mobile/releases) and install it on Android. Use only the official project Release page.

### 3. Add a connection

Choose one base connection method in the app:

- **Direct**: enter an address that Android can route to the DeepSeek Harness endpoint.
- **ZeroTier**: enter the server's ZeroTier address and network ID, then authorize the network if requested.
- **Tailscale**: enter the server's Tailscale address and complete sign-in if requested.

SSH is an optional transport layer for all three methods, not a fourth method. Enter the SSH host, port, username, and password or private key. Set the remote DeepSeek Harness host to `127.0.0.1` and its port to `3080` when DeepSeek Harness is loopback-only. The app reaches SSH through Direct, ZeroTier, or Tailscale, then forwards the DeepSeek Harness connection through SSH.

Enter the DeepSeek Harness launch token when the app requests it. Saved connection settings remain in app-private storage.

## Security

DeepSeek Harness can execute commands and read or write files on its host. Any client that can access the DeepSeek Harness API has near-shell-level authority on that host.

- Prefer ZeroTier, Tailscale, or SSH instead of exposing an unprotected DeepSeek Harness port to the public internet.
- Use unencrypted LAN connections only on networks you trust.
- Protect launch tokens, SSH keys, ZeroTier Planet files, and Tailscale identity data.
- Remember that attachments are copied to the DeepSeek Harness host and can be read by the Agent.

## Compatibility and protocol baseline

Currently compatible up to DeepSeek Harness `v0.4.0-alpha.1` (`e018ed8b99`).

Harness 0.4.0-alpha.1 adds saved workspace environments (`workspace/updateEnvironment`, `workspace/checkResources`, and environment follow frames), `session/resumeQueue`, a follow header carrying the working directory, a separate `worktreeUi` namespace for the New Session worktree, `agentPresets/label`, optional job descriptions, Workspace destinations for scheduled tasks, and auxiliary-model choices in the model catalog. The app edits a workspace's folders and shows auxiliary-model choices only when `workspace/follow` and `models/catalog` publish those shapes; otherwise older Hosts keep the name-only rename, hide the auxiliary section, and use the legacy `forgePanel` worktree methods when `worktreeUi/follow` is reported missing. Resuming the queue is a user-triggered action: a missing route is reported as unsupported instead of being probed with a mutation. Scheduled tasks display the Workspace the Host returns, but do not send a new `workspaceId` without a safe capability probe; environment events stay out of the transcript.

Settings → Webhooks manages the `@deepseek-ai/dsh-webhook-github` adapters the Host exposes: it edits their published configuration, toggles managed-profile entries, and stores or clears each adapter's signing credential through the Host credential API. Webhook rules remain Host-profile modules because Harness exposes no rule CRUD or delivery-history API.

The app does not assume capabilities from a version number: on connection it probes the Host's interfaces to decide whether a capability is available and which generation of interface to use, and it keeps working with older Hosts.

Harness 0.2.3 moved the model catalog and native-desktop routes out of the `session` namespace; the client asks the new route first and falls back to the old spelling only when the Host answers 404.

Harness 0.3.0 lists a `rewind` Session origin like an ordinary Session, publishes `agentPresetSelectable` so the preset picker follows the Host's own rule, and lets a person hand a terminal back to its Agent.

Harness 0.3.0-rc.2 added Host-owned deadlines to blocking questions (a `timeout` handle on the request, observed through `userQuestions/watchTimeout` and disabled with `userQuestions/holdTimeout`), and moved side-conversation creation out of `session/fork` into a separate `sidechat` plugin.

The app works with both generations of the opt-in `client-ui-exec-host` bundle. A Host through 0.3.0-rc.3 lets a new Session choose a registered execution host for its tool calls. From 0.3.0-rc.4 the option is workspace-based: picking a directory on a host creates the remote workspace there, starts the Session in it, and the fixed host is shown read-only afterwards. The Host owns the SSH connection and remote daemon, and a Host without the bundle simply hides the option.

The plugin manager also lists the official connectors and, when the Host enables the experimental Connectors bundle, manages custom MCP servers, imports them from other tools, and shows connector accounts; authorization pages open in the app through the same Host Web proxy, and entries are hidden when the Host does not provide those services.

When the Host enables the official `@deepseek-ai/dsh-timeline` plugin, the app reads its `timeline` session projection: a Timeline entry appears beside Chat and Trajectory, and the active task tree's segmented progress bar floats above the composer. Both stay hidden while the Host does not publish that projection.

Settings includes Remote connection when the Host composes the `remoteConnection` plugin: the app mirrors the access address with its token-bearing login link, QR login, pairing approvals, and device management; a Host without the plugin reports the feature as unavailable. On connection and before opening the in-app Web page, the app reads `remoteConnection/loginUrl` to refresh the saved process launch token, so Web opens always use the current token; older Hosts keep using the saved token. The app's own connection can sign in with the launch token, an owner-approved pairing code, or a scanned login QR code.

The built-in plugin settings on the Plugins page now include the Computer use item when the Host serves its `ui-cua` entry, with enable and preference switches; the Subagents default model route; and the Web search and fetch provider picker with per-capability billing. Hosts without the provider list keep the API-mode search switch. Bundle settings also show the supported plugin pages: Timeline settings, the Forge worktree and GitHub/GitLab host lists, reasoning translation provider selection, voice-input service/language/preparation controls, and read-aloud voice selection. Each section stays hidden until the Host serves its settings namespace or Remote. The app does not yet support the Computer use native permission panel, voice-input microphone setup, read-aloud audition, the IM bots page, or the developer Inspector row.

## Project structure

| Path | Purpose |
|---|---|
| `androidApp/` | Android UI, connections, notifications, Mesh, and SSH forwarding |
| `core/` | DeepSeek Harness RPC, HTTP/WebSocket, streaming events, and session models |
| `shared/` | Kotlin Multiplatform shared code |
| `mock-harness/` | Test DeepSeek Harness API service |
| `tailscale/` | Tailscale tsnet userspace component |
| `third_party/libzt/` | ZeroTier libzt git submodule (`mesh-hooks` branch, pinned) |
| `scripts/` | Native and Mesh build scripts |

A fresh clone must initialize the submodules before building: `git submodule update --init --recursive`. The pinned libzt commit and its nested `ext/ZeroTierOne`, `ext/lwip`, and `ext/lwip-contrib` submodules are what the native build compiles.

## References

- [DeepSeek Harness](https://github.com/deepseek-ai/deepseek-harness)
- [OpenCode Mobile Mesh](https://github.com/chliny/opencode-mobile-mesh)
- [DeepSeek Harness Mobile](https://github.com/sorsama/deepseek-harness-mobile)

## License

[MIT License](LICENSE). DeepSeek Harness and its branding belong to their respective owners; this is an independent community project.
