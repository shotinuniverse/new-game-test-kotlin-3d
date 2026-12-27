---
name: game-network
description: "Менять обмен клиента и сервера и совместимость протокола."
---

# game-network

## Область и исходники

Сопоставь сериализацию, версию и обработку на обеих сторонах; обмен `/game` реализован через HTTP. Изолируй сервер и токены при тестах.

- `shared/src/main/kotlin/game/shared/GameProtocol.kt`
- `client/src/main/kotlin/game/client/ServerLink.kt`

## Проверка

Из корня репозитория с JDK 21 и Gradle Wrapper:

```powershell
.\gradlew.bat :shared:test --tests '*GameProtocolTest' :client:test --tests '*ServerLinkTest'
```

Проверь фактический итог теста, отсутствие пропусков и относящийся к задаче результат. Inspector MCP (`game-inspector`) и Profiler MCP (`game-profiler`) проверены через BB на отдельной dev-копии: они работают только с изолированными сессиями, а неподдерживаемые команды мира явно возвращают `supported: false`.

Типичный сбой: Клиент и сервер используют разные версии или формат команды.

