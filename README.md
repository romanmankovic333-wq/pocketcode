# PocketCode

Нативный Android-агент для разработки прямо на смартфоне. Работает с OpenAI-совместимыми API (DeepSeek, OpenAI, локальный llama.cpp), читает и изменяет файлы в выбранной папке, выполняет shell-команды и ведёт план задачи.

## Что уже умеет (v0.1.0)

- Чаты с историей и хранением в Room; у каждого чата своя рабочая папка.
- Провайдеры: шаблоны DeepSeek / OpenAI / локальный llama.cpp, проверка подключения кнопкой «Проверить», шифрование API-ключа в Android Keystore (AES-GCM).
- Режимы подтверждений: `ASK` (запрос перед изменением файлов и shell) и `AUTO`.
- Инструменты агента: `read_file`, `write_file`, `edit_file`, `list_files`, `search_files`, `shell`, `todo_write`.
- Стриминговый ответ модели с размышлениями (`reasoning_content`), Markdown-рендер (заголовки, списки, блоки кода с копированием).
- Вызовы инструментов и их результаты в чате: раскрытие аргументов/вывода, состояние «идёт / готово / ошибка», diff для `edit_file`.
- Панель подтверждения над полем ввода с полной командой или путём.
- Сворачиваемый план задачи над полем ввода.
- Работа агента в foreground-сервисе (`specialUse`) с wake lock и уведомлениями о ходе работы и запросах подтверждения.
- Счётчики токенов сессии: вход, выход и доля кэша.

## Сборка в Termux

Проект собирается на самом телефоне (ARM64, Termux):

```bash
bash scripts/termux-setup.sh
bash scripts/check.sh :core:test
bash scripts/check.sh :app:testDebugUnitTest
bash scripts/check.sh :app:assembleDebug
bash scripts/install.sh
```

- `scripts/termux-setup.sh` ставит OpenJDK 21, разворачивает Android SDK, платформу `android-37.2`, build-tools 36.0.0 и статический `aapt2` для aarch64, прописывает `android.aapt2FromMavenOverride` в `~/.gradle/gradle.properties`.
- `scripts/check.sh` — единственный способ запускать Gradle: ищет заглушки (`TODO`, `FIXME`, `NotImplementedError`) и показывает последние строки вывода.
- `scripts/install.sh` копирует debug-APK в `Download/pocketcode-debug.apk` и открывает установщик (нужен включённый `allow-external-apps = true` в `~/.termux/termux.properties`).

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

## После MVP

Не входит в v0.1.0: мост к Termux через `RUN_COMMAND`, MCP, несколько агентов одновременно, подпись release-сборки.
