# PocketCode: план разработки

Нативный Android-агент для разработки на смартфоне. Исполнитель: DeepSeek V4.1 Flash в OpenCode (Termux, arm64, Android 17).
Состояние работы хранится в `PROGRESS.md`. Одна сессия OpenCode = один этап.

---

# 1. Структура, зависимости, правила

## 1.1. Дерево проекта

Два модуля. `:core` — чистый Kotlin/JVM без Android: вся логика агента тестируется в Termux без эмулятора. `:app` — Android: хранение, сервис, UI.

```
~/projects/pocketcode/
├── PLAN.md                         этот файл, не менять
├── PROGRESS.md                     журнал этапов (этап 1)
├── AGENTS.md                       правила для агента-разработчика (этап 1)
├── README.md                       (этап 1, финал в этапе 8)
├── .gitignore
├── settings.gradle.kts
├── build.gradle.kts
├── gradle.properties
├── gradlew
├── gradle/libs.versions.toml
├── gradle/wrapper/gradle-wrapper.{jar,properties}
├── scripts/termux-setup.sh         JDK + SDK + aapt2 для arm64
├── scripts/check.sh                поиск заглушек + запуск Gradle с коротким выводом
├── scripts/install.sh              установка APK на этот же телефон
├── .github/workflows/apk.yml       запасная сборка в CI
│
├── core/
│   ├── build.gradle.kts
│   └── src/
│       ├── main/kotlin/dev/pocketcode/core/
│       │   ├── model/Message.kt            Role, ToolCall, TokenUsage, ChatMessage
│       │   ├── model/ProviderConfig.kt     ProviderConfig, ApprovalMode
│       │   ├── llm/WireModels.kt           DTO протокола /chat/completions
│       │   ├── llm/LlmClient.kt            LlmClient, LlmRequest, StreamEvent, LlmException
│       │   ├── llm/StreamAccumulator.kt    сборка чанков в сообщение
│       │   ├── llm/OpenAiClient.kt         OkHttp + SSE
│       │   ├── tools/Tool.kt               Tool, ToolSpec, ToolResult, ToolContext, TodoItem
│       │   ├── tools/ToolRegistry.kt       список и запуск инструментов
│       │   ├── tools/PathGuard.kt          защита от выхода из рабочей папки
│       │   ├── tools/FileTools.kt          read_file, write_file, edit_file
│       │   ├── tools/SearchTools.kt        list_files, search_files
│       │   ├── tools/ShellTool.kt          shell
│       │   ├── tools/TodoTool.kt           todo_write
│       │   ├── agent/AgentLoop.kt          цикл модель → инструменты → модель
│       │   ├── agent/HistoryOps.kt         починка и сжатие истории
│       │   ├── agent/SystemPrompt.kt       системный промпт
│       │   └── agent/AgentRunner.kt        состояние запуска, отмена, подтверждения
│       └── test/kotlin/dev/pocketcode/core/   зеркальная структура
│
└── app/
    ├── build.gradle.kts
    ├── schemas/                            схемы Room, коммитить
    └── src/
        ├── main/AndroidManifest.xml
        ├── main/res/{values,xml,drawable,mipmap-anydpi}/
        ├── main/kotlin/dev/pocketcode/app/
        │   ├── PocketCodeApp.kt            Application + AppContainer (ручной DI)
        │   ├── MainActivity.kt
        │   ├── data/db/{Entities,Daos,AppDatabase,Mappers}.kt
        │   ├── data/settings/{SettingsStore,KeyCipher}.kt
        │   ├── data/{ChatRepository,ProviderRepository}.kt
        │   ├── service/{AgentService,AgentNotifications}.kt
        │   └── ui/
        │       ├── AppNav.kt
        │       ├── theme/Theme.kt
        │       ├── sessions/{SessionsScreen,SessionsViewModel}.kt
        │       ├── settings/{SettingsScreen,ProviderEditScreen,SettingsViewModel}.kt
        │       ├── folder/FolderPickerScreen.kt
        │       └── chat/{ChatScreen,ChatViewModel,MessageItem,MarkdownText}.kt
        └── test/kotlin/dev/pocketcode/app/MappersTest.kt
```

## 1.2. Зависимости

Набор AGP 9.5.3 + Kotlin 2.5.0 + KSP 2.3.15 + Compose BOM 2026.12.00 взят из официальных репозиториев Google (`android/compose-samples`, `android/snippets`, декабрь 2026): эти версии уже собраны вместе. По одной их не менять.

`gradle/libs.versions.toml`:

```toml
[versions]
agp = "9.5.3"
kotlin = "2.5.0"
ksp = "2.3.15"
coroutines = "1.11.0"
serialization = "1.13.0"
okhttp = "5.5.1"
coreKtx = "1.19.1"
activity = "1.13.0"
lifecycle = "2.11.1"
navigation = "2.10.2"
composeBom = "2026.12.00"
room = "2.8.5"
datastore = "1.3.0"
junit = "4.13.2"

[libraries]
coroutines-core = { module = "org.jetbrains.kotlinx:kotlinx-coroutines-core", version.ref = "coroutines" }
coroutines-android = { module = "org.jetbrains.kotlinx:kotlinx-coroutines-android", version.ref = "coroutines" }
coroutines-test = { module = "org.jetbrains.kotlinx:kotlinx-coroutines-test", version.ref = "coroutines" }
serialization-json = { module = "org.jetbrains.kotlinx:kotlinx-serialization-json", version.ref = "serialization" }
okhttp = { module = "com.squareup.okhttp3:okhttp", version.ref = "okhttp" }
okhttp-sse = { module = "com.squareup.okhttp3:okhttp-sse", version.ref = "okhttp" }
mockwebserver = { module = "com.squareup.okhttp3:mockwebserver3", version.ref = "okhttp" }
core-ktx = { module = "androidx.core:core-ktx", version.ref = "coreKtx" }
activity-compose = { module = "androidx.activity:activity-compose", version.ref = "activity" }
lifecycle-service = { module = "androidx.lifecycle:lifecycle-service", version.ref = "lifecycle" }
lifecycle-runtime-compose = { module = "androidx.lifecycle:lifecycle-runtime-compose", version.ref = "lifecycle" }
lifecycle-viewmodel-compose = { module = "androidx.lifecycle:lifecycle-viewmodel-compose", version.ref = "lifecycle" }
navigation-compose = { module = "androidx.navigation:navigation-compose", version.ref = "navigation" }
compose-bom = { module = "androidx.compose:compose-bom", version.ref = "composeBom" }
compose-ui = { module = "androidx.compose.ui:ui" }
compose-foundation = { module = "androidx.compose.foundation:foundation" }
compose-material3 = { module = "androidx.compose.material3:material3" }
room-runtime = { module = "androidx.room:room-runtime", version.ref = "room" }
room-ktx = { module = "androidx.room:room-ktx", version.ref = "room" }
room-compiler = { module = "androidx.room:room-compiler", version.ref = "room" }
datastore-preferences = { module = "androidx.datastore:datastore-preferences", version.ref = "datastore" }
junit = { module = "junit:junit", version.ref = "junit" }
kotlin-test-junit = { module = "org.jetbrains.kotlin:kotlin-test-junit", version.ref = "kotlin" }

[plugins]
android-application = { id = "com.android.application", version.ref = "agp" }
kotlin-jvm = { id = "org.jetbrains.kotlin.jvm", version.ref = "kotlin" }
kotlin-serialization = { id = "org.jetbrains.kotlin.plugin.serialization", version.ref = "kotlin" }
compose-compiler = { id = "org.jetbrains.kotlin.plugin.compose", version.ref = "kotlin" }
ksp = { id = "com.google.devtools.ksp", version.ref = "ksp" }
```

`settings.gradle.kts`:

```kotlin
pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "PocketCode"
include(":core", ":app")
```

`build.gradle.kts` (корень). Плагин `org.jetbrains.kotlin.android` НЕ подключать: в AGP 9 Kotlin встроен.

```kotlin
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.compose.compiler) apply false
    alias(libs.plugins.ksp) apply false
}
```

`core/build.gradle.kts`:

```kotlin
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
        freeCompilerArgs.add("-Xjdk-release=17")
    }
}

dependencies {
    api(libs.coroutines.core)
    api(libs.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.okhttp.sse)
    testImplementation(libs.junit)
    testImplementation(libs.kotlin.test.junit)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.mockwebserver)
}

tasks.test { useJUnit() }
```

`app/build.gradle.kts`:

```kotlin
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.ksp)
}

android {
    namespace = "dev.pocketcode.app"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        applicationId = "dev.pocketcode.app"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}

ksp { arg("room.schemaLocation", "$projectDir/schemas") }

dependencies {
    implementation(project(":core"))
    implementation(libs.okhttp)
    implementation(libs.coroutines.android)
    implementation(libs.core.ktx)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.service)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.navigation.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.datastore.preferences)
    testImplementation(libs.junit)
    testImplementation(libs.kotlin.test.junit)
}
```

`gradle.properties` (память ограничена под телефон):

```properties
org.gradle.jvmargs=-Xmx2560m -XX:MaxMetaspaceSize=1g -Dfile.encoding=UTF-8
org.gradle.workers.max=2
org.gradle.parallel=false
org.gradle.caching=true
org.gradle.vfs.watch=false
kotlin.compiler.execution.strategy=in-process
android.useAndroidX=true
android.nonTransitiveRClass=true
```

