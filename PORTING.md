# Портирование iConomy 7.1 → 7.15

Цель — не точечные правки, а закрытие **всех доступных пунктов плана**
из раздела 9 [ANALYSIS.md](ANALYSIS.md) одним проходом. Работы выполнены на
ветке `arena/3a7abda5-iconomy`, базовый контракт HaswellCore / LWC / PEX
сохранён. Итог — автоматический релиз `v7.15`; правило «новый релиз на
каждый push» закреплено в [RELEASING.md](RELEASING.md) и в workflow.

| # | Пункт портирования | Решение | Статус |
|---|---|---|---|
| 1 | Вендорный DbUtils → Maven-зависимость | `commons-dbutils:1.7`, удалён `src/com/iCo/util/org/`, импорты заменены на `org.apache.commons.dbutils.*` | исправлено |
| 2 | Убрать неиспользуемые `gson`, `build.xml`, добавить `LICENSE` / `NOTICE` | зависимость и NetBeans-файл удалены, добавлены лицензия и список сторонних компонентов | исправлено |
| 3 | `AccountStorage` + реализация, whitelist имён таблиц, HikariCP | интерфейс `AccountStorage`, `QueriedStorage`, `Queried.safeTableName()`, пул `HikariDataSource` для SQL | исправлено |
| 4 | `Thrun` / `Timer` → Bukkit scheduler | `Thrun.init()` планирует `runTaskAsynchronously`, `shutdown()` отменяет задачи; фолбэк — демон-поток | исправлено |
| 5 | Синхронный доступ к Mini + temp-file/atomic move | мутаторы `Mini` синхронизированы, `update()` пишет полный файл через `Files.move(..., ATOMIC_MOVE)` | исправлено |
| 6 | Убрать статический `Messaging.sender` и общий `Template` | `ThreadLocal<CommandSender>`, `Messaging.clear()`, `iConomy.newTemplate()` на каждое сообщение | исправлено |
| 7 | Конфиг: `Percent`/`Percentage`, Min/Max, `Announce`, `Template.update()`, `Purging` | оба ключа процента, Min/Max на своих местах, `InterestAnnounce` рассылает `interest.announcement`, чистка по умолчанию выключена | исправлено |
| 8 | Коллизия алиаса `-t` (`top` и `take`) | `-t` оставлен за `top`, списание переведено на `-take` | исправлено |
| 9 | SQLite: `IF NOT EXISTS`, уникальный индекс без хардкода `iconomy` | схема переписана на `UNIQUE` в `CREATE TABLE`, `IF NOT EXISTS` добавлен во все 4 диалекта | исправлено |
| 10 | Вызывать все 5 кастомных событий | `AccountCreation`, `AccountRemoval`, `AccountReset`, `HoldingsSet`, `HoldingsUpdate` вызываются из `Queried` | исправлено |
| 11 | Публичный getter и `ServicesManager` | `iConomy.getPlugin()`, `getAccounts()`, регистрация `Accounts` и `AccountStorage` как сервисов Bukkit | исправлено |
| 12 | Жизненный цикл `/reload` | статика больше не обнуляется, `TerminalSupport` сбрасывается в исходное значение, кэши `Queried.reset()`, пул БД закрывается | исправлено |
| 13 | Bukkit/Spigot 1.13+: `api-version`, UUID-счета, отказ от числовых ID | `api-version: 1.13`, колонка `uuid` + миграция, `Account.getUniqueId()`, имена материалов, строковые `id` в NBT | исправлено |
| 14 | Интеграция с Vault `Economy` | `VaultBridge` через reflection + динамический Proxy, регистрация в `ServicesManager`, `softdepend: [Vault]` | исправлено |
| 15 | LWC выбирает `com.iCo6.*` и остаётся с `NoCurrency` | добавлены классы-обёртки `com.iCo6.*`, делегирующие в `com.iCo.*` | исправлено |
| 16 | Java 17, Maven Central, CI, JUnit-тесты | релизная сборка на JDK 17, отдельная задача `jdk8-compat`, `source/target 1.8`, явный Maven Central, `PortingSelfTest` | исправлено |
| 17 | Миграция схемы и утилита импорта старых данных | `Migrate-Add-UUID.sql`, `tools/import-mini.py` с self-test, [docs/BACKUP.md](docs/BACKUP.md) | исправлено |
| 18 | Документация: команды, права, конфигурация, бэкап | [docs/COMMANDS.md](docs/COMMANDS.md), [docs/PERMISSIONS.md](docs/PERMISSIONS.md), [docs/CONFIGURATION.md](docs/CONFIGURATION.md), [docs/BACKUP.md](docs/BACKUP.md) | исправлено |
| 19 | Релиз **всегда**, а не один раз | из workflow убран `[skip release]`, нет условия `if:`, занятый номер пропускается автоматически, очередь запусков сохранена | исправлено |
| 20 | release notes без категорий | генератор и все опубликованные заметки содержат только пронумерованные описания | сохранено с `v7.13` |

## Что намеренно не делалось

- Полная замена имени счёта на UUID как первичного ключа: старые миры,
  `accounts.mini`, LWC и PEX работают с именами. UUID добавлен как
  совместимое поле/API, а не как ломающая миграция.
- Полный распил `Queried` на 4 независимые реализации хранилища: введён
  интерфейс `AccountStorage` и один делегирующий адаптер; ветвления внутри
  `Queried` сведены в `isFlat()`, но не удалены полностью.
- Байткод остаётся `target 1.8`: HaswellCore работает на JDK 8. JDK 17 —
  инструмент сборки, а не требование к рантайму.
- Paper/Spigot 1.13+ и живой Vault в песочнице отсутствуют: проверены
  компиляция, статический контракт, JUnit и NBT self-test. Поведение на
  живом сервере 1.13+ требует отдельного прогона.

## Проверки

- `javalang`: все Java-файлы `src/` и `tools/` распарсены.
- `python3 -m py_compile .github/scripts/release-notes.py`, `bash -n` для shell-скриптов.
- `python3 tools/import-mini.py --self-test`.
- `.github/scripts/check-compatibility.sh`: **0 DRIFT / 0 WARN**.
- CI: задача `jdk8-compat` + задача `release` на JDK 17, `mvn clean package`
  с JUnit-тестами, проверка состава JAR, расширенный `NBTSelfTest`, публикация
  только `iConomy-v7.N.jar`.

Подробная история релизов — [RELEASING.md](RELEASING.md), контракт —
[COMPATIBILITY.md](COMPATIBILITY.md), предыдущие аудиты —
[AUDIT.md](AUDIT.md) и [AUDIT-2.md](AUDIT-2.md).
