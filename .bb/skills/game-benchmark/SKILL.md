---
name: game-benchmark
description: "Снимать воспроизводимые замеры кадров и сравнивать производительность."
---

# game-benchmark

## Область и исходники

Разделяй прогрев и измерение, сохраняй повторения, p50/p95/p99 в миллисекундах, режим синхронизации и конфигурацию системы. Profiler MCP (`game-profiler`) проверен через BB; его реальные инструменты: `start`, `stop`, `summary`, `compare`.

- `client/src/test/kotlin/game/client/LandscapeRenderTest.kt`
- `client/src/test/kotlin/game/client/FrameCostTest.kt`

## Проверка

Из корня репозитория с JDK 21 и Gradle Wrapper:

```powershell
.\gradlew.bat :client:test --tests '*LandscapeRenderTest'
```

Проверь фактический итог теста, отсутствие пропусков и относящийся к задаче результат. Inspector MCP (`game-inspector`) и Profiler MCP (`game-profiler`) проверены через BB на отдельной dev-копии: они работают только с изолированными сессиями, а неподдерживаемые команды мира явно возвращают `supported: false`.

## Profiler MCP (проверено через BB)

Профилирование привязано к `sessionId` Inspector: `start(session_id, max_duration_seconds, jfr_enabled)` запускает ограниченную запись, `stop(session_id)` завершает её досрочно, `summary(recording_id)` читает JSON, `compare(first,second)` сравнивает две записи. В JSON есть время кадра p50/p95/p99 и FPS, компиляция чанков, heap, GC-паузы, CPU, аллокации, время шага симуляции сервера, счётчики Redis hits/misses/errors/writes, метаданные ревизии/GPU/разрешения/VSync и JFR-сводка. GPU-время, VRAM и число вызовов недоступны и явно помечены; CPU-время не выдаётся за GPU. Запись переживает повтор, но сравнение допустимо только при совпадающих сцене, камере и окружении.

Типичный сбой: Средний FPS скрывает пики; benchmark без swap не равен работе клиента.

