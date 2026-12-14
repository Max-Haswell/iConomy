# Анализ плагина iConomy 7.1

**Дата анализа:** 2026-12-14
**Ветка:** `arena/3a7abda5-iconomy` (от `289b5ea`, база `7.1`)
**Репозиторий:** `Max-Haswell/iConomy`
**Последний коммит:** 22.03.2015 — т.е. коду ~11.5 лет, история состоит из одного коммита-импорта.

---

## 1. Краткий вердикт

Это классический Bukkit-плагин экономики 2011–2015 годов: ядро счетов, балансов, переводов, команд `/money`, собственных событий и нескольких бэкендов хранения. Код рассчитан на исторический контекст (CraftBukkit 1.7.9 / Java 6; работоспособность в рантайме не проверялась), но **в текущем виде непригоден ни для production-сервера, ни для современного Bukkit/Spigot/Paper**.

Главные причины:

1. **Экономическая целостность не обеспечена**: отрицательные суммы в `/money give|take|set`, неатомарные переводы, гонки при асинхронной записи.
2. **Есть дефекты, которые кладут сервер или портят данные**: бесконечный цикл в `/money top`, перезапись NBT-файлов офлайн-игроков, потеря пользовательских настроек `Template.yml`.
3. **Система прав фактически не работает**: в коде узлы `iCo.*`, в `plugin.yml` объявлены `iConomy.*`.
4. **Стек безнадёжно устарел**: Bukkit 1.7.9, Java 6, числовые ID предметов, имена игроков вместо UUID, отсутствие Vault, HTTP-репозитории зависимостей и HTTP-зеркало 2015 года для JDBC-драйверов.

Рекомендация: **не запускать на живом сервере**. Если нужна рабочая экономика — перенести данные и использовать современное решение (Vault + EssentialsX / CMI / PlayerPoints и т.п.). Если задача — поддерживать именно этот форк, см. план в разделе 9.

---

## 2. Что представляет собой плагин

| Аспект | Значение |
|---|---|
| Тип | Bukkit `JavaPlugin`, `main: com.iCo.iConomy` |
| Версия | 7.1, кодовое имя «Celty» (`Constants.Nodes.CodeName`) |
| Лицензия | В заголовках 2 файлов указано GPLv2+, файла `LICENSE` нет |
| Язык/сборка | Java 6 (`source`/`target 1.6`), Maven + остаточный Ant/NetBeans `build.xml` |
| Целевая платформа | Bukkit `1.7.9-R0.2`, `plugin.yml` без `api-version` |
| Хранилища | MiniDB (собственный текстовый формат), MySQL / H2 / PostgreSQL / SQLite, InventoryDB (предметы в инвентаре), OrbDB (опыт игрока) |
| Команды | `/money` (алиасы `iConomy`, `iCo`) + 11 подкоманд (12 зарегистрированных паттернов) |
| Интеграции | Legacy Permissions 2.7.4 (опционально), SuperPerms; **Vault нет** |
| События | 5 кастомных событий, но вызывается только одно |

**Метрики кода**

| Показатель | Значение |
|---|---|
| Java-файлов всего | 82 |
| Строк Java всего | 10 294 |
| Собственный код | 43 файла / 5 273 строки |
| Вендорный код | 39 файлов / 5 032 строки (Apache Commons DbUtils, перепакованный в `com.iCo.util.org.apache...`, + NBT-библиотека без лицензионного заголовка) |
| Тесты / CI / конфиги линтеров | **0** |
| `System.out.println` | 50 (вместо `java.util.logging`) |
| Пустых `catch`-блоков | 6 |
| `synchronized` в собственном коде | 2 (оба — в `wget`, не в экономическом ядре) |
| Мест со сборкой SQL конкатенацией | 14 |

---

## 3. Архитектура и поток данных

