# Шестой полный аудит iConomy перед `v7.19`

Проверены все 71 Java-файл (`src/`, `test/`, `tools/`), YAML-ресурсы, SQL-схемы,
`pom.xml`, workflow авто-релиза, генератор заметок, утилита импорта и вся документация.
Ниже — 58 групп: найденная проблема, как её следовало решить, что изменено и чем проверено.

## 1. Common.readableSize() показывал 1024 B вместо 1 KB

- **Найденная проблема:** Цикл делил long целочисленно и сравнивал размер со строгим порогом > 1024: ровно 1 KiB оставался «1024 B», а дробные КБ округлялись вниз ещё до Math.round().
- **Как бы решили:** Считать размер в double, использовать порог >= 1024 и округлять уже после всех делений.
- **Изменено и проверено:** `src/com/iCo/util/Common.java`; JUnit readableSizeUsesBinaryThresholdAndFraction; проверка контракта value >= mod.

## 2. Common.readableProfile() не переводил ровно 1000 мс в секунду

- **Найденная проблема:** Условие current > metric[i] оставляло 1000 мс как «1000 ms», 60 с как «60 s» и порождало неединообразный лог включения плагина.
- **Как бы решили:** Сравнивать текущее значение с метрикой через >=, чтобы граничные значения сразу переходили в следующую единицу.
- **Изменено и проверено:** `src/com/iCo/util/Common.java`; JUnit readableProfileUsesExactMetricThreshold; проверка контракта current >= metric[i].

## 3. Constants.Nodes.getDouble() принимал NaN и Infinity из Config.yml

- **Найденная проблема:** Double.valueOf() успешно разбирал строки «NaN» и «Infinity»; такие значения попадали в стартовый баланс, проценты и пороги интереса.
- **Как бы решили:** Разбирать строку и возвращать 0.0, если Common.isFinite() отклоняет результат.
- **Изменено и проверено:** `src/com/iCo/Constants.java`; JUnit constantsRejectNonFiniteAndNullCurrencyNames; проверка контракта Common.isFinite(parsed).

## 4. Constants.Nodes.getStringList() превращал null в слово «null»

- **Найденная проблема:** Элемент null в списке названий валюты превращался в строку «null» и мог уйти в сообщение игроку или ответ Vault.
- **Как бы решили:** Пропускать null-элементы при копировании списка.
- **Изменено и проверено:** `src/com/iCo/Constants.java`; JUnit constantsRejectNonFiniteAndNullCurrencyNames; проверка контракта if(item != null).

## 5. Первая перегрузка Messaging.argument() падала на null-ключе

- **Найденная проблема:** LinkedHashMap с null-ключом приводила к NullPointerException в entry.getKey().split(), а пустые алиасы попадали в карту.
- **Как бы решили:** Пропускать null-ключи и пустые алиасы, а при пустой карте возвращать исходную строку без разбора.
- **Изменено и проверено:** `src/com/iCo/util/Messaging.java`; JUnit messagingIgnoresNullAliases; проверка контракта if(entry.getKey() == null).

## 6. Вторая перегрузка Messaging.argument() создавала алиас «null»

- **Найденная проблема:** String.valueOf(null) давал алиас «null», а null-значение подстановки всё равно заносилось в карту и могло заменить часть сообщения.
- **Как бы решили:** Пропускать пары, где алиас или значение равно null, до построения регулярного выражения.
- **Изменено и проверено:** `src/com/iCo/util/Messaging.java`; JUnit messagingIgnoresNullAliases; проверка контракта arguments[i] == null.

## 7. Parser.save() ломался на повторяющихся пробелах и табах

- **Найденная проблема:** split(" ") оставлял пустые токены: команда с двойным пробелом или табуляцией не находила базу /money и теряла аргументы.
- **Как бы решили:** Обрезать строку, разбивать по \s+ и хранить пустой массив для пустой команды.
- **Изменено и проверено:** `src/com/iCo/command/Parser.java`; JUnit parserNormalizesWhitespaceAndRejectsExtraTokens; проверка контракта split("\\s+").

