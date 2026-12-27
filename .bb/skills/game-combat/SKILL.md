---
name: game-combat
description: "Изменять боевые правила, удары и синхронизацию событий."
---

# game-combat

## Область и исходники

Сопоставь общие правила, авторитетную симуляцию, клиентскую обратную связь и документы механик. Проверяй повторные команды и порядок событий.

- `shared/src/main/kotlin/game/shared/CombatRules.kt`
- `server/src/main/kotlin/game/server/world/MeleeCombatSystem.kt`

## Проверка

Из корня репозитория с JDK 21 и Gradle Wrapper:

```powershell
.\gradlew.bat :shared:test --tests '*CombatRulesTest' :server:test --tests '*GameCombatExchangeTest'
```

Проверь фактический итог теста, отсутствие пропусков и относящийся к задаче результат. Inspector MCP (`game-inspector`) и Profiler MCP (`game-profiler`) проверены через BB на отдельной dev-копии: они работают только с изолированными сессиями, а неподдерживаемые команды мира явно возвращают `supported: false`.

Типичный сбой: Визуальное попадание принимается за подтверждённый сервером урон.