## 1.3. Скрипты для Termux

Google выпускает `aapt2` только под x86_64, на телефоне он не запускается. Берём статическую сборку под aarch64 из GitHub-релиза `lzhiyong/android-sdk-tools` 37.0.0 (на этом телефоне проверено: `aapt2 version` отвечает `2.20-android-17.0.0_r1`). Путь к ней пишется в личный `~/.gradle/gradle.properties`, а не в проект, чтобы не сломать CI.

`scripts/termux-setup.sh`:

```bash
#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
SDK="$HOME/android-sdk"
TOOLS="$SDK/termux-tools"
AAPT_SHA=f6a4783f86e4edb164df6e5444681f817039f5a75f626299e55904e82795e234

pkg install -y openjdk-21 unzip gh
export JAVA_HOME="$PREFIX/lib/jvm/java-21-openjdk"
export ANDROID_HOME="$SDK"
mkdir -p "$SDK/cmdline-tools" "$TOOLS" "$HOME/.gradle"

if [ ! -f "$SDK/cmdline-tools/latest/bin/sdkmanager" ]; then
  ZIP=$(ls -t "$HOME"/storage/downloads/commandlinetools-linux-*.zip 2>/dev/null | head -n1 || true)
  if [ -z "$ZIP" ]; then
    echo "Нет архива commandlinetools-linux-*_latest.zip в папке Загрузки (см. раздел 4.1 PLAN.md)"
    exit 1
  fi
  rm -rf "$SDK/cmdline-tools/tmp"
  unzip -q "$ZIP" -d "$SDK/cmdline-tools/tmp"
  mv "$SDK/cmdline-tools/tmp/cmdline-tools" "$SDK/cmdline-tools/latest"
  rmdir "$SDK/cmdline-tools/tmp"
fi

SM="$SDK/cmdline-tools/latest/bin/sdkmanager"
(yes || true) | sh "$SM" --sdk_root="$SDK" --licenses >/dev/null
if ! sh "$SM" --sdk_root="$SDK" "platforms;android-37.2" "build-tools;36.0.0"; then
  echo "Доступные платформы API 37:"
  sh "$SM" --sdk_root="$SDK" --list | grep "platforms;android-37" || true
  exit 1
fi

if [ ! -x "$TOOLS/aapt2" ]; then
  TMPZ="$TOOLS/tools.zip"
  gh release download 37.0.0 -R lzhiyong/android-sdk-tools \
    -p android-sdk-tools-static-aarch64.zip -O "$TMPZ" --clobber
  echo "$AAPT_SHA  $TMPZ" | sha256sum -c -
  unzip -oqj "$TMPZ" build-tools/aapt2 -d "$TOOLS"
  chmod +x "$TOOLS/aapt2"
  rm "$TMPZ"
fi
"$TOOLS/aapt2" version

touch "$HOME/.gradle/gradle.properties"
grep -q '^android.aapt2FromMavenOverride=' "$HOME/.gradle/gradle.properties" ||
  echo "android.aapt2FromMavenOverride=$TOOLS/aapt2" >> "$HOME/.gradle/gradle.properties"
echo "sdk.dir=$SDK" > local.properties
grep -q 'ANDROID_HOME=' "$HOME/.bashrc" 2>/dev/null || {
  echo "export JAVA_HOME=$JAVA_HOME"
  echo "export ANDROID_HOME=$SDK"
} >> "$HOME/.bashrc"
echo "SETUP OK"
```

`scripts/check.sh` — единственный способ запускать Gradle во время разработки (короткий вывод экономит токены):

```bash
#!/data/data/com.termux/files/usr/bin/bash
set -o pipefail
cd "$(dirname "$0")/.."
export JAVA_HOME="${JAVA_HOME:-$PREFIX/lib/jvm/java-21-openjdk}"
if grep -rnE 'TODO\(|// *TODO|FIXME|NotImplementedError' core/src app/src --include='*.kt' 2>/dev/null; then
  echo "CHECK FAILED: найдены заглушки"
  exit 1
fi
if ./gradlew --console=plain -q "$@" 2>&1 | tail -n 80; then
  echo "CHECK OK: $*"
else
  echo "CHECK FAILED: $*"
  exit 1
fi
```

`scripts/install.sh`:

```bash
#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
APK=app/build/outputs/apk/debug/app-debug.apk
[ -f "$APK" ] || { echo "Сначала: scripts/check.sh :app:assembleDebug"; exit 1; }
if adb devices 2>/dev/null | grep -qE '\sdevice$'; then
  adb install -r "$APK"
else
  cp "$APK" "$HOME/storage/downloads/pocketcode-debug.apk"
  termux-open "$HOME/storage/downloads/pocketcode-debug.apk"
  echo "Подтвердите установку на экране телефона"
fi
```

Wrapper брать через `gh api` (с этого телефона `raw.githubusercontent.com` недоступен):

```bash
mkdir -p gradle/wrapper
for f in gradlew gradle/wrapper/gradle-wrapper.jar gradle/wrapper/gradle-wrapper.properties; do
  gh api "repos/android/compose-samples/contents/Jetchat/$f" -H "Accept: application/vnd.github.raw" > "$f"
done
chmod +x gradlew
sha256sum gradle/wrapper/gradle-wrapper.jar
# ожидается 55243ef57851f12b070ad14f7f5bb8302daceeebc5bce5ece5fa6edb23e1145c, Gradle 9.6.0
```

## 1.4. Обязательные правила для всех этапов

1. Писать полный рабочий код. Запрещены `TODO`, `FIXME`, `NotImplementedError`, пустые тела, «здесь будет…», закомментированный код.
2. Сигнатуры из раздела 2 не менять. Если контракт мешает, остановиться и объяснить пользователю.
3. Новых зависимостей не добавлять. Версии не менять.
4. В `:core` нет ни одного `import android.*`. Код работает на API 29, поэтому запрещены: `Files.readString`, `Files.writeString`, `InputStream.readAllBytes`, `ProcessHandle`, `Process.descendants`, `Process.pid`, `String.strip/lines/repeat` из Java, `Stream.toList`. Использовать функции Kotlin: `readText`, `readBytes`, `lineSequence`, `trim`.
5. Не использовать `androidx.compose.material.icons`: иконки только векторами в `res/drawable`.
6. Все тексты интерфейса на русском, в `res/values/strings.xml`.
7. API-ключи: не логировать, не писать в файлы проекта, не читать из `~/.config/opencode`. Ключ вводит пользователь в приложении.
8. Сначала тест, потом код — для всего, что лежит в `:core`.
9. Gradle запускать только через `scripts/check.sh` с таймаутом инструмента shell 600000 мс. Первую сборку — с `background: true`. Два Gradle одновременно не запускать.
10. Этап закончен, только когда все команды из «Критериев» выполнены и показали ожидаемый вывод. Затем: `git add -A && git commit`, запись в `PROGRESS.md`, остановка.
11. Если одна и та же ошибка не ушла после 3 попыток — остановиться, записать в `PROGRESS.md` точный текст ошибки и что пробовали.

## 1.5. Архитектурные решения и их причины

| Решение | Причина |
|---|---|
| Рабочая папка — настоящий путь `/storage/emulated/0/...`, свой выбор папки, без SAF | `ProcessBuilder` не умеет `content://`. Нужен доступ `MANAGE_EXTERNAL_STORAGE` |
| `targetSdk = 36`, установка APK вручную | Меньше ограничений Android 17. В Google Play приложение с полным доступом к файлам не планируется |
| Shell — системный `/system/bin/sh` (toybox) | Android запрещает запускать скачанные бинарники при targetSdk ≥ 29. Поэтому в агенте нет `git`, `python`, `node`. Есть `curl tar unzip grep sed awk find diff patch` |
| Каждая команда идёт через `/system/bin/setsid`, убийство по группе `kill -9 -PID` | `destroyForcibly()` убивает только `sh`, а его дети остаются. Способ с группой проверен на этом телефоне |
| Сервис типа `specialUse` | У `dataSync` лимит 6 часов в сутки |
| `reasoning_content` хранится и отправляется обратно | DeepSeek в режиме размышлений с инструментами иначе отвечает 400 |
| Запись файлов и shell требуют подтверждения (режим `ASK`), есть режим `AUTO` | Агент имеет доступ ко всей памяти телефона |
| Чтение можно параллелить, запись — только по порядку | Иначе параллельные правки одного файла портят его |
| Один активный запуск агента на приложение | Достаточно для MVP |

---

# 2. Архитектурные контракты

Код этого раздела переносится в файлы дословно.

## 2.1. Сообщения — `core/model/Message.kt`

```kotlin
package dev.pocketcode.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class Role {
    @SerialName("system") SYSTEM,
    @SerialName("user") USER,
    @SerialName("assistant") ASSISTANT,
    @SerialName("tool") TOOL,
}

/** [argumentsJson] хранится строкой ровно в том виде, в каком её прислала модель. */
@Serializable
data class ToolCall(
    val id: String,
    val name: String,
    val argumentsJson: String,
)

@Serializable
data class TokenUsage(
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val cachedTokens: Int = 0,
)

data class ChatMessage(
    val id: String,
    val role: Role,
    val content: String,
    val createdAt: Long,
    val reasoning: String? = null,
    val toolCalls: List<ToolCall> = emptyList(),
    val toolCallId: String? = null,
    val toolName: String? = null,
    val isError: Boolean = false,
    val usage: TokenUsage? = null,
)
```

