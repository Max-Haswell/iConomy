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
| [HaswellCore](https://github.com/Max-Haswell/HaswellCore) | `arena/26aeb1cc-crucible-haswell` | Серверное ядро: форк Crucible/Thermos, CraftBukkit + Forge для MC 1.7.10. **Содержит собственные исходники Bukkit API** (`bukkit/`) | `org.bukkit:bukkit:1.7.9-R0.3-SNAPSHOT`, CraftBukkit `v1_7_R4` |
| [LWC](https://github.com/Max-Haswell/LWC) | `arena/8f1b5ccc-lwc` | Защита сундуков/печей; списывает деньги за защиты, проверяет права | `4.6.36`, `spigot-api:1.8.8-R0.1-SNAPSHOT`, VaultAPI 1.7 |
| [PermissionsEx](https://github.com/Max-Haswell/PermissionsEx) | `arena/324fa2da-permissionsex` | Права игроков/групп; реализует SuperPerms | `ru.tehkode:PermissionsEx` (`${revision}`), `bukkit:1.8.8-R0.1-SNAPSHOT` |

Сам iConomy: `com.iCo`, `main: com.iCo.iConomy`, команда `/money` (алиасы `iConomy`, `iCo`),
компилируется против `org.bukkit:bukkit:1.7.9-R0.2`, JDK 8, `source/target 1.6`.

---

## 1. HaswellCore — самый жёсткий контракт

Ядро задаёт **бинарный** API, с которым плагин работает в рантайме. Важно, что плагин
скомпилирован против `1.7.9-R0.2`, а ядро предоставляет `1.7.9-R0.3-SNAPSHOT`.

| Метод / возможность | В ядре | Используется в iConomy |
|---|---|---|
| `Server#getOnlinePlayers()` | `Collection<? extends Player>` (старый вариант — `_INVALID_getOnlinePlayers(): Player[]`) | да, 7 точек (`Interest`, `Queried`) |
| `Server#getPlayer(String)`, `getPluginManager()`, `getLogger()`, `getWorlds()` | есть | да |
| `Material#getMaterial(int)`, `ItemStack(int,int,short)`, `ItemStack#getTypeId()` | есть | да, `InventoryDB` |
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
- Плагин собран против `1.7.9-R0.2`, ядро даёт `1.7.9-R0.3-SNAPSHOT`; любые новые вызовы
  Bukkit API нужно сверять с `HaswellCore/bukkit/` — проверка в CI ловит дрейф сигнатур.

---

## 2. LWC — экономика пока не подключается

`LWC.java` выбирает провайдера валюты в таком порядке:

1. установлен **Vault** → `VaultCurrency` (`net.milkbowl.vault.economy.Economy`);
2. иначе установлен плагин с именем `iConomy` → смотрит на имя main-класса:
   - `com.iConomy.*` → `iConomy5Currency` (пакет `com.iConomy.*`),
   - **всё остальное** → `iConomy6Currency` (пакет `com.iCo6.*`);
3. иначе BOSEconomy / Essentials / `NoCurrency`.

Наш main-класс — `com.iCo.iConomy` → LWC выбирает `iConomy6Currency`, который линкуется с
`com.iCo6.iConomy`, `com.iCo6.system.Accounts`, `com.iCo6.Constants`. Этого пакета в iConomy 7.1
нет: возникает `NoClassDefFoundError`, LWC его глушит (`catch (NoClassDefFoundError e) {}`)
и **молча остаётся с `NoCurrency`** — платные защиты перестают списывать деньги.
В `core/pom.xml` LWC эти API подключены как `system`-зависимости от `lib/plugins/iConomy5.jar`
и `lib/plugins/iConomy6.jar`, то есть смена пакета в нашем плагине ничего не исправит.

Варианты решения (нужно выбрать до включения экономики в LWC):

- **A (рекомендуется):** реализовать в iConomy провайдера Vault `Economy` и зарегистрировать его
  в `ServicesManager`. Требует зависимости VaultAPI и наличия Vault на сервере; тогда LWC
  пойдёт по ветке 1. Заодно снимет проблему с другими плагинами-магазинами.
- **B:** добавить в LWC адаптер `com.iCo.*` (правка в чужом репозитории, ветка
  `arena/8f1b5ccc-lwc`) и условие в выборе провайдера.
- **C:** поставить в iConomy JAR классы-обёртки `com.iCo6.*`, делегирующие в `com.iCo.*`.
  Быстро, но грязно и конфликтует с настоящим iConomy 6.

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
- предупреждения о двух оставшихся разрывах (отсутствие Vault `Economy`, адаптер LWC `com.iCo6.*`);
- отсутствие регрессий, найденных при аудите `v7.11` (см. [AUDIT.md](AUDIT.md)).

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
5. Если меняется **публичное API** (`Accounts`, `Holdings`, `Queried`, события) → проверить,
   не используют ли его адаптеры LWC и не нужен ли слой совместимости `com.iCo6`.
6. Если меняется **работа с БД / файлами** → учесть, что ядро не подтягивает библиотеки
   автоматически, а `InventoryDB` пишет в `players/*.dat` ядра.
7. После пуша убедиться, что шаг «Compatibility check» в Actions зелёный, а релиз
   получил ожидаемый номер (см. `RELEASING.md`).

---

## 6. История

| Релиз | Что сделано |
|---|---|
| `v7.4` | Зафиксирован контракт совместимости с HaswellCore / LWC / PermissionsEx, добавлена проверка в CI. Исправлен бинарный разрыв `getOnlinePlayers()` с ядром HaswellCore (`1.7.9-R0.3`), все 7 вызовов переведены на `Common.onlinePlayers()`. |
| `v7.14` | Второй повторный аудит кода ([AUDIT-2.md](AUDIT-2.md)): безопасные геттеры конфигурации, парсер команд и шаблоны, SQL-журнал транзакций, отказ от автосоздания счетов, поддержка онлайн-игроков InventoryDB/OrbDB, журнал изменения баланса, защита NBT и единый логгер файлового менеджера. Контракт CI расширен, 2 известных предупреждения сохранены. |
| `v7.13` | Из release notes всех 12 опубликованных релизов удалены жирные слова-категории; в таблице осталось только пронумерованное описание изменений. Генератор, документация и проверка контракта обновлены. |
| `v7.12` | Формат git-тегов приведён к `v7.N`: переименованы все опубликованные теги, обновлены автоматический счётчик версий, workflow, release notes, документация и проверка контракта. Имя JAR-ассета оставлено прежним. |
| `v7.11` | Повторный аудит кода ([AUDIT.md](AUDIT.md)): 23 исправления — отрицательные суммы команд, атомарный перевод `/money pay`, ложный `false` при создании SQL-счета, форматирование валюты, проценты на H2/PostgreSQL, `/money empty` на SQLite, конверсия 5.x → 6.x, защита от битого NBT, успешные `return true` в командах, узлы прав `iConomy.*`. Разрыв с PEX устранён; в CI осталось 2 предупреждения (Vault и адаптер LWC). |
| `v7.5` | Устранены все найденные разрывы с HaswellCore: драйверы в JAR без сетевой загрузки, безопасная работа с NBT 1.7.10/Forge, главный поток Bukkit вместо фоновых `Timer`, демон-потоки, отказ от глобальной локали и мёртвой зависимости Permissions 2.7.4, корректное отключение при ошибке БД, фикс конфигов и вечного цикла в `/money top`. |
