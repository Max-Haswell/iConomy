#!/usr/bin/env bash
# Проверка контракта совместимости iConomy с HaswellCore, LWC и PermissionsEx.
# Полное описание контракта и известных разрывов: COMPATIBILITY.md
#
# Логика: проверяется, что ЗАФИКСИРОВАННОЕ состояние трёх внешних проектов
# не изменилось (DRIFT -> ошибка, релиз блокируется), а известные проблемы
# выводятся как WARN и в релизе не блокируются. Если файл/ветка недоступны,
# проверка пропускается (SKIP), чтобы сетевой сбой не ломал сборку.
set -uo pipefail

HC_REPO="Max-Haswell/HaswellCore"
HC_REF="arena/26aeb1cc-crucible-haswell"
LWC_REPO="Max-Haswell/LWC"
LWC_REF="arena/8f1b5ccc-lwc"
PEX_REPO="Max-Haswell/PermissionsEx"
PEX_REF="arena/324fa2da-permissionsex"

FAILURES=0
WARNINGS=0

log() {
    echo "$*"
    if [[ -n "${GITHUB_STEP_SUMMARY:-}" ]]; then
        echo "$*" >> "${GITHUB_STEP_SUMMARY}"
    fi
}

ok()       { log "  OK     $1"; }
skip()     { log "  SKIP   $1"; }
fail()     { log "  DRIFT  $1"; echo "::error::Нарушен контракт совместимости: $1"; FAILURES=$((FAILURES + 1)); }
warn()     { log "  WARN   $1"; echo "::warning::$1"; WARNINGS=$((WARNINGS + 1)); }

remote() {
    gh api "repos/$1/contents/$3?ref=$2" --jq .content 2>/dev/null | base64 -d 2>/dev/null
}

expect_remote() { # label repo ref path needle
    local label="$1" repo="$2" ref="$3" path="$4" needle="$5" tmp
    tmp="$(mktemp)"
    remote "${repo}" "${ref}" "${path}" > "${tmp}"
    if [[ ! -s "${tmp}" ]]; then
        skip "${label} (файл недоступен)"
    elif grep -Fq -- "${needle}" "${tmp}"; then
        ok "${label}"
    else
        fail "${label} (ожидалась строка: ${needle})"
    fi
    rm -f "${tmp}"
}

expect_local() { # label path needle
    if [[ ! -f "$2" ]]; then
        fail "$1 (файл отсутствует)"
    elif grep -Fq -- "$3" "$2"; then
        ok "$1"
    else
        fail "$1 (ожидалась строка: $3)"
    fi
}

forbid_local() { # label path needle
    if [[ ! -f "$2" ]]; then
        fail "$1 (файл отсутствует)"
    elif grep -Fq -- "$3" "$2"; then
        fail "$1 (запрещённая конструкция: $3)"
    else
        ok "$1"
    fi
}

forbid_tree() { # label dir needle
    # Ищем только в коде: упоминания в комментариях (например, в пояснении
    # «раньше было так-то») не должны считаться нарушением.
    if python3 - "$2" "$3" >/dev/null <<'PYCODE'
import os, re, sys
root, needle = sys.argv[1], sys.argv[2]
found = False
for base, _, files in os.walk(root):
    for name in files:
        if not name.endswith('.java'):
            continue
        path = os.path.join(base, name)
        text = open(path, encoding='utf-8', errors='replace').read()
        clean = re.sub(r'/\*.*?\*/', '', text, flags=re.S)
        clean = re.sub(r'//[^\n]*', '', clean)
        if needle in clean:
            found = True
sys.exit(0 if found else 1)
PYCODE
    then
        fail "$1 (запрещённая конструкция: $3)"
    else
        ok "$1"
    fi
}

check_ref() { # repo ref
    local out
    # Без конвейера: `grep -q` закрывает pipe раньше времени и с pipefail даёт ложный DRIFT.
    out="$(git ls-remote --heads "https://github.com/$1.git" "$2" 2>/dev/null)"
    if [[ -n "${out}" ]]; then
        ok "ветка $1@$2 существует"
    else
        fail "ветка $1@$2 недоступна — обновите контракт в COMPATIBILITY.md и в этом скрипте"
    fi
}

log "### Контракт совместимости iConomy"
log ""
log "Проекты: HaswellCore, LWC, PermissionsEx (ветки закреплены в COMPATIBILITY.md)."
log ""

log "-- Ветки --"
check_ref "${HC_REPO}" "${HC_REF}"
check_ref "${LWC_REPO}" "${LWC_REF}"
check_ref "${PEX_REPO}" "${PEX_REF}"

log "-- HaswellCore (серверное ядро, Bukkit API) --"
expect_remote "Bukkit API 1.7.10-R0.1-SNAPSHOT" "${HC_REPO}" "${HC_REF}" \
    "bukkit/pom.xml" "1.7.10-R0.1-SNAPSHOT"
expect_remote "getOnlinePlayers() возвращает Collection" "${HC_REPO}" "${HC_REF}" \
    "bukkit/src/main/java/org/bukkit/Server.java" "Collection<? extends Player> getOnlinePlayers()"
expect_remote "Material.getMaterial(int) сохранён" "${HC_REPO}" "${HC_REF}" \
    "bukkit/src/main/java/org/bukkit/Material.java" "getMaterial(final int id)"
expect_remote "ItemStack(int,int,short) сохранён" "${HC_REPO}" "${HC_REF}" \
    "bukkit/src/main/java/org/bukkit/inventory/ItemStack.java" "public ItemStack(final int type, final int amount, final short damage)"
expect_remote "Player.getTotalExperience() сохранён" "${HC_REPO}" "${HC_REF}" \
    "bukkit/src/main/java/org/bukkit/entity/Player.java" "public int getTotalExperience();"
expect_remote "YamlConfiguration.loadConfiguration(File) сохранён" "${HC_REPO}" "${HC_REF}" \
    "bukkit/src/main/java/org/bukkit/configuration/file/YamlConfiguration.java" "loadConfiguration(File file)"

log "-- LWC (защита территорий, экономика) --"
expect_remote "spigot-api 1.8.8" "${LWC_REPO}" "${LWC_REF}" \
    "core/pom.xml" "1.8.8-R0.1-SNAPSHOT"
expect_remote "VaultAPI в зависимостях" "${LWC_REPO}" "${LWC_REF}" \
    "core/pom.xml" "VaultAPI"
expect_remote "LWC 4.6.42" "${LWC_REPO}" "${LWC_REF}" \
    "core/pom.xml" "<version>4.6.42</version>"
expect_remote "iConomyCurrency ищет com.iCo6.system.Accounts" "${LWC_REPO}" "${LWC_REF}" \
    "core/src/main/java/com/griefcraft/integration/currency/iConomyCurrency.java" 'Class.forName("com.iCo6.system.Accounts")'
expect_remote "iConomyCurrency ищет com.iCo6.iConomy.format" "${LWC_REPO}" "${LWC_REF}" \
    "core/src/main/java/com/griefcraft/integration/currency/iConomyCurrency.java" 'Class.forName("com.iCo6.iConomy")'
expect_remote "iConomyCurrency читает Major.getStringList" "${LWC_REPO}" "${LWC_REF}" \
    "core/src/main/java/com/griefcraft/integration/currency/iConomyCurrency.java" 'Class.forName("com.iCo6.Constants$Nodes")'
expect_remote "VaultCurrency использует Economy" "${LWC_REPO}" "${LWC_REF}" \
    "core/src/main/java/com/griefcraft/integration/currency/VaultCurrency.java" "net.milkbowl.vault.economy.Economy"
expect_remote "выбор адаптера по имени плагина iConomy" "${LWC_REPO}" "${LWC_REF}" \
    "core/src/main/java/com/griefcraft/lwc/LWC.java" 'currency = new iConomyCurrency();'

log "-- PermissionsEx (права) --"
expect_remote "bukkit 1.8.8" "${PEX_REPO}" "${PEX_REF}" \
    "pom.xml" "1.8.8-R0.1-SNAPSHOT"
expect_remote "имя плагина PermissionsEx" "${PEX_REPO}" "${PEX_REF}" \
    "src/main/resources/plugin.yml" "name: PermissionsEx"
expect_remote "мост SuperPerms" "${PEX_REPO}" "${PEX_REF}" \
    "src/main/java/ru/tehkode/permissions/bukkit/SuperpermsListener.java" "class SuperpermsListener"

log "-- iConomy (этот репозиторий) --"
expect_local "main = com.iCo.iConomy" "src/resources/plugin.yml" "main: com.iCo.iConomy"
expect_local "компилируется против Bukkit 1.7.9-R0.2" "pom.xml" "<version>1.7.9-R0.2</version>"
expect_local "helper Common.onlinePlayers() на месте" "src/com/iCo/util/Common.java" "public static List<Player> onlinePlayers()"
expect_local "плагин использует логгер Bukkit" "src/com/iCo/iConomy.java" "public static Logger log;"
expect_local "проценты идут через планировщик Bukkit" "src/com/iCo/iConomy.java" "getScheduler().runTaskTimer"
expect_local "Thrun — демон" "src/com/iCo/util/Thrun.java" "setDaemon(true)"
expect_local "путь к данным игрока через getWorldFolder()" "src/com/iCo/IO/InventoryDB.java" "getWorldFolder()"
expect_local "NBT понимает TAG_Int_Array" "src/com/iCo/util/nbt/NBTConstants.java" "TYPE_INT_ARRAY = 11"
expect_local "компаратор балансов без потери точности" "src/com/iCo/system/Queried.java" "Double.compare("
expect_local "единый шаблон release notes" ".github/scripts/release-notes.py" "### Внесённые изменения"
expect_local "раздел установки третьего уровня" ".github/scripts/release-notes.py" "### Установка"
if grep -Fxq -- '---' .github/scripts/release-notes.py; then
    ok "разделитель между разделами"
