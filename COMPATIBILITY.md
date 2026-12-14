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

**Бывший разрыв (P0, исправлен в `iConomy-v7.4`):** в `1.7.9-R0.2` метод
`getOnlinePlayers()` возвращал `Player[]`, поэтому скомпилированный вызов имеет дескриптор
`()[Lorg/bukkit/entity/Player;`. На HaswellCore такого метода нет → `NoSuchMethodError` при
начислении процентов, purge/empty, `OrbDB`/`InventoryDB` и в `/money top`.
Все вызовы заменены на `Common.onlinePlayers()`, который резолвит метод рефлексией и понимает
оба варианта (`Player[]` и `Collection`), с фолбэком на `_INVALID_getOnlinePlayers()`.
**Прямые вызовы `iConomy.Server.getOnlinePlayers()` запрещены** — это проверяется в CI.

Прочие замечания по ядру:

- Ядро не скачивает библиотеки автоматически (см. его README), а iConomy при старте тянет
  JDBC-драйверы по HTTP в `lib/` в рабочем каталоге сервера. Рекомендуется упаковывать
  драйверы в JAR или явно класть их в `HaswellCore-libraries.zip`.
- `InventoryDB` читает/пишет `<world>/players/*.dat` через NBT 1.7.10. Формат совпадает, но
  перезапись офлайн-файла теряет чары/лор/NBT предметов (см. `ANALYSIS.md`).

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

**Известный разрыв (P1):** код проверяет узлы `iCo.*` (`iCo.holdings`, `iCo.payment`,
`iCo.accounts.*` — `iConomy.java:149-196`), а `plugin.yml` объявляет и документирует `iConomy.*`.
PEX может выдать игроку `iCo.payment` вручную, но выданный документированный узел
`iConomy.payment` или wildcard `iConomy.*` **не сработает**: незарегистрированные узлы
дефолтятся в «только OP». Перед передачей прав администраторам нужно привести узлы к одному
префиксу (лучше к `iConomy.*` из `plugin.yml`) и перепроверить конфиги PEX.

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
- предупреждения о трёх известных разрывах (права, отсутствие Vault, адаптер LWC).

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
| `iConomy-v7.4` | Зафиксирован контракт совместимости с HaswellCore / LWC / PermissionsEx, добавлена проверка в CI. Исправлен бинарный разрыв `getOnlinePlayers()` с ядром HaswellCore (`1.7.9-R0.3`), все 7 вызовов переведены на `Common.onlinePlayers()`. |