## 2.2. Провайдер — `core/model/ProviderConfig.kt`

```kotlin
package dev.pocketcode.core.model

data class ProviderConfig(
    val id: String,
    val name: String,
    /** Без завершающего слэша, вместе с /v1. Запрос идёт на "$baseUrl/chat/completions". */
    val baseUrl: String,
    val model: String,
    val contextWindow: Int = 128_000,
    val maxOutputTokens: Int? = null,
    val temperature: Double? = null,
    val parallelToolCalls: Boolean = true,
    /** true для DeepSeek: возвращать reasoning_content во всех сообщениях ассистента. */
    val echoReasoning: Boolean = false,
    /** JSON-объект, ключи которого добавляются в корень запроса, например {"provider":{"only":["x"]}}. */
    val extraBodyJson: String? = null,
)

enum class ApprovalMode { ASK, AUTO }
```

## 2.3. Протокол — `core/llm/WireModels.kt`

```kotlin
package dev.pocketcode.core.llm

import dev.pocketcode.core.model.Role
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

internal val wireJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = true
    coerceInputValues = true
}

@Serializable
internal data class WireRequest(
    val model: String,
    val messages: List<WireMessage>,
    val tools: List<WireTool>? = null,
    @SerialName("parallel_tool_calls") val parallelToolCalls: Boolean? = null,
    val stream: Boolean = true,
    @SerialName("stream_options") val streamOptions: WireStreamOptions = WireStreamOptions(),
    @SerialName("max_tokens") val maxTokens: Int? = null,
    val temperature: Double? = null,
)

@Serializable
internal data class WireStreamOptions(@SerialName("include_usage") val includeUsage: Boolean = true)

@Serializable
internal data class WireMessage(
    val role: Role,
    val content: String,
    @SerialName("reasoning_content") val reasoningContent: String? = null,
    @SerialName("tool_calls") val toolCalls: List<WireToolCall>? = null,
    @SerialName("tool_call_id") val toolCallId: String? = null,
)

@Serializable
internal data class WireToolCall(val id: String, val function: WireFunctionCall, val type: String = "function")

@Serializable
internal data class WireFunctionCall(val name: String, val arguments: String)

@Serializable
internal data class WireTool(val function: WireFunctionSpec, val type: String = "function")

@Serializable
internal data class WireFunctionSpec(val name: String, val description: String, val parameters: JsonObject)

@Serializable
internal data class WireChunk(
    val choices: List<WireChoice> = emptyList(),
    val usage: WireUsage? = null,
    val error: WireError? = null,
)

@Serializable
internal data class WireChoice(
    val delta: WireDelta = WireDelta(),
    @SerialName("finish_reason") val finishReason: String? = null,
)

@Serializable
internal data class WireDelta(
    val content: String? = null,
    @SerialName("reasoning_content") val reasoningContent: String? = null,
    val reasoning: String? = null,
    @SerialName("tool_calls") val toolCalls: List<WireToolCallDelta>? = null,
)

@Serializable
internal data class WireToolCallDelta(
    val index: Int? = null,
    val id: String? = null,
    val function: WireFunctionDelta? = null,
)

@Serializable
internal data class WireFunctionDelta(val name: String? = null, val arguments: String? = null)

@Serializable
internal data class WireUsage(
    @SerialName("prompt_tokens") val promptTokens: Int = 0,
    @SerialName("completion_tokens") val completionTokens: Int = 0,
    @SerialName("prompt_tokens_details") val promptDetails: WirePromptDetails? = null,
    @SerialName("prompt_cache_hit_tokens") val promptCacheHitTokens: Int? = null,
)

@Serializable
internal data class WirePromptDetails(@SerialName("cached_tokens") val cachedTokens: Int? = null)

@Serializable
internal data class WireError(val message: String = "")
```

`cachedTokens = promptDetails?.cachedTokens ?: promptCacheHitTokens ?: 0`.

## 2.4. Клиент модели — `core/llm/LlmClient.kt`

```kotlin
package dev.pocketcode.core.llm

import dev.pocketcode.core.model.ChatMessage
import dev.pocketcode.core.model.ProviderConfig
import dev.pocketcode.core.model.TokenUsage
import dev.pocketcode.core.model.ToolCall
import dev.pocketcode.core.tools.ToolSpec
import java.io.IOException
import kotlinx.coroutines.flow.Flow

data class LlmRequest(
    val provider: ProviderConfig,
    val apiKey: String,
    val messages: List<ChatMessage>,
    val tools: List<ToolSpec>,
)

sealed interface StreamEvent {
    data class Text(val delta: String) : StreamEvent
    data class Reasoning(val delta: String) : StreamEvent

    /** Всегда последнее событие успешного потока, ровно одно. */
    data class Done(
        val text: String,
        val reasoning: String?,
        val toolCalls: List<ToolCall>,
        val usage: TokenUsage?,
        val finishReason: String?,
    ) : StreamEvent
}

/** [httpCode] = null при сетевой ошибке. [retryable] = сеть, 408, 409, 429, 5xx. */
class LlmException(
    message: String,
    val httpCode: Int? = null,
    val retryable: Boolean = false,
    cause: Throwable? = null,
) : IOException(message, cause)

interface LlmClient {
    /** Холодный поток. Отмена сбора разрывает HTTP-соединение. Ошибки — только [LlmException]. */
    fun stream(request: LlmRequest): Flow<StreamEvent>
}
```

## 2.5. Инструменты — `core/tools/Tool.kt`

```kotlin
package dev.pocketcode.core.tools

import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.JsonObject

data class ToolSpec(val name: String, val description: String, val parameters: JsonObject)

data class ToolResult(val output: String, val isError: Boolean = false)

enum class TodoStatus { PENDING, IN_PROGRESS, DONE }

data class TodoItem(val text: String, val status: TodoStatus)

data class ToolContext(
    val workspace: File,
    val todos: MutableStateFlow<List<TodoItem>>,
)

/** Ошибка в аргументах модели. Её текст уходит модели как результат инструмента. */
class ToolArgumentException(message: String) : Exception(message)

interface Tool {
    val spec: ToolSpec

    /** true: не требует подтверждения и может идти параллельно с другими readOnly. */
    val readOnly: Boolean

    suspend fun execute(args: JsonObject, context: ToolContext): ToolResult
}
```

Поведение инструментов (точные имена и параметры для JSON Schema; `*` — обязательный):

| Инструмент | readOnly | Параметры | Поведение |
|---|---|---|---|
| `read_file` | да | `path*`, `offset` (с 1), `limit` (по умолчанию 2000) | Строки в виде `N: текст`. Строка длиннее 2000 символов обрезается с `…`. Бинарный файл (байт 0 в первых 8000) и файл больше 10 МБ — ошибка. Если показано не всё, последняя строка: `[показаны строки A-B из N]` |
| `write_file` | нет | `path*`, `content*` | Создаёт родительские папки. Пишет во временный файл рядом, потом переименовывает. Ответ: `создан <path>, N строк` или `перезаписан <path>, N строк` |
| `edit_file` | нет | `path*`, `old_string*`, `new_string*`, `replace_all` (false) | Точная замена. 0 совпадений — ошибка с советом прочитать файл. Больше 1 без `replace_all` — ошибка с числом совпадений. Одинаковые строки и пустая `old_string` — ошибка. Если в файле `\r\n`, а в аргументах `\n`, аргументы приводятся к `\r\n`. Ответ: `изменён <path>, замен: N` и изменённый фрагмент с 3 строками контекста |
| `list_files` | да | `pattern` (по умолчанию `**/*`), `path` (`.`) | Glob, пути относительно рабочей папки, сортировка по имени, до 500. `**/*.kt` находит и файлы в корне |
| `search_files` | да | `pattern*` (regex), `path` (`.`), `include` (glob), `ignore_case` (false) | Строки `path:line: текст`, до 200, строка до 300 символов. Плохой regex — ошибка |
| `shell` | нет | `command*`, `timeout_seconds` (60, максимум 600) | См. ниже |
| `todo_write` | да | `items*`: массив `{text*, status*: pending\|in_progress\|done}` | Полностью заменяет список. Больше одного `in_progress` — ошибка |

`list_files` и `search_files` пропускают папки `.git`, `.gradle`, `build`, `node_modules` и не ходят по символическим ссылкам на папки.

Формат ответа `shell` (stdout и stderr читаются одновременно; каждый поток не длиннее 30 000 символов: первые 8 000 + `[... вырезано N символов ...]` + последние 22 000):

```
exit_code: 0
--- stdout ---
<текст>
--- stderr ---
<текст>
```

При таймауте первая строка `exit_code: timeout after 60s`, `isError = true`. Ненулевой код возврата — `isError = true`. Запуск:

```kotlin
ProcessBuilder(setsid, sh, "-c", "echo $$ > \"\$PC_PIDFILE\"; eval \"\$PC_CMD\"")
// setsid = первый существующий: /system/bin/setsid, /usr/bin/setsid
// sh     = первый существующий: /system/bin/sh, /bin/sh
// env: PC_PIDFILE = временный файл, PC_CMD = команда; LD_PRELOAD и LD_LIBRARY_PATH удалить
// stdin перенаправить из /dev/null, directory(workspace)
// при таймауте и отмене корутины: ProcessBuilder(sh, "-c", "kill -9 -$pid"), затем destroyForcibly()
```