else
    fail "разделитель между разделами"
fi
expect_local "общие шаги установки без упоминания ядра" ".github/scripts/release-notes.py" "Удалите предыдущую версию \`iConomy\`, если она имеется."
expect_local "описания берутся из тела коммита" ".github/scripts/release-notes.py" "%B"
forbid_local "в описаниях нет счётчика файлов" ".github/scripts/release-notes.py" "Затронуто файлов"
forbid_local "в описаниях нет шаблонной фразы про документацию" ".github/scripts/release-notes.py" "актуализация документации проекта"
forbid_local "в таблице нет строки про проверки CI" ".github/scripts/release-notes.py" "сборка на JDK 8"
expect_local "неизвестный тип БД не считается SQL" "src/com/iCo/IO/Database.java" "switch (getType())"
expect_local "SQL-журнал транзакций" "src/com/iCo/system/Transactions.java" "INSERT INTO"
expect_local "уникальные ключи транзакций" "src/com/iCo/system/Transactions.java" "UUID.randomUUID()"
expect_local "схема SQL-журнала в ресурсах" "src/resources/SQL/Core/Create-Table-transactions.sql" "event_time"
expect_local "безопасные геттеры конфигурации" "src/com/iCo/Constants.java" "instanceof Number"
expect_local "шаблоны очищают аргументы" "src/com/iCo/util/Template.java" "arguments.clear()"
expect_local "команды не сыплют stack trace" "src/com/iCo/iConomy.java" "catch (RuntimeException ex)"
expect_local "парсер отделяет ключ от значения" "src/com/iCo/command/Parser.java" "variableKey("
expect_local "NBT проверяет длину строки" "src/com/iCo/util/nbt/NBTOutputStream.java" "0xFFFF"
expect_local "топ не теряет NULL-статус" "src/com/iCo/system/Queried.java" "status IS NULL"
forbid_local "format(String) не создает счета" "src/com/iCo/iConomy.java" "Accounts.get(account)"
forbid_local "топ не создает счета" "src/com/iCo/system/Queried.java" "Accounts.get(player)"
forbid_local "секундные ключи транзакций удалены" "src/com/iCo/system/Transactions.java" "new Arguments(data.time)"
forbid_local "в описаниях нет жирных категорий" ".github/scripts/release-notes.py" "**КАТЕГОРИЯ**"
forbid_local "генератор не подставляет категории" ".github/scripts/release-notes.py" "**%s**"
forbid_local "справочник категорий удалён из генератора" ".github/scripts/release-notes.py" "GROUPS"
forbid_local "в правиле нет жирных категорий" "RELEASING.md" "жирная категория"
# Пункты установки идут подряд: пустая строка между ними — лишний отступ.
if python3 - ".github/scripts/release-notes.py" <<'PYCODE'
import sys
text = open(sys.argv[1], encoding='utf-8').read()
ok = ('ниже.\n2. Положите' in text and 'сервера.\n3. Удалите' in text
      and 'имеется.\n4. Перезапустите' in text)
sys.exit(0 if ok else 1)
PYCODE
then
    ok "между пунктами установки нет пустых строк"
else
    fail "между пунктами установки нет пустых строк"
fi
expect_local "CI использует шаблон release notes" ".github/workflows/release.yml" "python3 .github/scripts/release-notes.py"
expect_local "тег релиза имеет формат v7.N" ".github/workflows/release.yml" 'TAG="v${V}"'
expect_local "предыдущий тег ищется по v7.*" ".github/workflows/release.yml" "--match 'v7.*'"
expect_local "счётчик версий читает теги v7.N" ".github/scripts/next-version.sh" 'PREFIX="v"'
forbid_local "старый префикс тегов удалён из workflow" ".github/workflows/release.yml" 'TAG="iConomy-v${V}"'
forbid_local "старый префикс тегов удалён из счётчика" ".github/scripts/next-version.sh" 'PREFIX="iConomy-v"'
expect_local "единый формат заголовка iConomy - v7.N" ".github/workflows/release.yml" '--title "iConomy - v${V}"'
forbid_local "старый заголовок без дефиса/v удалён" ".github/workflows/release.yml" '--title "iConomy ${V}"'
forbid_local "в release notes нет блока «Состав релиза»" ".github/scripts/release-notes.py" "Состав релиза"
forbid_local "в release notes нет ссылок на документацию внизу" ".github/scripts/release-notes.py" "Правило версионирования:"
# Заголовки 1/2 уровня и жирные заголовки разделов запрещены: первые дают
# линии под каждым заголовком, вторые — расхождение с эталоном. «### » сюда
# не подходит: после двух решёток идёт третья, а не пробел.
if grep -qE '^(#{1,2} |\*\*)(Внесённые изменения|Установка)' .github/scripts/release-notes.py; then
    fail "в release notes только заголовки третьего уровня"
else
    ok "в release notes только заголовки третьего уровня"
fi
expect_local "суммы команд проверяются централизованно" "src/com/iCo/command/Handler.java" "positiveAmount"
for handler in Give Take Set Payment; do
    expect_local "проверка суммы в ${handler}.java" "src/com/iCo/handlers/${handler}.java" "positiveAmount("
done
expect_local "status не роняет команду на нечисловом вводе" "src/com/iCo/handlers/Status.java" "Invalid <white>status<rose>, must be integer."
expect_local "createAccount возвращает результат вставки" "src/com/iCo/system/Queried.java" "return created;"
expect_local "перевод средств идёт одной транзакцией" "src/com/iCo/system/Queried.java" "c.setAutoCommit(false)"
expect_local "SQL-имена приведены к Locale.US" "src/com/iCo/system/Queried.java" "toLowerCase(Locale.US)"
expect_local "emptyDatabase переносим между СУБД" "src/com/iCo/system/Queried.java" '"DELETE FROM " + t'
forbid_local "TRUNCATE TABLE не используется" "src/com/iCo/system/Queried.java" "TRUNCATE TABLE"
expect_local "NBT отклоняет некорректные длины" "src/com/iCo/util/nbt/NBTInputStream.java" "checkedLength"
expect_local "Mini.update сбрасывает changed" "src/com/iCo/IO/mini/Mini.java" "this.changed = false;"
expect_local "MiniDB накапливает элементы массива" "src/com/iCo/IO/mini/Mini.java" "formatted.append(v).append(',');"
expect_local "парсер безопасно берёт значение по умолчанию" "src/com/iCo/command/Parser.java" "variableDefault("
expect_local "ошибка удаления использует свой шаблон" "src/com/iCo/handlers/Remove.java" "Template.Node.ERROR_REMOVE"
expect_local "Проценты: проверенный SQL-снимок" "src/com/iCo/system/Interest.java" 'Queried.readSqlBalanceSnapshot(name)'
expect_local "Проценты: проверенный физический баланс" "src/com/iCo/system/Queried.java" 'Double current = readFlatBalanceChecked(name);'
expect_local "Проценты: транзакционная SQL-запись" "src/com/iCo/system/Queried.java" 'private static boolean applySqlInterest('
expect_local "процент без Percent считается для каждого счета" "src/com/iCo/system/Interest.java" "Math.random() * (high - low)"
expect_local "NBT: запрет дублированных ключей" "src/com/iCo/util/nbt/NBTInputStream.java" 'Duplicate NBT compound key'
expect_local "NBT: общий лимит тегов" "src/com/iCo/util/nbt/NBTInputStream.java" 'MAX_TAGS = 1 << 18'
expect_local "NBT: общий лимит массивов" "src/com/iCo/util/nbt/NBTInputStream.java" 'MAX_ALLOCATION_BYTES'
expect_local "InventoryDB: проверка содержимого NBT" "src/com/iCo/IO/InventoryDB.java" 'validInventoryContents(inventoryTag, major, minor)'
expect_local "InventoryDB: не принимать занятый слот дважды" "src/com/iCo/IO/InventoryDB.java" 'if(occupied[slot]) return false;'
expect_local "InventoryDB: проверенное чтение баланса" "src/com/iCo/IO/InventoryDB.java" 'public Double getBalanceChecked(String name)'
expect_local "Vault: проверенное чтение физических счетов" "src/com/iCo/util/VaultBridge.java" 'Queried.readFlatBalanceChecked(account)'
expect_local "Перевод: независимый откат получателя" "src/com/iCo/system/Queried.java" 'restoreFlatBalance(to, toBalance, toEnding)'
expect_local "Перевод: проверка актуальности плоских счетов" "src/com/iCo/system/Queried.java" 'Double.compare(currentFrom.doubleValue(), fromBalance) != 0'
expect_local "OrbDB: проверка точного диапазона" "src/com/iCo/system/Queried.java" 'representableOrbBalance(balance)'
forbid_local "OrbDB: не округлять деньги" "src/com/iCo/system/Queried.java" 'Math.round(Math.max(0.0, balance))'
forbid_local "OrbDB не меняет опыт миллионами итераций" "src/com/iCo/system/Queried.java" "for(int i = 0; i < amount; i++)"
if python3 - <<'PYCODE'
import glob, sys
missing = [path for path in glob.glob('src/com/iCo/handlers/*.java')
           if 'return true;' not in open(path, encoding='utf-8').read()]
sys.exit(0 if not missing else 1)
PYCODE
then
    ok "успешные команды возвращают true (Bukkit не показывает usage)"
else
    fail "успешные команды возвращают true (Bukkit не показывает usage)"
fi
expect_local "H2 в JAR" "pom.xml" "<artifactId>h2</artifactId>"
expect_local "SQLite-драйвер в JAR" "pom.xml" "<artifactId>sqlite-jdbc</artifactId>"
expect_local "MySQL-драйвер в JAR" "pom.xml" "<artifactId>mysql-connector-j</artifactId>"
expect_local "PostgreSQL-драйвер в JAR" "pom.xml" "<artifactId>postgresql</artifactId>"