## 8. Parser.parse() принимал лишние слова после команды

- **Найденная проблема:** Шаблон с фиксированным числом секций игнорировал хвост: «/money top junk» и «/money pay Bob 10 cheat» считались успешными.
- **Как бы решили:** Сравнивать число токенов с числом секций, кроме шаблонов с завершающим ~аргументом, который забирает хвост.
- **Изменено и проверено:** `src/com/iCo/command/Parser.java`; JUnit parserNormalizesWhitespaceAndRejectsExtraTokens; проверки контракта consumesRest и message_split.length > location.

## 9. Parser.add() и getHandler() зависели от регистра и локали

- **Найденная проблема:** Обработчик по умолчанию клался под исходным регистром base, а getHandler() вызывал toLowerCase() без локали; на турецкой локали и команде «/Money» поиск давал null.
- **Как бы решили:** Нормализовать имя base через Locale.US и использовать ту же локаль в getHandler(), плюс вернуть null для null-команды.
- **Изменено и проверено:** `src/com/iCo/command/Parser.java`; JUnit parserHandlerLookupIsLocaleIndependentAndNullSafe; проверки контракта Locale.US и handlers.put(name).

## 10. Parser.Argument.getStringValue() возвращал строку «null»

- **Найденная проблема:** String.valueOf(null) превращал отсутствующее значение аргумента в литерал «null», который затем попадал в имя счёта или сумму.
- **Как бы решили:** Возвращать пустую строку для null, сохраняя прежнее поведение для остальных типов.
- **Изменено и проверено:** `src/com/iCo/command/Parser.java`; JUnit parserHandlerLookupIsLocaleIndependentAndNullSafe; проверка контракта value == null ? "".

## 11. Handler.getPlayer() разыменовывал null-отправителя

- **Найденная проблема:** Публичный helper сразу читал args.length и sender.getServer(), не проверяя ни sender, ни args, ни элемент массива.
- **Как бы решили:** Явно вернуть null для null-отправителя и безопасно обойтись с отсутствующим аргументом.
- **Изменено и проверено:** `src/com/iCo/command/Handler.java`; Проверка контракта if (sender == null); компиляция на JDK 8 и JDK 17.

## 12. Holdings.hasOver() и hasUnder() принимали неконечные суммы

- **Найденная проблема:** hasEnough() проверяла Common.isFinite(), а соседние методы сравнивали NaN и бесконечность напрямую, давая противоречивые ответы публичного API.
- **Как бы решили:** Добавить ту же проверку конечности в оба сравнения.
- **Изменено и проверено:** `src/com/iCo/system/Holdings.java`; Проверки контракта Common.isFinite(amount) в hasOver и hasUnder.

## 13. Account.getUniqueId() терял UUID-имя счёта Vault

- **Найденная проблема:** VaultBridge создаёт счёт по UUID, если OfflinePlayer не знает ника; getOfflinePlayer(String) возвращал случайный OfflinePlayer и чужой UUID.
- **Как бы решили:** Сначала пытаться разобрать имя как UUID и только потом обращаться к Bukkit.
- **Изменено и проверено:** `src/com/iCo/system/Account.java`; JUnit accountWithUuidNameKeepsItsUuid; проверка контракта UUID.fromString(name.trim()).

## 14. AccountCreation отменялся уже после записи баланса

- **Найденная проблема:** Событие вызывалось после createAccount(), а отмена удаляла счёт и обнуляла физический баланс: предыдущие деньги игрока терялись.
- **Как бы решили:** Вызывать событие до любой мутации хранилища и убрать откат через removeAccountQuietly().
- **Изменено и проверено:** `src/com/iCo/system/Queried.java`; Проверки контракта «Событие отмены должно срабатывать ДО записи» и порядок new AccountCreation до if(isFlat()).