```
Bukkit (onCommand / PlayerJoinEvent)
        │
        ├── iConomy (JavaPlugin) ── статические синглтоны: Database, Server, Template,
        │                          Accounts, Interest(Timer), TerminalSupport
        ├── command.Parser ──────── DSL-паттерны "/money -p|pay +name +amount:empty"
        │        └── handlers/* ── Money, Help, Top, Payment, Create, Remove, Give,
        │                         Take, Set, Status, Purge, Empty
        ├── system/Accounts → Account → Holdings ── (HoldingsUpdate event)
        │        └── Queried ──────────────────── вся SQL/файловая логика в одном классе (689 строк)
        │                 ├── IO/Database ─────── выбор бэкенда, новые Connection на каждый запрос
        │                 ├── IO/mini/Mini ────── accounts.mini / transactions.mini
        │                 ├── IO/InventoryDB ──── чтение/запись <world>/players/*.dat через NBT
        │                 └── org.apache.commons.dbutils (vendored)
        ├── system/Interest (TimerTask) ── начисление процентов/случайных сумм
        ├── system/Transactions ────────── журнал операций (только для файловых бэкендов)
        └── util/Messaging + Template ─── один общий изменяемый экземпляр на весь плагин
```

Ключевые архитектурные проблемы:

- **`Queried` — «божественный» класс** (689 строк): смешивает выбор бэкенда, SQL, файловый формат, инвентарь, опыт, сортировку и журналирование. Ветвления `if(useMiniDB() || useInventoryDB() || useOrbDB())` повторяются в каждом методе.
- **Статическое глобальное состояние**: `iConomy.Database`, `Server`, `Template`, `Accounts`, `Messaging.sender`, `Queried.database`, `Queried.inventory`. Нет инъекции зависимостей, нет изоляции, тестировать код без Bukkit невозможно.
- **Нет публичного API для других плагинов**: `iConomy.Accounts` объявлен `private static` (`iConomy.java:75`), в публичном доступе — в основном `format(...)`, `hasPermissions(...)` и публичные статические поля, но не объект `Accounts`. Нет реализации `net.milkbowl.vault.economy.Economy`, нет сервисов Bukkit → плагин-магазины, ланд-клаймы и т.п. не смогут с ним работать.
- **Счета привязаны к имени игрока**, не к UUID (`listeners/players.java:17`, SQL-колонка `username`). Смена ника = потеря баланса; на современных серверах это критично.
- **Деньги хранятся как `double`** (`Holdings`, `MySQL double(64,2)`, SQLite `double(64,2)`), хотя H2/Postgre используют `DECIMAL/NUMERIC(64,2)`. Ошибки округления и переполнение до `Infinity` возможны.

---

## 4. Критические дефекты (P0)