## 2.6. Агент — `core/agent/AgentLoop.kt`

```kotlin
package dev.pocketcode.core.agent

import dev.pocketcode.core.llm.LlmClient
import dev.pocketcode.core.model.ChatMessage
import dev.pocketcode.core.model.ProviderConfig
import dev.pocketcode.core.model.ToolCall
import dev.pocketcode.core.tools.TodoItem
import dev.pocketcode.core.tools.ToolRegistry
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow

data class AgentInput(
    val provider: ProviderConfig,
    val apiKey: String,
    /** Без системного сообщения. Последнее сообщение — USER. */
    val history: List<ChatMessage>,
    val workspace: File,
    val todos: MutableStateFlow<List<TodoItem>>,
    val maxSteps: Int = 50,
)

enum class FinishReason { COMPLETED, MAX_STEPS }

sealed interface AgentEvent {
    data class TextDelta(val delta: String) : AgentEvent
    data class ReasoningDelta(val delta: String) : AgentEvent

    /** Сообщение готово, его нужно сохранить. Живой текст после него сбрасывается. */
    data class MessageCommitted(val message: ChatMessage) : AgentEvent
    data class ToolStarted(val call: ToolCall) : AgentEvent
    data class Retrying(val attempt: Int, val reason: String) : AgentEvent
    data class Finished(val reason: FinishReason) : AgentEvent
}

fun interface ApprovalGate {
    suspend fun approve(call: ToolCall): Boolean
}

class AgentLoop(
    private val llm: LlmClient,
    private val tools: ToolRegistry,
    private val now: () -> Long,
    private val newId: () -> String,
) {
    /** Бросает LlmException, если модель недоступна после повторов. Отмена — через корутину. */
    suspend fun run(input: AgentInput, gate: ApprovalGate, emit: suspend (AgentEvent) -> Unit)
}
```

`ToolRegistry` (`core/tools/ToolRegistry.kt`):

```kotlin
class ToolRegistry(tools: List<Tool>) {
    val specs: List<ToolSpec>
    fun isReadOnly(name: String): Boolean          // неизвестный инструмент -> true
    suspend fun execute(call: ToolCall, context: ToolContext): ToolResult
    companion object { fun default(): ToolRegistry } // все 7 инструментов
}
```

`HistoryOps.kt`:

```kotlin
/** Для каждого tool_call без ответа вставляет сразу после него TOOL-сообщение "Прервано пользователем", isError = true. */
fun repairHistory(history: List<ChatMessage>): List<ChatMessage>

/** Сжимает историю до maxChars. Последние keepLast сообщений не трогает. */
fun trimForContext(history: List<ChatMessage>, maxChars: Int, keepLast: Int = 6): List<ChatMessage>
```

## 2.7. Запуск и состояние — `core/agent/AgentRunner.kt`

```kotlin
data class SessionInfo(val id: String, val title: String, val workspacePath: String, val providerId: String?)

data class RunConfig(
    val provider: ProviderConfig,
    val apiKey: String,
    val approvalMode: ApprovalMode,
    val maxSteps: Int,
)

interface ChatStore {
    suspend fun session(id: String): SessionInfo?
    suspend fun messages(sessionId: String): List<ChatMessage>
    suspend fun append(sessionId: String, message: ChatMessage)
    suspend fun rename(sessionId: String, title: String)
}

fun interface RunConfigSource {
    /** Бросает IllegalStateException с понятным русским текстом, если провайдер не настроен. */
    suspend fun load(providerId: String?): RunConfig
}

data class RunState(
    val sessionId: String? = null,
    val running: Boolean = false,
    val liveText: String = "",
    val liveReasoning: String = "",
    val activeTools: List<ToolCall> = emptyList(),
    val pendingApproval: ToolCall? = null,
    val notice: String? = null,
    val error: String? = null,
)

class AgentRunner(
    private val loop: AgentLoop,
    private val store: ChatStore,
    private val config: RunConfigSource,
    private val scope: CoroutineScope,
    private val now: () -> Long,
    private val newId: () -> String,
    private val onStart: () -> Unit,
) {
    val state: StateFlow<RunState>
    fun todos(sessionId: String): StateFlow<List<TodoItem>>
    fun start(sessionId: String, text: String): Boolean   // false, если уже запущен
    fun cancel()
    fun resolveApproval(callId: String, approved: Boolean)
    fun clearError()
}
```

## 2.8. Схема Room — `app/data/db/Entities.kt`

```kotlin
package dev.pocketcode.app.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "providers")
data class ProviderEntity(
    @PrimaryKey val id: String,
    val name: String,
    val baseUrl: String,
    val model: String,
    val contextWindow: Int,
    val maxOutputTokens: Int?,
    val temperature: Double?,
    val parallelToolCalls: Boolean,
    val echoReasoning: Boolean,
    val extraBodyJson: String?,
    /** base64(iv + шифртекст), AES-GCM, ключ в Android Keystore. */
    val apiKeyEncrypted: String?,
)

@Entity(tableName = "sessions", indices = [Index("updatedAt")])
data class SessionEntity(
    @PrimaryKey val id: String,
    val title: String,
    val workspacePath: String,
    val providerId: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val promptTokens: Long = 0,
    val completionTokens: Long = 0,
    val cachedTokens: Long = 0,
)

@Entity(
    tableName = "messages",
    foreignKeys = [
        ForeignKey(
            entity = SessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["sessionId", "seq"], unique = true)],
)
data class MessageEntity(
    @PrimaryKey val id: String,
    val sessionId: String,
    val seq: Int,
    /** Role.name */
    val role: String,
    val content: String,
    val reasoning: String?,
    /** JSON-массив ToolCall, "[]" если пусто. */
    val toolCallsJson: String,
    val toolCallId: String?,
    val toolName: String?,
    val isError: Boolean,
    val promptTokens: Int?,
    val completionTokens: Int?,
    val cachedTokens: Int?,
    val createdAt: Long,
)
```

DAO (`Daos.kt`):

```kotlin
@Dao
interface ProviderDao {
    @Query("SELECT * FROM providers ORDER BY name") fun observeAll(): Flow<List<ProviderEntity>>
    @Query("SELECT * FROM providers WHERE id = :id") suspend fun get(id: String): ProviderEntity?
    @Query("SELECT * FROM providers ORDER BY name LIMIT 1") suspend fun first(): ProviderEntity?
    @Upsert suspend fun upsert(provider: ProviderEntity)
    @Query("DELETE FROM providers WHERE id = :id") suspend fun delete(id: String)
}

@Dao
interface ChatDao {
    @Query("SELECT * FROM sessions ORDER BY updatedAt DESC") fun observeSessions(): Flow<List<SessionEntity>>
    @Query("SELECT * FROM sessions WHERE id = :id") fun observeSession(id: String): Flow<SessionEntity?>
    @Query("SELECT * FROM sessions WHERE id = :id") suspend fun session(id: String): SessionEntity?
    @Insert suspend fun insertSession(session: SessionEntity)
    @Query("UPDATE sessions SET title = :title WHERE id = :id") suspend fun rename(id: String, title: String)
    @Query("DELETE FROM sessions WHERE id = :id") suspend fun deleteSession(id: String)
    @Query("SELECT * FROM messages WHERE sessionId = :sessionId ORDER BY seq") fun observeMessages(sessionId: String): Flow<List<MessageEntity>>
    @Query("SELECT * FROM messages WHERE sessionId = :sessionId ORDER BY seq") suspend fun messages(sessionId: String): List<MessageEntity>
    @Query("SELECT COALESCE(MAX(seq), -1) + 1 FROM messages WHERE sessionId = :sessionId") suspend fun nextSeq(sessionId: String): Int
    @Insert suspend fun insertMessage(message: MessageEntity)
    @Query("UPDATE sessions SET updatedAt = :at, promptTokens = promptTokens + :prompt, completionTokens = completionTokens + :completion, cachedTokens = cachedTokens + :cached WHERE id = :id")
    suspend fun touch(id: String, at: Long, prompt: Int, completion: Int, cached: Int)

    @Transaction
    suspend fun append(message: MessageEntity) {
        insertMessage(message.copy(seq = nextSeq(message.sessionId)))
        touch(
            message.sessionId,
            message.createdAt,
            message.promptTokens ?: 0,
            message.completionTokens ?: 0,
            message.cachedTokens ?: 0,
        )
    }
}
```

## 2.9. Настройки DataStore — `app/data/settings/SettingsStore.kt`

```kotlin
data class AppSettings(
    val activeProviderId: String? = null,
    val approvalMode: ApprovalMode = ApprovalMode.ASK,
    val maxSteps: Int = 50,
    val lastWorkspace: String = "/storage/emulated/0/PocketCode",
)

class SettingsStore(context: Context) {
    val settings: Flow<AppSettings>
    suspend fun update(transform: (AppSettings) -> AppSettings)
}
```

---

# 3. Конвейер разработки: 8 этапов

В каждом этапе промпт отправляется в новой сессии OpenCode. Стартовый промпт из раздела 4.3 сам находит нужный этап, поэтому копировать промпты по одному не обязательно.

