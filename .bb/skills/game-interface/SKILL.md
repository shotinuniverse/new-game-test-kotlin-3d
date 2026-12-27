---
name: game-interface
description: "Разрабатывать игровой интерфейс и проверять его читаемость."
---

# game-interface

## Область и исходники

Прочитай notes/common_concept.md и ориентир notes/interface/heart-full.png. Интерфейс рисует герой; сохраняй изображения и иконки по правилам AGENTS.md. Сравни реальный кадр.

- `client/src/main/kotlin/game/client/Ui.kt`
- `client/src/test/kotlin/game/client/InventoryRenderTest.kt`

## Проверка

Из корня репозитория с JDK 21 и Gradle Wrapper:

```powershell
.\gradlew.bat :client:test --tests '*InventoryRenderTest'
```

Проверь фактический итог теста, отсутствие пропусков и относящийся к задаче результат. Inspector MCP (`game-inspector`) и Profiler MCP (`game-profiler`) проверены через BB на отдельной dev-копии: они работают только с изолированными сессиями, а неподдерживаемые команды мира явно возвращают `supported: false`.

Типичный сбой: Мелкие подписи нечитаемы на игровом разрешении или эскиз принимается за кадр.

