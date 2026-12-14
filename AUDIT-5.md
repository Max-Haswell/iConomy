# Пятый полный аудит iConomy перед `v7.18`

Проверены все 71 Java-файл (`src/`, `test/`, `tools/`), YAML-ресурсы, SQL-схемы,
`pom.xml`, workflow авто-релиза, генератор заметок, утилита импорта и вся документация.
Ниже — 46 групп: найденная проблема, как её следовало решить, что изменено и чем проверено.

## 1. Каскадная подстановка во второй перегрузке Messaging.argument()

- **Найденная проблема:** Метод с Object[] arguments/points последовательно вызывал String.replace(): значение первого алиаса снова подставлялось следующим, а короткий ключ съедал часть длинного.
- **Как бы решили:** Собрать карту алиасов, отсортировать ключи по убыванию длины и выполнить один проход регулярным выражением из Pattern.quote().
- **Изменено и проверено:** `src/com/iCo/util/Messaging.java`; JUnit messagingArrayArgumentIsSinglePassAndLongestFirst, 2 проверки контракта.

## 2. Цвет &x не распознавался

- **Найденная проблема:** COLOR_CODE принимал только [0-9A-Fa-fK-Rr], поэтому hex-цвет Bukkit 1.16+ (&x&f&f...) оставался обычным текстом.
- **Как бы решили:** Добавить Xx в класс цветовых кодов; parse() уже приводит код к нижнему регистру.
- **Изменено и проверено:** `src/com/iCo/util/Messaging.java`; JUnit messagingHexColorAndResetCodes.

## 3. Hex-цвет попадал в консоль служебными §

- **Найденная проблема:** terminalize() не знал §x и оставлял в server.log цепочку из семи §-кодов вместо цвета/сброса.
- **Как бы решили:** При встрече §x пропускать маркер и до шести последующих пар §RR§GG§BB.
- **Изменено и проверено:** `src/com/iCo/util/Messaging.java`: int consumed; JUnit messagingHexColorAndResetCodes.

## 4. <r> и устаревший e-код не сбрасывали цвет

- **Найденная проблема:** colorize() просто удалял маркеры сброса, поэтому после <red> весь дальнейший текст игрока оставался красным.
- **Как бы решили:** Заменять оба маркера на §r, который понимают и Bukkit, и terminalize().
- **Изменено и проверено:** `src/com/iCo/util/Messaging.java`; JUnit messagingHexColorAndResetCodes.

## 5. Common.formatted() принимал NaN и Infinity

- **Найденная проблема:** Double.parseDouble() успешно разбирал неконечные строки, а Double.valueOf() дальше порождал «NaN Dollars» в сообщениях и API.
- **Как бы решили:** Проверять parsed через Common.isFinite() и подставлять «0» до форматирования.
- **Изменено и проверено:** `src/com/iCo/util/Common.java`; JUnit formattedRejectsNonFiniteAndPluralAcceptsNull.

## 6. readableSize() с отрицательным размером

- **Найденная проблема:** Отрицательное значение проходило через цикл делений и попадало в результат как «-5 B»; корректного размера файла быть не может.
- **Как бы решили:** Нормализовать size к нулю до расчёта единиц измерения.
- **Изменено и проверено:** `src/com/iCo/util/Common.java`; JUnit formattedRejectsNonFiniteAndPluralAcceptsNull.

## 7. readableProfile() с отрицательным временем

- **Найденная проблема:** TimeUnit.convert() сохранял знак, и в лог включения плагина уходило отрицательное время.
- **Как бы решили:** Нормализовать time к нулю до перевода наносекунд в миллисекунды.
- **Изменено и проверено:** `src/com/iCo/util/Common.java`; JUnit formattedRejectsNonFiniteAndPluralAcceptsNull.

## 8. plural(null) разыменовывал null

- **Найденная проблема:** Три перегрузки plural(Double/Integer/Long) сравнивали amount с числами без проверки; публичный вызов с null давал NullPointerException.
- **Как бы решили:** Явно вернуть форму 0 для null во всех трёх перегрузках.
- **Изменено и проверено:** `src/com/iCo/util/Common.java`; JUnit formattedRejectsNonFiniteAndPluralAcceptsNull.

## 9. Common.extract() обрезал Config.yml при сбое