## 15. AccountCreation рассылался для существующего SQL-счёта

- **Найденная проблема:** Плоская ветка проверяла hasAccount(), а SQL-ветка шла сразу к INSERT, поэтому дубликат получал событие создания до ошибки уникальности.
- **Как бы решили:** Вынести hasAccount() в начало createAccount() для всех бэкендов.
- **Изменено и проверено:** `src/com/iCo/system/Queried.java`; Проверка контракта «Событие создания не должно рассылаться»; зелёная сборка JDK 8/17.

## 16. Queried.removeAccount() сообщал об успехе при неудачной очистке инвентаря

- **Найденная проблема:** inventory.setBalance(name, 0) мог вернуть false, но код всё равно ставил метку removed:1 и возвращал true, оставляя деньги в .dat.
- **Как бы решили:** Проверять результат очистки и возвращать false до пометки удаления.
- **Изменено и проверено:** `src/com/iCo/system/Queried.java`; Проверка контракта if(!cleared); компиляция на JDK 8 и JDK 17.

## 17. Queried.setStatus() писал произвольный код статуса

- **Найденная проблема:** Команда /money status ограничивала ввод 0/1, а публичный Account.setStatus() мог записать 99; /money top считает скрытым только 1.
- **Как бы решили:** Нормализовать любой недокументированный код к 0 до записи.
- **Изменено и проверено:** `src/com/iCo/system/Queried.java`; Проверка контракта if(status != 0 && status != 1).

## 18. Queried.transfer() рассылал credit после отменённого debit

- **Найденная проблема:** Оба HoldingsUpdate вызывались подряд; слушатель видел зачисление даже когда списание уже отменили и перевод не состоится.
- **Как бы решили:** Проверять debit.isCancelled() сразу после debit и только затем вызывать credit.
- **Изменено и проверено:** `src/com/iCo/system/Queried.java`; Проверка контракта if (debit.isCancelled()); зелёная сборка JDK 8/17.

## 19. Queried.doInterest() оставлял null-строки в SQL-батче

- **Найденная проблема:** Массив параметров выделялся по числу счетов, но continue при пропуске оставлял незаполненные строки Object[2] с null.
- **Как бы решили:** Собирать параметры в список и передавать в QueryRunner.batch() только реально добавленные строки.
- **Изменено и проверено:** `src/com/iCo/system/Queried.java`; Проверка контракта parameters.toArray(new Object[parameters.size()][]).

## 20. Interest переносил сумму начисления между игроками

- **Найденная проблема:** Переменная amount объявлялась вне цикла; при исключении форматирования или нестандартном конфиге значение предыдущего игрока могло остаться для следующего.
- **Как бы решили:** Объявлять и обнулять amount внутри итерации для каждого счёта.
- **Изменено и проверено:** `src/com/iCo/system/Interest.java`; Проверка контракта double amount = 0.0; внутри цикла; компиляция JDK 8/17.

## 21. VaultBridge.response() выбирал тип ответа по порядку enum

- **Найденная проблема:** Код опирался на ordinal констант ResponseType: при другом порядке или расширении Vault успех превращался в FAILURE.
- **Как бы решили:** Искать константу по имени SUCCESS, FAILURE или NOT_IMPLEMENTED с безопасным фолбэком.
- **Изменено и проверено:** `src/com/iCo/util/VaultBridge.java`; Проверка контракта String expected = type == 0 ? "SUCCESS".

## 22. VaultBridge.currency() возвращал пустое название валюты

- **Найденная проблема:** Если вторая форма списка была пустой строкой, plural-название валюты становилось пустым вместо осмысленного значения.
- **Как бы решили:** Подставлять первую непустую форму, а при её отсутствии — встроенный fallback.
- **Изменено и проверено:** `src/com/iCo/util/VaultBridge.java`; Проверка контракта value = values.get(0).

