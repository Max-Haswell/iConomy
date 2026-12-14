# Четвёртый полный аудит iConomy перед `v7.17`

Проверены все 71 Java-файл (`src/`, `test/`, `tools/`), YAML-ресурсы, SQL-схемы,
`pom.xml`, workflow авто-релиза, генератор заметок, утилита импорта и вся документация.
Ниже — 37 групп: найденная проблема, как её следовало решить, что изменено и чем проверено.

## 1. Стандартная отмена кастомных событий

- **Найденная проблема:** AccountCreation, AccountRemoval, AccountReset и HoldingsUpdate имели собственные isCancelled()/setCancelled(), но не реализовывали org.bukkit.event.Cancellable; сторонние плагины не могли работать с ними через стандартный Bukkit-контракт.
- **Как бы решили:** Добавить import org.bukkit.event.Cancellable, implements Cancellable и @Override к четырём событиям, сохранив обработку отмены в Queried.
- **Изменено и проверено:** Четыре файла src/com/iCo/system/events/*.java; проверки контракта в .github/scripts/check-compatibility.sh.

## 2. ANSI-коды попадали игрокам

- **Найденная проблема:** Messaging.colorize() подставлял ANSI по ThreadLocal SENDER. При рассылке вне команды (проценты, уведомления) SENDER был null, и игрок получал escape-последовательности вместо цветов.
- **Как бы решили:** Сделать colorize() нейтральным, а преобразование в ANSI выполнять только в send() для не-Player получателя.
- **Изменено и проверено:** src/com/iCo/util/Messaging.java: parse(String,boolean), terminalize(), все send() передают terminal по адресату; JUnit messagingColorCodesAndEscaping.

## 3. Некорректный разбор &-кодов

- **Найденная проблема:** replaceAll() переводил только строчные [a-z0-9]; &A, &r и форматные &k..&o не работали, а экранирование && ломалось, потому что замена && выполнялась после подстановки цвета.
- **Как бы решили:** Сначала заменять && на безопасный маркер, затем одним регулярным выражением переводить &[0-9A-Fa-fK-Rr] в §, после чего вернуть амперсанд.
- **Изменено и проверено:** Messaging.COLOR_CODE и ESCAPED_AMPERSAND; JUnit messagingColorCodesAndEscaping.

## 4. Служебные §-коды в консоли

- **Найденная проблема:** terminalize() обрабатывал только 0-9a-f и §r; §k..§o и неизвестные коды оставались в консольном выводе сырыми символами.
- **Как бы решили:** Приводить код к нижнему регистру, сбрасывать на §r, удалять форматные и неизвестные коды, всегда закрывать ANSI-сбросом.
- **Изменено и проверено:** Messaging.terminalize(); JUnit messagingColorCodesAndEscaping.

## 5. Повторная подстановка аргументов шаблона

- **Найденная проблема:** Messaging.argument() последовательно вызывал String.replace() для каждого ключа: значение +name, содержащее +amount, подставлялось ещё раз.
- **Как бы решили:** Собрать карту алиасов и выполнить одну регулярную замену \+([A-Za-z0-9_]+) по исходной строке.
- **Изменено и проверено:** Messaging.TEMPLATE_VARIABLE; JUnit messagingArgumentIsSinglePass.

## 6. Шаблоны разбирались дважды

- **Найденная проблема:** Обработчики вызывали template.parse() (уже цветной вывод), а Messaging.send() снова прогонял parse(): значения и && могли измениться повторно.
- **Как бы решили:** Отдавать в send() сырой шаблон через template.parseRaw() и сырой тег через template.raw(); parse() оставить для строк, которые не отправляются.
- **Изменено и проверено:** 12 обработчиков, Holdings, Interest, Account.showHoldings; проверка контракта запрещает Messaging.send(... template.parse()).

## 7. Template.parseRaw() без выбранного узла

- **Найденная проблема:** Метод обращался к raw(currentKey) при currentKey == null, что могло уронить YamlConfiguration.
- **Как бы решили:** Явно вернуть null до обращения к конфигурации, как уже сделано в color() и parse().
- **Изменено и проверено:** src/com/iCo/util/Template.java.

## 8. Account.toString() возвращал сырые маркеры

- **Найденная проблема:** Публичный метод использовал raw() без цветовой обработки: вместо [Money] в лог и сторонние плагины уходили <green>/<white>.
- **Как бы решили:** Использовать template.color(TAG_MONEY) и template.parse() c подстановкой имени и форматированного баланса.
- **Изменено и проверено:** src/com/iCo/system/Account.java.

## 9. Account.showHoldings() показывал сырое число

- **Найденная проблема:** В личном сообщении баланс передавался как double, а не как отформатированная валюта, в отличие от остальных команд.
- **Как бы решили:** Передавать getHoldings().toString() и отправлять сырой шаблон один раз.
- **Изменено и проверено:** src/com/iCo/system/Account.java, src/com/iCo/system/Holdings.java.

## 10. Accounts.create() падал на null

- **Найденная проблема:** Перегрузка create(String, Double, Integer) разыменовывала balance.doubleValue() и status.intValue() без проверок; публичный API мог получить null.
- **Как бы решили:** Проверить имя, подставить баланс по умолчанию для null/NaN/Infinity и статус 0 для null.
- **Изменено и проверено:** src/com/iCo/system/Accounts.java, Common.isFinite().

## 11. /money status принимал любое число

- **Найденная проблема:** Код записывал статус 42, хотя topAccounts() скрывает только значение 1; plugin.yml при этом описывал 0 и 1 наоборот.
- **Как бы решили:** Разрешить только 0 (видимый) и 1 (скрытый), привести описание permission в соответствие с кодом.
- **Изменено и проверено:** src/com/iCo/handlers/Status.java, src/resources/plugin.yml, docs/COMMANDS.md.

## 12. Mini.alterIndex() оставлял старое имя в строке

- **Найденная проблема:** Индекс переименовывался, но сам Arguments хранил прежний key, поэтому в accounts.mini записывалась строка со старым именем.
- **Как бы решили:** Добавить Arguments.withKey() и при переименовании индекса передавать копию с новым ключом.
- **Изменено и проверено:** src/com/iCo/IO/mini/Mini.java; JUnit miniAlterIndexRenamesTheRowItself.

## 13. Arguments не умел копироваться с новым ключом

- **Найденная проблема:** copy() всегда сохранял исходный key; переименование было невозможно без ручного пересбора значений.
- **Как бы решили:** Выделить withKey(Object), сохраняющий caseSensitive и все значения, а copy() свести к withKey(this.key).
- **Изменено и проверено:** src/com/iCo/IO/mini/Arguments.java; JUnit argumentsWithKeyPreservesValues.

## 14. Mini.getArguments() отдавал внутренний объект

- **Найденная проблема:** Внешний код мог изменить Arguments в обход setArgument()/changed, и правка терялась при записи файла.
- **Как бы решили:** Возвращать защитную копию или null, оставив изменения только через setArgument().
- **Изменено и проверено:** src/com/iCo/IO/mini/Mini.java.

## 15. Массивы примитивов портили MiniDB

- **Найденная проблема:** setArgument() понимал Object[], int[], String[], char[]; double[], long[], boolean[] попадали в файл как [D@1a2b3c.
- **Как бы решили:** Определить массив через Class.isArray() и читать элементы через java.lang.reflect.Array, сохранив поддержку ArrayList.
- **Изменено и проверено:** src/com/iCo/IO/mini/Mini.java; JUnit miniPrimitiveArraysAreNotWrittenAsObjectIds.

## 16. Parser.getCommands() дублировал команду

- **Найденная проблема:** Каждый Commands.add() добавлял 'money' в command_list; 12 зарегистрированных команд давали 12 одинаковых элементов.
- **Как бы решили:** Добавлять имя только при отсутствии, нормализовать через Locale.US и удалить неиспользуемые локальные переменные в base()/parse().
- **Изменено и проверено:** src/com/iCo/command/Parser.java; JUnit parserCommandListHasNoDuplicates.

## 17. JDBC-префикс удваивался

- **Найденная проблема:** Database всегда делал 'jdbc:' + url; конфигурация с уже готовым jdbc:mysql://... превращалась в jdbc:jdbc:mysql://....
- **Как бы решили:** Вынести jdbcUrl() с проверкой префикса и использовать его и в основной базе, и при конверсии.
- **Изменено и проверено:** src/com/iCo/IO/Database.java, src/com/iCo/iConomy.java; JUnit jdbcUrlDoesNotDoublePrefix.

## 18. Hikari получал незагруженный класс драйвера

- **Найденная проблема:** driver брался как candidates[0], хотя loadDriverFor() мог загрузить второй кандидат (старый com.mysql.jdbc.Driver).
- **Как бы решили:** Добавить availableDriverClass(), который возвращает первый реально загрузившийся класс, и передавать именно его в HikariConfig.
- **Изменено и проверено:** src/com/iCo/IO/Database.java.

## 19. Null-учётные данные роняли getConnection()

- **Найденная проблема:** username.isEmpty() и password.isEmpty() вызывались без проверки null, если узел конфигурации отсутствовал.
- **Как бы решили:** Нормализовать null в пустую строку в конструкторе Database.
- **Изменено и проверено:** src/com/iCo/IO/Database.java.

## 20. Проверка таблицы требовала колонку id

- **Найденная проблема:** tableExists() и hasAccount() делали SELECT id FROM ...; унаследованные схемы без id ложно считались отсутствующими.
- **Как бы решили:** Использовать SELECT 1 ... WHERE 1=0 для проверки существования таблицы и SELECT 1 ... WHERE username=? для счёта.
- **Изменено и проверено:** src/com/iCo/IO/Database.java, src/com/iCo/system/Queried.java.

## 21. Конверсия 5.x -> 6.x не находила драйвер

- **Найденная проблема:** Config.yml хранит URL без jdbc:, а onConversion() передавал его напрямую в DriverManager.getConnection().
- **Как бы решили:** Пропускать URL через общий Database.jdbcUrl() перед открытием соединения.
- **Изменено и проверено:** src/com/iCo/iConomy.java, docs/CONFIGURATION.md, docs/MIGRATION.md.

## 22. InventoryDB не видел UUID-файлы игроков

- **Найденная проблема:** playerFile() допускал только [A-Za-z0-9_]{1,16}; современные players/<uuid>.dat с дефисами были невидимы.
- **Как бы решили:** Разрешить дефис и до 36 символов, а при отсутствии name.dat искать <uuid>.dat через OfflinePlayer.getUniqueId().
- **Изменено и проверено:** src/com/iCo/IO/InventoryDB.java, docs/BACKUP.md.

## 23. /money top показывал UUID вместо ника

- **Найденная проблема:** getAllPlayers() возвращало имена файлов как есть, поэтому список счетов на новых ядрах состоял из UUID.
- **Как бы решили:** Определять UUID-подобное имя и через Server.getOfflinePlayer(UUID) получать ник; при недоступности API оставлять имя файла, а списки счетов дополнительно дедуплицировать без учёта регистра.
- **Изменено и проверено:** src/com/iCo/IO/InventoryDB.java, `Queried.uniqueAccountNames()`.

## 24. Удалённый физический счёт воскресал

- **Найденная проблема:** InventoryDB/OrbDB хранят деньги в .dat/опыте; removeAccount() обнулял носитель, но hasAccount() снова видел файл или онлайн-игрока.
- **Как бы решили:** Писать метку removed:1 в accounts.mini, учитывать её в hasAccount(), accountList(), topAccounts(), purgeDatabase() и emptyDatabase().
- **Изменено и проверено:** src/com/iCo/system/Queried.java: isRemoved(), markRemoved(), markActive(); docs/COMMANDS.md.

## 25. Явное создание счёта после удаления

- **Найденная проблема:** Без снятия метки /money create и вход игрока не могли вернуть счёт; слушатель PlayerJoinEvent автоматически создавал его заново.
- **Как бы решили:** Снимать removed, записывать новый баланс/статус и физический носитель; в listeners.players проверять Queried.isRemoved().
- **Изменено и проверено:** src/com/iCo/system/Queried.java, src/com/iCo/listeners/players.java, docs/MIGRATION.md.

## 26. setStatus() терял статус на физических бэкендах

- **Найденная проблема:** Для InventoryDB/OrbDB метод менял статус только если строка в accounts.mini уже была; у физического счёта её могло не быть.
- **Как бы решили:** Создавать строку с текущим балансом и новым статусом, затем сохранять MiniDB.
- **Изменено и проверено:** src/com/iCo/system/Queried.java.

## 27. HoldingsUpdate.setAmount() путал знак

- **Найденная проблема:** Метод всегда считал balance = previous + amount, хотя для списания должен быть previous - amount.
- **Как бы решили:** Запоминать направление операции в конструкторе, не допускать отрицательную сумму и использовать debit ? previous - amount : previous + amount.
- **Изменено и проверено:** src/com/iCo/system/events/HoldingsUpdate.java; JUnit holdingsUpdateKeepsDebitDirection.

## 28. Изменения суммы в событии игнорировались

- **Найденная проблема:** Holdings.math() и Queried.transfer() после fire() всё равно писали заранее вычисленный ending; setAmount() стороннего плагина не влияла на баланс.
- **Как бы решили:** Брать debit.getBalance()/credit.getBalance(), проверять конечность и направление, писать итоговые значения в flat и SQL; откат перевода обернуть в try/catch.
- **Изменено и проверено:** src/com/iCo/system/Holdings.java, src/com/iCo/system/Queried.java.

## 29. NBT-тег с null-именем ронял запись

- **Найденная проблема:** NBTOutputStream.writeTag() вызывал tag.getName().getBytes() без проверки null.
- **Как бы решили:** Нормализовать null в пустую строку перед getBytes(), сохранив проверку длины имени.
- **Изменено и проверено:** src/com/iCo/util/nbt/NBTOutputStream.java; JUnit nbtAcceptsNullTagName, NBTSelfTest.

## 30. TAG_List мог содержать чужой тип

- **Найденная проблема:** writeListTagPayload() записывал объявленный тип элементов, но не проверял сами элементы; несовпадение делало .dat нечитаемым.
- **Как бы решили:** Проверять clazz != null и clazz.isInstance(child), выбрасывать IOException до записи payload.
- **Изменено и проверено:** src/com/iCo/util/nbt/NBTOutputStream.java; NBTSelfTest.

## 31. ByteArrayTag печатал знаковый hex

- **Найденная проблема:** Integer.toHexString(-1) давал 'ffffffff' вместо 'FF', из-за чего дамп NBT был нечитаемым.
- **Как бы решили:** Маскировать байт 0xFF и выводить два шестнадцатеричных символа через таблицу цифр.
- **Изменено и проверено:** src/com/iCo/util/nbt/ByteArrayTag.java; JUnit byteArrayTagPrintsUnsignedHex, NBTSelfTest.

## 32. Импорт accounts.mini в SQL

- **Найденная проблема:** escape() не экранировал обратный слеш, а number() пропускал NaN/Infinity как невалидные SQL-литералы.
- **Как бы решили:** Экранировать сначала '\', затем кавычку; отклонять неконечные числа через math.isfinite().
- **Изменено и проверено:** tools/import-mini.py; встроенный --self-test.

## 33. Документация по статусам и бэкапу

- **Найденная проблема:** plugin.yml описывал Visible (1), Hidden (0); docs/CONFIGURATION.md содержал опечатку схема_accounts; docs/BACKUP.md указывал несуществующий playerdata/players/.
- **Как бы решили:** Привести описание к коду, исправить путь на <мир>/players, добавить пояснение про UUID-файлы, таблицу транзакций и URL конверсии.
- **Изменено и проверено:** src/resources/plugin.yml, docs/COMMANDS.md, docs/CONFIGURATION.md, docs/BACKUP.md, docs/MIGRATION.md.

## 34. Релизная документация и generator

- **Найденная проблема:** RELEASING.md содержал пример V=7.15 и цепочку до v7.16; docstring generator тоже ссылался на фиксированные 7.16/7.15.
- **Как бы решили:** Сделать пример динамическим через next-version.sh, обновить цепочку и таблицу истории, в docstring использовать 7.N/v7.N.
- **Изменено и проверено:** RELEASING.md, .github/scripts/release-notes.py.

## 35. PREV при повторном запуске workflow

- **Найденная проблема:** git describe --tags на уже тегированном коммите мог вернуть текущий тег и дать пустой список изменений.
- **Как бы решили:** Брать старший тег v7.*, достижимый из GITHUB_SHA, исключая текущий TAG; describe оставить фолбэком.
- **Изменено и проверено:** .github/workflows/release.yml.

## 36. Отчёты и регрессионные проверки

- **Найденная проблема:** Новый аудит не должен остаться разовым: нужны зафиксированный отчёт, разделы анализа/совместимости и автоматические проверки.
- **Как бы решили:** Добавить AUDIT-4.md, ANALYSIS.md §15, COMPATIBILITY.md §9, раздел четвёртого аудита в checker из 54 проверок, 10 JUnit-тестов и 3 проверки NBTSelfTest.
- **Изменено и проверено:** AUDIT-4.md, ANALYSIS.md, COMPATIBILITY.md, test/com/iCo/PortingSelfTest.java, tools/NBTSelfTest.java, .github/scripts/check-compatibility.sh; CI JDK 8/17.

## 37. addIndex был невиден до первой записи

- **Найденная проблема:** `Mini.addIndex()` клал запись только в `pushedIndexes`; `hasIndex()` и `setArgument()` читают `Indexes`, поэтому правки сразу после добавления счёта молча терялись до `update()`.
- **Как бы решили:** Публиковать новый индекс в обеих картах, сохранив отложенную атомарную запись файла.
- **Изменено и проверено:** `src/com/iCo/IO/mini/Mini.java`; JUnit `miniPrimitiveArraysAreNotWrittenAsObjectIds` теперь добавляет индекс и сразу меняет значение.

## Ограничения проверки

- Локально доступны `javalang` (синтаксис Java), `py_compile`, `bash -n`, встроенный `--self-test` импорта и `check-compatibility.sh`; JDK/Maven и живой HaswellCore/Bukkit-сервер в песочнице отсутствуют.
- Авторитетная компиляция и JUnit-тесты выполняются в CI на JDK 8 и JDK 17; NBT дополнительно проверяется `tools/NBTSelfTest.java`.
- Релиз создаётся только после зелёной проверки совместимости и сборки, одним push на активную ветку.
