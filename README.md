# PocketCode

<img src="docs/icon.png" alt="Иконка PocketCode" width="120" align="right">

Нативный Android-агент для разработки прямо на смартфоне. Работает с OpenAI-совместимыми API (DeepSeek, OpenAI, локальный llama.cpp), читает и изменяет файлы в выбранной папке, выполняет shell-команды и ведёт план задачи.

> ⚠️ **Важно.** Это экспериментальный проект, который автор делает за собственные личные средства и в свободное время. Проект развивается «как есть», без гарантий и без SLA. Если у проекта не будет активности (звёзд, issue, pull request, тестирования, поддержки), он может быть заморожен или прекращён — новые версии и исправления на GitHub могут перестать выходить. Пользуйтесь на свой риск и не храните в приложении единственную копию важных данных.

## Как это работает

PocketCode — локальный агент с интерфейсом на Compose Material 3, состоящий из двух модулей:

- **`:core`** — переносимый Kotlin/JVM без Android API: цикл агента (`AgentLoop`), протокол OpenAI `/chat/completions` (OkHttp + SSE), инструменты (`read_file`, `write_file`, `edit_file`, `list_files`, `search_files`, `shell`, `todo_write`), `ApprovalPolicy`, скиллы, MCP-клиенты (HTTP/SSE), протокол Termux (`RUN_COMMAND`), `build_self`, форматирование видео. Покрыт JUnit-тестами, запускается в Termux без эмулятора.
- **`:app`** — Android-приложение: Room (провайдеры, чаты, сообщения, MCP-серверы) с явными миграциями и бэкапом БД, DataStore (настройки, скиллы, плагины), `KeyCipher` (AES-GCM в Android Keystore для API-ключей и токенов MCP), foreground-сервис агента, Compose-экраны.

Как проходит запрос: пользователь пишет в чат (можно прикрепить фото/видео/файл) → `AgentRunner` отправляет историю и системный промпт в выбранный OpenAI-совместимый endpoint → модель вызывает инструменты → каждое действие с риском выше `READ_ONLY` проходит через `ApprovalPolicy` (в `ASK` спрашивается всё, в `AUTO` — риск выше выбранного, а `TERMUX_ADMIN`/`SELF_MODIFY` всегда вручную) → результаты возвращаются модели, ответ стримится в чат. Вложения доступны инструментам только по `attachment://<id>` текущей сессии и только на чтение; изображения и кадры видео передаются vision-модели как `image_url` data URL (при выключенном vision — понятное предупреждение/ошибка).

MCP-серверы подключаются по HTTP/SSE или STDIO через Termux (Python-мост связывает stdio-сервер с localhost-сокетом); их инструменты появляются как `mcp__<сервер>__<инструмент>`. `termux_run` выполняет команды в Termux через `RUN_COMMAND` с фоновым запуском, `setsid` и отменой TERM → 3 с → KILL всей группы. Скиллы и плагины (`plugin.json` + `skills/` + `mcp.json`) подключаются только после явного доверия и предпросмотра. Самопересборка (`build_self`) доступна только в отдельном приложении **PocketCode Dev** (`applicationId` с `.dev`), собирает dev-APK через Termux, не устанавливает его сама и оставляет стабильное приложение для отката.

## Скачать

Готовый APK лежит в разделе **Releases** репозитория (последний релиз). Сборка debug-подписью, но с отключённым debuggable-режимом; для установки нужно разрешить установку из неизвестных источников. Отдельный `PocketCode Dev` собирается из исходников командой `bash scripts/install-dev.sh`.

## Что уже умеет (v0.4.4)