forbid_tree "нет сетевой загрузки драйверов" "src/com/iCo" "mirror.nexua.org"
forbid_tree "нет вызовов wget" "src/com/iCo" "wget.fetch"
forbid_tree "глобальная локаль JVM не меняется" "src/com/iCo" "Locale.setDefault"
forbid_tree "нет жёсткой зависимости от Permissions 2.7.4" "src/com/iCo" "com.nijikokun"
forbid_local "java.util.Timer не используется" "src/com/iCo/iConomy.java" "new Timer("
forbid_local "в /money top нет бесконечного цикла" "src/com/iCo/system/Queried.java" "i--; continue;"

if grep -Rqs 'iConomy.Server.getOnlinePlayers()' src/com/iCo --include='*.java'; then
    fail "найден прямой вызов Server.getOnlinePlayers() — на HaswellCore он даёт NoSuchMethodError"
else
    ok "прямых вызовов Server.getOnlinePlayers() нет"
fi
if grep -Rqs 'System.out.println' src/com/iCo --include='*.java' --exclude-dir=org; then
    warn "остались сообщения в stdout вместо логгера плагина"
else
    ok "все сообщения идут через логгер плагина"
fi

log "-- Интеграции, закрытые в v7.15 --"
if grep -Fq 'setPermission("money", "iConomy.holdings")' src/com/iCo/iConomy.java \
   && grep -Fq 'iConomy.holdings:' src/resources/plugin.yml; then
    ok "узлы прав совпадают с plugin.yml (iConomy.*) — PermissionsEx может выдать права"
else
    fail "узлы прав рассинхронизированы: код и plugin.yml используют разные префиксы"
fi
expect_local "мост Vault Economy зарегистрирован" "src/com/iCo/util/VaultBridge.java" "net.milkbowl.vault.economy.Economy"
expect_local "Vault подключён как soft-depend" "src/resources/plugin.yml" "softdepend: [Vault]"
expect_local "адаптер LWC com.iCo6.* поставляется в JAR" "src/com/iCo6/system/Accounts.java" "package com.iCo6.system;"
expect_local "обёртка LWC делегирует в com.iCo" "src/com/iCo6/iConomy.java" "com.iCo.iConomy.format(amount)"
expect_local "LWC получает названия валюты" "src/com/iCo6/Constants.java" "getStringList()"
expect_local "современные метаданные plugin.yml" "src/resources/plugin.yml" "api-version: 1.13"
expect_local "UUID-счета в публичном API" "src/com/iCo/system/Account.java" "public UUID getUniqueId()"
expect_local "миграция SQL-схемы для uuid" "src/resources/SQL/Core/Migrate-Add-UUID.sql" "ADD COLUMN uuid"
expect_local "хранилище вынесено в интерфейс" "src/com/iCo/system/AccountStorage.java" "public interface AccountStorage"
expect_local "пул соединений HikariCP" "src/com/iCo/IO/Database.java" "HikariDataSource"
expect_local "DbUtils из Maven Central" "pom.xml" "<artifactId>commons-dbutils</artifactId>"
expect_local "тесты JUnit запускаются в CI" "pom.xml" "<artifactId>junit</artifactId>"
expect_local "сборка на JDK 17" ".github/workflows/release.yml" "java-version: '17'"
expect_local "отдельная проверка на JDK 8" ".github/workflows/release.yml" "java-version: '8'"
expect_local "атомарная запись MiNiDB" "src/com/iCo/IO/mini/file/Manager.java" "StandardCopyOption.ATOMIC_MOVE"
expect_local "Thrun использует планировщик Bukkit" "src/com/iCo/util/Thrun.java" "runTaskAsynchronously"
expect_local "контекст сообщений привязан к потоку" "src/com/iCo/util/Messaging.java" "ThreadLocal<CommandSender>"
expect_local "шаблоны создаются заново" "src/com/iCo/iConomy.java" "public static Template newTemplate()"
expect_local "оповещение о процентах" "src/com/iCo/system/Interest.java" "InterestAnnounce"
expect_local "валидация имён SQL-таблиц" "src/com/iCo/system/Queried.java" "safeTableName"
expect_local "событие создания счета" "src/com/iCo/system/Queried.java" "new AccountCreation(name)"
expect_local "событие удаления счета" "src/com/iCo/system/Queried.java" "new AccountRemoval(name)"
expect_local "событие очистки базы" "src/com/iCo/system/Queried.java" "new AccountReset(\"*\")"
expect_local "событие установки баланса" "src/com/iCo/system/Queried.java" "new HoldingsSet(name, balance)"
expect_local "сервисы Bukkit зарегистрированы" "src/com/iCo/iConomy.java" "getServicesManager().register"
expect_local "жизненный цикл /reload не обнуляет статику" "src/com/iCo/iConomy.java" "Queried.reset();"
expect_local "импорт старых balances.mini" "tools/import-mini.py" "def self_test()"
expect_local "правило авто-релиза зафиксировано" "RELEASING.md" "КЛЮЧЕВОЕ ПРАВИЛО"
forbid_local "аварийный пропуск релиза удалён" ".github/workflows/release.yml" "[skip release]"
forbid_tree "вендорный DbUtils удалён" "src/com/iCo" "com.iCo.util.org.apache.commons.dbutils"
forbid_tree "числовые ID предметов не используются" "src/com/iCo" "getTypeId()"
forbid_tree "общий статический шаблон не используется" "src/com/iCo" "iConomy.Template"


log "-- Регрессии, закрытые третьим аудитом (v7.16) --"
expect_local "отчёт третьего аудита" "AUDIT-3.md" "v7.16"
expect_local "Vault: единственное число из Major" "src/com/iCo/util/VaultBridge.java" 'currency(Constants.Nodes.Major, 0, "Dollar")'
expect_local "Vault: пустые названия валюты не проходят" "src/com/iCo/util/VaultBridge.java" "value.trim().isEmpty()"
expect_local "Vault: отрицательные суммы отклонены" "src/com/iCo/util/VaultBridge.java" "amount < 0.0"
expect_local "Vault: переполнение баланса отклонено" "src/com/iCo/util/VaultBridge.java" "Common.isFinite(updated)"
expect_local "Vault: списание с несуществующего счёта отклонено" "src/com/iCo/util/VaultBridge.java" "iConomy: счёт не существует"
expect_local "события Holdings идут через fire()" "src/com/iCo/system/Holdings.java" "Queried.fire(Event);"
expect_local "перевод идёт через fire()" "src/com/iCo/system/Queried.java" "fire(debit);"
forbid_local "Holdings не вызывает Bukkit напрямую" "src/com/iCo/system/Holdings.java" "getPluginManager().callEvent"
expect_local "единая проверка конечных сумм" "src/com/iCo/util/Common.java" "public static boolean isFinite(double"
expect_local 'SQL: безопасное удаление счёта' src/com/iCo/system/Queried.java 'mutateSingleSqlAccount(name, "DELETE FROM " + table()'
expect_local 'Статус: проверка результата команды' src/com/iCo/handlers/Status.java 'if(!account.setStatusChecked(status))'
expect_local 'SQL: транзакционное обновление одного счёта' src/com/iCo/system/Queried.java 'private static boolean updateSingleSqlBalance('
expect_local 'SQL: неоднозначное обновление откатывается' src/com/iCo/system/Queried.java 'if(count != 1) {'
expect_local 'SQL CAS: условие исходного баланса' src/com/iCo/system/Queried.java 'SET balance=? WHERE username=? AND balance=?'
expect_local 'Holdings: единое чтение SQL-снимка' src/com/iCo/system/Holdings.java 'Queried.readSqlBalanceSnapshot(name)'
expect_local 'Holdings: проверка SQL-снимка' src/com/iCo/system/Holdings.java 'Queried.applySqlSnapshot(name, balance, result, existed)'
expect_local 'Vault: SQL-снимок' src/com/iCo/util/VaultBridge.java 'Queried.readSqlBalanceSnapshot(account)'
expect_local 'Перевод: SQL-снимок получателя' src/com/iCo/system/Queried.java 'readSqlBalanceSnapshot(to)'
expect_local 'Vault: SQL CAS' src/com/iCo/util/VaultBridge.java 'Queried.compareAndSetSqlBalance(account, balance, updated)'
expect_local "setBalance отклоняет NaN/Infinity" "src/com/iCo/system/Queried.java" "!Common.isFinite(balance)"
expect_local "LIMIT /money top ограничен" "src/com/iCo/system/Queried.java" "Common.boundedTop(amount)"
expect_local "статус плоских БД читается из MiniDB" "src/com/iCo/system/Queried.java" "return miniStatus(name);"
expect_local "журнал процентов только по факту" "src/com/iCo/system/Queried.java" 'logBalanceChange("Interest", name, original, balance);'
expect_local "удаление MiniDB не воскрешает счёт" "src/com/iCo/IO/mini/Mini.java" "this.pushedIndexes.remove(index);"
expect_local "ошибка записи MiniDB не теряется" "src/com/iCo/IO/mini/Mini.java" "throw new IllegalStateException"
expect_local "MiNiDB читает UTF-8" "src/com/iCo/IO/mini/file/Manager.java" "Files.readAllLines("
expect_local "дедупликация не стирает файл" "src/com/iCo/IO/mini/file/Manager.java" "if(!readOk || !changed)"
expect_local "плоские хранилища кешируются" "src/com/iCo/IO/Database.java" "private Mini flatDatabase;"
expect_local "tableExists валидирует имя" "src/com/iCo/IO/Database.java" "Queried.safeTableName(table, false)"
expect_local "имя таблицы журнала безопасно" "src/com/iCo/system/Transactions.java" "Queried.safeTableName("
expect_local "схема PostgreSQL без кавычек" "src/resources/SQL/Core/Create-Table-postgre.sql" "CREATE TABLE IF NOT EXISTS %1s"
forbid_local "PostgreSQL не цитирует имя таблицы" "src/resources/SQL/Core/Create-Table-postgre.sql" '"%1s"'
expect_local "конфиг сбрасывается к умолчаниям" "src/com/iCo/Constants.java" "public static void reset()"
expect_local "глубина проверяется и для TAG_List" "src/com/iCo/util/nbt/NBTInputStream.java" "цепочка TAG_List"
expect_local "InventoryDB не считает null валютой" "src/com/iCo/IO/InventoryDB.java" "major == null || minor == null"
expect_local "запись .dat через Files.move" "src/com/iCo/IO/InventoryDB.java" "StandardCopyOption.ATOMIC_MOVE"
expect_local "InventoryDB сообщает о неудачной записи" "src/com/iCo/IO/InventoryDB.java" "public boolean setBalance(String name"
expect_local "шаблон сохраняется только при изменениях" "src/com/iCo/util/Template.java" "if(changed)"
expect_local "форматтер не падает на 1." "src/com/iCo/util/Common.java" 'split("\\.", 2)'
expect_local "знак дробной суммы сохранён" "src/com/iCo/util/Common.java" 'famount.startsWith("-")'
expect_local "парсер инициализирует found" "src/com/iCo/command/Parser.java" 'this.found = "";'
expect_local "Arguments не падает на отсутствующем ключе" "src/com/iCo/IO/mini/Arguments.java" "return Dict.decodeSpaces(data);"
expect_local "проценты не пишут бесконечность" "src/com/iCo/system/Interest.java" "!Common.isFinite(balance + amount)"
expect_local "Thrun чистит завершённые задачи" "src/com/iCo/util/Thrun.java" "isCurrentlyRunning"
expect_local "пустые bullets не попадают в notes" ".github/scripts/release-notes.py" "bullets = [text for text in bullets if text]"
expect_local "CI проверяет свободный номер" ".github/workflows/release.yml" "Не удалось подобрать свободный номер версии"
expect_local "версия без восьмеричных чисел" ".github/workflows/release.yml" '10#${MINOR}'