## Этап 1. Инструменты Termux и пустой APK

**Создать:** все файлы из 1.2 и 1.3, `.gitignore`, `AGENTS.md`, `PROGRESS.md`, `README.md`, `.github/workflows/apk.yml`, `app/src/main/AndroidManifest.xml`, `res/values/{strings,themes}.xml`, `res/drawable/ic_launcher_foreground.xml`, `res/mipmap-anydpi/ic_launcher.xml`, `MainActivity.kt`, `ui/theme/Theme.kt`, `core/src/test/kotlin/dev/pocketcode/core/SmokeTest.kt`.

**Промпт:**

```text
Ты Android-разработчик. Проект ~/projects/pocketcode, мы работаем прямо на телефоне в Termux (arm64).
Прочитай PLAN.md целиком. Выполни ТОЛЬКО этап 1.

Сделай:
1. git init (ветка main). .gitignore: .gradle/, build/, local.properties, *.apk, .kotlin/, .idea/.
2. Создай файлы из разделов 1.2 и 1.3 дословно, скрипты сделай исполняемыми. Скачай wrapper командой из 1.3 и сверь sha256.
3. AGENTS.md: перенеси правила из 1.4 и допиши: "Источник истины: PLAN.md. Контракты: раздел 2. Скрипт local_coder.py в этом проекте не используется".
4. PROGRESS.md: таблица из 8 этапов с колонками Этап | Статус | Коммит | Заметки. У всех статус "ожидает".
5. Манифест: activity MainActivity (exported, LAUNCHER, windowSoftInputMode=adjustResize), application с allowBackup=false,
   icon, label "PocketCode", тема android:Theme.Material.NoActionBar. Разрешений пока нет.
6. Theme.kt: PocketCodeTheme с dynamicLightColorScheme/dynamicDarkColorScheme на API 31+ и lightColorScheme/darkColorScheme ниже.
   MainActivity: enableEdgeToEdge, Scaffold, по центру текст "PocketCode готов" из strings.xml.
7. SmokeTest: один тест, сравнивающий JavaVersion: System.getProperty("java.specification.version").toInt() >= 17.
8. apk.yml: запуск вручную (workflow_dispatch); ubuntu-latest, actions/checkout@v6, actions/setup-java@v5 (temurin 21),
   ./gradlew :core:test :app:assembleDebug, actions/upload-artifact@v6 с APK.
9. Запусти bash scripts/termux-setup.sh, затем сборку. Первая сборка скачивает много данных: запускай с background: true.

Если сборка падает:
- aapt2 "Exec format error" или "cannot execute": проверь android.aapt2FromMavenOverride в ~/.gradle/gradle.properties.
- "Could not load native platform library": добавь org.gradle.native=false в ~/.gradle/gradle.properties.
- Gradle убит или OutOfMemory: выполни ./gradlew --stop, поставь -Xmx2g и org.gradle.workers.max=1.
- нет платформы android-37.2: покажи пользователю список, который напечатал setup-скрипт, и остановись.
- ошибка AAR metadata про compileSdk: остановись и покажи её. Версии сам не меняй.

Критерии (выполни и покажи вывод):
- bash scripts/check.sh :core:test  -> CHECK OK
- bash scripts/check.sh :app:assembleDebug  -> CHECK OK
- ls -lh app/build/outputs/apk/debug/app-debug.apk  -> файл есть
- bash scripts/install.sh; попроси пользователя подтвердить, что на экране "PocketCode готов".

Закончи: коммит "chore: project skeleton builds in Termux", обнови PROGRESS.md, остановись.
```

## Этап 2. Модели и стриминговый клиент

**Создать в `:core`:** `model/Message.kt`, `model/ProviderConfig.kt`, `tools/Tool.kt`, `llm/WireModels.kt`, `llm/LlmClient.kt`, `llm/StreamAccumulator.kt`, `llm/OpenAiClient.kt`. **Тесты:** `llm/StreamAccumulatorTest.kt`, `llm/OpenAiClientTest.kt`. **Удалить:** `SmokeTest.kt`.

**Промпт:**

```text
Проект ~/projects/pocketcode. Прочитай PLAN.md (1.4, 2.1-2.5) и PROGRESS.md. Выполни ТОЛЬКО этап 2. Android-код не трогай.

Контракты 2.1-2.5 (для 2.5 только код Tool.kt) перенеси дословно.
Перед кодом сверь через context7 API okhttp-sse (EventSources, EventSourceListener) и mockwebserver3 для OkHttp 5.

StreamAccumulator (internal class):
- fun accept(chunk: WireChunk): List<StreamEvent> — возвращает Text и Reasoning для непустых дельт. Reasoning берётся из
  reasoning_content, а если его нет — из reasoning.
- fun finish(): StreamEvent.Done
- вызовы инструментов собираются по index. Если index == null: непустой id, которого ещё не было, открывает новый вызов,
  иначе дельта дописывается к последнему. name берётся из первой непустой дельты, arguments склеиваются.
- в Done вызовы идут по возрастанию index; пустые arguments становятся "{}"; пустой id становится "call_<index>".
- usage сохраняется из любого чанка, где он не null, в том числе при пустом choices.

OpenAiClient(client: OkHttpClient) : LlmClient:
- POST "${baseUrl.trimEnd('/')}/chat/completions", заголовки Authorization: Bearer (только если ключ не пустой) и Accept: text/event-stream.
- таймауты через client.newBuilder(): connect 30 с, read 300 с, write 60 с, call без ограничения.
- tools и parallel_tool_calls отправляются, только если список инструментов не пуст.
- echoReasoning=true: у КАЖДОГО сообщения ASSISTANT есть reasoning_content (null -> ""). echoReasoning=false: поля нет.
- extraBodyJson: разобрать как JsonObject и добавить ключи в корень запроса. Невалидный JSON -> LlmException с понятным текстом, retryable=false.
- callbackFlow с неограниченным буфером, awaitClose { eventSource.cancel() }.
- "[DONE]" -> отправить Done и закрыть поток. Соединение закрыто без [DONE]: если был finish_reason -> Done,
  иначе LlmException("Ответ модели оборвался", retryable=true).
- не-2xx: LlmException с кодом и текстом error.message из тела (если тело не JSON — первые 500 символов).
- поле error внутри чанка -> LlmException.
- ключ API не должен попадать ни в одно сообщение об ошибке.

Тесты StreamAccumulatorTest:
- text_deltas_are_joined: "При", "вет" -> Done.text == "Привет"
- two_parallel_calls_with_interleaved_arguments: index 0 и 1 вперемешку -> два ToolCall с целыми JSON
- calls_without_index_are_split_by_id
- empty_arguments_become_empty_object
- usage_from_chunk_without_choices: prompt 100, completion 20, cached_tokens 64 -> TokenUsage(100, 20, 64)
- deepseek_cache_hit_field_is_used: только prompt_cache_hit_tokens=30 -> cachedTokens == 30

Тесты OpenAiClientTest (MockWebServer):
- streams_text_then_done
- request_body_has_stream_options_and_tools: include_usage == true, tools[0].function.name верное
- reasoning_is_echoed_only_when_enabled (обе ветки)
- extra_body_is_merged: {"provider":{"only":["x"]}} есть в корне запроса
- http_429_is_retryable и http_401_is_not_retryable (текст из error.message; ключа в тексте нет)
- broken_stream_is_retryable_error: тело без finish_reason и [DONE]
- cancelling_collection_closes_connection: take(1) на медленном ответе завершается меньше чем за 3 секунды

Критерии: bash scripts/check.sh :core:test -> CHECK OK; grep -rn "import android" core/src -> пусто.
Закончи: коммит "feat(core): streaming OpenAI-compatible client", PROGRESS.md, остановись.
```

## Этап 3. Инструменты агента

**Создать в `:core/tools`:** `ToolRegistry.kt`, `PathGuard.kt`, `FileTools.kt`, `SearchTools.kt`, `ShellTool.kt`, `TodoTool.kt`. **Тесты:** `PathGuardTest`, `FileToolsTest`, `SearchToolsTest`, `ShellToolTest`, `TodoToolTest`, `ToolRegistryTest`.

**Промпт:**

