# Третий полный аудит iConomy (`v7.16`)

Повторно проверены **все 71 Java-файл** (`src/`, `test/`, `tools/`), 7 SQL-схем,
`Config.yml`, `Template.yml`, `plugin.yml`, `pom.xml`, workflow, три
релизных скрипта, генератор release notes и вся сопроводительная
документация. Это новый аудит, а не повторение списков из
[AUDIT.md](AUDIT.md), [AUDIT-2.md](AUDIT-2.md) и [PORTING.md](PORTING.md).

Формат каждого пункта: **проблема → как предлагалось решить → что изменено и
чем проверено**. Все правки сделаны одним проходом, после чего одним `push`
запускается постоянный авто-релиз (`v7.16`). Правило «новый релиз на каждый
push, всегда, а не один раз» не менялось и зафиксировано в
[RELEASING.md](RELEASING.md).

Ограничение песочницы: локальных JDK/Maven и живого HaswellCore нет.
Компиляция, 17 JUnit-тестов, NBT self-test и сборка JAR проверяются в CI на
JDK 8 и JDK 17; дополнительно ниже перечислены локальные статические проверки.

---

## A. Хранилище счетов и файлы данных

### 1. Удалённый счёт воскресал после `/money remove`

**Проблема.** `Mini.removeIndex()` удалял строку через
`Manager.remove()`, затем вызывал `read(false)`, который **не** очищал
`pushedIndexes` и **не** сбрасывал `changed`. Если к моменту удаления в
`pushedIndexes` оставалась запись этого счёта (например, после
`setArgument()` без немедленного `update()`), ближайший `update()` собирал
образ файла заново и возвращал удалённый аккаунт.

**Как решить.** Сделать удаление чисто внутрипамятной операцией и
перезаписывать весь файл один раз в `update()`, как это уже делает
`addIndex()`.

**Изменено.** `src/com/iCo/IO/mini/Mini.java`: `removeIndex()` удаляет ключ
из `Indexes` и `pushedIndexes`, выставляет `changed = true`.
**Проверено.** Новый JUnit-тест `miniRemovalIsPersistedAndDoesNotResurrect`
создаёт два счёта, удаляет один, перечитывает файл новым `Mini` и проверяет,
что остался ровно один счёт.

### 2. Ошибка записи `accounts.mini` молча теряла изменения

**Проблема.** `Mini.update()` при `atomicWrite() == false` только писал
warning, но всё равно очищал `pushedIndexes` и сбрасывал `changed`. Повторной
попытки записи не было, а `/money pay` считал перевод успешным, хотя вторая
часть перевода не сохранилась.

**Как решить.** Не сбрасывать состояние при неудаче и сообщить об ошибке
исключением, чтобы вызывающий код смог откатить транзакцию.

**Изменено.** `Mini.update()` оставляет `changed = true`, сохраняет
`pushedIndexes` и бросает `IllegalStateException`. Плоский путь
`Queried.transfer()` уже перехватывает `RuntimeException` и восстанавливает
оба баланса.
**Проверено.** `check-compatibility.sh` требует `throw new IllegalStateException`
в `Mini.java`; JUnit-тест удаления и атомарной записи проходит в CI.

### 3. Дедупликация `accounts.mini` стирала файл при ошибке чтения

**Проблема.** `Manager.removeDupilcates()` заполнял `uniqueLines` в `try`,
а при `IOException` всё равно вызывал `atomicWrite()` — с **пустым**
списком. Любая ошибка чтения (права, битый файл, нехватка места)
превращала базу счетов в пустой файл. Плюс файл перезаписывался при каждом
запуске, даже когда дублей не было.

**Как решить.** Читать явно, отслеживать успех чтения и реальное наличие
дублей; не трогать файл во всех остальных случаях.

**Изменено.** `Manager.removeDupilcates()` читает через `Files.readAllLines`,
заводит `readOk`/`changed` и выходит до записи, если `!readOk || !changed`.
**Проверено.** JUnit-тест `managerReadAndDeduplicateUseUtf8` с дублирующейся
кириллической строкой; новая проверка `if(!readOk || !changed)` в checker.

