<p align="center"><img src="assets/app-icon.svg" alt="Логотип DSH Mobile Mesh" width="180"></p>
<h1 align="center">DSH Mobile Mesh</h1>
<p align="center"><a href="README.md">English</a> · <a href="README.zh-CN.md">中文</a> · <a href="README.hi.md">हिन्दी</a> · <a href="README.es.md">Español</a> · <a href="README.fr.md">Français</a> · <a href="README.ar.md">العربية</a> · <a href="README.bn.md">বাংলা</a> · <a href="README.pt.md">Português</a> · <b>Русский</b> · <a href="README.ur.md">اردو</a> · <a href="README.th.md">ไทย</a></p>

## Возможности

DSH Mobile Mesh — неофициальный Android-клиент для удалённого управления [DeepSeek Harness](https://github.com/deepseek-ai/deepseek-harness). Agent, Shell, файлы и workspace продолжают работать на сервере с установленным DeepSeek Harness.

- Просмотр workspaces, сессий, истории и потоковых ответов.
- Просмотр результатов инструментов и отправка текста, изображений и файлов.
- Управление целями, планами, подтверждениями, вопросами, задачами, workflow и субагентами.
- Выбор моделей, presets и skills, запуск slash-команд DeepSeek Harness.
- Когда на Host включён плагин «**Запросы на изменение и рабочие деревья**», откройте представление изменений в верхней части страницы чата, сравните ветку или коммиты, добавьте в поле ввода комментарии к конкретным строкам диффа, просмотрите привязанные запросы на изменение и запустите сеанс в новом рабочем дереве.

### Mesh-подключение

Приложение встроенно запускает на Android userspace-сеть ZeroTier/libzt или Tailscale/tsnet и передаёт на телефон нативный HTTP/WebSocket-интерфейс DeepSeek Harness. DeepSeek Harness не требует изменения способа запуска или установки плагинов, а системный VPN Android не нужен. SSH можно добавить к Direct, ZeroTier или Tailscale, чтобы DeepSeek Harness продолжал слушать `127.0.0.1`.

![Схема подключения DSH Mobile Mesh](assets/mesh-connection-ru.svg)

## Использование

1. Запустите на сервере `dsh web`.
2. Перед использованием ZeroTier или Tailscale установите и авторизуйте соответствующий узел на сервере, где работает DeepSeek Harness: установите [ZeroTier](https://www.zerotier.com/download/) и подключитесь к той же сети, что и приложение, либо установите [Tailscale](https://tailscale.com/docs/install) и войдите в тот же Tailnet.
3. Скачайте APK из [GitHub Releases](https://github.com/sorsama/deepseek-harness-mobile/releases).
4. Выберите Direct, ZeroTier или Tailscale; SSH — дополнительный слой для всех трёх вариантов.
5. Введите launch token DeepSeek Harness по запросу.

## Безопасность

DeepSeek Harness может выполнять команды и читать или изменять файлы на хосте. Не открывайте незащищённый порт в Интернет и защищайте токены, SSH-ключи и данные Mesh.

## Совместимость и базовая версия протокола

Текущая совместимость — до DeepSeek Harness `v0.3.0-rc.3` (`d87fa15ef2`).

Приложение не предполагает возможности по номеру версии: при подключении оно зондирует интерфейсы Host, чтобы определить, доступна ли возможность и какое поколение интерфейса использовать, и продолжает работать со старыми Host.

Harness 0.2.3 перенёс маршруты каталога моделей и нативного рабочего стола из пространства имён `session`; клиент сначала запрашивает новый маршрут и обращается к старому написанию только при ответе Host 404.

Harness 0.3.0 перечисляет сессии с источником `rewind` как обычные, публикует `agentPresetSelectable`, чтобы выбор предустановки следовал правилу Host, и позволяет вернуть терминал его агенту.

Harness 0.3.0-rc.2 добавил блокирующим вопросам срок, которым владеет Host (дескриптор `timeout` в запросе, наблюдаемый через `userQuestions/watchTimeout` и отключаемый через `userQuestions/holdTimeout`), и перенёс создание боковых бесед из `session/fork` в отдельный плагин `sidechat`.

В настройках появляется пункт «Удалённое подключение», когда Host включает плагин `remoteConnection`: приложение повторяет адрес доступа с токен-ссылкой для входа, вход по QR-коду, одобрение сопряжения и управление устройствами; на Host без плагина функция помечается недоступной. При подключении и перед открытием встроенной веб-страницы приложение вызывает `remoteConnection/loginUrl`, чтобы обновить сохранённый токен запуска, поэтому веб-страница всегда открывается с актуальным токеном; старые Host продолжают использовать сохранённый токен. Само подключение приложения может выполнять вход по токену запуска, по коду сопряжения, одобренному владельцем, или по отсканированному QR-коду входа.

## Ссылки

- [DeepSeek Harness](https://github.com/deepseek-ai/deepseek-harness)
- [OpenCode Mobile Mesh](https://github.com/chliny/opencode-mobile-mesh)
- [DeepSeek Harness Mobile](https://github.com/sorsama/deepseek-harness-mobile)

## Лицензия

[MIT License](LICENSE). DeepSeek Harness и его брендинг принадлежат соответствующим владельцам.