| # | Дефект | Место | Последствие |
|---|---|---|---|
| 1 | **Отрицательные суммы не отклоняются** в `give`, `take`, `set`. Проверяются только `NaN`/`Infinity`; минимум `0.1` есть только в `Payment` | `Give.java:41-48`, `Take.java:40-47`, `Set.java:40-47`, `Payment.java:59-60` | `/money take X -1000` **пополняет** счёт, `/money give X -1000` списывает, `/money set X -1e9` создаёт огромный отрицательный баланс. Опечатка админа или консольный скрипт = эмиссия/уничтожение валюты. `Holdings.add/subtract` (`Holdings.java:54-66`) тоже не валидируют аргумент |
| 2 | **Бесконечный цикл в `/money top`** при скрытом аккаунте: `if (accounts.get(i).getStatus() == 1) { i--; continue; }` в `for (i = 0; i < amount; i++)` | `Queried.java:194-200` | Любой скрытый (`status=1`) счёт в первой пятёрке → зависание главного потока сервера. Плюс `MoneyComparator` (`Queried.java:685-689`) приводит разность `double` к `int`: балансы, отличающиеся менее чем на 1, считаются равными, а при больших суммах знак переполняется |
| 3 | **Несовпадение узлов прав**: код регистрирует `iCo.holdings`, `iCo.payment`, `iCo.accounts.*`; `plugin.yml` объявляет `iConomy.*` | `iConomy.java:149-196` vs `plugin.yml:34-153` | Проверяемые узлы не зарегистрированы в Bukkit → действует дефолт «только OP». Выдача `iConomy.payment` через Permissions/SuperPerms **не даёт игроку доступ**; все права из `plugin.yml` мёртвы |
| 4 | **Перевод денег неатомарен**: чтение баланса → `subtract` → `add`, без транзакции, без блокировки, без отката | `Payment.java:76-87`, `Holdings.java:98-104`, `Queried.setBalance` | При ошибке/отмене события/гонке деньги исчезают или дублируются. `Holdings.math` выбрасывает `HoldingsUpdate` дважды; если один слушатель отменит второе событие, списание пройдёт без зачисления |
| 5 | **Загрузка JDBC-драйверов по незащищённому HTTP** с `mirror.nexua.org` при каждом старте, без проверки подписи/контрольной суммы и без таймаутов | `Constants.java:12-16`, `iConomy.java:139-144`, `wget.java:25-68` | Supply-chain риск: подмена домена/трафика = произвольный JAR в classpath сервера. Домен и репозитории 2015 года, вероятно, недоступны (проверить не удалось — см. раздел 10) → SQL-бэкенды рискуют не стартовать. Скачивание идёт в `lib/` в CWD сервера и в главном потоке |
| 6 | **InventoryDB перезаписывает `.dat` офлайн-игрока**, собирая NBT только из `Count/Slot/Damage/id` | `InventoryDB.java:115-152` | Теряются чары, имена, лор, атрибуты, кастомные NBT-теги всех предметов. Плюс path traversal: имя счёта из команды подставляется в `new File(dataDir, name + ".dat")` (`InventoryDB.java:38,52,69`), `dataDir.list()` может вернуть `null` (`:44`), числовые ID и `getTypeId()` удалены из современного API, а переполнение инвентаря бросает неперехваченный `RuntimeException` (`:194-196`) |
| 7 | **Плагин сообщает «Enabled» даже при провале инициализации БД** | `iConomy.java:200-235`, `iConomy.java:237` | `MissingDriver` лишь печатается в stdout, `Database` остаётся `null`, но слушатель регистрируется → первый же `PlayerJoinEvent` падает с NPE в `Queried.useMiniDB()` |

---

## 5. Серьёзные дефекты (P1)

### Логика команд

- **Коллизия алиаса `-t`**: зарегистрированы `/money -t|top` (`iConomy.java:158`) и `/money -t|take ...` (`:178`). `Parser.parse()` перебирает паттерны в порядке вставки и останавливается на первом совпадении (`Parser.java:181-287`). Проверено моделью парсера: `/money -t Bob 30` уходит в **Top**, а не в Take. Работают только `take` / `-take`.
- **`createAccount` для SQL всегда возвращает `false`**: переменной `created` присваивается `true`, но метод заканчивается `return false` (`Queried.java:206-250`). `/money create` на MySQL/H2/Postgre/SQLite создаёт счёт, но показывает «Could not create account».
- **`Status` не ловит `NumberFormatException`** (`Status.java:68`) → `/money status Bob abc` роняет стек-трейс в консоль.
- `Parser.getHandler()` вызывает `this.found.isEmpty()` без проверки на `null` (`Parser.java:81`); общий `arguments` не очищается между перебираемыми паттернами внутри одного `parse()` — значения «протекают» между шаблонами.
- `Remove` при ошибке выводит сообщение `ERROR_CREATE` вместо `ERROR_REMOVE` (`Remove.java:43`).
- `Payment` при отсутствии права молча возвращает `false` без сообщения (`Payment.java:31-32`) — в отличие от остальных хендлеров.

### Конфигурация и шаблоны