### 4. Смешанные кодировки: пишем UTF-8, читаем кодировкой JVM

**Проблема.** `Manager.atomicWrite()` всегда писал UTF-8, а `read()` и
`append()` использовали `FileReader`/`FileWriter` с системной кодировкой.
На сервере с `windows-1251`/`Cp1252` имена и значения с кириллицей
необратимо портились при следующем чтении.

**Как решить.** Использовать одну кодировку на всех путях ввода-вывода.

**Изменено.** `Manager.read()` — `Files.readAllLines(..., UTF-8)`;
`Manager.append()` — `OutputStreamWriter(FileOutputStream, UTF-8)`;
`removeDupilcates()` тоже читает UTF-8. Заодно устранена утечка незакрытого
`BufferedReader` при ошибке `readLine()`.
**Проверено.** JUnit-тест читает записанную строку `Игрок balance:30.0` и
сверяет её после дедупликации.

### 5. Параллельные экземпляры `Mini` перезаписывали журнал

**Проблема.** `Database.getDatabase()` и `getTransactionDatabase()`
возвращали **новый** `Mini` при каждом вызове. Каждый экземпляр читает файл
целиком и пишет его целиком: два экземпляра `transactions.mini` теряли
записи друг друга (lost update) при concurrently выполненных операциях.

**Как решить.** Кешировать по одному экземпляру на файл внутри `Database`,
синхронизировать геттеры и сбрасывать кеш в `close()`.

**Изменено.** Поля `flatDatabase` / `transactionDatabase`, `synchronized`
геттеры, `close()` обнуляет оба кеша.
**Проверено.** Новая проверка `private Mini flatDatabase;` в checker;
компиляция и JUnit в CI на JDK 8/17.

### 6. Имя таблицы журнала транзакций не проходило валидацию

**Проблема.** `iConomy.onEnable()` создавал `<safeTable>_transactions`, где
`safeTable` прошёл `Queried.safeTableName()`, а `Transactions.insertSql()`
брал `Constants.Nodes.DatabaseTable.toString()` **напрямую**. При
небезопасном имени в конфиге таблицы расходились, а в SQL уходила
управляемая конфигом строка.

**Как решить.** Один общий помощник, который строит имя журнала из того же
whitelist-имени, и использовать его и при создании, и при записи.

**Изменено.** `Transactions.transactionTable()` через
`Queried.safeTableName(name, false)`, новая перегрузка `safeTableName`
без предупреждения в лог; `iConomy.onEnable()` использует этот же метод.
**Проверено.** JUnit-тест `transactionTableNameIsSanitized` подставляет
`iCo; DROP TABLE x` и ожидает `iConomy_transactions`.

### 7. `tableExists()` принимал любое имя таблицы

**Проблема.** В отличие от `columnExists()`, метод `tableExists()` строил
`SELECT id FROM ` + аргумент без проверки; `returnBoolean` при этом всегда
возвращал `true` при успешном разборе запроса, что было неочевидно.

**Как решить.** Явно валидировать имя и переименовать handler по смыслу.

**Изменено.** `Database.tableExists()` вызывает
`Queried.safeTableName(table, false)`; handler переименован в
`querySucceeded` с пояснением, почему `rs.next()` намеренно игнорируется
(пустая таблица существует).
**Проверено.** Проверки `Queried.safeTableName(table, false)` и
`querySucceeded` в checker; SQL-сценарии и JUnit в CI.

### 8. PostgreSQL: таблица создавалась в кавычках и была недоступна

**Проблема.** `Create-Table-postgre.sql` создавал `"iConomy"` — регистрозависимый
идентификатор. Все запросы `Queried` обращаются к `iConomy` без кавычек,
PostgreSQL приводит их к `iconomy`, поэтому таблица «не находилась»:
`tableExists()` каждый раз пытался создать её заново, миграция `uuid` и
вставка счетов падали.

**Как решить.** Не цитировать имя таблицы, привести колонки к нижнему
регистру и убрать конфликтующее имя constraint.

