---
name: game-items
description: "Менять предметы, инвентарь, каталог и торговлю."
---

# game-items

## Область и исходники

Проверяй серверный инвентарь, сделки и идемпотентность; для изменений каталога используй game-postgres и game-redis. Учитывай shopCache процесса поверх Redis.

- `shared/src/main/kotlin/game/shared/GameItems.kt`
- `server/src/main/kotlin/game/server/world/ShopCatalog.kt`

## Проверка

Из корня репозитория с JDK 21 и Gradle Wrapper:

```powershell
.\gradlew.bat :server:test --tests '*GameInventoryExchangeTest'
```

Проверь фактический итог теста, отсутствие пропусков и относящийся к задаче результат. Inspector MCP (`game-inspector`) и Profiler MCP (`game-profiler`) проверены через BB на отдельной dev-копии: они работают только с изолированными сессиями, а неподдерживаемые команды мира явно возвращают `supported: false`.

Типичный сбой: Удаление ключа Redis не сбрасывает каталог в памяти процесса.