- **Несовпадение ключей конфига**: `Constants.Nodes.InterestPercentage` читает `System.Interest.Amount.Percentage` (`Constants.java:61`), а в `Config.yml:94` ключ `Percent`. Процентные начисления **никогда не работают** (всегда 0.0).
- `System.Interest.Announce.Enabled` (`Config.yml:78`) нигде не читается; `Template.Node.INTEREST_ANNOUNCEMENT` не используется; `Interest` создаёт `Template(directory, "Messages.yml")` (`Interest.java:20`) вместо `Template.yml` — объект мёртв.
- `Constants.Nodes.InterestMin/Max` перепутаны местами (`Maximum → Min`, `Minimum → Max`, `Constants.java:63-64`), а в конфиге `Maximum: 1`, `Minimum: 2` — подписи инвертированы относительно чисел.
- `Template.update()` **перезаписывает пользовательские правки** `top.opening` и `top.item` при каждом запуске, если они отличаются от жёстко заданных строк (`Template.java:22-39`, вызов `iConomy.java:116-125`). Миграция должна только добавлять отсутствующие узлы.
- `Constants.load()` приводит значения из YAML прямыми кастами (`getBoolean`, `getStringList`, `getLong` — `Constants.java:98-125`). Опечатка типа в конфиге = `ClassCastException` в `onEnable`, без внятного сообщения.
- `Common.plural(Integer/Long)` всегда возвращает `1` из-за `if (amount != 1 || amount != -1)` (`Common.java:43-55`); условие `if (value < 1 || value > -1)` (`Common.java:112`) всегда истинно → при включённом `Formatting.Minor` валюта форматируется неверно.
- **Опасный дефолт** `System.Purging.Enabled: true` (`Config.yml:67`): при каждом старте асинхронно удаляются **все** счета с балансом по умолчанию (`iConomy.java:254-261`, `Queried.java:531-571`), включая тех, кто просто не тратил деньги.
- Заголовок `Config.yml` всё ещё «iConomy 6.0.8b», `MultiWorld` и блок `Conversion` объявлены, но не реализованы.

### База данных и журналирование

- **SQL-инъекция через имя таблицы из конфига**: `String.format(SQL, table)` при создании таблицы (`iConomy.java:212-213`) и 14 конкатенаций вида `"SELECT ... FROM " + t` (`Queried.java`, `Interest.java:47`). Риск ограничен админом, но практика небезопасна; значения параметров при этом корректно биндятся через `?`.
- `emptyDatabase()` использует `TRUNCATE TABLE` (`Queried.java:600`), который **не поддерживается SQLite**; `Create-Table-sqlite.sql` содержит два оператора в одном `update()` и жёстко заданный индекс `ON iconomy` вместо имени таблицы из конфига.
- `Transactions.insert()` пишет лог **только** для MiniDB/InventoryDB/OrbDB (`Transactions.java:15-38`). При включённом `Logging.Enabled` на SQL-бэкендах журнал операций просто не ведётся.
- Нет пула соединений (`h2pool` объявлен, но ни разу не используется — `iConomy.java:87`): каждое чтение баланса открывает новое JDBC-соединение синхронно в главном потоке. Удалённая БД = лаги сервера.
- `Queried.getBalance()` для SQL может вернуть `null` из `returnBalance` и упасть при авто-распаковке (`Queried.java:323-360`); аналогично `returnStatus` → `getStatus()`.
- `Mini.update()` (`IO/mini/Mini.java:346-375`) переписывает файл через `remove` + `append` без временного файла и атомарного rename; `removeIndex` вызывает полное перечитывание файла на каждое удаление → O(n²) при purge/empty и риск повреждения `accounts.mini` при краше.
- Имя счёта не экранируется при записи в MiniDB: `Arguments(Object key)` (`IO/mini/Arguments.java:17-21`) не кодирует пробелы и `:` в ключе → `/money create bad:name` способен испортить формат файла.
- `onConversion()` сломан целиком (`iConomy.java:306-390`): вычисленный `dsn` не используется, вместо него `DriverManager.getConnection(url)` с URL без префикса `jdbc:`, `ResultSetHandler` обрабатывает только первую строку (`rs.next()` один раз), а сам вызов происходит только для не-SQL бэкендов.

### Многопоточность и жизненный цикл