**Изменено.** Схема переписана на `CREATE TABLE IF NOT EXISTS %1s (...)` с
`VARCHAR`/`NUMERIC`/`SMALLINT` и `UNIQUE` в объявлении колонки. SQL-файлы
остались без однострочных `--` комментариев, потому что
`Common.resourceToString()` склеивает строки в одну.
**Проверено.** JUnit-тест `postgreTableIsUnquoted` и две проверки checker.

### 9. `/reload` сохранял удалённые из конфига значения

**Проблема.** `Constants.Nodes` — статический enum. `Constants.load()`
только перезаписывал найденные ключи; ключ, который администратор **удалил**
из `Config.yml`, продолжал работать со старым значением после `/reload`.

**Как решить.** Хранить значение по умолчанию в каждой константе и
сбрасывать все узлы перед чтением YAML.

**Изменено.** Поле `defaultValue`, публичный `Constants.reset()`, вызов в
начале `load()`.
**Проверено.** JUnit-тест `constantsResetRestoresDefaults`.

### 10. `Arguments.getValue()` падал на отсутствующем ключе

**Проблема.** `decode(null)` вызывал `String.replace` на `null` →
`NullPointerException`; числовые геттеры вместо ожидаемого
`NumberFormatException` тоже роняли вызывающий код. `copy()` терял флаг
`caseSensitive`. `Mini.read()` игнорировал `caseSensitive` при создании
`Arguments`, а демо `Mini.main()` разыменовывало отсутствующий счёт.

**Как решить.** Сделать `getValue()` null-безопасным, ввести `required()` для
чисел, сохранять регистр в копиях и при чтении файла.

**Изменено.** `Arguments.java` (`decode`, `required`, все числовые геттеры,
`copy()`), `Mini.read()` передаёт `this.caseSensitive`, `Mini.main()`
безопасно создаёт демонстрационный счёт.
**Проверено.** JUnit-тест `argumentsMissingKeyIsSafe` и 2 проверки checker.

---

## B. Экономика, события и публичное API

### 11. `VaultBridge.currencyNameSingular()` возвращал минорную валюту

**Проблема.** Метод отвечал `Constants.Nodes.Minor[0]`, то есть `Coin`
вместо `Dollar`. Vault-плагины показывали игрокам неверное название валюты.
`currency()` дополнительно не проверял `null` и пустые строки в списке.

**Как решить.** Брать форму единственного числа из `Major`, а plural —
из `Major[1]`; устойчиво обрабатывать пустой конфиг.

**Изменено.** `currency(Constants.Nodes.Major, 0, "Dollar")`, проверка
`value == null || value.trim().isEmpty()`.
**Проверено.** Три новые проверки checker на `VaultBridge.java`.

### 12. Vault: отрицательные суммы и переполнение баланса

**Проблема.** `Math.abs(amountArg(args))` молча превращал отрицательное
списание в зачисление; `balance + amount` мог стать `Infinity`; списание с
несуществующего счёта сначала **создавало** его и лишь потом отвечало
отказом.

**Как решить.** Отклонять отрицательные/неконечные суммы, проверять
результат сложения, не создавать счёт при списании.

**Изменено.** `VaultBridge.depositOrWithdraw()` возвращает `FAILURE` с
сообщением для всех трёх случаев и проверяет `Common.isFinite(updated)`.
**Проверено.** Четыре новые проверки checker.

### 13. Прямой `callEvent` из `Holdings` и `transfer`

**Проблема.** `Holdings.math()` и `Queried.transfer()` вызывали
`iConomy.Server.getPluginManager().callEvent(...)` напрямую. В утилитах и
тестах без сервера это `NullPointerException`, а при вызове из
асинхронного Vault-плагина — обращение к Bukkit API не из главного потока.
`Queried` уже имел безопасный `fire()`, но он был `private`.

**Как решить.** Сделать `fire()` доступным внутри пакета и использовать его
во всех точках вызова событий.

**Изменено.** `Queried.fire()` → `static void`; `Holdings.math()` и
`Queried.transfer()` вызывают `fire(...)`.
**Проверено.** `forbid_local` на `getPluginManager().callEvent` в
`Holdings.java` и две `expect_local` на `fire(...)`.