log "-- Регрессии, закрытые четвёртым аудитом (v7.17) --"
expect_local "отчёт четвёртого аудита" "AUDIT-4.md" "v7.17"
expect_local "ANALYSIS: раздел четвёртого аудита" "ANALYSIS.md" "## 15."
expect_local "COMPATIBILITY: раздел четвёртого аудита" "COMPATIBILITY.md" "## 9."
expect_local "Cancellable: AccountCreation" "src/com/iCo/system/events/AccountCreation.java" "implements Cancellable"
expect_local "Cancellable: AccountRemoval" "src/com/iCo/system/events/AccountRemoval.java" "implements Cancellable"
expect_local "Cancellable: AccountReset" "src/com/iCo/system/events/AccountReset.java" "implements Cancellable"
expect_local "Cancellable: HoldingsUpdate" "src/com/iCo/system/events/HoldingsUpdate.java" "implements Cancellable"
expect_local "ANSI включается только для консоли" "src/com/iCo/util/Messaging.java" 'return terminal ? terminalize(parsed) : parsed;'
expect_local "экранирование && через маркер" "src/com/iCo/util/Messaging.java" "ESCAPED_AMPERSAND"
expect_local "подстановка аргументов за один проход" "src/com/iCo/util/Messaging.java" "TEMPLATE_VARIABLE"
expect_local "colorize больше не решает за получателя" "src/com/iCo/util/Messaging.java" "Раньше здесь подставлялись ANSI-коды"
expect_local "parseRaw защищён от пустого узла" "src/com/iCo/util/Template.java" "if(this.currentKey == null)"
expect_local "Account.toString цветной" "src/com/iCo/system/Account.java" "template.color(Template.Node.TAG_MONEY)"
expect_local "личный баланс отформатирован" "src/com/iCo/system/Account.java" 'template.add("balance", getHoldings().toString());'
expect_local "Accounts.create устойчив к null" "src/com/iCo/system/Accounts.java" "Common.isFinite(balance.doubleValue())"
expect_local "status принимает только 0 или 1" "src/com/iCo/handlers/Status.java" "status != 0 && status != 1"
expect_local "переименование индекса меняет строку" "src/com/iCo/IO/mini/Mini.java" "data.withKey(updated)"
expect_local "Arguments.withKey" "src/com/iCo/IO/mini/Arguments.java" "public Arguments withKey(Object key)"
expect_local "getArguments возвращает копию" "src/com/iCo/IO/mini/Mini.java" "return entry == null ? null : entry.copy();"
expect_local "массивы примитивов через reflection" "src/com/iCo/IO/mini/Mini.java" "java.lang.reflect.Array.getLength(value)"
expect_local "список команд без дублей" "src/com/iCo/command/Parser.java" "command_list.contains(name)"
expect_local "общий JDBC-префикс" "src/com/iCo/IO/Database.java" "public static String jdbcUrl(String url)"
expect_local "выбор реально загруженного драйвера" "src/com/iCo/IO/Database.java" "availableDriverClass(type)"
expect_local "null-учётные данные нормализованы" "src/com/iCo/IO/Database.java" 'username == null ? "" : username'
expect_local "tableExists не требует id" "src/com/iCo/IO/Database.java" 'SELECT 1 FROM " + table + " WHERE 1=0'
expect_local "hasAccount не требует id" "src/com/iCo/system/Queried.java" 'SELECT 1 FROM " + t + " WHERE username=?'
expect_local "конверсия использует jdbcUrl" "src/com/iCo/iConomy.java" "Database.jdbcUrl(Constants.Nodes.ConvertURL.toString())"
expect_local "InventoryDB ищет UUID-файл" "src/com/iCo/IO/InventoryDB.java" "uuidFile(name)"
expect_local "InventoryDB показывает ник вместо UUID" "src/com/iCo/IO/InventoryDB.java" "displayName(file.substring"
expect_local "имена .dat с дефисом разрешены" "src/com/iCo/IO/InventoryDB.java" "[A-Za-z0-9_-]{1,36}"
expect_local "метка удалённого физического счёта" "src/com/iCo/system/Queried.java" "public static boolean isRemoved(String name)"
expect_local "снятие метки при создании" "src/com/iCo/system/Queried.java" "private static void markActive(String name)"
expect_local "вход игрока уважает метку" "src/com/iCo/listeners/players.java" "Queried.isRemoved(player.getName())"
expect_local "список счетов без дублей по регистру" "src/com/iCo/system/Queried.java" "uniqueAccountNames(accounts)"
expect_local "addIndex виден до update" "src/com/iCo/IO/mini/Mini.java" "this.Indexes.put(key, copy);"
expect_local "HoldingsUpdate различает списание" "src/com/iCo/system/events/HoldingsUpdate.java" "debit ? previous - this.amount : previous + this.amount"
expect_local "Holdings читает баланс события" "src/com/iCo/system/Holdings.java" "Event.getBalance()"
expect_local "перевод читает баланс события" "src/com/iCo/system/Queried.java" "debit.getBalance()"
expect_local "откат перевода не роняет команду" "src/com/iCo/system/Queried.java" "Не удалось откатить баланс"
expect_local "null-имя NBT безопасно" "src/com/iCo/util/nbt/NBTOutputStream.java" "if(name == null)"
expect_local "TAG_List проверяет тип элементов" "src/com/iCo/util/nbt/NBTOutputStream.java" "TAG_List element does not match declared type"
expect_local "ByteArrayTag печатает беззнаковый hex" "src/com/iCo/util/nbt/ByteArrayTag.java" "digits[unsigned >>> 4]"
expect_local "импорт отклоняет NaN/Infinity" "tools/import-mini.py" "math.isfinite(parsed)"
expect_local "plugin.yml: верные коды статуса" "src/resources/plugin.yml" "Visible (0), Hidden (1)"
expect_local "BACKUP: реальный каталог players" "docs/BACKUP.md" "getWorldFolder()/players"
expect_local "CONFIGURATION: опечатка исправлена" "docs/CONFIGURATION.md" "схема счетов с"
expect_local "MIGRATION: раздел v7.17" "docs/MIGRATION.md" "Что изменилось в v7.17"
expect_local "COMMANDS: коды статуса" "docs/COMMANDS.md" '0` — видимый, `1` — скрытый'
expect_local "RELEASING: версия v7.17" "RELEASING.md" "v7.17"
expect_local "generator: версия без хардкода" ".github/scripts/release-notes.py" "7.N"
expect_local "workflow: PREV по достижимым тегам" ".github/workflows/release.yml" '--merged "${GITHUB_SHA}"'
expect_local "JUnit: цвета и экранирование" "test/com/iCo/PortingSelfTest.java" "messagingColorCodesAndEscaping"
expect_local "NBT self-test: беззнаковый hex" "tools/NBTSelfTest.java" "FF 0F"