- `Interest` работает в `java.util.Timer` (`iConomy.java:243-252`), `Queried.doInterest`, purge и empty — в самописных `Thrun`-потоках (`Thrun.java`), которые создают по новому `Thread` на задачу без пула и без планировщика Bukkit. Оттуда вызывается Bukkit API (`getOnlinePlayers`, `getPlayer`) и read-modify-write балансов → гонки и потеря начислений. Обращение к Bukkit API вне главного потока не гарантировано и считается небезопасным.
- **Общий изменяемый `Template` и статический `Messaging.sender`** (`iConomy.java:84`, `Template.java:13-14,69-71`, `Messaging.java:27,188-190`): `arguments` никогда не очищается, `currentKey` общий. При параллельных командах возможны утечка плейсхолдеров от предыдущей команды, чужие цвета/сообщения и ANSI-коды в чат игроку.
- **`/reload` ломает плагин**: `onDisable` присваивает `Accounts = null` (`iConomy.java:283`), а это `private static` поле с инициализацией только при загрузке класса (`:75`) — при повторном `onEnable` оно не восстанавливается → `iConomy.format(String)` (`:477`) и конверсия падают с NPE. `TerminalSupport = false` (`:294`) тоже не сбрасывается. Статические кэши `Queried.database/inventory` не очищаются и продолжают ссылаться на старый экземпляр плагина.
- `Locale.setDefault(Locale.US)` (`iConomy.java:95`) меняет JVM-глобальную локаль для **всех** плагинов сервера.
- События `AccountCreation`, `AccountRemoval`, `AccountReset`, `HoldingsSet` объявлены, но **нигде не вызываются** (grep: только `HoldingsUpdate` в `Holdings.java:99`). Мало того, `Holdings.math` игнорирует изменённые `amount`/`balance` события и всё равно пишет свой `ending` (`Holdings.java:98-104`), а `HoldingsUpdate.setAmount()` считает новый баланс как `previous + amount` даже для вычитания/деления/умножения (`HoldingsUpdate.java:28-31`).
- `Accounts.get()` **неявно создаёт счёт** (`Accounts.java:13-18`) — геттер с побочным эффектом; `Queried.setBalance` тоже создаёт аккаунт при отсутствии (`Queried.java:363-392`).

---

## 6. Безопасность: сводка

| Риск | Уровень | Комментарий |
|---|---|---|
| Отрицательные/бесконечные суммы, эмиссия валюты | Критический | Нет единой валидации на уровне `Holdings`/`Queried` |
| Race condition при переводах и начислениях | Критический | Нет транзакций, блокировок, оптимистичных версий |
| Загрузка исполняемого JAR по HTTP без проверки | Критический | `mirror.nexua.org`, `wget.java` |
| Path traversal + порча NBT в InventoryDB | Высокий | Имя счёта из команды → путь к файлу |
| SQL-инъекция через `System.Database.Table` | Средний | Требует доступа к конфигу, но DDL/запросы собираются конкатенацией |
| Обход прав из-за рассинхрона `iCo.*` / `iConomy.*` | Высокий (функциональный) | Фактически всё доступно только OP; права из plugin.yml не работают |
| Утечка/подмена сообщений между игроками | Средний | Статические `Messaging.sender`, общий `Template` |
| Пароль БД в открытом виде в `Config.yml` | Средний | Типично для эпохи, но дефолт `root` / пустой пароль |
| Отсутствие лимитов на имя счёта, лог транзакций | Низкий | Форматная инъекция в MiniDB, неограниченный рост `transactions.mini` |

---

## 7. Сборка и совместимость

Проверено статически; **скомпилировать и запустить не удалось**: в песочнице нет JDK/Javac/Maven, а outbound-доступ ограничен GitHub/npm/PyPI (Maven Central и `repo.bukkit.org` недоступны). Ниже — выводы по файлам сборки.