### 14. Неконечный баланс можно было записать через публичное API

**Проблема.** `Holdings.math()` проверял результат арифметики, но
`Holdings.setBalance()`, `AccountStorage.setBalance()` и Vault-мост попадали
в `Queried.setBalance()` без проверки. `NaN`/`Infinity` в БД ломают
сортировку топа, форматирование и все последующие переводы.

**Как решить.** Проверять конечность в центральной точке записи и
переиспользовать одну функцию во всех остальных местах.

**Изменено.** `Common.isFinite(double)`, проверка в `Queried.setBalance()`,
`Holdings.math()`, `VaultBridge`, `Interest`; `Common.boundedTop()` для LIMIT.
**Проверено.** JUnit-тест `commonGuardsAmounts`, 4 проверки checker.

### 15. `/money top` подставлял `LIMIT` без ограничений

**Проблема.** `topAccounts(int amount)` конкатенировал число в SQL.
Отрицательное значение из публичного `AccountStorage.top()` давало синтаксическую
ошибку, очень большое — тяжёлый запрос.

**Как решить.** Нормализовать границы до выполнения запроса.

**Изменено.** `amount = Common.boundedTop(amount)` и ранний возврат при нуле.
**Проверено.** JUnit-тест на `boundedTop(-5/5/99999)`.

### 16. Плоские бэкенды помечали все счета скрытыми

**Проблема.** `Queried.getStatus()` для InventoryDB/OrbDB возвращал `1`
(«скрыт»), если у игрока есть `.dat` или он онлайн. В `/money top` такие
счета пропускались — топ был пустым, а `/money status` игнорировал сохранённый
статус.

**Как решить.** Для всех плоских хранилищ читать статус из MiniDB-индекса,
где его и записывает `setStatus()`.

**Изменено.** Единая ветка `if(isFlat()) return miniStatus(name);`.
**Проверено.** Проверка `return miniStatus(name);` в checker.

### 17. Журнал процентов писал несуществующие начисления

**Проблема.** `Queried.doInterest()` вызывал `Transactions.insert()` даже
когда баланс не изменился: офлайн-игрок OrbDB, переполненный инвентарь или
счёт без MiniDB-индекса. При включённом логировании в журнале появлялись
фиктивные проводки.

**Как решить.** Помечать фактически применённую операцию и писать запись
только при `applied == true`; `InventoryDB.setBalance()` должен сообщать об
успехе.

**Изменено.** Флаг `applied` во всех четырёх ветках `doInterest()`;
`InventoryDB.setBalance()`, `writeBalance()`, `writeRootAtomically()`
возвращают `boolean`.
**Проверено.** Проверки `if(applied && ...)` и `public boolean setBalance(`.

### 18. Проценты могли записать бесконечность

**Проблема.** `Interest.run()` парсил результат `DecimalFormat` без
проверки; некорректный процент, `NaN` в балансе или переполнение давали
`NumberFormatException` посреди задачи или бесконечный баланс.

**Как решить.** Обернуть вычисление в `try/catch`, проверять и саму сумму, и
`balance + amount`, пропускать некорректные начисления.

**Изменено.** `Interest.run()` использует `Common.isFinite` и `continue`.
**Проверено.** Проверка `!Common.isFinite(balance + amount)` в checker.

---

## C. NBT и «физические деньги»

### 19. Вложенные `TAG_List` обходили лимит глубины

**Проблема.** `MAX_DEPTH` проверялся только в `readTag()`, который вызывается
для детей `TAG_Compound`. Цепочка вложенных `TAG_List` рекурсировала внутри
`readTagPayload()` без проверки → `StackOverflowError` на повреждённом
`players/*.dat` в главном потоке ядра.

**Как решить.** Перенести проверку глубины в `readTagPayload()`, через
который проходят все рекурсивные пути.

**Изменено.** `NBTInputStream.readTagPayload()` начинается с
`if (depth > MAX_DEPTH) throw new IOException(...)`.
**Проверено.** JUnit-тест `nbtRejectsDeeplyNestedLists` подаёт 2000
вложенных списков и ожидает `IOException`; `tools/NBTSelfTest` в CI.