```text
Проект ~/projects/pocketcode. Прочитай PLAN.md (1.4, 1.5, 2.5, 2.6) и PROGRESS.md. Выполни ТОЛЬКО этап 3, только модуль :core.
Имена инструментов, параметры, лимиты и форматы ответов бери из таблицы 2.5 дословно.

PathGuard: internal fun resolveInside(workspace: File, path: String): File
- принимает относительный и абсолютный путь, сравнивает canonicalFile с canonical-папкой по сегментам пути, а не по startsWith строки.
- выход за пределы -> ToolArgumentException("Путь вне рабочей папки: <path>").

ToolRegistry.execute никогда не бросает исключений, кроме CancellationException:
- неизвестный инструмент -> isError, в тексте список доступных;
- arguments не JSON-объект -> isError, "Аргументы не являются JSON-объектом: ..." ;
- ToolArgumentException и IOException -> isError с текстом исключения.

Описания (spec.description) пиши на английском, 1-3 предложения: когда применять и главные ограничения.
JSON Schema: type object, properties, required, additionalProperties=false.

ShellTool: запуск строго как в 2.5, выполнение в Dispatchers.IO. Два чтения потоков идут параллельно. Отмена корутины
убивает группу процессов в блоке finally. pid-файл удаляется всегда. Объём памяти ограничен: читая поток, храни только
начало и конец, а не весь вывод.

Тесты (временная папка через TemporaryFolder):
PathGuard: relative_ok; absolute_inside_ok; dotdot_rejected ("../x"); sibling_with_same_prefix_rejected (/tmp/a и /tmp/ab);
  symlink_outside_rejected
FileTools: read_numbers_lines ("1: a"); read_offset_limit_shows_footer; read_binary_is_error; read_empty_file_ok;
  write_creates_parent_dirs; edit_replaces_unique; edit_zero_matches_is_error; edit_two_matches_is_error_with_count (в тексте есть "2");
  edit_replace_all; edit_keeps_crlf (в файле остаётся "\r\n"); edit_dollar_and_backslash_are_literal (new_string = "\$1\\n");
  utf8_cyrillic_roundtrip
SearchTools: glob_double_star_matches_root_file; skips_git_and_build; search_returns_path_line_text; search_bad_regex_is_error;
  search_limits_to_200
ShellTool: captures_stdout_stderr_exit_code ("echo out; echo err 1>&2; exit 7"); runs_in_workspace (pwd);
  timeout_kills_children: "sleep 30 & sleep 30" с timeout_seconds=1 возвращается меньше чем за 5 секунд, "timeout" в первой строке;
  cancel_kills_process: отмена корутины, после чего kill -0 -<pid> возвращает не 0;
  large_output_is_truncated_without_deadlock: 200000 строк, в ответе есть "вырезано";
  stdin_is_closed: команда "cat" завершается сразу; quotes_and_unicode: команда с кавычками ' " $ и кириллицей
TodoTool: replaces_list; two_in_progress_is_error; bad_status_is_error
ToolRegistry: default_has_seven_tools; unknown_tool_is_error; invalid_json_is_error

Критерии: bash scripts/check.sh :core:test -> CHECK OK; после тестов pgrep -f "sleep 30" ничего не находит.
Закончи: коммит "feat(core): file, search, shell and todo tools", PROGRESS.md, остановись.
```

## Этап 4. Цикл агента

**Создать в `:core/agent`:** `AgentLoop.kt`, `HistoryOps.kt`, `SystemPrompt.kt`. **Тесты:** `AgentLoopTest`, `HistoryOpsTest`, `SystemPromptTest`, `FakeLlmClient.kt` (в test).

**Промпт:**

```text
Проект ~/projects/pocketcode. Прочитай PLAN.md (1.4, 1.5, 2.4-2.6) и PROGRESS.md. Выполни ТОЛЬКО этап 4, только модуль :core.

SystemPrompt.kt: fun buildSystemPrompt(workspace: File, date: String): String. Основной текст (на английском, дословно):
"You are PocketCode, an autonomous coding agent running inside an Android app on the user's phone.
Workspace: <абсолютный путь>. All file tools are limited to it. Paths are relative to it.
Work until the task is solved. Read a file before editing it. Prefer edit_file over write_file for existing files.
For tasks with three or more steps keep a plan with todo_write; exactly one item in progress.
Call several read-only tools in one turn when they do not depend on each other.
The shell is Android /system/bin/sh with toybox. git, python, node, gradle and package managers are NOT available, and binaries
from the workspace cannot be executed. Never claim that you built or ran something you could not run.
If a tool returns an error, read it and change your approach; do not repeat the same call.
Reply in the user's language. Be brief: say what changed and what the user should check.
Today: <date>."
Если в рабочей папке есть AGENTS.md, допиши "\n\nProject instructions (AGENTS.md):\n" и не больше 20000 символов файла.
Дата — параметр, а не текущее время, чтобы начало запроса не менялось и работал кэш промпта.

AgentLoop.run, один шаг:
1. запрос = system + trimForContext(repairHistory(history), maxChars), где
   maxChars = (contextWindow - (maxOutputTokens ?: 8192)).coerceAtLeast(4096) * 3.
2. Собрать поток; Text -> TextDelta, Reasoning -> ReasoningDelta.
3. LlmException с retryable, если в этой попытке ещё не было ни одной дельты: до 3 повторов с паузами 1, 2, 4 секунды (delay)
   и событием Retrying. Если дельты уже были или повторы кончились — исключение наружу.
4. Done -> сообщение ASSISTANT с text, reasoning, toolCalls, usage -> MessageCommitted.
5. Нет toolCalls -> Finished(COMPLETED), выход. finish_reason не используется для этого решения.
6. Есть toolCalls. Все readOnly -> выполнить параллельно (coroutineScope + async). Иначе выполнить все строго по порядку.
   Для не-readOnly сначала gate.approve(call); отказ -> результат "Пользователь отклонил действие", isError=true.
   Для каждого вызова ToolStarted перед запуском. Сообщения TOOL коммитить в порядке toolCalls, даже если параллельные
   завершились в другом порядке. У каждого вызова ровно один ответ с его toolCallId.
7. Шагов стало maxSteps -> Finished(MAX_STEPS).
CancellationException никогда не глотать.

trimForContext: длина сообщения = content + reasoning + сумма argumentsJson. Сначала у самых старых TOOL вне последних keepLast
заменить content на "[старый вывод удалён для экономии контекста]". Если этого мало — удалять с начала целые ходы: от сообщения USER
до следующего USER, не включая его. Последний ход не удалять. ASSISTANT с toolCalls никогда не отделяется от своих TOOL.
Если история и так помещается, вернуть её без изменений.

Тесты AgentLoopTest (FakeLlmClient отдаёт заготовленные ответы и запоминает запросы; runTest):
- plain_answer_finishes
- tool_result_is_sent_back: второй запрос содержит TOOL с нужным toolCallId
- readonly_calls_run_in_parallel: два инструмента с delay(1000) -> currentTime == 1000
- results_keep_call_order: первый медленнее второго, порядок сообщений прежний
- mixed_batch_is_sequential: write + read -> currentTime == 2000
- denied_call_returns_error_and_tool_is_not_executed
- readonly_does_not_ask_approval
- retries_then_succeeds: две ошибки 429, потом ответ; Retrying пришло 2 раза
- no_retry_after_first_delta; no_retry_on_401
- stops_at_max_steps
- cancellation_propagates
HistoryOpsTest: dangling_call_gets_error_result; complete_history_is_unchanged; trims_old_tool_output_first;
  drops_whole_turns_only; last_turn_is_never_dropped; small_history_is_same_instance
SystemPromptTest: includes_agents_md; truncates_long_agents_md; same_input_same_output

Критерии: bash scripts/check.sh :core:test -> CHECK OK.
Закончи: коммит "feat(core): agent loop with parallel tools and approvals", PROGRESS.md, остановись.
```

## Этап 5. Room, DataStore, шифрование ключей

**Создать в `:app`:** `data/db/*`, `data/settings/*`, `data/ChatRepository.kt`, `data/ProviderRepository.kt`, `PocketCodeApp.kt`, `test/.../MappersTest.kt`. **В `:core`:** в `agent/AgentRunner.kt` пока только `SessionInfo`, `RunConfig`, `ChatStore`, `RunConfigSource`. **Изменить:** манифест (`android:name=".PocketCodeApp"`).

**Промпт:**

```text
Проект ~/projects/pocketcode. Прочитай PLAN.md (1.4, 2.7-2.9) и PROGRESS.md. Выполни ТОЛЬКО этап 5.
Entities и Daos перенеси дословно. Сверь через context7 Room 2.8 и DataStore Preferences.

- core/agent/AgentRunner.kt: пока только SessionInfo, RunConfig, ChatStore, RunConfigSource из 2.7. Сам класс AgentRunner — этап 6.
- AppDatabase: version = 1, exportSchema = true, три сущности. Имя файла "pocketcode.db". fallbackToDestructiveMigration НЕ использовать.
- Mappers.kt: MessageEntity.toModel(), ChatMessage.toEntity(sessionId: String) (seq = 0, реальный номер ставит ChatDao.append),
  ProviderEntity.toModel(), ProviderConfig.toEntity(apiKeyEncrypted: String?). toolCallsJson через ListSerializer(ToolCall.serializer()).
  Испорченный toolCallsJson -> пустой список, без падения. usage = null, если все три поля null.
- KeyCipher: AES/GCM/NoPadding, ключ "pocketcode_api_keys" в AndroidKeyStore, 256 бит. fun encrypt(plain: String): String,
  fun decrypt(encoded: String): String?. Результат base64(NO_WRAP) от iv + шифртекста. Ключ потерян или данные испорчены -> null.
- SettingsStore по 2.9: preferencesDataStore("settings"). Неизвестное значение enum -> значение по умолчанию. maxSteps в пределах 1..200.
- ProviderRepository: observeAll(): Flow<List<ProviderConfig>>, get(id), save(config, apiKey: String?) (null = оставить старый ключ,
  "" = удалить ключ), delete(id), hasKey(id): Boolean. Реализует RunConfigSource.load: порядок выбора — providerId, затем
  activeProviderId, затем первый. Нет ни одного -> IllegalStateException("Добавьте провайдера в настройках").
  Ключ есть, но не расшифровался -> IllegalStateException("Введите API-ключ заново в настройках провайдера").
  Пустой ключ разрешён: локальному серверу он не нужен.
- save: baseUrl обрезать trimEnd('/'); разрешены https:// и http:// только для localhost и 127.0.0.1, иначе IllegalArgumentException
  с русским текстом. extraBodyJson либо пуст (-> null), либо JSON-объект.
- ChatRepository: реализует ChatStore; плюс observeSessions, observeSession(id), observeMessages(id): Flow<List<ChatMessage>>,
  createSession(workspacePath, providerId): String (заголовок "Новый чат"), deleteSession(id).
- PocketCodeApp: Application с val container: AppContainer. AppContainer лениво создаёт базу, репозитории, SettingsStore, KeyCipher, OkHttpClient.
- res/xml/network_security_config.xml: cleartextTrafficPermitted=false в base-config, true для доменов localhost и 127.0.0.1.
  Подключи в манифесте, добавь разрешение INTERNET.

Тесты MappersTest (обычный JUnit, без Android-классов): assistant_with_two_tool_calls_roundtrip; tool_message_roundtrip;
  broken_tool_calls_json_gives_empty_list; null_usage_stays_null; provider_roundtrip.
Проверку baseUrl и extraBodyJson вынеси в чистую функцию validateProvider(config): ProviderConfig и проверь:
  http_remote_rejected; http_localhost_allowed; trailing_slash_removed; bad_extra_body_rejected.

Критерии: bash scripts/check.sh :core:test :app:testDebugUnitTest :app:assembleDebug -> CHECK OK;
файл app/schemas/dev.pocketcode.app.data.db.AppDatabase/1.json существует и добавлен в git.
Предупреждение KSP "cannot create an SQLite connection to verify the queries" в Termux допустимо, ошибка — нет.
Закончи: коммит "feat(app): Room, DataStore and encrypted API keys", PROGRESS.md, остановись.
```