## 23. Mini.read() стирал нечитаемый accounts.mini пустой картой

- **Найденная проблема:** Возврат Manager.read() игнорировался: при ошибке чтения индексы становились пустыми, а ближайший update() перезаписывал файл нулем счетов.
- **Как бы решили:** Остановить загрузку исключением, если файл прочитать нельзя, и не формировать пустой образ.
- **Изменено и проверено:** `src/com/iCo/IO/mini/Mini.java`; JUnit miniReadFailureDoesNotEraseFile; проверка контракта «файл не будет перезаписан».

## 24. Mini.setArgument() не обновлял индекс до update()

- **Найденная проблема:** Изменение попадало только в pushedIndexes; getArguments() видел старое значение, а два последовательных setArgument() теряли первое.
- **Как бы решили:** Класть новую копию и в Indexes, и в pushedIndexes, сохраняя отложенную запись.
- **Изменено и проверено:** `src/com/iCo/IO/mini/Mini.java`; JUnit miniConsecutiveSetArgumentKeepsBothChanges; проверка контракта this.Indexes.put(parseIndice(index), original).

## 25. Mini.getIndices() отдавал живые Arguments и закодированные имена

- **Найденная проблема:** Поверхностная копия карты позволяла изменить запись в обход changed, а ключи с пробелами были в файловой кодировке и портили /money top.
- **Как бы решили:** Вернуть глубокую копию с декодированными ключами через Dict.decodeSpaces().
- **Изменено и проверено:** `src/com/iCo/IO/mini/Mini.java`; JUnit miniIndicesAreDecodedDeepCopies и miniKeysWithSpacesRoundTrip; проверка контракта Dict.decodeSpaces(entry.getKey()).

## 26. Mini.addIndex() писал строку с чужим именем

- **Найденная проблема:** addIndex(Object index, Arguments entry) сохранял запись под одним ключом, а Arguments.toString() печатал ключ из самой записи; после рестарта счёт менял имя.
- **Как бы решили:** Создавать защитную копию через entry.withKey(index), чтобы карта и строка файла совпадали.
- **Изменено и проверено:** `src/com/iCo/IO/mini/Mini.java`; JUnit miniAcceptsAnyCollectionAndRekeysAddIndex; проверка контракта entry.withKey(index).

## 27. Mini.setArgument() понимал только ArrayList

- **Найденная проблема:** Arrays.asList(), LinkedList и Collections.singletonList() не проходили instanceof ArrayList и записывались как «[a]».
- **Как бы решили:** Проверять общий интерфейс Collection и перебирать его через for-each.
- **Изменено и проверено:** `src/com/iCo/IO/mini/Mini.java`; JUnit miniAcceptsAnyCollectionAndRekeysAddIndex; проверка контракта value instanceof Collection.

## 28. Mini.setArgument() копил массивы квадратичной конкатенацией

- **Найденная проблема:** Цикл использовал formatted += ... в String, создавая новый объект на каждый элемент большого массива.
- **Как бы решили:** Собирать значение в StringBuilder и один раз превращать его в строку.
- **Изменено и проверено:** `src/com/iCo/IO/mini/Mini.java`; JUnit miniThreeArgumentSetterFormatsArrays и miniAcceptsAnyCollectionAndRekeysAddIndex; проверка контракта formatted.append(v).

## 29. Mini.parseIndice() зависел от локали и терял пробелы в ключе

- **Найденная проблема:** toLowerCase() без локали и отсутствие кодировки пробелов рассогласовывали индекс в памяти и первый токен строки файла.
- **Как бы решили:** Приводить к нижнему регистру через Locale.US и кодировать пробелы тем же Dict, что и значения.
- **Изменено и проверено:** `src/com/iCo/IO/mini/Mini.java`; JUnit miniKeysWithSpacesRoundTrip; проверки контракта Locale.US и Dict.encodeSpaces().