| Проблема | Место |
|---|---|
| Репозитории зависимостей образца 2015 года, только HTTP: `repo.bukkit.org`, `mvn2.sk89q.com` | `pom.xml:20-27` |
| Bukkit `1.7.9-R0.2` без `<scope>provided</scope>`; Java 6 | `pom.xml:44-49, 92-93` |
| Зависимость `h2:1.4.181` нужна только для неиспользуемого поля `JdbcConnectionPool h2pool` | `pom.xml:31-35`, `iConomy.java:49,87` |
| `gson:2.2.3` затеняется в JAR, но **ни разу не используется** в коде | `pom.xml:51-55, 98-118` |
| Shade включает только gson → H2 и Permissions не попадают в артефакт, хотя импортируются | `pom.xml:108-115`, `iConomy.java:8,49` |
| `build.xml` импортирует несуществующий `nbproject/build-impl.xml` | `build.xml:9` |
| Нет `LICENSE`, `NOTICE` для 22 файлов Apache-2.0 и NBT-классов без заголовков | корень репозитория |
| `Readme.md` — одна строка; нет описания команд, конфигурации, миграции, тестов, CI | `Readme.md` |

Совместимость с целевой экосистемой проекта (HaswellCore / LWC / PermissionsEx), включая
бинарный разрыв `getOnlinePlayers()` с ядром, разобрана в **[COMPATIBILITY.md](COMPATIBILITY.md)**.

**Совместимость с современными серверами (1.13+/Java 17+): отсутствует.**

- `Server.getOnlinePlayers()` в 1.7.9 возвращает `Player[]`, в новых версиях — `Collection` → `NoSuchMethodError` (`Interest.java:31`, `Queried.java`, `InventoryDB`).
- `ItemStack(int, ...)`, `Material.getMaterial(int)`, `getTypeId()`, `updateInventory()` — удалены/депрецированы (`InventoryDB.java:58-62,106,129`).
- Нет `api-version` в `plugin.yml`; нет поддержки UUID; команды и права завязаны на ники.
- Легаси-ключи `generators`, `categories`, `engine`, `thread`, `location` в `plugin.yml` игнорируются современным Bukkit.

---

## 8. Качество кода

- **Дублирование**: один и тот же `if(useMiniDB() || useInventoryDB() || useOrbDB())` повторяется ~20 раз в `Queried`. Нет абстракции `StorageBackend`.
- **Обработка ошибок**: 67 `catch`, из них 6 пустых; ошибки пишутся в `System.out` (50 вызовов), а не в `Logger`; почти везде выполнение продолжается в неконсистентном состоянии.
- **Мёртвый код**: `Account(String, Boolean create)` игнорирует второй аргумент (`Account.java:16-18`), `Account.showHoldings()` дублирует `Holdings.showBalance`, `Database.tableExists()` содержит неиспользуемую переменную `t` (`Database.java:87`), `Parser.InvalidSyntaxException` и `Messaging.bracketize` не используются, `Mini.main()` — отладочный метод в production-классе.
- **Стиль**: класс `players` и `wget` с маленькой буквы, поля с большой буквы (`Accounts`, `Database`, `Template`), переменные, совпадающие с именами классов (`Accounts Accounts`, `DecimalFormat DecimalFormat`), «венгерские» имена, почти нет Javadoc у собственного кода.
- **Типизация**: сырые `ResultSetHandler`, `ArrayList`, `HashMap` вместо generics; `Boolean`/`Double`/`Integer` там, где нужны примитивы (риск NPE при распаковке).
- **Нет тестов вообще**: ни одного юнит- или интеграционного теста, что для экономики (деньги!) особенно опасно.

---

## 9. План действий

### P0 — до любого запуска (1–2 дня)

1. Ввести центральную валидацию сумм: `amount > 0`, `Double.isFinite`, верхний лимит, округление до 2 знаков; запретить отрицательные значения во всех хендлерах и в `Holdings.add/subtract/divide/multiply`. Деньги перевести на `long` в минорных единицах или `BigDecimal`.
2. Починить `topAccounts`: убрать `i--`, сначала фильтровать скрытые счета, затем `subList`; заменить компаратор на `Double.compare(...)`.
3. Привести узлы прав к `iConomy.*` (или объявить `iCo.*` в `plugin.yml`), добавить регрессионную проверку для OP и для игрока с выданным правом.
4. Сделать переводы атомарными: одна транзакция/блокировка на оба счёта, откат при ошибке, проверка результата событий; `Holdings.math` должен учитывать изменённый `amount`.
5. Убрать загрузку драйверов из интернета: положить JDBC-драйверы в зависимости сборки (или явно документировать ручную установку), HTTPS + контрольная сумма, таймауты.
6. При провале инициализации БД — `getServer().getPluginManager().disablePlugin(this)`, а не «Enabled».

