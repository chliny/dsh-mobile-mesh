<p align="center"><img src="assets/app-icon.svg" alt="DSH Mobile Mesh logo" width="180"></p>
<h1 align="center">DSH Mobile Mesh</h1>
<p align="center"><a href="README.md">English</a> · <a href="README.zh-CN.md">中文</a> · <a href="README.hi.md">हिन्दी</a> · <b>Español</b> · <a href="README.fr.md">Français</a> · <a href="README.ar.md">العربية</a> · <a href="README.bn.md">বাংলা</a> · <a href="README.pt.md">Português</a> · <a href="README.ru.md">Русский</a> · <a href="README.ur.md">اردو</a> · <a href="README.th.md">ไทย</a></p>

## Características

DSH Mobile Mesh es un control remoto Android no oficial para [DeepSeek Harness](https://github.com/deepseek-ai/deepseek-harness). El Agent, Shell, los archivos y el workspace siguen ejecutándose en el servidor donde está instalado DeepSeek Harness.

- Explorar workspaces, sesiones, historial y respuestas en tiempo real.
- Ver resultados de herramientas y enviar texto, imágenes y archivos.
- Gestionar objetivos, planes, aprobaciones, preguntas, tareas, workflows y subagentes.
- Cambiar modelos, presets y skills, y ejecutar comandos slash de DeepSeek Harness.
- Con el complemento **Solicitudes de cambio y árboles de trabajo** habilitado en el Host, abre la vista de cambios desde la cabecera del chat, compara una rama o commits, añade al campo de mensaje comentarios sobre líneas exactas del diff, revisa las solicitudes de cambio vinculadas e inicia una sesión en un nuevo árbol de trabajo.

### Conexión Mesh

La app incorpora en Android una red userspace de ZeroTier/libzt o Tailscale/tsnet y reenvía al teléfono la interfaz HTTP/WebSocket nativa de DeepSeek Harness. DeepSeek Harness no necesita cambios en su forma de inicio ni plugins, y tampoco se requiere una VPN del sistema Android. SSH puede añadirse sobre Direct, ZeroTier o Tailscale, permitiendo que DeepSeek Harness siga escuchando en `127.0.0.1`.

![Flujo de conexión DSH Mobile Mesh](assets/mesh-connection-es.svg)

## Uso

1. Ejecuta `dsh web` en el servidor.
2. Antes de usar ZeroTier o Tailscale, instala e inicia sesión en el nodo correspondiente del servidor donde se ejecuta DeepSeek Harness: instala [ZeroTier](https://www.zerotier.com/download/) y únete a la misma red que la app, o instala [Tailscale](https://tailscale.com/docs/install) e inicia sesión en el mismo Tailnet.
3. Descarga el APK desde [GitHub Releases](https://github.com/sorsama/deepseek-harness-mobile/releases).
4. Elige Direct, ZeroTier o Tailscale; SSH es una capa opcional para los tres.
5. Introduce el launch token de DeepSeek Harness cuando se solicite.

## Seguridad

DeepSeek Harness puede ejecutar comandos y leer o escribir archivos en su host. No expongas un puerto sin protección a Internet y protege tokens, claves SSH y credenciales Mesh.

## Compatibilidad y referencia del protocolo

Actualmente compatible hasta DeepSeek Harness `v0.4.0-alpha.1` (`e018ed8b99`).

Harness 0.4.0-alpha.1 añade entornos de espacio de trabajo guardados (`workspace/updateEnvironment`, `workspace/checkResources` y frames de entorno), `session/resumeQueue`, la cabecera de follow con el directorio, un espacio de nombres `worktreeUi` independiente para los worktrees de sesión nueva, `agentPresets/label`, descripciones opcionales de trabajos, destinos de Workspace en tareas programadas y preferencias de modelos auxiliares en el catálogo. La app edita las carpetas del espacio de trabajo y muestra los modelos auxiliares solo cuando `workspace/follow` y `models/catalog` publican esas formas; si no, los Host antiguos conservan el cambio de nombre, ocultan la sección auxiliar y usan los métodos heredados de `forgePanel` cuando falta `worktreeUi/follow`. Reanudar la cola es una acción del usuario: si falta la ruta se informa como no compatible, sin sondear con una mutación. Las tareas programadas muestran el Workspace devuelto, pero no envían un nuevo `workspaceId` sin una sonda segura; los eventos de entorno no aparecen en la transcripción.

La página Configuración → Webhooks gestiona los adaptadores `@deepseek-ai/dsh-webhook-github` que expone el Host: edita su configuración publicada, activa o desactiva entradas del perfil gestionado y guarda o borra la credencial de firma de cada adaptador mediante la API de credenciales del Host. Las reglas Webhook siguen siendo módulos del perfil del Host porque Harness no expone CRUD de reglas ni historial de entregas.

La app no supone capacidades por el número de versión: al conectar sondea las interfaces del Host para decidir si una capacidad está disponible y qué generación de interfaz usar, y sigue funcionando con Hosts antiguos.

Harness 0.2.3 trasladó las rutas del catálogo de modelos y del escritorio nativo fuera del espacio de nombres `session`; el cliente solicita primero la ruta nueva y solo recurre a la forma anterior cuando el Host responde 404.

Harness 0.3.0 lista las sesiones de origen `rewind` como sesiones normales, publica `agentPresetSelectable` para que el selector de preajustes siga la regla del Host y permite devolver una terminal a su agente.

Harness 0.3.0-rc.2 añadió plazos propiedad del Host a las preguntas bloqueantes (un identificador `timeout` en la solicitud, observado con `userQuestions/watchTimeout` y desactivado con `userQuestions/holdTimeout`), y trasladó la creación de conversaciones laterales de `session/fork` a un complemento `sidechat` aparte.

La app funciona con las dos generaciones del paquete opcional `client-ui-exec-host`. Un Host hasta 0.3.0-rc.3 permite que una sesión nueva elija un host de ejecución registrado para sus llamadas de herramientas. Desde 0.3.0-rc.4 la opción se basa en espacios de trabajo: al elegir un directorio en un host se crea allí el espacio de trabajo remoto, se inicia la sesión en él y el host fijado se muestra como solo lectura. El Host gestiona la conexión SSH y el demonio remoto, y un Host sin el paquete simplemente oculta la opción.

El gestor de plugins también lista los conectores oficiales y, cuando el Host activa el paquete experimental Connectors, gestiona servidores MCP personalizados, los importa de otras herramientas y muestra las cuentas de los conectores; las páginas de autorización se abren dentro de la app mediante el mismo proxy Web del Host, y las entradas se ocultan cuando el Host no ofrece esos servicios.

Cuando el Host activa el plugin oficial `@deepseek-ai/dsh-timeline`, la app lee su proyección de sesión `timeline`: aparece una entrada «Línea de tiempo» junto a «Chat» y «Trayectoria», y la barra de progreso segmentada del árbol de tareas activo flota sobre el cuadro de entrada. Ambas permanecen ocultas mientras el Host no publique esa proyección.

Los ajustes incluyen Conexión remota cuando el Host compone el plugin `remoteConnection`: la app replica la dirección de acceso con su enlace de inicio de sesión con token, el inicio de sesión con QR, las aprobaciones de vinculación y la gestión de dispositivos; un Host sin el plugin muestra la función como no disponible. Al conectar y antes de abrir la página Web integrada, la app lee `remoteConnection/loginUrl` para actualizar el token de inicio guardado, de modo que la Web siempre se abre con el token actual; los Hosts antiguos siguen usando el token guardado. La propia conexión de la app puede iniciar sesión con el token de inicio, un código de vinculación aprobado por el propietario o un código QR de inicio de sesión escaneado.

Los ajustes de plugins integrados de la página Plugins ahora incluyen el elemento Uso de la computadora cuando el Host sirve su entrada `ui-cua`, con interruptores de activación y preferencias; la ruta de modelo predeterminado de los subagentes; y el selector de proveedores de búsqueda y obtención web con facturación por capacidad. Los Hosts sin la lista de proveedores conservan el interruptor de búsqueda en modo API. Los ajustes de los bundles también muestran las páginas de plugins compatibles: ajustes de la cronología, las listas de hosts de worktree y GitHub/GitLab de Forge, la selección del proveedor de traducción del razonamiento, los controles de servicio/idioma/preparación de la entrada de voz y la selección de voz de lectura en voz alta. Cada sección permanece oculta hasta que el Host sirve su espacio de nombres de ajustes o su Remote. La app aún no admite el panel de permisos nativos de Uso de la computadora, la configuración del micrófono de la entrada de voz, la prueba de voz de lectura en voz alta, la página de bots de IM ni la fila del Inspector para desarrolladores.

## Referencias

- [DeepSeek Harness](https://github.com/deepseek-ai/deepseek-harness)
- [OpenCode Mobile Mesh](https://github.com/chliny/opencode-mobile-mesh)
- [DeepSeek Harness Mobile](https://github.com/sorsama/deepseek-harness-mobile)

## Licencia

[MIT License](LICENSE). DeepSeek Harness y su marca pertenecen a sus respectivos propietarios.
