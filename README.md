# new-game-test-kotlin-3d

Минимальный прототип сети для кооперативной 3D-RPG на Kotlin/JVM.

- `client` — консольный HTTP-клиент на стандартном API Java.
- `server` — Spring Boot-сервер, который отвечает `WELCOME` на `POST` с телом `HELLO`.
- `shared` — адрес маршрута и сообщения протокола.

Для запуска нужен JDK 21. Gradle Wrapper загрузит Gradle и зависимости при первом запуске.
Если JDK распакован локально в `.local`, укажи в каждом терминале путь к нему
через `JAVA_HOME`. Например, для JDK, использованного при проверке на Windows:

```powershell
$env:JAVA_HOME = (Resolve-Path '.local/jdk-21.0.13.1+2').Path
```

Из корня проекта запусти сервер в одном терминале:

```powershell
.\gradlew.bat :server:bootRun
```

Когда сервер запустится, во втором терминале запусти клиент:

```powershell
.\gradlew.bat :client:run
```

Клиент отправит `POST` на `http://127.0.0.1:8080/game`, выведет результат
и завершится:

```text
Sent: HELLO
Received: WELCOME
```

Сервер принимает подключения только с этого компьютера. Для другого порта
передай серверу `--args=--server.port=8081`, а клиенту —
`--args=http://127.0.0.1:8081/game`.

На Linux используй `sh ./gradlew` вместо `.\gradlew.bat`.
