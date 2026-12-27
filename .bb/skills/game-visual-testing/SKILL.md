---
name: game-visual-testing
description: "Проверять визуальные изменения кадрами игрового рендера."
---

# game-visual-testing

## Область и исходники

Сравни кадры при одинаковых камере, времени, погоде, разрешении и драйвере; проверяй наличие реальных кадров и отсутствие пропуска теста. Генерация изображения не заменяет игровой кадр.

- `client/src/test/kotlin/game/client/LandscapeRenderTest.kt`
- `client/src/test/kotlin/game/client/InventoryRenderTest.kt`

## Проверка

Из корня репозитория с JDK 21 и Gradle Wrapper:

```powershell
.\gradlew.bat :client:test --tests '*LandscapeRenderTest'
```

Проверь фактический итог теста, отсутствие пропусков и относящийся к задаче результат. Inspector MCP (`game-inspector`) и Profiler MCP (`game-profiler`) проверены через BB на отдельной dev-копии: они работают только с изолированными сессиями, а неподдерживаемые команды мира явно возвращают `supported: false`.

## Inspector MCP (проверено через BB)

Сессия создаётся `launch(timeout_seconds,width,height,time_of_day_ms,weather,redis_enabled)` и возвращает `sessionId`; позиция спавна фиксирована, а время и погода заморожены на запуске. Доступны `status`, `screenshot`, `camera`, `reset_camera`, `errors`, `stop`. `screenshot` снимает PNG после готовности ближних чанков и возвращает путь, номер кадра и `chunksReady`; неверный ID и таймаут дают ошибку, повторный `stop` возвращает `alreadyStopped`. Команды `inspect_entity`, `inspect_inventory`, `teleport`, `spawn_npc`, `give_item`, `set_time`, `set_weather`, `reload_shaders` проверены как явно неподдерживаемые (`supported: false`). Управление существует только в отдельной инструментированной dev-копии и отсутствует в обычной сборке.

Типичный сбой: PNG сравнивают при разных камере, времени, погоде или разрешении; либо ожидают неподдерживаемую команду мира.

Типичный сбой: Тест пропущен в headless-среде или сравниваются разные состояния сцены.