## Этап 6. AgentRunner и Foreground Service

**Создать:** `service/AgentService.kt`, `service/AgentNotifications.kt`, `res/drawable/ic_agent.xml`, `core/test/.../AgentRunnerTest.kt`. **Изменить:** `core/agent/AgentRunner.kt`, `PocketCodeApp.kt`, `AndroidManifest.xml`, `strings.xml`.

**Промпт:**

```text
Проект ~/projects/pocketcode. Прочитай PLAN.md (1.4, 1.5, 2.6, 2.7) и PROGRESS.md. Выполни ТОЛЬКО этап 6.
Сверь через context7 требования к foreground service типа specialUse и ServiceCompat.startForeground.

AgentRunner (модуль :core, контракт 2.7):
- start: атомарно проверить, что запуска нет; running=true выставить ДО вызова onStart(); затем в scope: сохранить сообщение USER,
  если это первое сообщение сессии — rename первыми 40 символами текста в одну строку; загрузить конфиг и историю; вызвать loop.run.
  Пустой text (после trim) -> false.
- TextDelta/ReasoningDelta дописывают liveText/liveReasoning. MessageCommitted: сначала store.append, потом сброс live-полей
  и удаление завершённого вызова из activeTools.
- подтверждения: AUTO -> сразу true. ASK -> pendingApproval и ожидание CompletableDeferred. resolveApproval с чужим callId игнорировать.
- cancel(): отменяет корутину. В finally под NonCancellable: если liveText не пуст, сохранить его как ASSISTANT с припиской
  "\n\n[остановлено]"; сбросить состояние; running=false. todos сессии сохраняются.
- ошибки: LlmException, IllegalStateException и IOException -> state.error с текстом. Неизвестное исключение -> "Внутренняя ошибка: <класс>".
- Finished(MAX_STEPS) -> notice "Достигнут предел шагов. Напишите «продолжай», чтобы агент работал дальше".
- Retrying -> notice "Повтор запроса N: причина". Следующая дельта убирает notice.
- рабочая папка не существует и не создаётся -> error "Нет доступа к папке <путь>. Выдайте доступ к файлам в настройках".

AgentService : LifecycleService:
- onStartCommand всегда сначала вызывает ServiceCompat.startForeground, тип FOREGROUND_SERVICE_TYPE_SPECIAL_USE при SDK_INT >= 34, иначе 0.
  Действие ACTION_STOP -> runner.cancel(). Возврат START_NOT_STICKY.
- собирает runner.state; когда running=false -> stopForeground(STOP_FOREGROUND_REMOVE) и stopSelf(). Если в onStartCommand
  running уже false — то же самое сразу.
- PARTIAL_WAKE_LOCK "PocketCode:agent" держится, пока сервис жив; освобождается в onDestroy.
- уведомление обновлять не чаще раза в секунду и только при смене текста: "Думает", "Выполняет: <инструмент>", "Ждёт подтверждения: <инструмент>".
  Кнопка "Стоп" (PendingIntent с FLAG_IMMUTABLE), нажатие открывает MainActivity. Канал "agent", IMPORTANCE_LOW.
- отдельный канал "approval", IMPORTANCE_HIGH: одно уведомление, когда появилось pendingApproval; снимается после ответа.

Манифест: FOREGROUND_SERVICE, FOREGROUND_SERVICE_SPECIAL_USE, WAKE_LOCK, POST_NOTIFICATIONS, REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
MANAGE_EXTERNAL_STORAGE, READ_EXTERNAL_STORAGE и WRITE_EXTERNAL_STORAGE с maxSdkVersion=29, android:requestLegacyExternalStorage=true.
service: exported=false, foregroundServiceType=specialUse, property android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE =
"Runs a user-started AI coding agent until the task is finished or stopped".

AppContainer: scope = CoroutineScope(SupervisorJob() + Dispatchers.Default); AgentRunner один на приложение;
onStart = ContextCompat.startForegroundService.

Тесты AgentRunnerTest (in-memory ChatStore, FakeLlmClient, runTest):
- saves_user_then_assistant; second_start_returns_false; blank_text_returns_false; first_message_sets_title
- cancel_saves_partial_text; cancel_during_tool_leaves_repairable_history: следующий start отправляет ответ на каждый tool_call
- ask_mode_waits_and_approve_runs_tool; deny_does_not_run_tool; auto_mode_does_not_wait; foreign_call_id_is_ignored
- llm_error_goes_to_state_and_running_is_false; missing_provider_message_is_shown; max_steps_sets_notice

Критерии: bash scripts/check.sh :core:test :app:testDebugUnitTest :app:assembleDebug -> CHECK OK.
Закончи: коммит "feat: agent runner and foreground service", PROGRESS.md, остановись.
```

## Этап 7. Навигация, список чатов, настройки, выбор папки

**Создать:** `ui/AppNav.kt`, `ui/sessions/*`, `ui/settings/*`, `ui/folder/FolderPickerScreen.kt`, иконки `ic_{add,back,delete,folder,settings,send,stop,check}.xml`, `ui/chat/ChatScreen.kt` (рабочий просмотр истории). **Изменить:** `MainActivity.kt`, `Theme.kt`, `strings.xml`.

**Промпт:**

```text
Проект ~/projects/pocketcode. Прочитай PLAN.md (1.4, 1.5, 2.7-2.9) и PROGRESS.md. Выполни ТОЛЬКО этап 7.
Сверь через context7 navigation-compose и lifecycle-viewmodel-compose. Интерфейс: Material 3, телефон в руке, системная тёмная тема.

Общее: у каждого экрана один StateFlow<UiState> во ViewModel, экран собирает его через collectAsStateWithLifecycle.
ViewModel создаются фабрикой из AppContainer. Элементы нажатия не меньше 48dp. У иконок-кнопок есть contentDescription.
Учитывать системные панели и клавиатуру (WindowInsets, imePadding). Без карточек внутри карточек, градиентов и теней.

Маршруты: sessions (старт), chat/{sessionId}, settings, provider/{providerId} ("new" — создание), folder.
Результат выбора папки передаётся через savedStateHandle предыдущего экрана.

SessionsScreen: список (заголовок, имя папки, относительное время), кнопка нового чата, иконка настроек, удаление через меню строки
с подтверждением. Пустой список: одна строка объяснения и кнопка. Новый чат: если нет провайдера — открыть provider/new;
если нет доступа к файлам — карточка с кнопкой запроса; иначе открыть folder и создать сессию с выбранной папкой.

Доступ к файлам: API 30+ — Environment.isExternalStorageManager(), экран ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION с package:;
API 29 — обычный запрос READ/WRITE. Статус перечитывать в ON_RESUME.

FolderPickerScreen: старт из settings.lastWorkspace (папку создать, если её нет), путь сверху, строка "..", только папки по алфавиту,
скрытые не показывать, "Создать папку" (имя без "/" и не ".."), "Выбрать эту папку" сохраняет lastWorkspace. Чтение папок в Dispatchers.IO.
Выше /storage/emulated/0 не подниматься. listFiles() == null -> текст "Нет доступа", без падения.

SettingsScreen: провайдеры (активный отмечен, нажатие делает активным, отдельная кнопка правки), режим подтверждений ASK/AUTO
с пояснением риска AUTO, предел шагов (1..200), доступ к файлам, уведомления (API 33+), отключение оптимизации батареи
(ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS), версия приложения.

ProviderEditScreen: шаблоны-чипы заполняют поля:
  DeepSeek: https://api.deepseek.com/v1, модель вводит пользователь, echoReasoning=true
  OpenAI: https://api.openai.com/v1
  Локальный llama.cpp: http://127.0.0.1:8080/v1, contextWindow 4096, parallelToolCalls=false
Поля: название, base URL, модель, API-ключ (скрыт; при правке подсказка "оставьте пустым, чтобы не менять", отдельная кнопка "Удалить ключ"),
контекст, максимум ответа, температура, два переключателя, дополнительный JSON. Ошибки validateProvider показывать под полем.
Кнопка "Проверить": запрос без инструментов с сообщением "Reply with OK" через LlmClient; показать начало ответа или текст ошибки.
Первый сохранённый провайдер становится активным. Экран с ключом: FLAG_SECURE, снимать при уходе.

ChatScreen на этом этапе: заголовок сессии и список сохранённых сообщений простым текстом. Без поля ввода и без неработающих кнопок.

Критерии: bash scripts/check.sh :app:testDebugUnitTest :app:assembleDebug -> CHECK OK. bash scripts/install.sh.
Попроси пользователя пройти список и сообщить результат:
1) добавить провайдера, нажать "Проверить", увидеть ответ; 2) перезапустить приложение — провайдер на месте;
3) выдать доступ к файлам; 4) создать чат в новой папке; 5) повернуть экран на форме провайдера — введённое не пропало;
6) удалить чат. При ошибке попроси текст или скриншот.
Закончи: коммит "feat(ui): sessions, providers, settings, folder picker", PROGRESS.md, остановись.
```