- **Найденная проблема:** Ресурс копировался сразу в конечный FileOutputStream: прерывание записи оставляло пустой/битый конфиг, который больше не пересоздавался.
- **Как бы решили:** Писать во временный файл в каталоге плагина и атомарно перемещать его в конечный.
- **Изменено и проверено:** `src/com/iCo/util/Common.java`: File.createTempFile, Files.move; проверка контракта.

## 10. onlinePlayers() искал метод только на классе сервера

- **Найденная проблема:** На прокси-реализации Server конкретный класс мог не объявлять getOnlinePlayers(), хотя интерфейс org.bukkit.Server его содержит.
- **Как бы решили:** При NoSuchMethodException повторить поиск на org.bukkit.Server.class.
- **Изменено и проверено:** `src/com/iCo/util/Common.java`; проверка контракта.

## 11. Некорректные JDBC-URL по умолчанию в Constants

- **Найденная проблема:** При отсутствии System.Database.URL использовалась строка с обратными слешами mysql:\\localhost:3306\iCo; jdbcUrl() добавлял к ней jdbc: и получал неразбираемый URL.
- **Как бы решили:** Задать такие же значения по умолчанию, как в Config.yml: mysql://localhost:3306/iCo.
- **Изменено и проверено:** `src/com/iCo/Constants.java` (DatabaseUrl, ConvertURL); JUnit constantsDatabaseUrlDefaultIsRealJdbcUrl.

## 12. Тег v7.08 ломал next-version.sh

- **Найденная проблема:** $((last + 1)) интерпретировал минорную часть с ведущим нулём как восьмеричное число; 08/09 вызывали ошибку bash.
- **Как бы решили:** Использовать 10#${last}, как уже делает workflow при подборе свободного номера.
- **Изменено и проверено:** `.github/scripts/next-version.sh`; bash -n и проверка контракта.

## 13. Manager.atomicWrite() не всегда делал fallback

- **Найденная проблема:** На части ФС комбинация ATOMIC_MOVE + REPLACE_EXISTING отвергается UnsupportedOperationException, а не AtomicMoveNotSupportedException; accounts.mini оставался незаписанным.
- **Как бы решили:** Ловить оба исключения и повторять Files.move() без ATOMIC_MOVE.
- **Изменено и проверено:** `src/com/iCo/IO/mini/file/Manager.java`; проверка контракта.

## 14. Common.extract() не всегда делал fallback

- **Найденная проблема:** Тот же неперехваченный UnsupportedOperationException оставлял Config.yml не созданным.
- **Как бы решили:** Расширить multi-catch в методе извлечения ресурсов.
- **Изменено и проверено:** `src/com/iCo/util/Common.java`; проверка контракта.

## 15. InventoryDB.move() не всегда делал fallback

