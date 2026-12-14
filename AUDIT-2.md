# Второй повторный аудит кода iConomy (перед релизом `v7.14`)

Повторно проверены все 83 Java-файла `src/`, SQL/YAML-ресурсы, команды,
шаблоны, хранилища, NBT, генератор release notes и CI. Ниже — найденные
проблемы, способ исправления и результат. Приоритет: P0 — крах/порча данных,
P1 — неверное поведение и потеря операций, P2 — устойчивость к битым
конфигурациям и сообщениям.

| # | Приоритет | Ошибка (где) | Как решено | Статус |
|---|---|---|---|---|
| 1 | P0 | Неизвестный `System.Database.Type` считался SQL (`Database.isSQL()`), хотя `getType()` возвращал `MiniDB`, а `getDatabase()` отдавал `null`: плагин включался с нерабочей БД | `isSQL()`, `getDatabase()`, `getTransactionDatabase()` и `getInventoryDatabase()` приведены к одному enum-источнику `getType()`; неизвестный тип теперь последовательно работает как MiniDB | исправлено |
| 2 | P1 | Геттеры `Constants.Nodes` напрямую приводили значения YAML к `Boolean/Integer/Double/List`: любая опечатка в `Config.yml` давала `ClassCastException` | безопасное приведение через `instanceof Number`, `Boolean.parseBoolean`, числовой парсинг с дефолтами и преобразование списка в `List<String>` | исправлено |
| 3 | P1 | `Common.matches()` падал на `null`; `Common.extract()` молча терял ошибки записи конфигов; `resourceToString()` читал SQL/platform default charset | null-проверка, предупреждения в логгер плагина, явный `UTF-8` при чтении ресурсов | исправлено |
| 4 | P1 | `Messaging.argument/parse/colorize` падали на `null` и на массиве `points` короче `arguments`; `Template.set()` не очищал аргументы, из-за чего значения прошлой команды попадали в следующее сообщение | null-безопасность, ограничение цикла `Math.min(...)`, `arguments.clear()` в обоих `set()` | исправлено |
| 5 | P1 | `Parser` при аргументе вида `+amount:` клал ключ `amount:` вместо `amount`; не проверял `null` `message_split` и пустые секции | отдельные `variableKey()`/`variableDefault()`, проверки `message_split == null` и `section.isEmpty()` | исправлено |
| 6 | P1 | `onCommand()` ловил только `InvalidUsage`: любая `RuntimeException` сыпала игроку stack trace; `iConomy.format(String)` через `Accounts.get()` молча создавал счёт | добавлен `catch (RuntimeException)` с логом и коротким сообщением; `format(String)` работает через `new Holdings(...)` без создания | исправлено |
| 7 | P1 | `Accounts.get(String)` сам создавал отсутствующий аккаунт; `/money top` вызывал его для каждого имени | `get()` теперь только возвращает объект счёта; `Queried.topAccounts()` использует `new Account(...)` | исправлено |
| 8 | P1 | `/money top` и `accountList()` дублировали имена из `.dat`, онлайн-игроков и индексов MiniDB; SQL-запрос терял счета с `status IS NULL`, а `null` из `ResultSetHandler` ронял обход | `LinkedHashSet` для дедупликации, `(status IS NULL OR status <> 1)`, защита `total == null` | исправлено |
| 9 | P1 | InventoryDB/OrbDB не видели онлайн-игрока без `players/*.dat`; `getStatus()` разыменовывал отсутствующий `status`; `/money remove` оставлял физические деньги/опыт; битая запись MiniDB роняла purge | онлайн-игрок учитывается в `hasAccount/getBalance/getStatus/setBalance/removeAccount`; безопасные `argumentDouble/argumentInt`; удаление обнуляет инвентарь/опыт | исправлено |
| 10 | P1 | `Transactions.insert()` при `Logging.Enabled: true` ничего не писал на SQL-бэкендах; в MiniDB индексом были секунды, поэтому операции за одну секунду перезаписывались; время хранилось в секундах | общая таблица `<Table>_transactions` для H2/SQLite/MySQL/PostgreSQL, `INSERT` через `QueryRunner`, `UUID` как первичный ключ, время в миллисекундах | исправлено |
| 11 | P1 | `Queried.setBalance()` писал журнал только при создании счёта; `/money give/take/set` и `/money pay` не оставляли записей; OrbDB-проценты логировались дважды | единый `setBalance(..., where, log)`, `setBalanceQuietly()` для переводов/процентов, `logBalanceChange()` после успешной записи, `logPayment()` для списания и зачисления | исправлено |
| 12 | P1 | `NBTOutputStream` писал длину строки и имени тега через `writeShort()` без проверки: строки длиннее 65535 байт превращали `players/*.dat` в нечитаемый файл | проверка `bytes.length > 0xFFFF` с `IOException`; добавлен негативный тест в `tools/NBTSelfTest.java` | исправлено |
| 13 | P2 | `Manager` писал ошибки через отдельный `Logger.getLogger("FileManager")`, минуя логгер плагина | ошибки идут через `Common.warn/Common.error` с префиксом `[iCo/FileManager]` | исправлено |
| 14 | P2 | `Common.formatted()` и форматтеры размеров уже были защищены, но контракт CI не проверял новые инварианты БД, конфигурации, транзакций, парсера и NBT | в `.github/scripts/check-compatibility.sh` добавлены 13 проверок и удалена устаревшая проверка `variables.length > 1` | исправлено |

## Проверки

- `javalang`: синтаксический разбор всех 83 файлов `src/` и `tools/NBTSelfTest.java`.
- `python3 -m py_compile .github/scripts/release-notes.py`, `bash -n` для shell-скриптов.
- `.github/scripts/check-compatibility.sh`: **0 DRIFT / 2 WARN**.
- CI на JDK 8: `mvn package`, проверка состава JAR, расширенный `NBTSelfTest` (Forge-теги, битые длины, слишком длинная строка), публикация только `iConomy-v7.14.jar`.
- Формат release notes сохранён: `### Внесённые изменения`, только пронумерованные описания без категорий, `---`, `### Установка`, 4 шага подряд.

## Известные разрывы интеграции

- LWC по-прежнему выбирает адаптер `com.iCo6.*` для `main: com.iCo.iConomy`; пакета нет.
- iConomy не регистрирует Vault `Economy`.
- Оба пункта зафиксированы в [COMPATIBILITY.md](COMPATIBILITY.md), выводятся как `WARN` и релиз не блокируют.
- Живого сервера HaswellCore в окружении нет: проверка статическая плюс компиляция и самопроверки CI на JDK 8.

Оба разрыва закрыты в `v7.15`: см. [PORTING.md](PORTING.md). Проверка контракта
теперь требует наличия `VaultBridge` и обёрток `com.iCo6.*` и выдаёт
`0 DRIFT / 0 WARN`.
