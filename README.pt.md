<p align="center"><img src="assets/app-icon.svg" alt="Logo DSH Mobile Mesh" width="180"></p>
<h1 align="center">DSH Mobile Mesh</h1>
<p align="center"><a href="README.md">English</a> · <a href="README.zh-CN.md">中文</a> · <a href="README.hi.md">हिन्दी</a> · <a href="README.es.md">Español</a> · <a href="README.fr.md">Français</a> · <a href="README.ar.md">العربية</a> · <a href="README.bn.md">বাংলা</a> · <b>Português</b> · <a href="README.ru.md">Русский</a> · <a href="README.ur.md">اردو</a> · <a href="README.th.md">ไทย</a></p>

## Funcionalidades

DSH Mobile Mesh é um controle remoto Android não oficial para o [DeepSeek Harness](https://github.com/deepseek-ai/deepseek-harness). O Agent, Shell, os arquivos e o workspace continuam no servidor onde o DeepSeek Harness está instalado.

- Navegar por workspaces, sessões, histórico e respostas em tempo real.
- Ver resultados de ferramentas e enviar texto, imagens e arquivos.
- Gerenciar objetivos, planos, aprovações, perguntas, tarefas, workflows e subagentes.
- Trocar modelos, presets e skills e executar comandos slash do DeepSeek Harness.
- Com o plugin **Solicitações de alteração e árvores de trabalho** habilitado no Host, abra a visualização de alterações a partir do cabeçalho da conversa, compare um ramo ou commits, adicione ao campo de mensagem comentários sobre linhas exatas do diff, revise as solicitações de alteração vinculadas e inicie uma sessão em uma nova árvore de trabalho.

### Conexão Mesh

O app integra no Android uma rede userspace ZeroTier/libzt ou Tailscale/tsnet e encaminha para o telefone a interface HTTP/WebSocket nativa do DeepSeek Harness. O DeepSeek Harness não precisa de alterações no modo de inicialização nem de plugins, e não é necessária uma VPN do sistema Android. SSH pode ser combinado com Direct, ZeroTier ou Tailscale, permitindo que o DeepSeek Harness continue ouvindo em `127.0.0.1`.

![Fluxo de conexão DSH Mobile Mesh](assets/mesh-connection-pt.svg)

## Uso

1. Execute `dsh web` no servidor.
2. Antes de usar ZeroTier ou Tailscale, instale e faça login no nó correspondente do servidor onde o DeepSeek Harness está em execução: instale o [ZeroTier](https://www.zerotier.com/download/) e entre na mesma rede do app, ou instale o [Tailscale](https://tailscale.com/docs/install) e faça login no mesmo Tailnet.
3. Baixe o APK em [GitHub Releases](https://github.com/sorsama/deepseek-harness-mobile/releases).
4. Escolha Direct, ZeroTier ou Tailscale; SSH é uma camada opcional para os três.
5. Informe o launch token do DeepSeek Harness quando solicitado.

## Segurança

O DeepSeek Harness pode executar comandos e ler ou escrever arquivos no host. Não exponha uma porta sem proteção à Internet e proteja tokens, chaves SSH e dados de identidade Mesh.

## Compatibilidade e referência do protocolo

Atualmente compatível até DeepSeek Harness `v0.4.0-alpha.1` (`e018ed8b99`).

O Harness 0.4.0-alpha.1 adiciona ambientes salvos de espaço de trabalho (`workspace/updateEnvironment`, `workspace/checkResources` e quadros de ambiente no follow), `session/resumeQueue`, o cabeçalho de follow com o diretório, um namespace `worktreeUi` separado para o worktree de uma nova sessão, `agentPresets/label`, descrições opcionais de jobs, destinos Workspace em tarefas agendadas e preferências de modelos auxiliares no catálogo. O app edita as pastas do espaço de trabalho e mostra modelos auxiliares só quando `workspace/follow` e `models/catalog` publicam esses formatos; caso contrário, Hosts antigos mantêm apenas a renomeação, ocultam a seção auxiliar e usam os métodos legados de `forgePanel` quando `worktreeUi/follow` é informado como ausente. Retomar a fila é uma ação do usuário: rota ausente é informada como não suportada, sem sondagem por mutação. Tarefas agendadas exibem o Workspace retornado, mas não enviam novo `workspaceId` sem uma sonda segura; eventos de ambiente não aparecem na transcrição.

A página Configurações → Webhooks gerencia os adaptadores `@deepseek-ai/dsh-webhook-github` expostos pelo Host: edita a configuração publicada, ativa ou desativa entradas do perfil gerenciado e salva ou limpa a credencial de assinatura de cada adaptador pela API de credenciais do Host. As regras Webhook continuam sendo módulos do perfil do Host porque o Harness não expõe CRUD de regras nem histórico de entregas.

O app não presume capacidades pelo número de versão: ao conectar, sonda as interfaces do Host para decidir se uma capacidade está disponível e qual geração de interface usar, e continua funcionando com Hosts antigos.

O Harness 0.2.3 moveu as rotas do catálogo de modelos e da área de trabalho nativa para fora do namespace `session`; o cliente consulta primeiro a rota nova e só recorre à forma antiga quando o Host responde 404.

O Harness 0.3.0 lista as sessões de origem `rewind` como sessões comuns, publica `agentPresetSelectable` para que o seletor de predefinições siga a regra do Host e permite devolver um terminal ao seu agente.

O Harness 0.3.0-rc.2 adicionou prazos pertencentes ao Host às perguntas bloqueantes (um identificador `timeout` na solicitação, observado por `userQuestions/watchTimeout` e desativado com `userQuestions/holdTimeout`), e moveu a criação de conversas laterais de `session/fork` para um plugin `sidechat` separado.

O app funciona com as duas gerações do pacote opcional `client-ui-exec-host`. Um Host até 0.3.0-rc.3 permite que uma nova sessão escolha um host de execução registrado para suas chamadas de ferramentas. A partir de 0.3.0-rc.4 a opção é baseada em espaços de trabalho: escolher um diretório em um host cria ali o espaço de trabalho remoto, inicia a sessão nele e o host fixado passa a aparecer somente para leitura. O Host cuida da conexão SSH e do daemon remoto, e um Host sem o pacote apenas oculta a opção.

O gerenciador de plugins também lista os conectores oficiais e, quando o Host ativa o pacote experimental Connectors, gerencia servidores MCP personalizados, importa-os de outras ferramentas e mostra as contas dos conectores; as páginas de autorização abrem no app pelo mesmo proxy Web do Host, e as entradas ficam ocultas quando o Host não oferece esses serviços.

Quando o Host ativa o plugin oficial `@deepseek-ai/dsh-timeline`, o app lê a projeção de sessão `timeline`: uma entrada «Linha do tempo» aparece ao lado de «Conversa» e «Trajetória», e a barra de progresso segmentada da árvore de tarefas ativa flutua sobre o campo de entrada. Ambas ficam ocultas enquanto o Host não publicar essa projeção.

Os ajustes incluem Conexão remota quando o Host compõe o plugin `remoteConnection`: o app reflete o endereço de acesso com seu link de login com token, o login por código QR, as aprovações de emparelhamento e o gerenciamento de dispositivos; um Host sem o plugin mostra o recurso como indisponível. Ao conectar e antes de abrir a página Web integrada, o app lê `remoteConnection/loginUrl` para atualizar o token de inicialização salvo, para que a Web abra sempre com o token atual; Hosts mais antigos continuam usando o token salvo. A própria conexão do app pode entrar com o token de inicialização, um código de emparelhamento aprovado pelo proprietário ou um código QR de login digitalizado.

Os ajustes de plugins integrados da página Plugins agora incluem o item Uso do computador quando o Host fornece sua entrada `ui-cua`, com interruptores de ativação e preferências; a rota de modelo padrão dos subagentes; e o seletor de provedores de pesquisa e obtenção na web com cobrança por capacidade. Hosts sem a lista de provedores mantêm o interruptor de pesquisa no modo API. Os ajustes dos bundles também mostram as páginas de plugins compatíveis: ajustes da linha do tempo, listas de hosts worktree e GitHub/GitLab do Forge, seleção do provedor de tradução do raciocínio, controles de serviço/idioma/preparação da entrada de voz e seleção de voz da leitura em voz alta. Cada seção permanece oculta até que o Host forneça seu espaço de nomes de ajustes ou seu Remote. O app ainda não oferece suporte ao painel de permissões nativas de Uso do computador, à configuração do microfone da entrada de voz, à reprodução de amostra da leitura em voz alta, à página de bots de IM nem à linha Inspector para desenvolvedores.

## Referências

- [DeepSeek Harness](https://github.com/deepseek-ai/deepseek-harness)
- [OpenCode Mobile Mesh](https://github.com/chliny/opencode-mobile-mesh)
- [DeepSeek Harness Mobile](https://github.com/sorsama/deepseek-harness-mobile)

## Licença

[MIT License](LICENSE). DeepSeek Harness e sua marca pertencem aos respectivos proprietários.