## 30. Arguments терял вторую часть имени счёта с пробелом

- **Найденная проблема:** Ключ хранился без кодировки: строка «best player balance:30» при чтении превращалась в счёт «best», а «player» отбрасывался.
- **Как бы решили:** Хранить канонический ключ в кодировке Dict, а getKey() возвращать декодированное имя.
- **Изменено и проверено:** `src/com/iCo/IO/mini/Arguments.java`; JUnit miniKeysWithSpacesRoundTrip и miniArgumentsKeepSpaces; проверка контракта Dict.encodeSpaces(parseKey(key)).

## 31. Arguments.getArray() возвращал null для одного элемента

- **Найденная проблема:** Mini пишет массив из одного элемента без запятой; getArray() требовал запятую и сообщал об отсутствии значения.
- **Как бы решили:** Возвращать массив из одного обрезанного элемента, если разделителя нет.
- **Изменено и проверено:** `src/com/iCo/IO/mini/Arguments.java`; JUnit argumentsSingleElementArrayAndNullKey; проверка контракта new String[] { value.trim() }.

## 32. Arguments.setValue() создавал ключ «null»

- **Найденная проблема:** parseKey(null) давал строку «null», и в файл попадала бессмысленная пара null:значение.
- **Как бы решили:** Игнорировать null-ключ до записи в карту.
- **Изменено и проверено:** `src/com/iCo/IO/mini/Arguments.java`; JUnit argumentsSingleElementArrayAndNullKey; проверка контракта if(key == null).

## 33. Arguments.parseKey() зависел от турецкой локали

- **Найденная проблема:** toLowerCase() без локали превращал «I» в «ı»; ключи и индексы MiniDB начинали расходиться.
- **Как бы решили:** Явно использовать Locale.US во всех приведениях к нижнему регистру.
- **Изменено и проверено:** `src/com/iCo/IO/mini/Arguments.java`; JUnit miniArgumentsKeepSpaces; проверка контракта toLowerCase(Locale.US) и запрет .toLowerCase().

## 34. В Dict не было единой кодировки пробелов

- **Найденная проблема:** Arguments и Mini дублировали replace(" ", "}+{") по-разному; ключи и значения могли кодироваться несимметрично.
- **Как бы решили:** Вынести encodeSpaces()/decodeSpaces() в Dict и использовать их в обоих классах.
- **Изменено и проверено:** `src/com/iCo/IO/mini/Dict.java`; JUnit miniKeysWithSpacesRoundTrip; проверка контракта public static String encodeSpaces.

## 35. Manager.write() и remove() портили состояние текущего файла

- **Найденная проблема:** Методы временно подменяли directory/file и вызывали atomicWrite(), который перезаписывал lines/source текущего менеджера данными другого файла.
- **Как бы решили:** Добавить приватную запись по явному пути с флагом syncState, определять его сравнением путей и читать удаляемый файл без изменения состояния.
- **Изменено и проверено:** `src/com/iCo/IO/mini/file/Manager.java`; JUnit managerWriteToOtherFileKeepsStateAndAppendRefreshesIt; проверка контракта atomicWrite(directory, file, output, false).

## 36. Manager.read() терял весь файл из-за одного битого UTF-8 байта

> Обновление v7.25: вместо замены повреждённых байтов загрузка теперь безопасно отклоняется, чтобы последующая запись не изменила исходные данные.

- **Найденная проблема:** Files.readAllLines() бросает MalformedInputException; Mini.read() получал false и раньше стирал accounts.mini пустым образом.
- **Как бы решили:** Читать bytes, собирать строку с заменой невалидных символов и разбивать её по переводам строк без изменения состояния.
- **Изменено и проверено:** `src/com/iCo/IO/mini/file/Manager.java`; JUnit managerToleratesInvalidUtf8 и miniReadFailureDoesNotEraseFile; проверка контракта private List<String> readLines.

