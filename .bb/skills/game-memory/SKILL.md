---
name: game-memory
description: "Исследовать память JVM, владение ресурсами и утечки клиента или сервера."
---

# game-memory

## Область и исходники

Различай heap JVM, нативную память и GPU-ресурсы. Для своей тестовой JVM применяй jcmd и JFR; записи храни вне Git. JFR нужно проверить в среде перед использованием.

- `client/src/main/kotlin/game/client/GameWindow.kt`
- `server/src/main/kotlin/game/server/GameTicker.kt`

## Проверка

Из корня репозитория с JDK 21 и Gradle Wrapper:

```powershell
.\gradlew.bat :client:test --tests '*LandscapeRenderTest'
```

Проверь фактический итог теста, отсутствие пропусков и относящийся к задаче результат. Inspector MCP (`game-inspector`) и Profiler MCP (`game-profiler`) проверены через BB на отдельной dev-копии: они работают только с изолированными сессиями, а неподдерживаемые команды мира явно возвращают `supported: false`.

## Profiler и JFR (проверено через BB)

`game-profiler` измеряет heap, GC-паузы, CPU и аллокации клиента и сервера и сохраняет JFR-файл с ограниченной записью; сводка читается JDK `jfr summary`. JFR-запись создаётся только в процессе профилирования и закрывается при `stop`. Показатели GPU (время, VRAM, draw calls) недоступны и отмечаются как отсутствующие.

Типичный сбой: Heap dump не измеряет VRAM, а работающий процесс может принадлежать пользователю.