log "-- Регрессии, закрытые пятым аудитом (v7.18) --"
expect_local "отчёт пятого аудита" "AUDIT-5.md" 'v7.18'
expect_local "ANALYSIS: раздел пятого аудита" "ANALYSIS.md" '## 16.'
expect_local "COMPATIBILITY: раздел пятого аудита" "COMPATIBILITY.md" '## 10.'
expect_local "MIGRATION: раздел v7.18" "docs/MIGRATION.md" 'Что изменилось в v7.18'
expect_local "RELEASING: версия v7.18" "RELEASING.md" '| `v7.18` |'
expect_local "JUnit: пятый аудит" "test/com/iCo/PortingSelfTest.java" 'messagingArrayArgumentIsSinglePassAndLongestFirst'
expect_local "NBT self-test: порядок и копии" "tools/NBTSelfTest.java" 'порядок NBT-тегов перемешан'
expect_local "NBT self-test: защитные копии" "tools/NBTSelfTest.java" 'CompoundTag хранит живую ссылку'
expect_local "вторая перегрузка argument за один проход" "src/com/iCo/util/Messaging.java" 'Collections.sort(keys'
expect_local "COLOR_CODE поддерживает hex" "src/com/iCo/util/Messaging.java" '[0-9A-Fa-fKkLlMmNnOoRrXx]'
expect_local "консоль убирает только полный hex" "src/com/iCo/util/Messaging.java" 'hasHexColor(text, i)'
expect_local "<r> и старый маркер дают сброс цвета" "src/com/iCo/util/Messaging.java" '"<r>", "\u00A7r"'
expect_local "formatted отклоняет NaN/Infinity" "src/com/iCo/util/Common.java" 'Common.isFinite(Double.parseDouble(famount))'
expect_local "readableSize не падает на отрицательном" "src/com/iCo/util/Common.java" 'if(size < 0)'
expect_local "readableProfile не падает на отрицательном" "src/com/iCo/util/Common.java" 'if(time < 0)'
expect_local "plural устойчив к null" "src/com/iCo/util/Common.java" 'if(amount == null)'
expect_local "extract пишет конфиг атомарно" "src/com/iCo/util/Common.java" 'File.createTempFile'
expect_local "onlinePlayers ищет метод интерфейса" "src/com/iCo/util/Common.java" 'org.bukkit.Server.class.getMethod("getOnlinePlayers")'
expect_local "URL по умолчанию без обратных слешей" "src/com/iCo/Constants.java" 'mysql://localhost:3306/iCo'
expect_local "счётчик версий без восьмеричных чисел" ".github/scripts/next-version.sh" '10#${last}'
expect_local "Manager: fallback при ATOMIC_MOVE" "src/com/iCo/IO/mini/file/Manager.java" 'AtomicMoveNotSupportedException | UnsupportedOperationException ex'
expect_local "Common.extract: fallback при ATOMIC_MOVE" "src/com/iCo/util/Common.java" 'AtomicMoveNotSupportedException | UnsupportedOperationException ex'
expect_local "InventoryDB: fallback при ATOMIC_MOVE" "src/com/iCo/IO/InventoryDB.java" 'AtomicMoveNotSupportedException | UnsupportedOperationException ex'
expect_local "Mini(File) использует каталог" "src/com/iCo/IO/mini/Mini.java" 'data.getAbsoluteFile().getParent()'
expect_local "addIndex переименовывает запись" "src/com/iCo/IO/mini/Mini.java" 'Arguments copy = entry.withKey(index);'
expect_local "addIndex(null) безопасен" "test/com/iCo/PortingSelfTest.java" 'addIndex((Arguments) null)'
expect_local "3-аргументный setArgument форматирует массивы" "src/com/iCo/IO/mini/Mini.java" 'this.setArgument(index, key, value, false);'
expect_local "Arguments ищет ключ в той же кодировке" "src/com/iCo/IO/mini/Arguments.java" 'this.encode(parseKey(key))'
expect_local "getArray сохраняет пустой хвост" "src/com/iCo/IO/mini/Arguments.java" 'value.split(Dict.ARRAY_SPLIT, -1)'
expect_local "NBT читает теги в исходном порядке" "src/com/iCo/util/nbt/NBTInputStream.java" 'new LinkedHashMap<String, Tag>()'
expect_local "CompoundTag делает защитную копию" "src/com/iCo/util/nbt/CompoundTag.java" 'new LinkedHashMap<String, Tag>(value == null'
expect_local "ListTag делает защитную копию" "src/com/iCo/util/nbt/ListTag.java" 'new ArrayList<T>(value == null'
expect_local "returnList без общего поля" "src/com/iCo/system/Queried.java" 'Handler — singleton: поле accounts делилось'
expect_local "safeTableName(null) даёт fallback" "src/com/iCo/system/Queried.java" 'name == null ? "" : String.valueOf(name).trim()'
expect_local "jdbcUrl(null) не даёт jdbc:" "src/com/iCo/IO/Database.java" 'if(candidate.isEmpty())'
expect_local "columnExists(null) безопасен" "src/com/iCo/IO/Database.java" 'column == null || !column.matches'
expect_local "InventoryDB кешируется в Database" "src/com/iCo/IO/Database.java" 'private InventoryDB inventoryDatabase;'
expect_local "интервал процентов не переполняет тики" "src/com/iCo/iConomy.java" 'Long.MAX_VALUE / 20L'
expect_local "отрицательный cutoff не теряется" "src/com/iCo/system/Interest.java" 'if(cutoff > 0.0) {'
expect_local "перепутанный диапазон процентов нормализован" "src/com/iCo/system/Interest.java" 'double low = Math.min(min, max);'
expect_local "setBalance учитывает отказ createAccount" "src/com/iCo/system/Queried.java" 'changed = createAccount(name, balance, 0);'
expect_local "перевод сохраняет сумму после событий" "src/com/iCo/system/Queried.java" 'Math.abs(movedFrom - movedTo) > 0.000000001'
expect_local "HoldingsUpdate.setAmount отклоняет NaN" "src/com/iCo/system/events/HoldingsUpdate.java" 'if(Double.isNaN(amount) || Double.isInfinite(amount))'
expect_local "Holdings отклоняет некорректную сумму" "src/com/iCo/system/Holdings.java" 'private boolean validOperation(double amount)'
expect_local "hasEnough не принимает отрицательные" "src/com/iCo/system/Holdings.java" 'Common.isFinite(amount) && amount >= 0.0'
expect_local "Vault: OfflinePlayer без ника" "src/com/iCo/util/VaultBridge.java" 'offline.getUniqueId()'
expect_local "Vault: has() с некорректной суммой" "src/com/iCo/util/VaultBridge.java" 'if(!validAmount(amount))'
expect_local "парсер не тащит аргументы чужих команд" "src/com/iCo/command/Parser.java" 'LinkedHashMap<String, Object> fallback = null;'
expect_local "combine удаляет весь разделитель" "src/com/iCo/command/Parser.java" 'builder.delete(builder.length() - seperator.length(), builder.length());'
expect_local "positiveAmount(null) даёт InvalidUsage" "src/com/iCo/command/Handler.java" 'if(argument == null)'
expect_local "журнал транзакций не откатывает баланс" "src/com/iCo/system/Transactions.java" 'Не удалось сохранить журнал транзакций'
expect_local "отсутствующий tag.money не даёт null" "src/com/iCo/util/Template.java" 'public String tag()'
expect_local "онлайн-валюта только в слотах 0..35" "src/com/iCo/IO/InventoryDB.java" 'int limit = Math.min(contents.length, MAIN_INVENTORY_SLOTS);'
expect_local "импорт пишет канонические SQL-числа" "tools/import-mini.py" 'return repr(parsed)'

if grep -REqs 'Messaging\.send\([^;]*template\.parse\(\)' src/com/iCo --include='*.java'; then
    fail "шаблон не должен разбираться дважды перед Messaging.send()"
else
    ok "шаблоны отправляются сырыми и разбираются один раз"
fi

