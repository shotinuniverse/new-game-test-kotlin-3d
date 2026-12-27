---
name: game-persistence
description: "Менять сохранение состояния, миграции и репозитории игры."
---

# game-persistence

## Область и исходники

Изучи game-postgres и game-redis, проверь миграции на отдельной базе и влияние сохранения на кэш. Не выводи игровые данные и секреты.

- `server/src/main/kotlin/game/server/WorldPersistence.kt`
- `server/src/main/resources/db/postgresql/V21__session_expiry.sql`

## Проверка

Из корня репозитория с JDK 21 и Gradle Wrapper:

```powershell
.\gradlew.bat :server:test --tests '*GamePersistenceExchangeTest'
```

Проверь фактический итог теста, отсутствие пропусков и относящийся к задаче результат. Inspector MCP (`game-inspector`) и Profiler MCP (`game-profiler`) проверены через BB на отдельной dev-копии: они работают только с изолированными сессиями, а неподдерживаемые команды мира явно возвращают `supported: false`.

Типичный сбой: Успешный тест H2 не подтверждает миграцию PostgreSQL.

