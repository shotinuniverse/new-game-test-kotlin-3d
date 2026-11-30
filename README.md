# new-game-test-kotlin-3d

Минимальный прототип сети для кооперативной 3D-RPG на Kotlin/JVM.

- `client` — окно LWJGL с демонстрационной 3D-сценой и проверка HTTP-соединения.
- `server` — Spring Boot-сервер, который отвечает `WELCOME` на `POST` с телом `HELLO`.
- `shared` — адрес маршрута и сообщения протокола.

Для запуска нужен JDK 21. Gradle Wrapper загрузит Gradle и зависимости при первом запуске.
Если JDK распакован локально в `.local`, укажи в каждом терминале путь к нему
через `JAVA_HOME`. Например, для JDK, использованного при проверке на Windows:

```powershell
$env:JAVA_HOME = (Resolve-Path '.local/jdk-21.0.13.1+2').Path
```

Чтобы открыть сцену без сервера и базы данных, выполни из корня проекта:

```powershell
.\gradlew.bat :client:run
```

В окне показаны куб, треугольник и пол. Клавиши W/S двигают камеру вперёд и назад,
A/D — в стороны, стрелки влево/вправо поворачивают её, Esc закрывает окно.
Нужна видеосистема с поддержкой OpenGL 2.1. На Linux команда запуска —
`sh ./gradlew :client:run`.

Для проверки HTTP-обмена отдельно запусти сервер. Перед его запуском задай подключение к PostgreSQL. По умолчанию используются
база `game` на `127.0.0.1:5432` и роль `postgres`. Пароль передаётся через
`GAME_DB_PASSWORD`. Его можно ввести в PowerShell скрытым запросом:

```powershell
$dbCredential = Get-Credential -UserName postgres -Message 'PostgreSQL game'
$env:GAME_DB_USER = $dbCredential.UserName
$env:GAME_DB_PASSWORD = $dbCredential.GetNetworkCredential().Password
```

Для другого сервера задай `GAME_DB_URL` в формате
`jdbc:postgresql://host:5432/game`. Flyway при запуске применяет миграции из
`server/src/main/resources/db/migration`. Первая миграция создаёт `users` с пятью
обязательными полями `VARCHAR(100)`. Первичный ключ — `username`.
Для создания таблицы роли нужны права DDL.

Из корня проекта запусти сервер в одном терминале:

```powershell
.\gradlew.bat :server:bootRun
```

Когда сервер запустится, во втором терминале запусти клиент:

```powershell
.\gradlew.bat :client:run --args="--connect"
```

Клиент отправит `POST` на `http://127.0.0.1:8080/game`, выведет результат
и завершится:

```text
Sent: HELLO
Received: WELCOME
```

Сервер принимает подключения только с этого компьютера. Для другого порта
передай серверу `--args=--server.port=8081`, а клиенту —
`--args="--connect http://127.0.0.1:8081/game"`.

На Linux используй `sh ./gradlew` вместо `.\gradlew.bat`.

`UserRepository` работает через JDBC и параметризованные SQL-запросы.
`create(User)` возвращает созданную запись, `get(username)` возвращает запись
или `null`, `update(User)` обновляет поля по неизменяемому `username`,
`delete(username)` удаляет запись. Два последних метода возвращают признак
найденной записи. Повторный `username` отклоняется первичным ключом БД.
Поле `password` пока хранится строкой согласно задаче прототипа.

Для проверки CRUD на локальной базе с заданным паролем выполни:

```powershell
$env:GAME_DB_INTEGRATION_TEST = 'true'
.\gradlew.bat :server:test
```

Тест создаёт пользователя со случайным именем, получает его, обновляет и удаляет.
Тестовая транзакция откатывается. При отсутствии `GAME_DB_INTEGRATION_TEST=true`
этот интеграционный тест пропускается.
