# PocketCode

Нативный Android-агент для разработки на смартфоне.

## Сборка в Termux

```bash
bash scripts/termux-setup.sh
bash scripts/check.sh :core:test
bash scripts/check.sh :app:assembleDebug
bash scripts/install.sh
```

## Запасная сборка

GitHub Actions, workflow `apk.yml` (запуск вручную).
