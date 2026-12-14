# Конфигурация iConomy

Файлы создаются в `plugins/iConomy/` при первом запуске: `Config.yml` и
`Template.yml`. Значения читаются `com.iCo.Constants.Nodes`; начиная с `v7.14`
приведение типов безопасное: опечатка или строка вместо числа больше не роняет
плагин `ClassCastException`.

## `Config.yml`

| Путь | Назначение |
|---|---|
| `System.Permissions.Use.Holdings` | требовать право на просмотр баланса |
| `System.Default.Currency.Major` / `Minor` | названия валюты в единственном/множественном числе |
| `System.Default.Account.Holdings` | стартовый баланс |
| `System.Default.Account.MultiWorld` | мультимирные счета |
| `System.Formatting.Minor`, `Seperate`, `Single` | формат дробной части |
| `System.Logging.Enabled` | журнал транзакций |
| `System.Purging.Enabled` | чистка счетов со стартовым балансом при старте (по умолчанию `false`) |
| `System.Interest.Enabled`, `Online`, `Announce.Enabled` | проценты, только онлайн, оповещение |
| `System.Interest.Interval.Seconds` | период начисления |
| `System.Interest.Amount.Percent` / `Percentage` | процент (поддерживаются оба ключа) |
| `System.Interest.Amount.Cutoff`, `Minimum`, `Maximum` | ограничения начисления |
| `System.Database.Type` | `MiniDB`, `InventoryDB`, `OrbDB`, `H2DB`, `MySQL`, `SQLite`, `Postgre` |
| `System.Database.Conversion.URL` | URL старой базы; префикс `jdbc:` добавляется автоматически |
| `System.Database.Table` | имя SQL-таблицы; проходит whitelist-валидацию |
| `System.Database.URL`, `Username`, `Password` | параметры JDBC |
| `System.Database.MajorItem`, `MinorItem` | материалы «физических» денег |
| `System.Database.Conversion.*` | импорт из старой базы 5.x/6.x |

### Материалы вместо числовых ID

До `v7.15` в конфиге были `MajorItem: 266` и `MinorItem: 265`. Теперь:

```yaml
MajorItem: GOLD_INGOT
MinorItem: IRON_INGOT
```

Поддерживаются и старые числа, и имена вида `minecraft:gold_ingot` (префикс
отбрасывается). Это убирает зависимость от числовых ID предметов, удалённых в
Bukkit 1.13+. Офлайн-NBT `players/*.dat` понимает оба вида `id`: числовой
`ShortTag` (1.7.10) и строковый `StringTag` (1.13+).

### Журнал транзакций

- `MiniDB` / `InventoryDB` / `OrbDB` → `transactions.mini`, ключ записи — `UUID`;
- SQL → таблица `<System.Database.Table>_transactions`, создаётся автоматически;
- схема счетов с `v7.15` содержит nullable-колонку `uuid`, для существующих баз
  выполняется `Migrate-Add-UUID.sql`;
- имя таблицы журнала всегда `<System.Database.Table>_transactions`: и создание,
  и запись используют один `safeTableName()`.

## `Template.yml`

Все сообщения плагина. Узел `interest.announcement` используется, если включено
`System.Interest.Announce.Enabled`. `Template.update()` добавляет только
отсутствующие узлы и не затирает правки администратора.

## `plugin.yml`

`main: com.iCo.iConomy`, `api-version: 1.13`, `softdepend: [Vault]`.
Ключ `api-version` игнорируется ядром 1.7.9 и читается современными
Spigot/Paper. Vault необязателен: если плагин отсутствует, мост `Economy`
просто не регистрируется.