- Чаты с историей и хранением в Room; у каждого чата своя рабочая папка.
- Провайдеры: шаблоны DeepSeek / OpenAI / локальный llama.cpp, проверка подключения кнопкой «Проверить», шифрование API-ключа в Android Keystore (AES-GCM). У провайдера есть флаг «Поддержка изображений (vision)».
- Режимы подтверждений `ASK` / `AUTO`, уровни риска инструментов (`READ_ONLY`, `WRITE`, `SHELL`, `TERMUX_ADMIN`, `SELF_MODIFY`) и единая `ApprovalPolicy`: в AUTO автоматически разрешается риск не выше выбранного (`WRITE` или `SHELL`), а администрирование, `pkg install`, запуск скриптов и самосборка всегда спрашиваются вручную.
- Бэкап БД перед миграцией (`filesDir/backups`, последние 5 копий) и явные миграции Room (v1 → v2 `providers.vision`, v2 → v3 `messages.attachmentsJson`, v3 → v4 `mcp_servers`, v4 → v5 `mcp_servers.command`).
- Инструменты агента: `read_file`, `write_file`, `edit_file`, `list_files`, `search_files`, `shell`, `todo_write`.
- Скиллы: папки `.pocketcode/skills/<имя>/SKILL.md` (можно с `scripts/` и `references/`), импорт из рабочей папки, файла `SKILL.md`, ZIP-архива (несколько скиллов сразу), вставка текста, поиск `SKILL.md` по всему устройству, встроенная библиотека (`svg-art`, `code-review`, `git-workflow`). Доверие и включение — только явно в настройках; хеш считается по всем файлам, при изменении любого файла доверие сбрасывается. Инструменты `use_skill`, `read_skill_file`, `run_skill_script` (`run_skill_script` для `.sh` через `/system/bin/sh`, всегда с подтверждением; `.py`/`.js` запускаются только через `termux_run` с подтверждением).
- MCP-серверы: HTTP/SSE (Streamable HTTP, `Mcp-Session-Id`, Bearer/кастомный заголовок) и STDIO через Termux (Python-мост в `PocketCode/.pocketcode/termux-mcp/bridge.py`, сервер запускается в Termux, закрытие убивает группу процессов). Инструменты `mcp__<сервер>__<инструмент>` проходят через `ApprovalPolicy`; токены шифруются `KeyCipher` и не попадают в ошибки. Экран «Настройки → MCP-серверы».
- Мост к Termux: `RUN_COMMAND` с полными именами extras и `RUN_COMMAND_BACKGROUND=true`, `setsid`-обёртка, отмена/таймаут TERM → 3 с → KILL группы, вывод и код возврата, лимит 60/1800 с (сборка 3600 с). Инструмент `termux_run` (`SHELL`, `pkg install` → всегда вручную), настройки Termux с проверкой `echo ok`, запросом разрешения `RUN_COMMAND` и кнопкой установки рекомендуемых пакетов (`git`, `python`, `nodejs`, `ffmpeg`, `librsvg`, `imagemagick`).
- Плагины: `plugin.json` (`name`, `version`, `description`) + `skills/<имя>/SKILL.md` + необязательный `mcp.json`; импорт ZIP или папки `.pocketcode/plugins/<имя>`, предпросмотр с sha256 и установка только по «Доверять и установить». APK/DEX/`so`/`jar`/`class` запрещены; удаление плагина удаляет его файлы, скиллы и добавленные MCP-серверы. Экран «Настройки → Плагины».
- Видео: превью первого кадра в чате (JPEG ≤512, `MediaMetadataRetriever` + `BitmapFactory`/масштабирование в `Dispatchers.IO`), `video_info` (`MediaMetadataRetriever`: длительность, размеры с учётом поворота, MIME, битрейт, аудио; путь в рабочей папке или `attachment://<id>` текущей сессии), `video_frames` (до 6 кадров JPEG ≤1568 в `.pocketcode/cache`, кадры обязательно прикрепляются к следующему запросу модели как vision-изображения; без vision — понятная ошибка). Битый файл возвращает ошибку без падения.
- Самопересборка только через `.dev`: отдельное приложение PocketCode Dev (`dev.pocketcode.app.dev`, `versionNameSuffix "-dev"`, отдельная иконка/название, собственные данные) ставится рядом со стабильным. В нём доступен инструмент `build_self` (`SELF_MODIFY`, всегда подтверждение, только в `.dev`): проверяет репозиторий и настройку `.dev`, делает снимок `git tag autobuild-<timestamp>`, предупреждает о незакоммиченных изменениях, запускает через Termux `bash scripts/check.sh :core:test :app:testDebugUnitTest :app:assembleDev` с лимитом 3600 с, сохраняет `candidate-dev.apk` и `last-good-dev.apk` в `PocketCode/.pocketcode/updates`. Установка только вручную через системный установщик (FileProvider). В «Настройках» есть поле пути к репозиторию и кнопка «Установить последний удачный dev» для отката из стабильного приложения.
- Вложения в чат: выбор фото/видео/файла через системный пикер, копия в `filesDir/attachments/<sessionId>/`, превью изображений через `BitmapFactory` + `inSampleSize` в `Dispatchers.IO` (без Coil). Для vision-провайдера изображения отправляются content-частями `image_url` (JPEG до 1568px по длинной стороне); при выключенном vision вложения не отправляются, в чате предупреждение. Инструменты `read_image` (обязательно прикрепляет изображение к следующему запросу модели) и `read_attachment` (только вложения текущей сессии, только чтение).
- Стриминговый ответ модели с размышлениями (`reasoning_content`), Markdown-рендер (заголовки, списки, блоки кода с копированием). Размер текста в чате меняется в настройках и жестом pinch-to-zoom.
- `repoPath` для самосборки по умолчанию указывает на рабочий репозиторий PocketCode в Termux (`/data/data/com.termux/files/home/projects/pocketcode`).
- Вызовы инструментов и их результаты в чате: раскрытие аргументов/вывода, состояние «идёт / готово / ошибка», diff для `edit_file`.
- Панель подтверждения над полем ввода с уровнем риска, предупреждением для опасных действий и полным аргументом.
- Сворачиваемый план задачи над полем ввода.
- Работа агента в foreground-сервисе (`specialUse`) с wake lock и уведомлениями о ходе работы и запросах подтверждения.
- Счётчики токенов сессии: вход, выход и доля кэша.

Важно: DeepSeek API (`deepseek-chat`/`deepseek-reasoner`) не принимает изображения — для фото включите «Поддержка изображений (vision)» только у vision-модели (OpenAI-совместимый vision-endpoint или локальный llama.cpp с мультимодальной моделью).

