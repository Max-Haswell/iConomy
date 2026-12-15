# Совместимость iConomy с экосистемой Haswell

Этот файл — **зафиксированное правило**: любое изменение в iConomy (код, `plugin.yml`, права,
зависимости, сборка, релизный процесс) должно проверяться на совместимость с тремя проектами ниже.
Правило живёт в репозитории и **автоматически проверяется в CI при каждом релизе**
([`.github/workflows/release.yml`](.github/workflows/release.yml), шаг «Compatibility check» →
[`.github/scripts/check-compatibility.sh`](.github/scripts/check-compatibility.sh)).

> Если зафиксированный контракт изменился (переименована ветка, сменилась версия API,
> исчезла сигнатура метода), шаг падает с `DRIFT` и **релиз не публикуется**, пока
> контракт и код не будут обновлены. Известные проблемы выводятся как `WARN` и релиз не блокируют.

## Закреплённые проекты

| Проект | Ветка | Роль | Ключевая версия |
|---|---|---|---|
| [HaswellCore](https://github.com/Max-Haswell/HaswellCore) | `arena/26aeb1cc-crucible-haswell` | Серверное ядро: форк Crucible/Thermos, CraftBukkit + Forge для MC 1.7.10. **Содержит собственные исходники Bukkit API** (`bukkit/`) | `org.bukkit:bukkit:1.7.10-R0.1-SNAPSHOT`, CraftBukkit `v1_7_R4` |
| [LWC](https://github.com/Max-Haswell/LWC) | `arena/8f1b5ccc-lwc` | Защита сундуков/печей; списывает деньги за защиты, проверяет права | `4.6.42`, `spigot-api:1.8.8-R0.1-SNAPSHOT`, VaultAPI 1.7 |
| [PermissionsEx](https://github.com/Max-Haswell/PermissionsEx) | `arena/324fa2da-permissionsex` | Права игроков/групп; реализует SuperPerms | `ru.tehkode:PermissionsEx` (`${revision}`), `bukkit:1.8.8-R0.1-SNAPSHOT` |

Сам iConomy: `com.iCo`, `main: com.iCo.iConomy`, команда `/money` (алиасы `iConomy`, `iCo`),
компилируется против `org.bukkit:bukkit:1.7.9-R0.2`, байткод `source/target 1.8`,
релизная сборка на JDK 17 плюс отдельная задача `jdk8-compat`.

---

## 1. HaswellCore — самый жёсткий контракт

Ядро задаёт **бинарный** API, с которым плагин работает в рантайме. Важно, что плагин
скомпилирован против `1.7.9-R0.2`, а ядро предоставляет `1.7.10-R0.1-SNAPSHOT`.

| Метод / возможность | В ядре | Используется в iConomy |
|---|---|---|
| `Server#getOnlinePlayers()` | `Collection<? extends Player>` (старый вариант — `_INVALID_getOnlinePlayers(): Player[]`) | да, 7 точек (`Interest`, `Queried`) |
| `Server#getPlayer(String)`, `getPluginManager()`, `getLogger()`, `getWorlds()` | есть | да |
| `Material#getMaterial(int)`, `ItemStack(int,int,short)`, `ItemStack#getTypeId()` | есть | только в legacy-фолбэке `InventoryDB`; основной путь — `Material` / `ItemStack(Material,int)` / `getType()` |
| `Player#getTotalExperience()`, `setTotalExperience(int)`, `getExp()`, `setExp(float)`, `updateInventory()` | есть | да, `OrbDB` / `InventoryDB` |
| `YamlConfiguration.loadConfiguration(File)`, `Permission(String)` | есть | да, `Constants` / `hasPermissions` |
| `PlayerJoinEvent`, `@EventHandler`, `registerEvents` | есть | да, `listeners/players` |

**Бывший разрыв (P0, исправлен в `v7.4`):** в `1.7.9-R0.2` метод
`getOnlinePlayers()` возвращал `Player[]`, поэтому скомпилированный вызов имеет дескриптор
`()[Lorg/bukkit/entity/Player;`. На HaswellCore такого метода нет → `NoSuchMethodError` при
начислении процентов, purge/empty, `OrbDB`/`InventoryDB` и в `/money top`.
Все вызовы заменены на `Common.onlinePlayers()`, который резолвит метод рефлексией и понимает
оба варианта (`Player[]` и `Collection`), с фолбэком на `_INVALID_getOnlinePlayers()`.
**Прямые вызовы `iConomy.Server.getOnlinePlayers()` запрещены** — это проверяется в CI.

### Что исправлено в `v7.5` (полный список разрывов с ядром)

| # | Проблема на HaswellCore | Исправление |
|---|---|---|
| 1 | Плагин при старте качал JDBC-драйверы по HTTP с мёртвого `mirror.nexua.org` в `./lib`, а `PluginClassLoader` ядра вообще не добавляет `./lib` в classpath; само ядро библиотеки не скачивает | загрузчик `wget` и enum `Constants.Drivers` удалены; H2 / SQLite / MySQL / PostgreSQL упакованы в JAR (shade + `ServicesResourceTransformer`), имена классов драйверов резолвятся с фолбэком `com.mysql.cj.jdbc.Driver` → `com.mysql.jdbc.Driver`. CI проверяет наличие классов внутри JAR |
| 2 | `InventoryDB` пересобирал `Inventory` из `Count/Slot/Damage/id`, теряя чары, лор и NBT модов; слоты брони 100..103 давали `ArrayIndexOutOfBoundsException`; `TAG_Int_Array` (Forge) вообще не читался | офлайн-файл меняется точечно: все `CompoundTag` предметов и корневые теги (`ForgeData`, `EnderItems`, …) сохраняются нетронутыми, заменяются только записи валюты; в NBT-библиотеку добавлены `IntArrayTag`/`LongArrayTag`; запись идёт через `tmp + .bak + rename`; путь берётся из `World#getWorldFolder()`, имя счёта валидируется |
| 3 | `java.util.Timer` (non-daemon) и `Thrun` (non-daemon) работали в фоновых потоках и трогали Bukkit API; `/money top` мог навсегда заморозить главный поток из-за `i--; continue;` | проценты перенесены в `BukkitScheduler.runTaskTimer` (главный поток), purge вызывается синхронно в `onEnable`, `Thrun` стал демоном с `shutdown()`, бесконечный цикл и некорректный `MoneyComparator` исправлены |
| 4 | `Locale.setDefault(Locale.US)` менял локаль всей JVM — ломал локализацию Forge и других плагинов | глобальная подмена убрана; `DecimalFormat` всегда создаётся с `DecimalFormatSymbols.getInstance(Locale.US)` |
| 5 | Жёсткая ссылка на `com.nijikokun.bukkit.Permissions` (плагина 2.7.4 на сервере нет, права даёт PEX) | проверка прав идёт только через Bukkit SuperPerms; зависимость и зеркало EngineHub удалены |
| 6 | При отсутствии драйвера/БД исключение печаталось, но в лог всё равно писалось `Enabled` | плагин логирует `SEVERE` и сам отключается через `disablePlugin(this)`; все сообщения идут через `getLogger()`, а не `System.out` |
| 7 | `System.Interest.Amount.Percentage` не совпадал с ключом `Percent` в `Config.yml`, `InterestMin/Max` были перепутаны, `Purging.Enabled: true` стирал счета при каждом старте ядра, `Template.update()` затирал правки `top.*` | ключи приведены в соответствие (поддерживаются оба варианта), min/max исправлены, чистка по умолчанию выключена, шаблон теперь только добавляет отсутствующие узлы |

Оставшиеся замечания по ядру:

- JDBC-драйверы теперь едут в JAR плагина — ничего класть в `HaswellCore-libraries.zip` не нужно.
- `InventoryDB` по-прежнему хранит деньги в предметах и пишет `players/*.dat` ядра. Формат
  1.7.10 совпадает, данные модов сохраняются, но режим остаётся хрупким: для рабочего
  сервера надёжнее `MiniDB`/`H2DB`.
- Плагин собран против `1.7.9-R0.2`, ядро даёт `1.7.10-R0.1-SNAPSHOT`; любые новые вызовы
  Bukkit API нужно сверять с `HaswellCore/bukkit/` — проверка в CI ловит дрейф сигнатур.
- С `v7.15` SQL-бэкенды работают через HikariCP, вендорный DbUtils заменён на
  `commons-dbutils:1.7` из Maven Central; обе библиотеки упакованы в JAR, поэтому
  `PluginClassLoader` ядра по-прежнему не требует внешних файлов.

---

## 2. LWC — экономика подключена в `v7.15`

`LWC.java` выбирает провайдера валюты в таком порядке:

1. установлен **Vault** → `VaultCurrency` (`net.milkbowl.vault.economy.Economy`);
2. иначе установлен плагин с именем `iConomy` → смотрит на имя main-класса:
   - `com.iConomy.*` → `iConomy5Currency` (пакет `com.iConomy.*`),
   - **всё остальное** → `iConomy6Currency` (пакет `com.iCo6.*`);
3. иначе BOSEconomy / Essentials / `NoCurrency`.

Наш main-класс — `com.iCo.iConomy` → LWC выбирает `iConomy6Currency`. До `v7.15`
пакета `com.iCo6.*` в JAR не было: LWC глушил `NoClassDefFoundError` и молча
оставался с `NoCurrency`, платные защиты не списывали деньги.

**Исправлено в `v7.15` — работают оба пути сразу:**

- `src/com/iCo/util/VaultBridge.java` реализует `net.milkbowl.vault.economy.Economy`
  через динамический Proxy и reflection, регистрирует провайдера в
  `ServicesManager` и снимает регистрацию в `onDisable()`. Vault необязателен:
  `plugin.yml` объявляет его `softdepend`, а при отсутствии классов мост просто
  не включается. Банковские методы Vault возвращают `NOT_IMPLEMENTED`.
- `src/com/iCo6/{Constants,iConomy}.java` и `src/com/iCo6/system/{Accounts,Account,Holdings}.java`
  — обёртки над `com.iCo.*`, соответствующие бинарному контракту
  `iConomy6Currency.java` (`Constants.Nodes.Major.getStringList()`,
  `iConomy.format(double)`, `Accounts.get(String)`, `Account.getHoldings()`,
  `Holdings.add/subtract/hasEnough/getBalance()`). В слое совместимости сохранено
  поведение iConomy 6 — `get(name)` создаёт отсутствующий счёт; основной API
  `com.iCo.system.Accounts` по-прежнему не создаёт счета при чтении.

Правки в чужом репозитории LWC не требуются. Проверка контракта CI теперь
требует наличия обоих мостов и падает с `DRIFT`, если они исчезнут.

Также LWC использует PEX для прав (`VaultPermissions` → `PEXPermissions` → …) и собран против
API 1.8.8, тогда как ядро даёт 1.7.9-R0.3 — это уже зона ответственности LWC, но при смене
версии Bukkit в нашем `pom.xml` этот разрыв нужно перепроверять.

---

## 3. PermissionsEx — права через SuperPerms

Прямых ссылок на iConomy в PEX нет. Взаимодействие идёт через Bukkit SuperPerms:
PEX подменяет `Permissible` игрока (`SuperpermsListener`, `regexperms/*`), а iConomy вызывает
`player.hasPermission(node)`.

**Исправлено в `v7.11` (бывший разрыв P1):** код проверял узлы `iCo.*`
(`iCo.holdings`, `iCo.payment`, `iCo.accounts.*`), а `plugin.yml` объявлял и документировал
`iConomy.*` — выданный PEX документированный узел `iConomy.payment` или wildcard
`iConomy.*` не срабатывал. Теперь все 14 узлов в `iConomy.java` приведены к `iConomy.*`,
а в `hasPermissions()` оставлен фолбэк на старые `iCo.*`, чтобы не сломать существующие
конфиги PEX. Соответствие префиксов проверяется в CI как часть контракта: при расхождении
релиз блокируется.

`plugin.yml` PEX не регистрирует узлы iConomy, поэтому все проверки прав в нашем плагине
должны оставаться через `player.hasPermission(...)`, а не через прямой вызов API PEX.

---

## 4. Что проверяется автоматически

`.github/scripts/check-compatibility.sh` на каждом релизе:

- existence трёх закреплённых веток;
- версия Bukkit API в HaswellCore, сигнатуру `getOnlinePlayers()`, наличие
  `Material#getMaterial(int)`, `ItemStack(int,int,short)`, `Player#getTotalExperience()`,
  `YamlConfiguration.loadConfiguration(File)`;
- версии и точки интеграции LWC (spigot-api, VaultAPI, `com.iCo6` в адаптере,
  `VaultCurrency`, условие выбора адаптера в `LWC.java`);
- версию Bukkit и SuperPerms-мост в PEX;
- наш `main`, версию Bukkit в `pom.xml`, наличие `Common.onlinePlayers()` и **отсутствие**
  прямых вызовов `Server.getOnlinePlayers()`;
- формат git-тегов `v7.N` в `release.yml` / `next-version.sh`, поиск предыдущего тега по `v7.*`;
- отсутствие жирных категорий и служебных префиксов в строках таблицы release notes;
- безопасный разбор `Config.yml`, SQL-логирование транзакций, отсутствие неявного создания счетов и защита NBT от переполнения длины строки;
- отсутствие сетевой загрузки драйверов, `wget`, `Locale.setDefault`, `java.util.Timer`,
  зависимости от `com.nijikokun.*`, бесконечного цикла в `/money top`;
- наличие демонов в `Thrun`, планировщика Bukkit, `getWorldFolder()`, поддержки
  `TAG_Int_Array`, всех четырёх JDBC-драйверов в `pom.xml`;
- в шаге «Verify artifact» — что классы драйверов реально лежат внутри собранного JAR;
- обязательное наличие моста Vault `Economy`, обёрток `com.iCo6.*` для LWC,
  `api-version`, UUID-счетов, HikariCP, `AccountStorage`, атомарной записи
  MiniDB, JUnit-тестов и правила «релиз всегда» без `[skip release]`;
- отсутствие вендорного DbUtils, `getTypeId()`, общего статического `iConomy.Template`
  и числовых ID предметов в основном коде;
- отсутствие регрессий, найденных при аудите `v7.11` (см. [AUDIT.md](AUDIT.md)).
  Известных WARN больше нет: `0 DRIFT / 0 WARN`.

Локально:

```bash
bash .github/scripts/check-compatibility.sh
```

Скрипт использует `gh api` (нужен `GH_TOKEN` в CI, локально — авторизованный `gh`) и
`git ls-remote`. Недоступный файл даёт `SKIP`, а не падение сборки.

## 5. Чек-лист перед любым изменением iConomy

1. `bash .github/scripts/check-compatibility.sh` — нет `DRIFT`.
2. Если меняется **пакет / main-класс / имя плагина** → проверить выбор адаптера в
   `LWC.java` (ветка 2) и `resolvePlugin("iConomy")`.
3. Если меняются **узлы прав** → сверить `iConomy.java`, `plugin.yml` и конфиги PEX.
4. Если меняется **версия Bukkit API / JDK / способ вызова Bukkit-методов** → сверить с
   `HaswellCore/bukkit/` (особенно `Server#getOnlinePlayers`).
5. Если меняется **публичное API** (`Accounts`, `Holdings`, `Queried`, события,
   `AccountStorage`, Vault `Economy`) → проверить обёртки `com.iCo6.*`, мост
   `VaultBridge` и сервисы, зарегистрированные в `ServicesManager`.
6. Если меняется **работа с БД / файлами** → учесть, что ядро не подтягивает библиотеки
   автоматически, а `InventoryDB` пишет в `players/*.dat` ядра.
7. После пуша убедиться, что шаг «Compatibility check» в Actions зелёный, а релиз
   получил ожидаемый номер (см. `RELEASING.md`). Релиз создаётся **всегда**:
   исключений по сообщению коммита нет.

---

## 6. История

| Релиз | Что сделано |
|---|---|
| `v7.20` | Седьмой полный аудит ([AUDIT-7.md](AUDIT-7.md)): 44 группы исправлений, 14 JUnit-тестов (всего 69), проверка результата парсера и записи баланса, конечные суммы, защита `players/*.dat`, проверяемые NBT-типы, контракт LWC 4.6.39 и новый раздел регрессий в checker. |
| `v7.19` | Шестой полный аудит ([AUDIT-6.md](AUDIT-6.md)): 58 групп исправлений, 16 JUnit-тестов (всего 55), защита имён MiNiDB, порядок NBT, события до записи, UUID-счета Vault, импорт без удалённых счетов и раздел регрессий в checker. |
| `v7.18` | Пятый полный аудит ([AUDIT-5.md](AUDIT-5.md)): 46 групп исправлений, 13 JUnit-тестов, защитные копии MiNiDB/NBT, сохранение суммы перевода, hex-цвета, канонический SQL-импорт и 54 новые проверки контракта. |
| `v7.17` | Четвёртый полный аудит ([AUDIT-4.md](AUDIT-4.md)): стандартный `Cancellable`, ANSI только консоли, метки удаления InventoryDB/OrbDB, JDBC-URL, UUID `.dat`, одиночный разбор шаблонов, 10 JUnit-тестов и раздел регрессий в checker. |
| `v7.16` | Третий полный аудит ([AUDIT-3.md](AUDIT-3.md)): 30 групп исправлений, 17 JUnit-тестов и 38 проверок контракта. |
| `v7.4` | Зафиксирован контракт совместимости с HaswellCore / LWC / PermissionsEx, добавлена проверка в CI. Исправлен бинарный разрыв `getOnlinePlayers()` с ядром HaswellCore (`1.7.9-R0.3`), все 7 вызовов переведены на `Common.onlinePlayers()`. |
| `v7.15` | Большое портирование ([PORTING.md](PORTING.md)): закрыты оба известных WARN — зарегистрирован Vault `Economy` и добавлен слой `com.iCo6.*` для LWC. Заодно Maven Central вместо вендорного DbUtils, HikariCP, `AccountStorage`, Bukkit scheduler, атомарная запись MiniDB, `api-version`, UUID, 5 кастомных событий, корректный `/reload`, JUnit и авто-релиз без исключений. |
| `v7.14` | Второй повторный аудит кода ([AUDIT-2.md](AUDIT-2.md)): безопасные геттеры конфигурации, парсер команд и шаблоны, SQL-журнал транзакций, отказ от автосоздания счетов, поддержка онлайн-игроков InventoryDB/OrbDB, журнал изменения баланса, защита NBT и единый логгер файлового менеджера. Контракт CI расширен, 2 известных предупреждения сохранены. |
| `v7.13` | Из release notes всех 12 опубликованных релизов удалены жирные слова-категории; в таблице осталось только пронумерованное описание изменений. Генератор, документация и проверка контракта обновлены. |
| `v7.12` | Формат git-тегов приведён к `v7.N`: переименованы все опубликованные теги, обновлены автоматический счётчик версий, workflow, release notes, документация и проверка контракта. Имя JAR-ассета оставлено прежним. |
| `v7.11` | Повторный аудит кода ([AUDIT.md](AUDIT.md)): 23 исправления — отрицательные суммы команд, атомарный перевод `/money pay`, ложный `false` при создании SQL-счета, форматирование валюты, проценты на H2/PostgreSQL, `/money empty` на SQLite, конверсия 5.x → 6.x, защита от битого NBT, успешные `return true` в командах, узлы прав `iConomy.*`. Разрыв с PEX устранён; в CI осталось 2 предупреждения (Vault и адаптер LWC). |
| `v7.5` | Устранены все найденные разрывы с HaswellCore: драйверы в JAR без сетевой загрузки, безопасная работа с NBT 1.7.10/Forge, главный поток Bukkit вместо фоновых `Timer`, демон-потоки, отказ от глобальной локали и мёртвой зависимости Permissions 2.7.4, корректное отключение при ошибке БД, фикс конфигов и вечного цикла в `/money top`. |


### Контракт LWC 4.6.41 (обновлён в `v7.21`)

В ветке LWC удалены отдельные адаптеры iConomy 5/6: теперь один
`iConomyCurrency` выбирается по `resolvePlugin("iConomy")` и обращается к слою
`com.iCo6.*` только через reflection. Он ожидает
`com.iCo6.system.Accounts#get(String)`, `Account#getHoldings()`,
`Holdings#getBalance/hasEnough/add/subtract`, `com.iCo6.iConomy#format(double)`
и `com.iCo6.Constants$Nodes.Major.getStringList()`. В `4.6.41` адаптер читает
список через общий `majorNameList()` и поддерживает обе формы `Nodes.Major`.
Все перечисленные методы присутствуют в iConomy; проверки добавлены в
[`.github/scripts/check-compatibility.sh`](.github/scripts/check-compatibility.sh).
Если Vault установлен, LWC по-прежнему использует `VaultCurrency`, а iConomy
регистрирует `Economy` через `VaultBridge`.

---

## 8. Регрессии, закреплённые в `v7.16`

Третий аудит ([AUDIT-3.md](AUDIT-3.md)) добавил в
[`.github/scripts/check-compatibility.sh`](.github/scripts/check-compatibility.sh)
раздел «Регрессии, закрытые третьим аудитом (v7.16)»: 38 проверок на
конкретные исправления. Среди них — обязательные `Queried.fire()` вместо
прямого `callEvent`, `Common.isFinite()` в точке записи баланса, кеш
плоских хранилищ, валидация имени таблицы журнала транзакций, отсутствие
кавычек в `Create-Table-postgre.sql`, сброс конфигурации к умолчаниям,
UTF-8 во всех путях MiNiDB, проверка глубины для вложенных `TAG_List`,
`Files.move` для `players/*.dat`, сохранение `Template.yml` только при
изменениях и финальная проверка свободного номера версии в CI.

Полный прогон перед публикацией: **0 DRIFT / 0 WARN**. Как и прежде,
проверка обязательна для каждого релиза и блокирует публикацию при
нарушении контракта.

---

## 9. Регрессии, закреплённые в `v7.17`

Четвёртый аудит ([AUDIT-4.md](AUDIT-4.md)) добавил в
[`.github/scripts/check-compatibility.sh`](.github/scripts/check-compatibility.sh)
раздел «Регрессии, закрытые четвёртым аудитом (v7.17)»: проверки
стандартного `Cancellable`, отсутствия ANSI в `colorize()`, одиночного
разбора шаблонов, `Database.jdbcUrl()`, меток удалённых физических счетов,
UUID-файлов InventoryDB, знака `HoldingsUpdate.setAmount()`, null-имён NBT,
беззнакового hex, экранирования в `import-mini.py` и корректного выбора
`PREV` в workflow. Добавлено 54 проверки контракта. Проверка по-прежнему обязательна для каждого push и
блокирует публикацию при нарушении контракта. Полный прогон перед `v7.17`:
**0 DRIFT / 0 WARN**.

---

## 10. Регрессии, закреплённые в `v7.18`

Пятый аудит ([AUDIT-5.md](AUDIT-5.md)) добавил в
[`.github/scripts/check-compatibility.sh`](.github/scripts/check-compatibility.sh)
раздел «Регрессии, закрытые пятым аудитом (v7.18)»: 54 проверки на
одиночный разбор обеих перегрузок `Messaging.argument()`, hex-цвета и сброс
`<r>`, атомарную запись конфигурации, `10#` в `next-version.sh`, защитные
копии `Arguments`/`CompoundTag`/`ListTag`, локальный список `returnList`,
сохранение суммы `/money pay` после `HoldingsUpdate`, нормализацию процентов,
кеш `InventoryDB`, слоты основного инвентаря и канонические числа
`tools/import-mini.py`. Проверка обязательна для каждого push и блокирует
публикацию при нарушении контракта. Полный прогон перед `v7.18`:
**0 DRIFT / 0 WARN**.

---

## 11. Регрессии, закреплённые в `v7.19`

Шестой аудит ([AUDIT-6.md](AUDIT-6.md)) добавил в
[`.github/scripts/check-compatibility.sh`](.github/scripts/check-compatibility.sh)
раздел «Регрессии, закрытые шестым аудитом (v7.19)»: проверки канонических
ключей MiNiDB, отказа стирать нечитаемый файл, глубоких копий индексов,
события `AccountCreation` до записи, нормализации статуса, батча процентов,
защитных копий массивов NBT, уникального временного файла `players/*.dat`,
меток `removed:1` в `tools/import-mini.py`, запрета `toLowerCase()` без
`Locale.US` и NBT round-trip на JDK 8. Проверка обязательна для каждого push
и блокирует публикацию при нарушении контракта. Полный прогон перед `v7.19`:
**0 DRIFT / 0 WARN**.


---

## 12. Регрессии, закреплённые в `v7.20`

Седьмой аудит ([AUDIT-7.md](AUDIT-7.md)) добавил в
[`.github/scripts/check-compatibility.sh`](.github/scripts/check-compatibility.sh)
раздел «Регрессии, закрытые седьмым аудитом (v7.20)»: проверки результата
сопоставления команд, снятия сервисов при `/reload`, конечных числовых геттеров,
возврата результата `setBalanceQuietly()`, сверки исходного баланса в SQL,
запрета отрицательного баланса после событий и процентов, защиты удалённых
физических счетов, Identity Vault-прокси, сохранения валюты вне слотов 0..35,
восстановления `.bak` и проверяемых `IOException` NBT. Добавлены self-test
генератора release notes, 14 JUnit-тестов (всего 69) и новые проверки
`NBTSelfTest`. Отдельно обновлён внешний контракт LWC до `4.6.39`: версия,
таблица проектов, описание reflection-адаптера и remote-проверка checker.
Проверка обязательна для каждого push и блокирует публикацию при нарушении
контракта. Полный прогон перед `v7.20`: **0 DRIFT / 0 WARN**.


---

## 13. Локализация конфигов, закреплённая в `v7.21`

Плагин повторяет контракт `HaswellCoreLang.language()`: русские описания в
свежегенерируемых `Config.yml` и `Template.yml` включаются только явным
`-Dhaswellcore.language=ru*` (или `inject.properties`, legacy
`haswell.language`, зеркалируемое ядром `crucible.language`); без флага и при
`=en` остаётся английский. Локаль JVM не учитывается. Русские ресурсы
`Config-ru.yml` и `Template-ru.yml` отличаются от английских только
комментариями: ключи, значения YAML, SQL-адреса и сообщения игрокам
идентичны. Уже существующие файлы администратора не перезаписываются.
[Подробности](docs/CONFIG-LOCALIZATION.md) и 24 группы изменений в
[AUDIT-8.md](AUDIT-8.md).

> **Обновление v7.23:** утверждение выше о полном равенстве значений
> относилось к `v7.21`. С `v7.23` `Template-ru.yml` содержит переведённые
> сообщения, а устаревшая шапка удалена; см. раздел 15 и
> [AUDIT-10.md](AUDIT-10.md).

`.github/scripts/check-compatibility.sh` получил раздел «Локализация конфигов
(v7.21)»: remote-проверку документации/кода HaswellCore, проверки
`Common.language()`, legacy-алиаса, opt-in без `Locale.getDefault()`,
суффикса `-ru`, fallback на английский ресурс, защиты существующих файлов,
структурное сравнение EN/RU YAML и новые JUnit-тесты. Workflow дополнительно
проверяет оба RU ресурса внутри итогового JAR. Заодно внешний контракт LWC
приведён к фактической версии ветки `4.6.41` (было `4.6.39`): обновлены
таблица проектов, заголовок контракта и две remote-проверки. Добавлено 5
JUnit-тестов (всего 74). Локальный прогон перед `v7.21`:
**0 DRIFT / 0 WARN**.


---

## 14. Формат заголовков релизов, закреплённый в `v7.22`

Единый заголовок релиза — `iConomy - v7.N`, где `v7.N` совпадает с тегом.
Старый вариант `iConomy 7.N` больше не допускается. Workflow создаёт релиз с
`--title "iConomy - v${V}"`, шаг `Verify release title` сверяет фактическое имя
после публикации, а `.github/scripts/check-compatibility.sh` проверяет через
`gh api --paginate` заголовки всех уже опубликованных `v7.*`. При недоступности
API проверка даёт `SKIP`, чтобы сетевой сбой не блокировал сборку. Все
релизы `v7.1`–`v7.21` приведены к формату вручную; [AUDIT-9.md](AUDIT-9.md)
и [RELEASING.md](RELEASING.md) фиксируют правило. Полный прогон перед
`v7.22`: **0 DRIFT / 0 WARN**.


---

## 15. Полная русская локализация, закреплённая в `v7.23`

После замечания владельца русская версия конфигов доведена до конца:
из `Config.yml` и `Config-ru.yml` удалены `iConomy 6.0.8b`, `Nijikokun`,
`@author`, `@copyright` и `2010-2011`; оставлена нейтральная строка лицензии
GPLv2. Все описательные комментарии `Config-ru.yml` содержат кириллицу,
включая псевдонимы БД, `ip`/`port`, примеры путей и URL.

`Template-ru.yml` теперь переводит не только комментарии, но и сообщения
игрокам. Ключи YAML, плейсхолдеры `+name`/`+amount`/`+balance`/`+status`/
`+currency`/`+i` и цветовые теги совпадают с английской версией; значения
`Config.yml` по-прежнему идентичны. Существующие файлы администратора не
перезаписываются, а без флага генерируются прежние английские конфиги.
Контракт CI проверяет кириллицу, запрещает английские фразы и старую шапку,
сравнивает структуру EN/RU и проверяет русские сообщения внутри JAR.
Добавлено 2 JUnit-теста (всего 76). Локальный прогон перед `v7.23`:
**0 DRIFT / 0 WARN**. Подробности: [AUDIT-10.md](AUDIT-10.md).