log "-- Регрессии, закрытые шестым аудитом (v7.19) --"
expect_local 'отчёт шестого аудита' AUDIT-6.md v7.19
expect_local 'ANALYSIS: раздел шестого аудита' ANALYSIS.md '## 17.'
expect_local 'COMPATIBILITY: раздел шестого аудита' COMPATIBILITY.md '## 11.'
expect_local 'MIGRATION: раздел v7.19' docs/MIGRATION.md 'Что изменилось в v7.19'
expect_local 'RELEASING: версия v7.19' RELEASING.md '| `v7.19` |'
expect_local 'JUnit: шестой аудит' test/com/iCo/PortingSelfTest.java 'Шестой полный аудит (v7.19)'
expect_local 'NBT self-test: TAG_End до записи' tools/NBTSelfTest.java 'именованный TAG_End до записи байтов'
expect_local 'NBT self-test: копии массивов' tools/NBTSelfTest.java 'LongArrayTag хранит живую ссылку на массив'
expect_local 'CI: NBT на JDK 8' .github/workflows/release.yml 'NBT round-trip on JDK 8'
expect_local 'readableSize: порог 1024' src/com/iCo/util/Common.java 'value >= mod'
expect_local 'readableProfile: точный порог' src/com/iCo/util/Common.java 'current >= metric[i]'
expect_local 'Config: неконечные числа отклонены' src/com/iCo/Constants.java 'Common.isFinite(parsed)'
expect_local 'Config: null в списке валюты отфильтрован' src/com/iCo/Constants.java 'if(item != null)'
expect_local 'Messaging: null-ключ аргумента' src/com/iCo/util/Messaging.java 'if(entry.getKey() == null)'
expect_local 'Messaging: null-алиас массива' src/com/iCo/util/Messaging.java 'if(arguments[i] == null || points[i] == null)'
expect_local 'Parser: пробелы нормализованы' src/com/iCo/command/Parser.java 'this.message.split("\\s+")'
expect_local 'Parser: лишние слова отклонены' src/com/iCo/command/Parser.java 'message_split.length > location'
expect_local 'Parser: ENDVARIABLE забирает хвост' src/com/iCo/command/Parser.java 'consumesRest = true;'
expect_local 'Parser: getHandler без локали по умолчанию' src/com/iCo/command/Parser.java 'Command.toLowerCase(Locale.US)'
expect_local 'Parser: add() приводит base к нижнему регистру' src/com/iCo/command/Parser.java 'this.handlers.put(name, Handler)'
expect_local 'Parser: null-значение аргумента' src/com/iCo/command/Parser.java 'value == null ? ""'
expect_local 'Handler: null-отправитель' src/com/iCo/command/Handler.java 'if (sender == null)'
expect_local 'Holdings: hasOver проверяет конечность' src/com/iCo/system/Holdings.java 'Common.isFinite(amount) && amount <'
expect_local 'Holdings: hasUnder проверяет конечность' src/com/iCo/system/Holdings.java 'Common.isFinite(amount) && amount >'
expect_local 'Account: UUID в имени счёта' src/com/iCo/system/Account.java 'UUID.fromString(name.trim())'
expect_local 'Queried: событие создания до записи' src/com/iCo/system/Queried.java 'Событие отмены должно срабатывать ДО записи'
expect_local 'Queried: создание не шлёт событие повторно' src/com/iCo/system/Queried.java 'Событие создания не должно рассылаться'
expect_local 'Queried: отказ очистки инвентаря' src/com/iCo/system/Queried.java 'if(!cleared)'
expect_local 'Queried: статус только 0 или 1' src/com/iCo/system/Queried.java 'if(status != 0 && status != 1)'
expect_local 'Queried: credit после debit' src/com/iCo/system/Queried.java 'if (debit.isCancelled())'
expect_local 'Queried: CAS процентов' src/com/iCo/system/Queried.java 'SET balance = ? WHERE username = ? AND balance = ?'
expect_local 'Interest: сумма не живёт между игроками' src/com/iCo/system/Interest.java 'double amount = 0.0;'
expect_local 'Vault: тип ответа по имени константы' src/com/iCo/util/VaultBridge.java 'String expected = type == 0 ? "SUCCESS"'
expect_local 'Vault: запасная форма валюты' src/com/iCo/util/VaultBridge.java 'value = values.get(0);'
expect_local 'Mini: нечитаемый файл останавливает загрузку' src/com/iCo/IO/mini/Mini.java 'файл не будет перезаписан'
expect_local 'Mini: setArgument обновляет индекс сразу' src/com/iCo/IO/mini/Mini.java 'this.Indexes.put(parseIndice(index), original);'
expect_local 'Mini: getIndices декодирует имена' src/com/iCo/IO/mini/Mini.java 'Dict.decodeSpaces(entry.getKey())'
expect_local 'Mini: addIndex переименовывает запись' src/com/iCo/IO/mini/Mini.java 'entry.withKey(index)'
expect_local 'Mini: любая Collection' src/com/iCo/IO/mini/Mini.java 'value instanceof Collection'
expect_local 'Mini: StringBuilder для массивов' src/com/iCo/IO/mini/Mini.java 'formatted.append(v).append('"'"','"'"')'
expect_local 'Mini: parseIndice с Locale.US' src/com/iCo/IO/mini/Mini.java 'toLowerCase(Locale.US)'
expect_local 'Dict: общая кодировка пробелов' src/com/iCo/IO/mini/Dict.java 'public static String encodeSpaces'
expect_local 'Arguments: канонический ключ' src/com/iCo/IO/mini/Arguments.java 'Dict.encodeSpaces(parseKey(key))'
expect_local 'Arguments: одиночный элемент массива' src/com/iCo/IO/mini/Arguments.java 'new String[] { value.trim() }'
expect_local 'Arguments: null-ключ игнорируется' src/com/iCo/IO/mini/Arguments.java 'if(key == null)'
expect_local 'Arguments: Locale.US' src/com/iCo/IO/mini/Arguments.java 'toLowerCase(Locale.US)'
expect_local 'Manager: состояние обновляется только для своего файла' src/com/iCo/IO/mini/file/Manager.java 'atomicWrite(directory, file, output, isCurrentFile(directory, file))'
expect_local 'Manager: невалидный UTF-8' src/com/iCo/IO/mini/file/Manager.java 'private List<String> readLines'
expect_local 'Manager: append обновляет состояние' src/com/iCo/IO/mini/file/Manager.java 'this.lines.add(appended)'
expect_local 'Database: ошибка загрузки драйвера' src/com/iCo/IO/Database.java 'catch (LinkageError | RuntimeException ex)'
expect_local 'InventoryDB: порядок корневых тегов' src/com/iCo/IO/InventoryDB.java 'new LinkedHashMap<String, Tag>(root.getValue())'
expect_local 'InventoryDB: валюта брони не в балансе' src/com/iCo/IO/InventoryDB.java 'slot >= MAIN_INVENTORY_SLOTS'
expect_local 'InventoryDB: отказ на некорректном балансе' src/com/iCo/IO/InventoryDB.java '!Common.isFinite(balance) || balance < 0.0'
expect_local 'InventoryDB: порядок тегов предмета' src/com/iCo/IO/InventoryDB.java 'new LinkedHashMap<String, Tag>()'
expect_local 'InventoryDB: миры ещё не загружены' src/com/iCo/IO/InventoryDB.java '!iConomy.Server.getWorlds().isEmpty()'
expect_local 'InventoryDB: уникальный временный файл' src/com/iCo/IO/InventoryDB.java 'File.createTempFile("." + file.getName()'
expect_local 'NBT: TAG_End до записи байтов' src/com/iCo/util/nbt/NBTOutputStream.java 'Проверяем ДО записи'
expect_local 'NBT: null-строка' src/com/iCo/util/nbt/StringTag.java 'value == null ? "" : value'
expect_local 'NBT: копия byte[]' src/com/iCo/util/nbt/ByteArrayTag.java 'value.clone()'
expect_local 'NBT: копия int[]' src/com/iCo/util/nbt/IntArrayTag.java 'value.clone()'
expect_local 'NBT: копия long[]' src/com/iCo/util/nbt/LongArrayTag.java 'value.clone()'
expect_local 'NBT: диагностика без опечатки' src/com/iCo/util/nbt/NBTUtils.java 'Invalid tag class ('
expect_local 'Импорт: метки удалённых счетов' tools/import-mini.py 'integer(removed, '"'"'0'"'"') == '"'"'1'"'"''
expect_local 'Импорт: табуляции' tools/import-mini.py 're.split(r'"'"'\s+'"'"', line.strip())'
expect_local 'plugin.yml: пример status' src/resources/plugin.yml '/money status <account-name> <status>'
expect_local 'Генератор: CR в ячейке таблицы' .github/scripts/release-notes.py 'replace('"'"'\r'"'"', '"'"' '"'"')'
forbid_tree "toLowerCase() без Locale.US удалён" "src/com/iCo" ".toLowerCase()"
if python3 - <<'PYCODE'
import sys
text = open('src/com/iCo/system/Queried.java', encoding='utf-8').read()
event = text.find('new AccountCreation(name)')
write = text.find('if(isFlat())', event)
sys.exit(0 if 0 <= event < write else 1)
PYCODE
then
    ok "событие создания вызывается до записи в хранилище"
else
    fail "событие создания вызывается до записи в хранилище"
fi


log "-- Регрессии, закрытые седьмым аудитом (v7.20) --"
expect_local 'отчёт седьмого аудита' AUDIT-7.md v7.20
expect_local 'ANALYSIS: раздел седьмого аудита' ANALYSIS.md '## 18.'
expect_local 'COMPATIBILITY: раздел седьмого аудита' COMPATIBILITY.md '## 12.'
expect_local 'MIGRATION: раздел v7.20' docs/MIGRATION.md 'Что изменилось в v7.20'
expect_local 'RELEASING: версия v7.20' RELEASING.md '| `v7.20` |'
expect_local 'JUnit: седьмой аудит' test/com/iCo/PortingSelfTest.java 'Седьмой полный аудит (v7.20)'
expect_local 'NBT self-test: неизвестный класс' tools/NBTSelfTest.java 'неизвестный класс тега'
expect_local 'CI: self-test генератора notes' .github/workflows/release.yml 'release-notes.py --self-test'
expect_remote "LWC 4.6.42 (текущий контракт)" "${LWC_REPO}" "${LWC_REF}" \
    "core/pom.xml" "<version>4.6.42</version>"