## Этап 8. Экран чата и проверка всего приложения

**Создать:** `ui/chat/ChatViewModel.kt`, `ui/chat/MessageItem.kt`, `ui/chat/MarkdownText.kt`, `app/test/.../MarkdownTest.kt`. **Изменить:** `ui/chat/ChatScreen.kt`, `strings.xml`, `README.md`.

**Промпт:**

```text
Проект ~/projects/pocketcode. Прочитай PLAN.md (1.4, 1.5, 2.6, 2.7) и PROGRESS.md. Выполни ТОЛЬКО этап 8.

ChatViewModel: объединяет сообщения Room, runner.state (только своей сессии) и todos. Живой текст отдаёт не чаще раза в 60 мс (sample),
последнее значение не терять. sealed interface ChatAction: Send(text), Stop, Approve(callId), Deny(callId), DismissError.

ChatScreen:
- верхняя панель: назад, заголовок, имя папки; вторая строка: "вход N · выход M · кэш K%" (суммы сессии; кэш = cached / prompt, при 0 не показывать).
- LazyColumn с key = message.id. Прокрутка следует за ответом, только если пользователь у конца списка; иначе кнопка "Вниз".
- USER — блок с фоном; ASSISTANT — текст во всю ширину без пузыря. Размышления свёрнуты под "Размышления".
- вызов инструмента и его результат — одна строка: имя, главный аргумент (path, command или pattern), состояние (идёт, готово, ошибка).
  Нажатие раскрывает аргументы и вывод моноширинным шрифтом; показывать первые 4000 символов и кнопку "Показать всё".
  Для edit_file показать old_string и new_string как удалённые и добавленные строки со знаками - и +.
- план: сворачиваемая строка "План: 2 из 5" над полем ввода, если список не пуст.
- подтверждение: панель над полем ввода с именем инструмента и ПОЛНОЙ командой или путём (прокрутка), кнопки "Отклонить" и "Разрешить".
- поле ввода до 6 строк; во время работы кнопка отправки превращается в "Стоп". Идёт запуск в другой сессии -> поле недоступно с пояснением.
- ошибка: полоса с текстом и кнопкой закрытия. Черновик переживает поворот (rememberSaveable).
- при первой отправке на API 33+ запросить POST_NOTIFICATIONS. Отказ не мешает работе.

MarkdownText: чистая функция parseMarkdown(text: String): List<MdBlock> (Paragraph, Heading, ListItem, Code(lang, text)) и отрисовка;
внутри строки: **жирный**, `код`. Незакрытый блок ``` во время стриминга показывать как код. Кнопка копирования у блока кода,
горизонтальная прокрутка. Весь текст можно выделить (SelectionContainer).
Тесты MarkdownTest: code_block_with_language; unclosed_code_block_is_code; heading_and_list; plain_text_single_paragraph;
  inline_markers_inside_code_are_literal.

README.md: что это, снимок возможностей, сборка в Termux (scripts/termux-setup.sh, check.sh, install.sh), настройка провайдера,
ограничения shell из 1.5, структура модулей, запасная сборка через GitHub Actions.

Критерии: bash scripts/check.sh :core:test :app:testDebugUnitTest :app:assembleDebug -> CHECK OK; bash scripts/install.sh.
Сквозная проверка вместе с пользователем (результат каждого пункта запиши в PROGRESS.md):
1) "Создай hello.txt с текстом Привет и покажи его" -> запрос подтверждения, файл виден в ~/storage/shared/<папка>;
2) "Замени Привет на Здравствуй" -> работает edit_file; 3) "Выполни ls -la и uname -a" -> вывод shell;
4) "Составь план из 3 шагов и выполни его" -> план меняется на экране; 5) задача на 5+ шагов, свернуть приложение, погасить экран на 3 минуты ->
агент закончил, уведомление менялось; 6) "Стоп" во время ответа -> текст сохранён, следующее сообщение работает без ошибки 400;
7) отклонить команду -> агент продолжает; 8) авиарежим -> понятная ошибка, приложение живо; 9) счётчики токенов растут.
Исправь найденное и повтори упавшие пункты.
Закончи: коммит "feat(ui): chat with streaming, approvals and plan", тег v0.1.0, PROGRESS.md, остановись. Ничего не публикуй в GitHub без разрешения.
```

**После MVP (не делать в этих этапах):** мост к Termux через `RUN_COMMAND` (даст агенту `git`, `python`, `node`), MCP, несколько агентов, подпись release-сборки.

---

# 4. Запуск с телефона через Termux

## 4.1. Один раз, вручную

1. Откройте в Chrome `developer.android.com/studio`, раздел **Command line tools only**, скачайте архив **Linux** (`commandlinetools-linux-…_latest.zip`) в «Загрузки». Не распаковывайте.
2. Настройки Android → Приложения → Termux → Батарея → **Без ограничений**.
3. Для разработчиков → включите **Отключить ограничения дочерних процессов** (если пункт есть). Иначе Android может убить Gradle.
4. Освободите память: закройте Arch/LXDE и `llama-server`. На диске нужно несколько гигабайт.

## 4.2. Перед каждой сессией

```bash
termux-wake-lock
cd ~/projects/pocketcode && opencode
```

`my-router/deepseek-v4.1-flash-1214` уже стоит моделью по умолчанию. Если на экране другая модель, выберите её через `/models`.

После работы: `./gradlew --stop; termux-wake-unlock`.

## 4.3. Стартовый промпт

Вставляйте один и тот же текст в **новую** сессию, пока не закончатся все 8 этапов:

```text
Ты исполняешь утверждённый план разработки Android-приложения PocketCode. Мы на телефоне в Termux (arm64), папка ~/projects/pocketcode.

1. Прочитай PLAN.md целиком. Потом PROGRESS.md, если он есть.
2. Найди первый незавершённый этап. Если PROGRESS.md нет — это этап 1. Выполни промпт этого этапа из раздела 3. Только один этап.
3. Если этап начат, но не закончен, посмотри git status и git log, продолжи с места остановки, готовое не переписывай.

Правила этого проекта важнее общих инструкций:
- Код пишешь ты сам. ~/local_coder.py не использовать, даже если этого требует ~/AGENTS.md.
- Дизайн и план утверждены: skills brainstorming и writing-plans не запускать, субагентов не создавать, вопросов по плану не задавать.
- Контракты раздела 2 и версии зависимостей не менять. Заглушки и TODO запрещены.
- Gradle только через scripts/check.sh, таймаут shell 600000 мс, первая сборка с background: true.
- Разрешаю: pkg install из scripts/termux-setup.sh, принятие лицензий Android SDK, загрузки sdkmanager с dl.google.com,
  зависимости Gradle с services.gradle.org, Google Maven, Maven Central и Gradle Plugin Portal, чтение GitHub через gh, context7.
- Не разрешаю без вопроса: git push, создание репозитория, другие сайты, удаление файлов вне ~/projects/pocketcode, чтение API-ключей.

Этап закончен, только когда ты запустил все команды из "Критериев" и увидел ожидаемый результат. Если одна ошибка не уходит после
3 попыток — остановись и покажи её точный текст.

В конце напиши коротко: какой этап сделан, вывод проверок, что мне проверить руками, номер следующего этапа. Затем остановись.
Начинай.
```

Если этап прервался, откройте OpenCode с `opencode -c` и напишите: `Продолжай текущий этап с места остановки`.

## 4.4. Если телефон не тянет сборку

Проект собирается и в GitHub Actions. После этапа 1 разрешите агенту создать репозиторий и выполнить `git push`, затем:

```bash
gh workflow run apk.yml && sleep 5 && gh run watch
gh run download --dir ~/storage/downloads/pocketcode-apk
```

Если системный установщик не ставит APK (Play Protect), включите «Отладку по Wi-Fi», выполните `adb pair` и `adb connect` с адресом с экрана и снова запустите `scripts/install.sh`.