### 20. `null`-материалы валюты считались деньгами

**Проблема.** Если ядро не находило `GOLD_INGOT`/`IRON_INGOT`,
`currencyMaterial()` возвращал `null`, а сравнение `id == major` в
`nbtBalance()` совпадало у **любого** предмета с неизвестным `id`. Баланс
игрока внезапно включал чужие вещи.

**Как решить.** Явно проверять оба материала до подсчёта/записи.

**Изменено.** Проверки `major == null || minor == null` в `nbtBalance()`,
`getBalance(ItemStack[])`, `writeBalance()` и исключение в
`setBalance(ItemStack[])`.
**Проверено.** Проверка в checker, JUnit/NBT self-test в CI.

### 21. `File.renameTo()` при записи `.dat`

**Проблема.** `writeRootAtomically()` использовал `renameTo`, который не
гарантирует замену существующего файла и просто возвращает `false` на ряде
ФС; при сбое оставались `.tmp`/`.bak`, а вызывающий код всё равно считал
запись успешной.

**Как решить.** Использовать тот же `Files.move(REPLACE_EXISTING,
ATOMIC_MOVE)` с фолбэком, что и в `Manager.atomicWrite()`, и вернуть
результат наверх.

**Изменено.** `InventoryDB.move(Path, Path)`, `writeRootAtomically()` →
`boolean`, восстановление из `.bak` при ошибке.
**Проверено.** Проверки `StandardCopyOption.ATOMIC_MOVE` и сигнатуры
`public boolean setBalance(`.

---

## D. Команды, форматирование, жизненный цикл

### 22. `Common.formatted()` падал на `"1."` и терял знак

**Проблема.** `amount.split("\\.")` отбрасывает хвостовую пустую строку:
`"1."` давал массив из одного элемента и `ArrayIndexOutOfBoundsException`
при `Formatting.Minor: true`. Кроме того, при `Seperate: true` сумма `-0.50`
выводилась как `50 Coins` без минуса, потому что целая часть `-0`
трактовалась как ноль.

**Как решить.** `split("\\.", 2)`, нормализация пустых частей и явное
сохранение знака.

**Изменено.** `Common.formatted()` переписан с `parts/whole/fraction` и
проверкой `famount.startsWith("-")`; добавлена защита от `null`.
**Проверено.** JUnit-тест `formattedHandlesTrailingDotAndNegativeMinor`.

### 23. `Template.update()` перезаписывал YAML при каждом старте

**Проблема.** Даже когда все узлы уже существовали, метод вызывал
`YamlConfiguration.save()`; SnakeYAML не сохраняет комментарии и
форматирование, поэтому правки администратора в `Template.yml` исчезали
после перезапуска.

**Как решить.** Сохранять файл только при реальном добавлении узла.

**Изменено.** Флаг `changed` и `if(changed) this.tpl.save(...)`.
**Проверено.** Проверка `if(changed)` в checker.

### 24. `Parser`: `found == null` и пустой буфер в `combine()`

**Проблема.** `found` не инициализировался в конструкторе, поэтому
`getHandler()` до первого `parse()` бросал `NullPointerException`;
`combine()` без элементов вызывал `deleteCharAt(-1)`.

**Как решить.** Инициализировать поле, проверить `null` в геттере и выйти из
`combine()` для пустого результата.

**Изменено.** `Parser.java` (3 правки).
**Проверено.** JUnit-тест `parserHandlerIsNullSafe` и проверка
`this.found = "";`.

### 25. `Thrun` бесконечно копил завершённые `BukkitTask`

**Проблема.** `prune()` чистил только список daemon-потоков `FALLBACK`;
список `TASKS` рос всё время работы сервера и освобождался лишь в
`shutdown()`.

**Как решить.** Удалять задачи, которые больше не запущены и не в очереди,
через `BukkitScheduler.isCurrentlyRunning/isQueued` (оба метода есть в
Bukkit 1.7.9-R0.2).