expect_local 'COMPATIBILITY: LWC 4.6.41' COMPATIBILITY.md '### Контракт LWC 4.6.41'
expect_local 'Parser: результат сопоставления' src/com/iCo/command/Parser.java 'public boolean hasMatch()'
expect_local 'Parser: matched выставляется' src/com/iCo/command/Parser.java 'this.matched = true;'
expect_local 'onCommand: нет обработчика без совпадения' src/com/iCo/iConomy.java 'else if(!Commands.hasMatch())'
expect_local 'Parser.add: шаблон без слеша' src/com/iCo/command/Parser.java 'base.startsWith("/") ? base.substring(1) : base'
expect_local 'Handler: диагностика через Messaging' src/com/iCo/command/Handler.java 'Messaging.send(sender, "Could not find player'
expect_local '/reload: сервисы сняты' src/com/iCo/iConomy.java 'unregisterAll(this)'
expect_local 'Config: Integer без NaN' src/com/iCo/Constants.java 'Common.isFinite(parsed) ? ((Number) value).intValue() : 0'
expect_local 'Config: Long без Infinity' src/com/iCo/Constants.java 'Common.isFinite(parsed) ? ((Number) value).longValue() : 0L'
expect_local 'Common.extract: нулевое чтение' src/com/iCo/util/Common.java 'while ((length = input.read(buf)) != -1)'
expect_local 'Messaging: null-игрок' src/com/iCo/util/Messaging.java 'if(player != null)'
expect_local 'Messaging: полный hex' src/com/iCo/util/Messaging.java 'private static boolean hasHexColor'
expect_local 'Mini: пустой ключ строки' src/com/iCo/IO/mini/Mini.java 'if(key == null || key.isEmpty())'
expect_local 'Mini: null-индекс' src/com/iCo/IO/mini/Mini.java 'if(entry == null || index == null)'
expect_local 'Arguments: null-ключ' src/com/iCo/IO/mini/Arguments.java 'if(key == null)'
expect_local 'Manager: null-список строк' src/com/iCo/IO/mini/file/Manager.java 'if(newLines == null)'
expect_local 'Queried: конечный gain журнала' src/com/iCo/system/Queried.java 'if(!Common.isFinite(gain)) gain = 0.0;'
expect_local 'Queried: конечный платёж журнала' src/com/iCo/system/Queried.java '!Common.isFinite(amount) || !Common.isFinite(fromBalance)'
expect_local 'Queried: SQL-имена без регистра' src/com/iCo/system/Queried.java 'return uniqueAccountNames(accounts == null'
expect_local 'Queried: воскрешение после носителя' src/com/iCo/system/Queried.java 'Проверяем запись ДО снятия метки removed'
expect_local 'Queried: setBalanceQuietly возвращает результат' src/com/iCo/system/Queried.java 'static boolean setBalanceQuietly(String name, double balance)'
expect_local 'Queried: перевод проверяет запись' src/com/iCo/system/Queried.java 'if(!setBalanceQuietly(from, fromEnding)'
expect_local 'Queried: перевод без долга' src/com/iCo/system/Queried.java 'fromEnding < 0.0 || toEnding < 0.0'
expect_local 'Queried: SQL сверяет исходный баланс' src/com/iCo/system/Queried.java 'AND balance = ?'
expect_local 'Queried: проценты без removed' src/com/iCo/system/Queried.java 'if(isRemoved(name))'
expect_local 'Queried: результат записи процентов' src/com/iCo/system/Queried.java 'changed = setBalanceQuietly(name, balance);'
expect_local 'Interest: неотрицательный баланс' src/com/iCo/system/Interest.java 'nonNegativeBalance(balance, amount)'
expect_local 'Interest: announce без сервера' src/com/iCo/system/Interest.java 'if(iConomy.Server == null)'
expect_local 'Vault: proxy в обработчике' src/com/iCo/util/VaultBridge.java 'return handle(proxy, target, method, args, responseClass);'
expect_local 'Vault: hashCode proxy' src/com/iCo/util/VaultBridge.java 'return Integer.valueOf(identityHash(proxy));'
expect_local 'Vault: equals proxy' src/com/iCo/util/VaultBridge.java 'return Boolean.valueOf(sameProxy(proxy, args));'
expect_local 'Vault: отказ создания счёта' src/com/iCo/util/VaultBridge.java '!accounts.create(account) || !accounts.exists(account)'
expect_local 'Transaction: безопасные суммы' src/com/iCo/system/Transaction.java 'com.iCo.util.Common.isFinite(value.doubleValue())'
expect_local 'InventoryDB: сервер может отсутствовать' src/com/iCo/IO/InventoryDB.java 'iConomy.Server == null ? null : iConomy.Server.getPlayer(name)'
expect_local 'InventoryDB: валюта только из 0..35' src/com/iCo/IO/InventoryDB.java 'slot >= 0 && slot < MAIN_INVENTORY_SLOTS'
expect_local 'InventoryDB: целые сотые' src/com/iCo/IO/InventoryDB.java 'private static long currencyUnits(double balance)'
expect_local 'InventoryDB: восстановление backup' src/com/iCo/IO/InventoryDB.java 'boolean restored = false;'
expect_local 'NBT: неизвестный класс тега' src/com/iCo/util/nbt/NBTOutputStream.java 'Invalid NBT tag class'
expect_local 'NBT: тип элементов списка' src/com/iCo/util/nbt/NBTOutputStream.java 'Invalid TAG_List element type'
expect_local 'Импорт: точность целых' tools/import-mini.py 'int(str(value).strip(), 10)'
expect_local 'Генератор: self-test' .github/scripts/release-notes.py "'--self-test' in sys.argv"
expect_local 'Генератор: экранирование слеша' .github/scripts/release-notes.py 'return (text.replace'
expect_local 'JUnit: hasMatch' test/com/iCo/PortingSelfTest.java 'parserReportsMatchStateAndRejectsUnknownCommand'
expect_local 'JUnit: конечные геттеры' test/com/iCo/PortingSelfTest.java 'constantsNumericGettersRejectNonFinite'
expect_local 'JUnit: proxy identity' test/com/iCo/PortingSelfTest.java 'vaultProxyIdentityUsesProxy'
expect_local 'JUnit: невалидные NBT-типы' test/com/iCo/PortingSelfTest.java 'nbtOutputStreamRejectsInvalidTagTypes'

log "-- Локализация конфигов (v7.21) --"
expect_remote "HaswellCore: флаг -Dhaswellcore.language=ru" "${HC_REPO}" "${HC_REF}" \
    "docs/localization.md" "-Dhaswellcore.language=ru"
expect_remote "HaswellCore: default English" "${HC_REPO}" "${HC_REF}" \
    "src/main/java/io/github/haswellcore/util/HaswellCoreLang.java" "return \"en\";"
expect_remote "HaswellCore: legacy haswell.language" "${HC_REPO}" "${HC_REF}" \
    "src/main/java/io/github/haswellcore/util/HaswellCoreLang.java" 'System.getProperty("haswell.language")'
expect_local 'Common: opt-in язык по System property' src/com/iCo/util/Common.java 'systemLanguage("haswellcore.language")'
expect_local 'Common: legacy-алиас' src/com/iCo/util/Common.java 'systemLanguage("haswell.language")'
expect_local 'Common: префикс ru*' src/com/iCo/util/Common.java 'startsWith("ru")'
expect_local 'Common: Locale.ROOT' src/com/iCo/util/Common.java 'toLowerCase(Locale.ROOT)'
expect_local 'Common: default en' src/com/iCo/util/Common.java 'return "en";'
expect_local 'Common: SecurityException' src/com/iCo/util/Common.java 'catch (SecurityException ex)'
expect_local 'Common: существующий файл не трогаем' src/com/iCo/util/Common.java 'if(actual.exists())'
expect_local 'Common: fallback на английский' src/com/iCo/util/Common.java 'Локализованного ресурса нет'
expect_local 'Common: имя RU ресурса в логе' src/com/iCo/util/Common.java '" [" + resource + "]"'
expect_local 'Common: выбор RU ресурса' src/com/iCo/util/Common.java 'localizedResourceName(name)'
expect_local 'pom.xml: все YAML внутри JAR' pom.xml '**/*.yml'
expect_local 'Config: английская подсказка' src/resources/Config.yml 'Add -Dhaswellcore.language=ru'
expect_local 'Template: английская подсказка' src/resources/Template.yml 'Add -Dhaswellcore.language=ru'
expect_local 'Config-ru: русский заголовок' src/resources/Config-ru.yml 'Русские описания включены'
expect_local 'Config-ru: перевод секции' src/resources/Config-ru.yml 'Примечания по настройке'
expect_local 'Template-ru: русский заголовок' src/resources/Template-ru.yml 'Русские описания включены'
expect_local 'Template-ru: перевод секции' src/resources/Template-ru.yml 'Шаблон сообщений'
forbid_local 'Config-ru: без английской подсказки' src/resources/Config-ru.yml 'Add -Dhaswellcore.language=ru'
forbid_local 'Template-ru: без английской подсказки' src/resources/Template-ru.yml 'Add -Dhaswellcore.language=ru'
forbid_local 'Config-ru: без Setup Notes' src/resources/Config-ru.yml 'Setup Notes'
forbid_local 'Template-ru: без Messaging Template' src/resources/Template-ru.yml 'Messaging Template'
expect_local 'JUnit: opt-in языка' test/com/iCo/PortingSelfTest.java 'configLanguageIsExplicitOptIn'
expect_local 'JUnit: приоритет свойств' test/com/iCo/PortingSelfTest.java 'configLanguagePriorityUsesInjectedCoreProperties'
expect_local 'JUnit: суффикс -ru' test/com/iCo/PortingSelfTest.java 'localizedResourceNamesFollowRuSuffix'
expect_local 'JUnit: значения YAML равны' test/com/iCo/PortingSelfTest.java 'localizedConfigResourcesKeepYamlValues'
expect_local 'JUnit: запись RU/EN' test/com/iCo/PortingSelfTest.java 'extractWritesRussianOrEnglishConfigByProperty'
expect_local 'JUnit: RU заголовок' test/com/iCo/PortingSelfTest.java 'Русские описания включены'
expect_local 'JUnit: EN по умолчанию' test/com/iCo/PortingSelfTest.java 'Setup Notes'
expect_local 'CI: RU ресурсы в JAR' .github/workflows/release.yml 'resources/Config-ru.yml'
expect_local 'CI: Template-ru в JAR' .github/workflows/release.yml 'resources/Template-ru.yml'
expect_local 'Документация: руководство' docs/CONFIG-LOCALIZATION.md '-Dhaswellcore.language=ru'
expect_local 'Отчёт: AUDIT-8' AUDIT-8.md 'v7.21'
expect_local 'COMPATIBILITY: раздел v7.21' COMPATIBILITY.md '## 13.'
expect_local 'ANALYSIS: раздел v7.21' ANALYSIS.md '## 19.'
expect_local 'MIGRATION: раздел v7.21' docs/MIGRATION.md 'Что изменилось в v7.21'
expect_local 'RELEASING: версия v7.21' RELEASING.md '| `v7.21` |'
expect_local 'COMPATIBILITY: LWC 4.6.41 в v7.21' COMPATIBILITY.md '`4.6.41`'

if python3 - <<'PYV723'
from pathlib import Path
import re

root = Path('src/resources')

def lines(path):
    return Path(path).read_text(encoding='utf-8').splitlines()

def value_lines(path):
    return [line for line in lines(path)
            if line.strip() and not line.strip().startswith('#')]

def values(path):
    out = []
    for line in lines(path):
        if line.strip().startswith('#') or not line.strip():
            continue
        if ' # ' in line:
            line = line.split(' # ', 1)[0]
        out.append(line.rstrip())
    return out

def template_keys(path):
    out = []
    for line in lines(path):
        if line.strip().startswith('#') or not line.strip():
            continue
        colon = line.find(':')
        if colon >= 0:
            out.append(line[:colon].strip())
    return out