## 37. Manager.append() не обновлял getLines() и getSource()

- **Найденная проблема:** Дозапись меняла файл, но оставляла в памяти старый список строк; последующие remove()/read() работали с устаревшими данными.
- **Как бы решили:** При дозаписи в текущий файл синхронно дополнять lines и пересобирать source.
- **Изменено и проверено:** `src/com/iCo/IO/mini/file/Manager.java`; JUnit managerWriteToOtherFileKeepsStateAndAppendRefreshesIt; проверка контракта this.lines.add(appended).

## 38. Database.availableDriverClass() не ловил ошибки загрузки драйвера

- **Найденная проблема:** DbUtils.loadDriver() мог бросить LinkageError или RuntimeException; исключение уходило из конструктора Database и роняло onEnable без понятного сообщения.
- **Как бы решили:** Перехватывать ошибку, писать предупреждение с именем класса и пробовать следующий драйвер.
- **Изменено и проверено:** `src/com/iCo/IO/Database.java`; Проверка контракта catch (LinkageError | RuntimeException ex); сборка JDK 8/17.

## 39. InventoryDB перемешивал порядок корневых NBT-тегов

- **Найденная проблема:** writeBalance() копировал LinkedHashMap из CompoundTag в HashMap, теряя порядок Forge-тегов, сохранённый в v7.18.
- **Как бы решили:** Копировать корневые теги в LinkedHashMap.
- **Изменено и проверено:** `src/com/iCo/IO/InventoryDB.java`; Проверка контракта new LinkedHashMap<String, Tag>(root.getValue()); NBT round-trip в CI.

## 40. InventoryDB.nbtBalance() считал валюту в слотах брони

- **Найденная проблема:** Онлайн-баланс ограничивался слотами 0..35, а офлайн-чтение суммировало все записи Inventory, включая 100..103; после записи деньги исчезали.
- **Как бы решили:** Игнорировать слоты вне основного инвентаря и записи без слота при подсчёте офлайн-баланса.
- **Изменено и проверено:** `src/com/iCo/IO/InventoryDB.java`; Проверка контракта slot >= MAIN_INVENTORY_SLOTS; NBT round-trip в CI.

## 41. InventoryDB.writeBalance() молча обнулял отрицательный баланс

- **Найденная проблема:** Отрицательное или неконечное значение не проходило цикл размещения, но файл всё равно перезаписывался без валюты.
- **Как бы решили:** Отклонять некорректный баланс до изменений и оставлять .dat нетронутым.
- **Изменено и проверено:** `src/com/iCo/IO/InventoryDB.java`; Проверка контракта !Common.isFinite(balance) || balance < 0.0; сборка JDK 8/17.

## 42. InventoryDB.currencyItem() перемешивал теги предмета

- **Найденная проблема:** Новые записи Count/Slot/Damage/id создавались в HashMap, поэтому порядок полей предмета был нестабильным.
- **Как бы решили:** Использовать LinkedHashMap для детерминированной записи валютного предмета.
- **Изменено и проверено:** `src/com/iCo/IO/InventoryDB.java`; Проверка контракта new LinkedHashMap<String, Tag>(); NBT round-trip в CI.

## 43. InventoryDB падал, если миры ещё не загружены

- **Найденная проблема:** Конструктор сразу вызывал getWorlds().get(0) без проверки Server и списка миров.
- **Как бы решили:** Проверять доступность миров и использовать каталог по умолчанию как безопасный фолбэк.
- **Изменено и проверено:** `src/com/iCo/IO/InventoryDB.java`; Проверка контракта !iConomy.Server.getWorlds().isEmpty(); сборка JDK 8/17.

## 44. InventoryDB.writeRootAtomically() использовал общее имя .tmp

