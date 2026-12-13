# Проверка на одной машине

Нужны JDK 17, Python 3.11+ и ffmpeg.

1. Bridge:

   ```bash
   cd bridge
   python3 -m venv .venv && .venv/bin/pip install -r requirements.txt
   BRIDGE_TOKEN=test CACHE_DIR=/tmp/syrradio-cache .venv/bin/uvicorn app.main:app --port 8790
   ```

2. Запусти `./gradlew runServer` в `mod/`. Сервер использует локальную папку
   `run-server/`. Для теста выставь параметры в `run-server/server.properties`.

   ```properties
   server-ip=127.0.0.1
   online-mode=false
   difficulty=peaceful
   gamemode=creative
   ```

   RCON при необходимости включается на порту 25575. В
   `run-server/config/syrradio-server.toml` задай `bridgeUrl = "http://127.0.0.1:8790"`
   и `bridgeToken = "test"`.

3. Запусти `./gradlew runClient` в `mod/` и подключись к `127.0.0.1:25565`
   через меню сетевой игры. Папка клиента — `run/`. Если вошёл под другим
   ником, подставь его вместо `Dev` в командах ниже. Выполни их сразу после
   входа через консоль сервера или RCON.

   ```text
   difficulty peaceful
   gamemode creative Dev
   op Dev
   ```

`runServer` и `runClient` запускают мод напрямую из классов без сборки JAR.
При каждом `runClient` параметры из [dev-client-options.txt](../../mod/dev-client-options.txt)
применяются к `options.txt` клиента. В файле сохранены отличия от стандартных
настроек Minecraft 1.20.1, включая положение ползунка «Музыка» на 10%.
Громкость радио регулируется отдельно. Остальные параметры берутся из
профиля клиента.

## Повторная проверка

После правок во время совместного теста перезапусти клиент игрока через
`runClient` в том же профиле, подключи его к тестовому серверу и оставь
игру открытой. Если проверяем интерфейс, верни игрока на экран радио.
Проверка в отдельном клиенте этот шаг не заменяет.

При изменении серверного кода сначала перезапусти сервер. Для правок
только на клиенте оставь сервер и bridge работать.

## Особенности

- быстрый вход (`-PjoinLocal`) использует `localhost` и иногда виснет на
  входе. Для сервера на `127.0.0.1` используй прямое подключение из меню;
- ffmpeg из Homebrew без libvorbis — bridge кодирует встроенным кодером,
  файлы вдвое больше и звучат хуже, для проверки годится.