### P1 — надёжность (3–5 дней)

7. Вынести вендорный DbUtils в обычную Maven-зависимость; удалить неиспользуемые gson/h2/`build.xml`; добавить `LICENSE`/`NOTICE`.
8. Разделить `Queried` на интерфейс `AccountStorage` + реализации (SQL / Mini / Inventory / Orb); подключить HikariCP; все SQL — через параметры, имя таблицы — через whitelist-валидацию.
9. Заменить `Thrun`/`Timer` на Bukkit scheduler; синхронизировать доступ к `Mini`, писать через temp-file + atomic move; убрать статические `Messaging.sender` и общий `Template` (создавать новый контекст на сообщение).
10. Исправить конфиг: `Percent` → `Percentage` (или наоборот), `Min/Max`, реализовать `Announce`, исправить `Template.update()`, выключить `Purging` по умолчанию, убрать мёртвые ключи.
11. Починить `createAccount` (возврат `created`), `Status` (обработка `NumberFormatException`), алиас `-t` (переименовать в `-take`/`-top`), SQLite (`DELETE FROM` вместо `TRUNCATE`, индекс по имени таблицы, `IF NOT EXISTS`).
12. Реализовать журнал транзакций для SQL; вызывать все 5 кастомных событий; добавить getter/`ServicesManager` для API.
13. Починить жизненный цикл: не обнулять статику в `onDisable`, сбрасывать `TerminalSupport`, очищать кэши `Queried`, отменять задачи.

### P2 — актуализация (отдельный проект)

14. Миграция на Bukkit/Spigot API 1.13+ (или Paper), `api-version`, UUID-счета, отказ от числовых ID предметов.
15. Интеграция с Vault (`Economy`) — иначе плагин бесполезен как «экономическое ядро».
16. Java 17, Maven/Gradle с центральным репозиторием, CI, JUnit-тесты на переводы/гонки/округления, миграция схемы БД и утилита импорта старых данных.
17. Нормальная документация: команды, права, конфигурация, процедуры бэкапа и восстановления.

**Альтернатива:** если цель — просто работающая экономика, дешевле выгрузить балансы (`accounts.mini` / SQL-таблица) и перейти на поддерживаемый плагин, чем доводить этот код до современного состояния.

---

## 10. Как проводился анализ

- Прочитаны все 43 файла собственного кода, 3 YAML-ресурса, 4 SQL-схемы, `pom.xml`, `build.xml`, `plugin.yml`, `Readme.md`.
- Вендорные библиотеки (DbUtils, NBT) проверены выборочно: лицензионные заголовки, версии, места использования.
- Сверены ключи `Config.yml` с путями `Constants.Nodes` (найдены 2 неиспользуемых ключа конфига, 1 отсутствующий путь и 1 неиспользуемый путь в коде).
- Написана небольшая Python-модель `Parser.parse()` для проверки коллизии алиасов: подтверждено, что `/money -t Bob 30` разрешается в `Top`.
- Проверены узлы прав: сверены все `Commands.setPermission(...)` с секцией `permissions` в `plugin.yml`.
- **Ограничения:** нет JDK/Maven и Bukkit-сервера, поэтому компиляция, юнит-тесты и проверка поведения в рантайме не выполнялись; все выводы — статический анализ. Проверка доступности внешних хостов не проводилась (в песочнице разрешены только GitHub/npm/PyPI), в выводах отмечены только возраст репозиториев и использование plain HTTP, без утверждения об их фактической недоступности.