- **Найденная проблема:** Фиксированное <player>.dat.tmp конфликтовало при параллельной записи и могло удалить чужой временный файл в finally.
- **Как бы решили:** Создавать уникальный временный файл через File.createTempFile() в каталоге игрока.
- **Изменено и проверено:** `src/com/iCo/IO/InventoryDB.java`; Проверка контракта File.createTempFile("." + file.getName(); NBT round-trip в CI.

## 45. NBTOutputStream.writeTag() портил поток перед отказом от TAG_End

- **Найденная проблема:** Проверка именованного TAG_End стояла после записи байта типа и имени: исключение оставляло нечитаемый частичный тег.
- **Как бы решили:** Проверять тип до любых операций записи.
- **Изменено и проверено:** `src/com/iCo/util/nbt/NBTOutputStream.java`; NBTSelfTest expectWriteIOException(new EndTag()); проверка контракта «Проверяем ДО записи».

## 46. StringTag с null-значением ронял запись NBT

- **Найденная проблема:** writeStringTagPayload() вызывала value.getBytes(); null из стороннего тега давал NullPointerException при сохранении players/*.dat.
- **Как бы решили:** Нормализовать null в пустую строку в конструкторе.
- **Изменено и проверено:** `src/com/iCo/util/nbt/StringTag.java`; NBTSelfTest и JUnit nbtArrayTagsAndNullStringAreSafe; проверка контракта value == null ? "" : value.

## 47. ByteArrayTag отдавал живой массив

- **Найденная проблема:** Конструктор сохранял ссылку на массив, а getValue() возвращал её же; внешняя правка меняла уже записанный тег.
- **Как бы решили:** Клонировать массив в конструкторе и при каждом чтении.
- **Изменено и проверено:** `src/com/iCo/util/nbt/ByteArrayTag.java`; NBTSelfTest и JUnit nbtArrayTagsAndNullStringAreSafe; проверка контракта value.clone().

## 48. IntArrayTag отдавал живой массив

- **Найденная проблема:** Forge-тег TAG_Int_Array хранил ссылку на int[] вызывающего кода и мог измениться после чтения .dat.
- **Как бы решили:** Клонировать массив на входе и на выходе.
- **Изменено и проверено:** `src/com/iCo/util/nbt/IntArrayTag.java`; NBTSelfTest и JUnit nbtArrayTagsAndNullStringAreSafe; проверка контракта value.clone().

## 49. LongArrayTag отдавал живой массив

- **Найденная проблема:** Тег TAG_Long_Array хранил ссылку на long[] и не защищал данные модов от случайной правки.
- **Как бы решили:** Клонировать массив в конструкторе и в getValue().
- **Изменено и проверено:** `src/com/iCo/util/nbt/LongArrayTag.java`; NBTSelfTest и JUnit nbtArrayTagsAndNullStringAreSafe; проверка контракта value.clone().

## 50. NBTUtils содержал опечатку «classs» в диагностике

- **Найденная проблема:** Оба сообщения IllegalArgumentException содержали «Invalid tag classs», что затрудняло поиск причины в server.log.
- **Как бы решили:** Исправить текст на «Invalid tag class» без изменения логики.
- **Изменено и проверено:** `src/com/iCo/util/nbt/NBTUtils.java`; Проверка контракта Invalid tag class (; компиляция JDK 8/17.

## 51. tools/import-mini.py воскрешал удалённые физические счета

- **Найденная проблема:** Утилита импортировала все строки accounts.mini, включая removed:1 — метки удалённых счетов InventoryDB/OrbDB.
- **Как бы решили:** Читать поле removed и пропускать помеченные записи при генерации INSERT.
- **Изменено и проверено:** `tools/import-mini.py`; python3 tools/import-mini.py --self-test; проверка контракта integer(removed, '0') == '1'.

## 52. tools/import-mini.py не понимал табуляцию в accounts.mini

- **Найденная проблема:** Разбор делался split(' '), поэтому строка с табом между именем и балансом превращалась в один токен и терялась.
- **Как бы решили:** Разбивать строку регулярным выражением \s+ через re.split().
- **Изменено и проверено:** `tools/import-mini.py`; python3 tools/import-mini.py --self-test; проверка контракта re.split(r'\s+', line.strip()).

## 53. plugin.yml показывал неполный пример /money status

- **Найденная проблема:** Для права iConomy.accounts.status.set пример команды не содержал новый статус, хотя команда требует 0 или 1.
- **Как бы решили:** Добавить <status> в command и пример «/money status Nijikokun 1».
- **Изменено и проверено:** `src/resources/plugin.yml`; Проверка контракта /money status <account-name> <status>; проверка YAML в сборке.

## 54. release-notes.py оставлял CR в ячейке таблицы

- **Найденная проблема:** cell() заменял только \n; коммит с CRLF мог внести возврат каретки и разорвать строку Markdown-таблицы.
- **Как бы решили:** Заменять \r на пробел вместе с \n и экранированием вертикальной черты.
- **Изменено и проверено:** `.github/scripts/release-notes.py`; Проверка контракта replace('\r', ' '); генерация заметок в CI.

## 55. Workflow не проверял NBT round-trip на JDK 8

- **Найденная проблема:** NBTSelfTest запускался только в release-задаче на JDK 17; байткод JDK 8 проверялся без проверки NBT-библиотеки.
- **Как бы решили:** Добавить отдельный шаг компиляции и запуска NBTSelfTest в jdk8-compat.
- **Изменено и проверено:** `.github/workflows/release.yml`; Проверка контракта NBT round-trip on JDK 8; зелёные задачи JDK 8 и JDK 17.

## 56. Шестой аудит не был закреплён отчётом, тестами и контрактом CI

- **Найденная проблема:** Новые исправления не имели отдельного отчёта, разделов анализа/совместимости, миграции, JUnit-регрессий и проверок контракта.
- **Как бы решили:** Добавить AUDIT-6.md, ANALYSIS.md §17, COMPATIBILITY.md §11, docs/MIGRATION.md v7.19, RELEASING.md v7.19, 16 JUnit-тестов (всего 55), NBTSelfTest и раздел проверок checker.
- **Изменено и проверено:** `AUDIT-6.md`; check-compatibility.sh: 0 DRIFT / 0 WARN; JUnit на JDK 8/17; NBTSelfTest на JDK 8/17.

## 57. Контракт CI ссылался на удалённый адаптер LWC 4.6.36

- **Найденная проблема:** checker ожидал файл `iConomy6Currency.java` и выбор адаптера через `className.startsWith("com.iConomy")`, хотя в закреплённой ветке LWC уже `4.6.38` с одним `iConomyCurrency` на reflection; полный прогон давал `DRIFT` и блокировал релиз.
- **Как бы решили:** Обновить проверки на версию `4.6.38`, `resolvePlugin("iConomy")`, `Class.forName("com.iCo6.system.Accounts")`, `com.iCo6.iConomy` и `Constants$Nodes`, а новый бинарный контракт описать в COMPATIBILITY.md.
- **Изменено и проверено:** `.github/scripts/check-compatibility.sh`, `COMPATIBILITY.md`; 4 remote-проверки LWC, раздел «Контракт LWC 4.6.38», полный прогон **0 DRIFT / 0 WARN**.

## 58. onCommand() приводил имя команды к нижнему регистру без Locale.US

- **Найденная проблема:** `command.getName().toLowerCase()` зависел от локали сервера; на турецкой локали `/MONEY` не находил зарегистрированный обработчик, а глобальный запрет `.toLowerCase()` в checker оставался нарушенным.
- **Как бы решили:** Явно использовать `Locale.US`, как в Parser/Arguments/MiniDB.
- **Изменено и проверено:** `src/com/iCo/iConomy.java`; `forbid_tree ... ".toLowerCase()"` проходит, полный прогон **0 DRIFT / 0 WARN**.