## Сборка в Termux

Проект собирается на самом телефоне (ARM64, Termux):

```bash
bash scripts/termux-setup.sh
bash scripts/check.sh :core:test
bash scripts/check.sh :app:testDebugUnitTest
bash scripts/check.sh :app:assembleDebug
bash scripts/install.sh
# dev-приложение рядом со стабильным:
bash scripts/check.sh :app:assembleDev
bash scripts/install-dev.sh
```

- `scripts/termux-setup.sh` ставит OpenJDK 21, разворачивает Android SDK, платформу `android-37.2`, build-tools 36.0.0 и статический `aapt2` для aarch64, прописывает `android.aapt2FromMavenOverride` в `~/.gradle/gradle.properties`.
- `scripts/check.sh` — единственный способ запускать Gradle: ищет заглушки (`TODO`, `FIXME`, `NotImplementedError`) и показывает последние строки вывода.
- `scripts/install.sh` копирует debug-APK в `Download/pocketcode-<версия>.apk` (уникальное имя на каждый релиз, чтобы установщик показывал «Обновить») и открывает установщик (нужен включённый `allow-external-apps = true` в `~/.termux/termux.properties`).

Первая сборка скачивает зависимости Gradle (services.gradle.org, Google Maven, Maven Central, Gradle Plugin Portal) и занимает больше времени.

## Настройка провайдера

1. Откройте «Настройки» → «Добавить провайдера».
2. Выберите шаблон или заполните поля вручную:
   - **DeepSeek**: Base URL `https://api.deepseek.com/v1`, модель вводится вручную, включён `echoReasoning`.
   - **OpenAI**: Base URL `https://api.openai.com/v1`.
   - **Локальный llama.cpp**: `http://127.0.0.1:8080/v1`, контекст 4096, параллельные вызовы выключены.
3. Введите API-ключ (для локального сервера можно оставить пустым) и нажмите «Проверить».
4. Сохраните — первый провайдер автоматически становится активным. Разрешены только `https://` и `http://` для `localhost` / `127.0.0.1`.

Ключи хранятся зашифрованными (AES-GCM, ключ в Android Keystore) и не логируются. Экран провайдера защищён флагом `FLAG_SECURE`.

## Ограничения shell

Агент запускает команды через системный `/system/bin/sh` (toybox), а не через Termux. Доступны встроенные утилиты Android (`curl`, `tar`, `unzip`, `grep`, `sed`, `awk`, `find`, `diff`, `patch` и т.п.), но **нет** `git`, `python`, `node`, `gradle` и пакетных менеджеров. Бинарники из рабочей папки запускать нельзя (запрет Android для `targetSdk ≥ 29`). Каждая команда выполняется в отдельной группе процессов; при отмене или таймауте группа убивается через `kill -9 -PID`. Вывод каждого потока ограничен 30 000 символов (8 000 с начала + последние 22 000).

## Структура модулей

- `:core` — чистый Kotlin/JVM без Android:
  - `model/` — `ChatMessage`, `Role`, `ToolCall`, `TokenUsage`, `ProviderConfig`, `ApprovalMode`;
  - `llm/` — протокол `/chat/completions`, `OpenAiClient` (OkHttp + SSE), `StreamAccumulator`;
  - `tools/` — `ToolRegistry`, `PathGuard`, файловые/поисковые инструменты, `ShellTool`, `TodoTool`;
  - `agent/` — `AgentLoop` (повторы, параллельные read-only инструменты, подтверждения), `HistoryOps`, `SystemPrompt`, `AgentRunner`.
  - Вся логика покрыта JUnit-тестами, запускается без эмулятора.
- `:app` — Android-приложение:
  - `data/` — Room (`Entities`, `Daos`, `AppDatabase`, `Mappers`), `SettingsStore` (DataStore), `KeyCipher`, `ChatRepository`, `ProviderRepository`;
  - `service/` — `AgentService` (foreground `specialUse`), `AgentNotifications`;
  - `ui/` — Compose Material 3: `AppNav`, чаты, настройки, редактор провайдера, выбор папки, экран чата (`ChatViewModel`, `MessageItem`, `MarkdownText`).

Схемы Room лежат в `app/schemas/` и коммитятся в git.

## Запасная сборка через GitHub Actions

В репозитории есть workflow `.github/workflows/apk.yml`, запускаемый вручную (`workflow_dispatch`). Он собирает `:core:test :app:assembleDebug` на `ubuntu-latest` с JDK 21 и прикладывает APK артефактом.

```bash
gh workflow run apk.yml && sleep 5 && gh run watch
gh run download --dir ~/storage/downloads/pocketcode-apk
```

## После v0.4.3

Релиз v0.4 реализован: видео (`video_info`, `video_frames`, превью), самопересборка только через `.dev` с откатом из стабильной версии, масштаб текста чата и путь к репозиторию по умолчанию. Дальнейшее развитие зависит от активности сообщества и поддержки автора (см. предупреждение в начале README). Публикация обновлений в GitHub — по мере сил автора.
