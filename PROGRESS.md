# PROGRESS

| Этап | Статус | Коммит | Заметки |
|---|---|---|---|
| 1. Инструменты Termux и пустой APK | готово | a70d3a4 | setup OK; :core:test CHECK OK; :app:assembleDebug CHECK OK; APK 37M установлен; пользователь подтвердил экран «PocketCode готов». Для termux-open включён allow-external-apps в ~/.termux/termux.properties |
| 2. Модели и стриминговый клиент | готово | см. git log | контракты 2.1-2.5; StreamAccumulator, OpenAiClient (OkHttp SSE); :core:test CHECK OK; grep import android пусто |
| 3. Инструменты агента | готово | см. git log | PathGuard, FileTools, SearchTools, ShellTool, TodoTool, ToolRegistry + 6 тестовых классов; :core:test CHECK OK; живых sleep 30 нет |
| 4. Цикл агента | готово | см. git log | AgentLoop (повторы 1/2/4с, параллельные readOnly, подтверждения), HistoryOps, SystemPrompt; :core:test CHECK OK (71 тест) |
| 5. Room, DataStore, шифрование ключей | готово | см. git log | Entities/Daos/AppDatabase, Mappers, KeyCipher, SettingsStore, Chat/ProviderRepository, AppContainer, network_security_config, AgentRunner-контракты; :core:test :app:testDebugUnitTest :app:assembleDebug CHECK OK; schema 1.json создан |
| 6. AgentRunner и Foreground Service | готово | см. git log | AgentRunner (ASK/AUTO, отмена с сохранением части текста, ошибки, уведомления) + AgentRunnerTest; AgentService specialUse, wake lock, каналы agent/approval, ic_agent; AppContainer.runner; :core:test :app:testDebugUnitTest :app:assembleDebug CHECK OK |
| 7. Навигация, список чатов, настройки, выбор папки | готово | см. git log | AppNav, Sessions/Settings/ProviderEdit/FolderPicker/ChatScreen-превью, иконки, ViewModel+StateFlow; :app:testDebugUnitTest :app:assembleDebug CHECK OK; APK установлен, пользователь проверил список 1-6 — «вроде норм», окна диалога ещё нет (этап 8) |
| 8. Экран чата и проверка всего приложения | готово | см. git log, тег v0.1.0 | ChatViewModel (live-текст sample 60мс, Room+runner+todos), ChatScreen (стриминг, подтверждения, план, «Вниз», черновик), MessageItem, MarkdownText+MarkdownTest, README; :core:test :app:testDebugUnitTest :app:assembleDebug CHECK OK; APK установлен, сквозная проверка с пользователем — «все работает» (файлы, shell, план, подтверждения, стриминг; запуск других приложений/выключение экрана Android не разрешает) |