- **Найденная проблема:** При записи players/*.dat исключение комбинации опций прерывало сохранение физического баланса.
- **Как бы решили:** Расширить multi-catch и повторить обычное перемещение.
- **Изменено и проверено:** `src/com/iCo/IO/InventoryDB.java`; проверка контракта.

## 16. Mini(File data) удваивал имя файла в пути

- **Найденная проблема:** folder брался как data.getPath(), а database как data.getName(); Manager открывал <путь к файлу>/<имя файла> и не видел существующие счета.
- **Как бы решили:** Брать data.getAbsoluteFile().getParent() как каталог, имя файла оставлять в database.
- **Изменено и проверено:** `src/com/iCo/IO/mini/Mini.java` (оба конструктора); JUnit miniFileConstructorUsesParentDirectory.

## 17. Mini.addIndex() хранил чужой mutable Arguments

- **Найденная проблема:** Внутрь Indexes/pushedIndexes попадала ссылка на объект вызывающего; последующая правка меняла баланс в обход changed и не записывалась.
- **Как бы решили:** Копировать запись через entry.copy() перед публикацией в обеих картах.
- **Изменено и проверено:** `src/com/iCo/IO/mini/Mini.java`; JUnit miniAddIndexCopiesMutableArguments.

## 18. Mini.addIndex(null) падал до synchronized-метода

- **Найденная проблема:** Перегрузка addIndex(Arguments) сразу вызывала entry.getKey(), хотя synchronized-версия уже умела проверять null.
- **Как бы решили:** Проверить entry на null в публичной перегрузке.
- **Изменено и проверено:** `src/com/iCo/IO/mini/Mini.java`; JUnit miniAddIndexCopiesMutableArguments.

## 19. 3-аргументный Mini.setArgument() терял массивы

- **Найденная проблема:** Он делегировал в String-перегрузку, поэтому double[] и другие массивы попадали в файл как «[D@1a2b3c», хотя 4-аргументная версия уже умела reflect-массивы.
- **Как бы решили:** Делегировать в Object-перегрузку с save=false.
- **Изменено и проверено:** `src/com/iCo/IO/mini/Mini.java`; JUnit miniThreeArgumentSetterFormatsArrays.

## 20. Arguments не находил ключи с пробелами

- **Найденная проблема:** setValue() кодировал пробелы маркером }+{, а getValue()/hasKey() искали сырой ключ: «Best Player» всегда давал null.
- **Как бы решили:** Кодировать ключ тем же encode(parseKey()) при чтении и проверке наличия.
- **Изменено и проверено:** `src/com/iCo/IO/mini/Arguments.java`; JUnit argumentsEncodeKeysAndKeepTrailingArrayItem.

## 21. getArray() терял пустой последний элемент

- **Найденная проблема:** split(",") без limit отбрасывал хвостовую пустую строку, а проверка split(...) == null была мёртвым кодом.
- **Как бы решили:** Использовать split(Dict.ARRAY_SPLIT, -1) и убрать бессмысленную проверку.
- **Изменено и проверено:** `src/com/iCo/IO/mini/Arguments.java`; JUnit argumentsEncodeKeysAndKeepTrailingArrayItem.

## 22. NBTInputStream перемешивал порядок тегов

- **Найденная проблема:** TAG_Compound собирался в HashMap; перезапись players/*.dat меняла порядок Forge/mодовых тегов.
- **Как бы решили:** Читать compound в LinkedHashMap, сохраняя порядок исходного файла.
- **Изменено и проверено:** `src/com/iCo/util/nbt/NBTInputStream.java`; JUnit nbtCompoundKeepsOrderAndCopiesCollections, NBTSelfTest.

## 23. CompoundTag хранил живую карту

- **Найденная проблема:** Collections.unmodifiableMap(value) лишь запрещал правки через сам тег: изменение исходной Map после конструктора меняло уже подготовленные данные игрока.
- **Как бы решили:** Копировать значение в LinkedHashMap и уже копию делать неизменяемой; null считать пустой картой.
- **Изменено и проверено:** `src/com/iCo/util/nbt/CompoundTag.java`; JUnit/NBTSelfTest.

## 24. ListTag хранил живой список

- **Найденная проблема:** Та же проблема с Collections.unmodifiableList(value): внешний ArrayList продолжал влиять на TAG_List.
- **Как бы решили:** Копировать список в ArrayList и оборачивать копию; null считать пустым списком.
- **Изменено и проверено:** `src/com/iCo/util/nbt/ListTag.java`; JUnit/NBTSelfTest.

## 25. Queried.returnList делил поле между потоками

- **Найденная проблема:** Статический ResultSetHandler хранил accounts как поле экземпляра; два параллельных SQL-запроса через Thrun могли вернуть список друг друга.
- **Как бы решили:** Создавать локальный List<String> внутри handle().
- **Изменено и проверено:** `src/com/iCo/system/Queried.java`; проверка контракта.

## 26. safeTableName(null) возвращал имя «null»

- **Найденная проблема:** String.valueOf(null).trim() давал строку «null», которая проходит whitelist и становится именем SQL-таблицы.
- **Как бы решили:** Для null брать пустую строку, чтобы сработал общий fallback «iConomy».
- **Изменено и проверено:** `src/com/iCo/system/Queried.java`; JUnit safeTableNameRejectsNull.

## 27. jdbcUrl(null) возвращал «jdbc:»

- **Найденная проблема:** Пустой URL превращался в бессмысленный jdbc:-префикс, который Hikari/DriverManager не могут разобрать.
- **Как бы решили:** Возвращать пустую строку для null, пробелов и пустого значения.
- **Изменено и проверено:** `src/com/iCo/IO/Database.java`; обновлённый JUnit jdbcUrlDoesNotDoublePrefix.

## 28. columnExists(null) падал с NPE

- **Найденная проблема:** Метод вызывал column.matches(...) до проверки на null; миграция схемы с некорректным именем колонки роняла старт.
- **Как бы решили:** Проверить column == null до регулярного выражения.
- **Изменено и проверено:** `src/com/iCo/IO/Database.java`; проверка контракта.

## 29. getInventoryDatabase() создавал новый экземпляр на каждый вызов

- **Найденная проблема:** Каждое обращение к физическому балансу перечитывало getWorlds().get(0) и создавало объект; кеш Queried при этом не спасал при /reload.
- **Как бы решили:** Хранить один InventoryDB в Database, сбрасывать его в close().
- **Изменено и проверено:** `src/com/iCo/IO/Database.java`; проверка контракта.

## 30. Переполнение интервала процентов в onEnable()

- **Найденная проблема:** seconds * 20L при Long.MAX_VALUE из конфига давал отрицательное число тиков; BukkitScheduler отклонял задачу.
- **Как бы решили:** Ограничить секунды до Long.MAX_VALUE / 20L перед умножением.
- **Изменено и проверено:** `src/com/iCo/iConomy.java`; проверка контракта.

## 31. Отрицательный Interest.Cutoff не работал

- **Найденная проблема:** Из-за dangling else ветка cutoff < 0 относилась к внутреннему if(balance >= cutoff) и никогда не выполнялась при неположительном cutoff.
- **Как бы решили:** Заключить обе ветки в фигурные скобки.
- **Изменено и проверено:** `src/com/iCo/system/Interest.java`; проверка контракта.

## 32. Перепутанные Interest.Minimum/Maximum вычитали проценты

- **Найденная проблема:** Старые конфиги с Minimum > Maximum давали Math.random()*(max-min)+min с отрицательным диапазоном и случайным штрафом.
- **Как бы решили:** Нормализовать границы через Math.min/Math.max перед расчётом.
- **Изменено и проверено:** `src/com/iCo/system/Interest.java`; проверка контракта.

## 33. setBalance() игнорировал отказ createAccount()

- **Найденная проблема:** Если создание счёта отменялось событием или падала БД, метод всё равно выставлял changed=true, писал журнал и вызывал HoldingsSet.
- **Как бы решили:** Присвоить результат createAccount() переменной changed и выйти при false.
- **Изменено и проверено:** `src/com/iCo/system/Queried.java`; проверка контракта.

## 34. События перевода могли создать или уничтожить деньги

- **Найденная проблема:** HoldingsUpdate позволял изменить баланс только одной стороны; условие WHERE и logPayment() при этом использовали исходную сумму.
- **Как бы решили:** Считать movedFrom/movedTo, требовать их равенства с допуском 1e-9 и использовать эффективную сумму в SQL и журнале.
- **Изменено и проверено:** `src/com/iCo/system/Queried.java`; проверка контракта.

## 35. HoldingsUpdate.setAmount() пропускал NaN

- **Найденная проблема:** Math.max(0.0, NaN) возвращает NaN; последующий debit/credit получал неконечный баланс.
- **Как бы решили:** Нормализовать NaN/Infinity в 0 до Math.max().
- **Изменено и проверено:** `src/com/iCo/system/events/HoldingsUpdate.java`; JUnit holdingsUpdateRejectsNonFiniteAmount.

## 36. Holdings.add/subtract/divide/multiply инвертировались отрицательной суммой

- **Найденная проблема:** Публичный API позволял add(-100) списать деньги, а take(-100) — начислить; NaN/Infinity доходили до math().
- **Как бы решили:** Ввести validOperation() с проверкой Common.isFinite() и amount >= 0 перед чтением баланса.
- **Изменено и проверено:** `src/com/iCo/system/Holdings.java`; проверка контракта.

## 37. Holdings.hasEnough() считал отрицательную сумму доступной

- **Найденная проблема:** amount <= balance было true для любого отрицательного числа, что открывало обход проверки средств в сторонних плагинах.
- **Как бы решили:** Требовать конечную неотрицательную сумму и только потом сравнивать с балансом.
- **Изменено и проверено:** `src/com/iCo/system/Holdings.java`; проверка контракта.

## 38. VaultBridge терял OfflinePlayer без ника

- **Найденная проблема:** accountName() возвращал ((OfflinePlayer)args[0]).getName(); modern-ядро может вернуть null, и тогда создавался счёт «null».
- **Как бы решили:** При отсутствии имени использовать offline.getUniqueId().toString(), при ошибке API — отклонить вызов.
- **Изменено и проверено:** `src/com/iCo/util/VaultBridge.java`; проверка контракта.

## 39. Vault has() с отрицательной суммой возвращал true

- **Найденная проблема:** hasEnough(-100) всегда истинно при существующем счёте; мост сообщал Vault о наличии некорректной суммы.
- **Как бы решили:** Перед проверкой вызывать тот же validAmount(), что и для deposit/withdraw.
- **Изменено и проверено:** `src/com/iCo/util/VaultBridge.java`; проверка контракта.

## 40. Parser.parse() оставлял аргументы неудачных шаблонов

- **Найденная проблема:** Общая карта arguments не очищалась между 12 шаблонами: /money top получал name=\"-t\" из первого шаблона /money +name.
- **Как бы решили:** Собирать candidate для каждого шаблона, публиковать только полностью совпавший шаблон и хранить отдельный fallback для /money +name.
- **Изменено и проверено:** `src/com/iCo/command/Parser.java`; JUnit parserDoesNotLeakArgumentsFromOtherCommands.

## 41. Parser.combine() удалял только один символ разделителя

- **Найденная проблема:** deleteCharAt(length - seperator.length()) оставлял лишние символы для разделителей длиннее одного пробела.
- **Как бы решили:** Удалять весь диапазон хвоста через delete(from, to).
- **Изменено и проверено:** `src/com/iCo/command/Parser.java`; проверка контракта.

## 42. Handler.positiveAmount(null) падал с NPE

- **Найденная проблема:** Команды разыменовывали arguments.get(\"amount\") до вызова; при отсутствующем аргументе защита в positiveAmount() не успевала сработать.
- **Как бы решили:** Проверить argument == null и сразу выбросить InvalidUsage.
- **Изменено и проверено:** `src/com/iCo/command/Handler.java`; JUnit positiveAmountRejectsMissingArgument.

## 43. Сбой журнала транзакций откатывал операцию

- **Найденная проблема:** Mini.update() бросает IllegalStateException при ошибке записи; исключение уходило из Transactions.insert() в Vault/команду уже после изменения баланса.
- **Как бы решили:** Перехватывать RuntimeException вокруг flat-записи и insertSql(), сообщая об ошибке в лог.
- **Изменено и проверено:** `src/com/iCo/system/Transactions.java`; проверка контракта.

## 44. Удалённый tag.money добавлял «null» к каждому сообщению

- **Найденная проблема:** 13 мест вызывали template.raw(TAG_MONEY) и конкатенировали результат; отсутствие узла в Template.yml давало префикс null.
- **Как бы решили:** Добавить Template.tag() с пустым значением по умолчанию и заменить все 13 вызовов.
- **Изменено и проверено:** `src/com/iCo/util/Template.java`, 12 обработчиков/классов; проверка контракта.

## 45. InventoryDB раскладывал валюту в слоты брони/offhand

- **Найденная проблема:** Онлайн-ветка проходила по всему массиву getContents(), тогда как NBT-ветка ограничивалась слотами 0..35; на новых ядрах деньги могли заменить броню.
- **Как бы решили:** Считать limit = min(contents.length, 36) для очистки, раскладки и чтения; дополнительно отклонить неконечный/отрицательный баланс.
- **Изменено и проверено:** `src/com/iCo/IO/InventoryDB.java`; проверка контракта.

## 46. import-mini.py писал Python-специфичные числа в SQL

- **Найденная проблема:** number() возвращал str(value): «1_0», « 1 » и подобные Python-литералы проходили float(), но не подходят для SQL; status превращался в дробь при канонизации.
- **Как бы решили:** Возвращать repr(float) для сумм, добавить integer() для status и расширить self-test.
- **Изменено и проверено:** `tools/import-mini.py`; python3 tools/import-mini.py --self-test, проверка контракта.

---

Итог: 46 групп исправлений одним проходом, 13 новых JUnit-тестов (39 всего),
3 новые группы проверок `tools/NBTSelfTest.java`, 54 новые проверки
`.github/scripts/check-compatibility.sh` и разделы `ANALYSIS.md §16`,
`COMPATIBILITY.md §10`, `docs/MIGRATION.md`, `RELEASING.md`.
