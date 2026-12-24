<p align="center"><img src="assets/app-icon.svg" alt="Logo DSH Mobile Mesh" width="180"></p>
<h1 align="center">DSH Mobile Mesh</h1>
<p align="center"><a href="README.md">English</a> · <a href="README.zh-CN.md">中文</a> · <a href="README.hi.md">हिन्दी</a> · <a href="README.es.md">Español</a> · <b>Français</b> · <a href="README.ar.md">العربية</a> · <a href="README.bn.md">বাংলা</a> · <a href="README.pt.md">Português</a> · <a href="README.ru.md">Русский</a> · <a href="README.ur.md">اردو</a> · <a href="README.th.md">ไทย</a></p>

## Fonctionnalités

DSH Mobile Mesh est un client Android non officiel pour [DeepSeek Harness](https://github.com/deepseek-ai/deepseek-harness). L’Agent, le Shell, les fichiers et le workspace restent sur le serveur où DeepSeek Harness est installé.

- Parcourir les workspaces, sessions, historiques et réponses en continu.
- Consulter les outils et envoyer du texte, des images ou des fichiers.
- Gérer objectifs, plans, validations, questions, tâches, workflows et sous-agents.
- Changer de modèle, de preset et de skill, et lancer les commandes slash de DeepSeek Harness.
- Avec le plugin **Demandes de modification et arbres de travail** activé sur l’hôte, ouvrez la vue des modifications depuis l’en-tête de la conversation, comparez une branche ou des commits, ajoutez des commentaires sur les lignes exactes du diff dans la zone de rédaction, consultez les demandes de modification liées et démarrez une session dans un nouvel arbre de travail.

### Connexion Mesh

L’application intègre sur Android un réseau userspace ZeroTier/libzt ou Tailscale/tsnet et relaie vers le téléphone l’interface HTTP/WebSocket native de DeepSeek Harness. DeepSeek Harness n’a besoin d’aucune modification de son mode de lancement ni d’aucun plugin, et aucun VPN système Android n’est requis. SSH peut s’ajouter à Direct, ZeroTier ou Tailscale, afin que DeepSeek Harness continue d’écouter sur `127.0.0.1`.

![Flux de connexion DSH Mobile Mesh](assets/mesh-connection-fr.svg)

## Utilisation

1. Lancez `dsh web` sur le serveur.
2. Avant d’utiliser ZeroTier ou Tailscale, installez et connectez le nœud correspondant sur le serveur où DeepSeek Harness s’exécute : installez [ZeroTier](https://www.zerotier.com/download/) et rejoignez le même réseau que l’application, ou installez [Tailscale](https://tailscale.com/docs/install) et connectez-vous au même Tailnet.
3. Téléchargez l’APK depuis [GitHub Releases](https://github.com/sorsama/deepseek-harness-mobile/releases).
4. Choisissez Direct, ZeroTier ou Tailscale ; SSH est une couche optionnelle pour les trois.
5. Saisissez le launch token de DeepSeek Harness si demandé.

## Sécurité

DeepSeek Harness peut exécuter des commandes et lire ou écrire des fichiers sur son hôte. N’exposez pas un port non protégé sur Internet et protégez tokens, clés SSH et identifiants Mesh.

## Compatibilité et référence du protocole

Actuellement compatible jusqu’à DeepSeek Harness `v0.4.0-alpha.1` (`e018ed8b99`).

Harness 0.4.0-alpha.1 ajoute les environnements d’espace de travail enregistrés (`workspace/updateEnvironment`, `workspace/checkResources` et les trames d’environnement de follow), `session/resumeQueue`, l’en-tête de follow portant le dossier, un espace de noms `worktreeUi` distinct pour le worktree d’une nouvelle session, `agentPresets/label`, des descriptions de tâches facultatives, les destinations Workspace des tâches planifiées et les préférences de modèles auxiliaires dans le catalogue. L’app modifie les dossiers de l’espace de travail et affiche les modèles auxiliaires seulement quand `workspace/follow` et `models/catalog` publient ces formes ; sinon les anciens Host gardent le renommage seul, masquent la section auxiliaire et utilisent les méthodes `forgePanel` héritées quand `worktreeUi/follow` est signalé absent. Reprendre la file est une action de l’utilisateur : une route absente est signalée comme non prise en charge, sans sondage par mutation. Les tâches planifiées affichent le Workspace renvoyé, mais n’envoient pas de nouvel `workspaceId` sans sonde sûre ; les événements d’environnement n’apparaissent pas dans la transcription.

La page Paramètres → Webhooks gère les adaptateurs `@deepseek-ai/dsh-webhook-github` exposés par l’hôte : elle modifie leur configuration publiée, active ou désactive les entrées du profil géré et enregistre ou efface l’identifiant de signature de chaque adaptateur via l’API des identifiants de l’hôte. Les règles Webhook restent des modules du profil de l’hôte, car Harness n’expose ni CRUD des règles ni historique des livraisons.

L'app ne présume pas des capacités d'après un numéro de version : à la connexion, elle sonde les interfaces du Host pour décider si une capacité est disponible et quelle génération d'interface utiliser, et continue de fonctionner avec les Hosts anciens.

Harness 0.2.3 a déplacé les routes du catalogue de modèles et du bureau natif hors de l’espace de noms `session` ; le client interroge d’abord la nouvelle route et ne revient à l’ancienne forme que lorsque le Host répond 404.

Harness 0.3.0 liste les sessions d’origine `rewind` comme des sessions ordinaires, publie `agentPresetSelectable` pour que le choix du préréglage suive la règle du Host, et permet de rendre un terminal à son agent.

Harness 0.3.0-rc.2 a ajouté aux questions bloquantes une échéance détenue par le Host (un identifiant `timeout` sur la requête, observable via `userQuestions/watchTimeout` et désactivable avec `userQuestions/holdTimeout`), et a déplacé la création des conversations latérales de `session/fork` vers un greffon `sidechat` distinct.

L’app fonctionne avec les deux générations du bundle facultatif `client-ui-exec-host`. Jusqu’à 0.3.0-rc.3, un Host permet à une nouvelle session de choisir un hôte d’exécution enregistré pour ses appels d’outils. Depuis 0.3.0-rc.4, l’option repose sur les espaces de travail : choisir un dossier sur un hôte y crée l’espace de travail distant, démarre la session dedans, puis l’hôte fixé s’affiche en lecture seule. Le Host gère la connexion SSH et le démon distant, et un Host sans le bundle masque simplement l’option.

Le gestionnaire de plugins liste aussi les connecteurs officiels et, lorsque le Host active le paquet expérimental Connectors, gère les serveurs MCP personnalisés, les importe depuis d’autres outils et affiche les comptes des connecteurs ; les pages d’autorisation s’ouvrent dans l’app via le même proxy Web du Host, et les entrées sont masquées lorsque le Host ne fournit pas ces services.

Lorsque le Host active le plugin officiel `@deepseek-ai/dsh-timeline`, l’app lit sa projection de session `timeline` : une entrée « Chronologie » apparaît à côté de « Discussion » et « Trajectoire », et la barre de progression segmentée de l’arbre des tâches actif flotte au-dessus du champ de saisie. Les deux restent masqués tant que le Host ne publie pas cette projection.

Les paramètres incluent Connexion à distance lorsque l’hôte compose le greffon `remoteConnection` : l’application reprend l’adresse d’accès avec son lien de connexion contenant le jeton, la connexion par code QR, les approbations d’association et la gestion des appareils ; un hôte sans le greffon affiche la fonction comme indisponible. À la connexion et avant d’ouvrir la page Web intégrée, l’application lit `remoteConnection/loginUrl` pour actualiser le jeton de lancement enregistré, afin que la page Web s’ouvre toujours avec le jeton actuel ; les hôtes plus anciens continuent d’utiliser le jeton enregistré. La connexion de l’application elle-même peut s’effectuer avec le jeton de lancement, un code d’association approuvé par le propriétaire ou un code QR de connexion scanné.

Les paramètres des plugins intégrés de la page Plugins incluent désormais l’élément « Utilisation de l’ordinateur » lorsque le Host sert son entrée `ui-cua`, avec des interrupteurs d’activation et de préférences ; la route de modèle par défaut des sous-agents ; et le sélecteur de fournisseurs de recherche et de récupération web avec facturation par capacité. Les Hosts sans liste de fournisseurs conservent l’interrupteur de recherche en mode API. Les paramètres des bundles affichent aussi les pages de plugins prises en charge : paramètres de la chronologie, listes d’hôtes worktree et GitHub/GitLab de Forge, sélection du fournisseur de traduction du raisonnement, contrôles de service/langue/préparation de la saisie vocale et sélection de voix de lecture à voix haute. Chaque section reste masquée jusqu’à ce que le Host serve son espace de noms de paramètres ou son Remote. L’app ne prend pas encore en charge le panneau des autorisations natives d’Utilisation de l’ordinateur, le réglage du microphone pour la saisie vocale, l’écoute de la lecture à voix haute, la page des bots IM ni la ligne Inspector pour développeurs.

## Références

- [DeepSeek Harness](https://github.com/deepseek-ai/deepseek-harness)
- [OpenCode Mobile Mesh](https://github.com/chliny/opencode-mobile-mesh)
- [DeepSeek Harness Mobile](https://github.com/sorsama/deepseek-harness-mobile)

## Licence

[MIT License](LICENSE). DeepSeek Harness et sa marque appartiennent à leurs propriétaires respectifs.