def tokens(path, regex):
    text = '\n'.join(value_lines(path))
    return sorted(set(re.findall(regex, text)))

def cyrillic(text):
    return any('\u0400' <= ch <= '\u04ff' for ch in text)

def is_technical(text):
    if not text:
        return True
    return all(ch in '#-=| .:' or ch.isdigit() for ch in text)

def strip_tokens(value):
    value = re.sub(r'<[a-z]+>', '', value)
    value = re.sub(r'\+[A-Za-z0-9_]+', '', value)
    return value.replace('iConomy', '')

# Config.yml: перевод только комментариев, настройки идентичны.
assert values(root / 'Config.yml') == values(root / 'Config-ru.yml'), 'Config values differ'

# Template.yml: ключи, +переменные и цвета идентичны; тексты переведены.
assert template_keys(root / 'Template.yml') == template_keys(root / 'Template-ru.yml'), 'template keys differ'
assert tokens(root / 'Template.yml', r'\+[A-Za-z0-9_]+') == \
       tokens(root / 'Template-ru.yml', r'\+[A-Za-z0-9_]+'), 'placeholders differ'
assert tokens(root / 'Template.yml', r'<[a-z]+>') == \
       tokens(root / 'Template-ru.yml', r'<[a-z]+>'), 'color tags differ'

# Устаревшая шапка удалена из обоих языковых ресурсов.
for name in ('Config.yml', 'Config-ru.yml'):
    text = (root / name).read_text(encoding='utf-8')
    for stale in ('iConomy 6.0.8b', 'Nijikokun', '@author', '@copyright',
                  '@license', 'Copyright AniGaiku', '2010-2011'):
        assert stale not in text, 'stale header %r in %s' % (stale, name)
assert 'iConomy configuration' in (root / 'Config.yml').read_text(encoding='utf-8')
assert 'Конфигурация iConomy' in (root / 'Config-ru.yml').read_text(encoding='utf-8')
assert 'Русские описания включены' in (root / 'Config-ru.yml').read_text(encoding='utf-8')
assert 'Add -Dhaswellcore.language=ru to startup flags' not in \
       (root / 'Config-ru.yml').read_text(encoding='utf-8')

# Каждый описательный комментарий RU-файла содержит кириллицу.
for name in ('Config-ru.yml', 'Template-ru.yml'):
    for line in lines(root / name):
        stripped = line.strip()
        if stripped.startswith('#'):
            body = stripped[1:].strip()
            assert cyrillic(body) or is_technical(body), 'English comment in %s: %s' % (name, line)

# В значениях Template-ru.yml не осталось английских слов после удаления тегов.
for line in value_lines(root / 'Template-ru.yml'):
    if ':' not in line:
        continue
    value = line.split(':', 1)[1]
    assert not re.search(r'[A-Za-z]{3,}', strip_tokens(value)), 'English message: ' + line

ru_config = (root / 'Config-ru.yml').read_text(encoding='utf-8')
ru_template = (root / 'Template-ru.yml').read_text(encoding='utf-8')
for needle in ('Псевдонимы MySQL', 'ip — адрес сервера базы данных',
               'PostgreSQL по умолчанию', 'Ваш счёт сброшен.', 'Баланс: ',
               'Статистика iConomy', 'Самые богатые счета', 'Недостаточно средств',
               'начислено по процентам.'):
    assert needle in ru_config or needle in ru_template, 'missing RU text: ' + needle
for needle in ('Setup Notes', 'Controls how money', 'Messaging Template',
               'Color Mapping', 'Your account has been reset.',
               'Wealthiest Accounts', 'iConomy Stats', 'Total Accounts',
               'gained from interest.', 'Could not create account'):
    assert needle not in ru_config and needle not in ru_template, 'English left: ' + needle
print('full localized config contract OK')
PYV723
then
    ok "EN/RU конфиги: описания и сообщения переведены полностью"
else
    fail "EN/RU конфиги: остались английские описания/сообщения или старая шапка"
fi

log "-- Полная русская локализация (v7.23) --"
expect_local 'Config: нейтральная шапка' src/resources/Config.yml 'iConomy configuration'
expect_local 'Config-ru: русская шапка' src/resources/Config-ru.yml 'Конфигурация iConomy'
forbid_local 'Config: без старой версии' src/resources/Config.yml 'iConomy 6.0.8b'
forbid_local 'Config: без старого автора' src/resources/Config.yml 'Nijikokun'
forbid_local 'Config-ru: без старой версии' src/resources/Config-ru.yml 'iConomy 6.0.8b'
forbid_local 'Config-ru: без старого автора' src/resources/Config-ru.yml 'Nijikokun'
expect_local 'Config-ru: русские псевдонимы БД' src/resources/Config-ru.yml 'Псевдонимы MySQL'
expect_local 'Config-ru: русский ip' src/resources/Config-ru.yml 'ip — адрес сервера базы данных'
expect_local 'Template-ru: русские сообщения' src/resources/Template-ru.yml 'Ваш счёт сброшен.'
expect_local 'Template-ru: русская статистика' src/resources/Template-ru.yml 'Статистика iConomy'
expect_local 'Template-ru: русская ошибка' src/resources/Template-ru.yml 'Недостаточно средств'
forbid_local 'Template-ru: без английского reset' src/resources/Template-ru.yml 'Your account has been reset.'
forbid_local 'Template-ru: без английского top' src/resources/Template-ru.yml 'Wealthiest Accounts'
expect_local 'JUnit: русские сообщения' test/com/iCo/PortingSelfTest.java 'templateRuMessagesAreLocalized'
expect_local 'JUnit: нейтральная шапка' test/com/iCo/PortingSelfTest.java 'configHeadersDoNotUseStaleAuthorOrVersion'
expect_local 'CI: русские сообщения в JAR' .github/workflows/release.yml 'Ваш счёт сброшен.'
expect_local 'Документация: полная локализация' docs/CONFIG-LOCALIZATION.md 'все сообщения'
expect_local 'AUDIT-10: отчёт v7.23' AUDIT-10.md 'v7.23'
expect_local 'AUDIT-8: пометка v7.23' AUDIT-8.md 'Обновление v7.23'
expect_local 'COMPATIBILITY: раздел v7.23' COMPATIBILITY.md '## 15.'
expect_local 'ANALYSIS: раздел v7.23' ANALYSIS.md '## 21.'
expect_local 'MIGRATION: раздел v7.23' docs/MIGRATION.md 'Что изменилось в v7.23'
expect_local 'RELEASING: версия v7.23' RELEASING.md '| `v7.23` |'

log "-- Заголовки релизов (v7.22) --"
expect_local 'CI: пост-проверка заголовка' .github/workflows/release.yml 'Verify release title'
expect_local 'CI: ожидаемый заголовок' .github/workflows/release.yml 'EXPECTED="iConomy - ${TAG}"'
expect_local 'RELEASING: формат заголовка' RELEASING.md 'iConomy - v7.N'
forbid_local 'RELEASING: старое правило удалено' RELEASING.md '`iConomy 7.N` (без префикса `v`)'
expect_local 'RELEASING: раздел формата' RELEASING.md '## Формат заголовка релиза'
expect_local 'RELEASING: версия v7.22' RELEASING.md '| `v7.22` |'
expect_local 'Генератор: заголовок задаётся workflow' .github/scripts/release-notes.py 'iConomy - v7.N'
expect_local 'AUDIT-9: отчёт v7.22' AUDIT-9.md 'v7.22'
expect_local 'AUDIT-3: актуальный заголовок v7.16' AUDIT-3.md 'iConomy - v7.16'
expect_local 'ANALYSIS: раздел v7.22' ANALYSIS.md '## 20.'
expect_local 'COMPATIBILITY: раздел v7.22' COMPATIBILITY.md '## 14.'
expect_local 'MIGRATION: раздел v7.22' docs/MIGRATION.md 'Что изменилось в v7.22'

release_titles_tmp="$(mktemp)"
if gh api --paginate "repos/Max-Haswell/iConomy/releases?per_page=100" \
        --jq '.[] | select(.tag_name | startswith("v7.")) | [.tag_name,.name] | @tsv' \
        > "${release_titles_tmp}" 2>/dev/null; then
    if python3 - "${release_titles_tmp}" <<'PYTITLES'
import sys

path = sys.argv[1]
rows = 0
with open(path, encoding='utf-8') as handle:
    for line in handle:
        parts = line.rstrip('\n').split('\t')
        if len(parts) != 2:
            continue
        tag, name = parts
        expected = 'iConomy - ' + tag
        if name != expected:
            print('wrong release title: %s = %r, expected %r' % (tag, name, expected), file=sys.stderr)
            sys.exit(1)
        rows += 1
sys.exit(0 if rows else 1)
PYTITLES
    then
        ok "все опубликованные v7.* имеют заголовок iConomy - v7.N"
    else
        fail "найден заголовок релиза без дефиса/префикса v"
    fi
else
    skip "список релизов GitHub недоступен"
fi
rm -f "${release_titles_tmp}"

if python3 .github/scripts/release-notes.py --self-test >/dev/null; then
    ok "release-notes.py: экранирование ячеек таблицы"
else
    fail "release-notes.py: self-test не прошёл"
fi
if python3 tools/import-mini.py --self-test >/dev/null; then
    ok "import-mini.py: точность целых и защита SQL"
else
    fail "import-mini.py: self-test не прошёл"
fi

log ""
log "Итог: дрейф контракта = ${FAILURES}, предупреждений = ${WARNINGS}."
if [[ "${FAILURES}" -gt 0 ]]; then
    log "Релиз заблокирован: обновите COMPATIBILITY.md, контракт в этом скрипте и код плагина."
    exit 1
fi
log "Контракт совместимости соблюдён."
exit 0
