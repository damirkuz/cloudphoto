# cloudphoto

Kotlin-приложение для фотоальбомов в Yandex Object Storage. CLI и HTTP-сервис используют одно ядро и видят одни и те же альбомы. Ключи объектов содержат UUID v7, поэтому имена могут повторяться.

## Запуск

Нужны JDK 17 и два бакета. В приватном хранятся имена альбомов (`albums/{id}`) и фотографий (`photos/{albumId}/{photoId}`). В публичном доступны файлы по пути `photos/{photoId}`. Для прямых ссылок настройте HTTPS на домене с именем публичного бакета.

Задайте в окружении `META_BUCKET`, `PHOTOS_BUCKET`, `AWS_ACCESS_KEY_ID` и `AWS_SECRET_ACCESS_KEY`. Для HTTP-сервиса также задайте `PUBLIC_BASE` с адресом публичного бакета, например `https://photos.example.org`. Порт сервиса задаёт `PORT`, по умолчанию 8080. Регион — `ru-central1`, точка входа — `https://storage.yandexcloud.net`.

```sh
./gradlew test :cli:installDist :service:installDist
./cloudphoto --help
./cloudphoto --add-album "Времена года"
./cloudphoto --list-albums
```

Сохраните идентификатор из первого столбца в переменной `ALBUM_ID`. Для удаления снимка так же задайте `PHOTO_ID`.

```sh
./cloudphoto --add-photo "$ALBUM_ID" "Осень" ./autumn.jpg
./cloudphoto --list-photos "$ALBUM_ID"
./cloudphoto --delete-photo "$ALBUM_ID" "$PHOTO_ID"
./cloudphoto --delete-album "$ALBUM_ID"
```

Команды списков выводят строки с полями через табуляцию. При ошибке CLI пишет в stderr и возвращает ненулевой код. Удаление альбома удаляет также все его снимки.

## HTTP

Локальный запуск после сборки — `service/build/install/service/bin/service`. Для Yandex Serverless Containers выполните из корня `docker build --platform linux/amd64 -t cloudphoto .` после `:service:installDist`. Передавайте параметры в окружение контейнера при запуске. Не добавляйте ключи в Dockerfile или Git.

| Метод | Путь | Тело запроса | Успех |
|---|---|---|---|
| POST | `/albums` | `{"name":"Осень"}` | 201 |
| GET | `/albums` | — | 200 |
| POST | `/albums/{id}/photos` | `{"photo":"Лес","url":"https://example.org/forest.jpg"}` | 201 |
| GET | `/albums/{id}/photos` | — | 200 |
| DELETE | `/albums/{id}/photos/{photo_id}` | — | 204 |
| DELETE | `/albums/{id}` | — | 204 |

Для POST используйте `Content-Type: application/json`. Списки сортируются по имени. Ошибки возвращаются в объекте `error` с полями `code` и `message`. Сервис скачивает JPEG до 12 МиБ по прямым HTTP(S)-ссылкам на публичные IPv4-адреса через порты 80 и 443. Перенаправления отключены.

**Учебный сервис без встроенной авторизации.** При открытом вызове каждый, кто знает адрес API, может изменить или удалить данные. Для демонстрации используйте только тестовые изображения. Для личного архива ограничьте вызов на уровне платформы.
