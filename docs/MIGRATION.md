# Миграция MiniDB → SQL

Инструкция для администратора HaswellCore. **Сначала сделайте полную копию
`plugins/iConomy/`** — см. [BACKUP.md](BACKUP.md).

## 1. Подготовьте дамп

```bash
python3 tools/import-mini.py plugins/iConomy/accounts.mini \
    --table iCo > import.sql
python3 tools/import-mini.py --self-test
```

`--table` должно совпадать с `System.Database.Table` в `Config.yml`.
Утилита экранирует кавычки, проверяет имя таблицы по whitelist и не пишет
в базу сама: дамп можно просмотреть перед применением.

## 2. Создайте базу и таблицу

Выберите тип в `Config.yml`:

```yaml
System:
  Database:
    Type: H2DB              # либо MySQL, SQLite, Postgre
    Table: iCo
    URL: h2:./plugins/iConomy/iConomy
    Username: sa
    Password: ""
```

При первом запуске с SQL-типом плагин сам выполнит
`resources/SQL/Core/Create-Table-<тип>.sql` и создаст таблицу `<Table>_transactions`.
Схема с `v7.15` включает nullable-колонку `uuid`; для уже существующих баз
выполняется `resources/SQL/Core/Migrate-Add-UUID.sql`.

## 3. Залейте балансы

```bash
# H2 / SQLite / MySQL / PostgreSQL — через штатный клиент СУБД
mysql -u root -p iCo < import.sql
```

Остановите сервер на время импорта: иначе плагин может перезаписать строки
из памяти. Если в базе уже есть счета, сначала проверьте дубликаты по
`username` (в схеме стоит `UNIQUE`).

## 4. Проверьте результат

1. Запустите сервер, выполните `/money` и `/money top`.
2. Сверьте несколько балансов с исходным `accounts.mini`.
3. Включите `System.Logging.Enabled: true` и убедитесь, что в
   `<Table>_transactions` появляются записи.

## 5. Откат

Верните `Type: MiniDB` и прежний `accounts.mini` из бэкапа. Формат файла не
менялся; с `v7.15` запись стала атомарной, но синтаксис строк совместим
со всеми версиями 7.x.

## Что НЕ переносится автоматически

- `InventoryDB` (деньги в `players/*.dat`) и `OrbDB` (опыт) не имеют
  SQL-дампа: сначала переведите сервер на MiniDB, затем следуйте инструкции.
- UUID в старых `accounts.mini` отсутствует; поле `uuid` в SQL останется
  `NULL` и заполнится при последующих созданиях счетов. Имена по-прежнему
  являются первичным бизнес-ключом.

## Что изменилось в v7.17

- URL старой базы в `System.Database.Conversion.URL` можно указывать и без
  `jdbc:`: префикс добавляется автоматически, как и для основной базы.
- `/money remove` на InventoryDB/OrbDB обнуляет физический носитель и ставит
  метку в `accounts.mini`; счёт не воскресает при входе игрока и не попадает в
  `/money top`. Явное `/money create <имя>` снимает метку.
- `/money status` принимает только `0` (видимый) и `1` (скрытый).
- Сторонние плагины могут отменять события через стандартный Bukkit
  `Cancellable`, а `HoldingsUpdate.setAmount()` корректно учитывает знак операции.

## Что изменилось в v7.18

- `tools/import-mini.py` теперь печатает канонические SQL-литералы: значения
  вроде `1_0` и ` 1 ` больше не попадают в дамп, а `status` остаётся целым.
  Перед импортом запустите `python3 tools/import-mini.py --self-test`.
- Схема базы не менялась; миграция с `v7.17` на `v7.18` сводится к замене JAR.
- Файлы `accounts.mini`, `Template.yml` и `players/*.dat` сохраняют прежний
  формат. Исправлены только порядок NBT-тегов, защита от частичной записи и
  работа с пробелами в ключах MiNiDB.
- Для `InventoryDB` физическая валюта теперь размещается только в слотах
  0..35: броня и offhand на новых ядрах больше не затрагиваются.
