---
name: game-audio
description: "Изменять звуки, микширование и игровые звуковые события."
---

# game-audio

## Область и исходники

Сверь notes/sounds.md, отделяя список желаемых звуков от реализованных; проверь громкость, переключение и освобождение ресурсов.

- `client/src/main/kotlin/game/client/GameAudio.kt`
- `client/src/main/kotlin/game/client/AudioSettings.kt`

## Проверка

Из корня репозитория с JDK 21 и Gradle Wrapper:

```powershell
.\gradlew.bat :client:test --tests '*AudioSettingsTest' --tests '*RecordedSoundTest'
```

Проверь фактический итог теста, отсутствие пропусков и относящийся к задаче результат. Inspector MCP (`game-inspector`) и Profiler MCP (`game-profiler`) проверены через BB на отдельной dev-копии: они работают только с изолированными сессиями, а неподдерживаемые команды мира явно возвращают `supported: false`.

Типичный сбой: Тест настройки проходит, хотя нужное звуковое событие не вызывается в игре.