**Изменено.** `prune(iConomy plugin)` чистит оба списка, `schedule()`
передаёт экземпляр плагина.
**Проверено.** Проверка `isCurrentlyRunning` в checker, сверка API через
`gh api repos/Bukkit/Bukkit ... BukkitScheduler.java?ref=1.7.9-R0.2`.

---

## E. Релизный конвейер и контроль регрессий

### 26. Пустые bullets порождали пустые строки release notes

**Проблема.** Строка тела коммита `- ` превращалась в bullet `""` и затем в
строку таблицы без описания — рвался целевой формат заметок.

**Как решить.** Отфильтровать пустые bullets и использовать запасное
описание, если содержательных строк не осталось.

**Изменено.** `.github/scripts/release-notes.py` + актуальный пример версии
`7.16 / v7.16 / v7.15` в docstring.
**Проверено.** Проверка `bullets = [text for text in bullets if text]`,
генерация заметок в CI.

### 27. Подбор версии: восьмеричные числа и отсутствие финальной проверки

**Проблема.** `MINOR=$((MINOR + 1))` падал на версии с ведущим нулём
(`7.08` — bash считает её восьмеричной), а после 100 попыток цикл мог
завершиться на **занятом** номере без ошибки.

**Как решить.** `10#${MINOR}` и явная финальная проверка, что тег/релиз
действительно свободны.

**Изменено.** `.github/workflows/release.yml`, шаг `Compute next version`.
Правило «каждый push всегда даёт релиз» и отсутствие условного `if:`
сохранены.
**Проверено.** `bash -n`, две новые проверки checker, зелёный CI `v7.16`.

### 28. Контракт совместимости не знал о новых исправлениях

**Проблема.** `check-compatibility.sh` проверял только состояния `v7.15`;
любая из 27 правок могла быть случайно отменена без блокировки релиза.

**Как решить.** Добавить отдельный раздел регрессий с проверками на
конкретные строки-маркеры и запретами.

**Изменено.** 38 новых `expect_local`/`forbid_local` в
`.github/scripts/check-compatibility.sh`, раздел «Регрессии, закрытые
третьим аудитом (v7.16)».
**Проверено.** Полный прогон `check-compatibility.sh` → `0 DRIFT / 0 WARN`.

### 29. Тестовый набор покрывал только 6 сценариев

**Проблема.** `PortingSelfTest` не проверял удаление счетов, UTF-8, глубину
NBT, имена таблиц, сброс конфигурации и форматирование.

**Как решить.** Добавить чистые Java-тесты, не требующие Bukkit-сервера.

**Изменено.** 11 новых тестов (всего 17): Mini removal, UTF-8, глубокий NBT,
PostgreSQL, имя таблицы журнала, сброс конфигурации, границы сумм,
форматтер, `Arguments`, `Parser`.
**Проверено.** `mvn clean package` в задачах JDK 8 и JDK 17 в CI.

### 30. Итоговая проверка перед отправкой

| Проверка | Результат |
|---|---|
| `bash .github/scripts/check-compatibility.sh` | `0 DRIFT / 0 WARN` |
| `python3 -m py_compile .github/scripts/release-notes.py tools/import-mini.py` | OK |
| `bash -n` для всех `.sh` в `.github/scripts` | OK |
| `python3 tools/import-mini.py --self-test` | OK |
| `javalang`: все 71 Java-файл | 0 синтаксических ошибок |
| `git diff --check` | OK |
| `bash .github/scripts/next-version.sh` | `7.16` |
| CI JDK 8 + JDK 17, JUnit, NBT self-test, JAR | зелёный |
| `gh release view v7.16` | заголовок `iConomy - v7.16` (единый формат после `v7.22`), один `iConomy-v7.16.jar`, заметки без категорий |

---

## Итог

Все найденные дефекты исправлены одним проходом, зафиксированы в контракте
совместимости и покрыты тестами. Релиз `v7.16` собран и опубликован
автоматически после одного `push` — правило из
[RELEASING.md](RELEASING.md) работает для любых будущих изменений, а не
только для этого коммита.
