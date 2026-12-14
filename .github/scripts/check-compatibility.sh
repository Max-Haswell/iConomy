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
expect_remote "Bukkit API 1.7.9-R0.3-SNAPSHOT" "${HC_REPO}" "${HC_REF}" \
    "bukkit/pom.xml" "1.7.9-R0.3-SNAPSHOT"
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
expect_remote "iConomy6Currency ссылается на com.iCo6" "${LWC_REPO}" "${LWC_REF}" \
    "core/src/main/java/com/griefcraft/integration/currency/iConomy6Currency.java" "import com.iCo6.iConomy;"
expect_remote "VaultCurrency использует Economy" "${LWC_REPO}" "${LWC_REF}" \
    "core/src/main/java/com/griefcraft/integration/currency/VaultCurrency.java" "net.milkbowl.vault.economy.Economy"
expect_remote "выбор адаптера по префиксу main-класса" "${LWC_REPO}" "${LWC_REF}" \
    "core/src/main/java/com/griefcraft/lwc/LWC.java" 'className.startsWith("com.iConomy")'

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
if grep -Rqs 'iConomy.Server.getOnlinePlayers()' src/com/iCo --include='*.java'; then
    fail "найден прямой вызов Server.getOnlinePlayers() — на HaswellCore он даёт NoSuchMethodError"
else
    ok "прямых вызовов Server.getOnlinePlayers() нет"
fi

log "-- Известные разрывы (не блокируют релиз) --"
if grep -Fq 'setPermission("money", "iCo.holdings")' src/com/iCo/iConomy.java \
   && grep -Fq 'iConomy.holdings:' src/resources/plugin.yml; then
    warn "узлы прав рассинхронизированы: код проверяет iCo.*, plugin.yml объявляет iConomy.* — PEX не сможет выдать документированные узлы"
fi
if ! grep -Rqs 'net.milkbowl.vault' src/com/iCo --include='*.java'; then
    warn "iConomy не регистрирует Vault Economy: LWC сможет использовать экономику только через адаптер iConomy"
fi
if ! grep -Rqs 'package com.iCo6' src/com/iCo --include='*.java'; then
    warn "LWC определяет наш main-класс com.iCo.iConomy как «iConomy 6» и грузит адаптер com.iCo6.*; такого пакета нет — LWC останется с NoCurrency"
fi

log ""
log "Итог: дрейф контракта = ${FAILURES}, предупреждений = ${WARNINGS}."
if [[ "${FAILURES}" -gt 0 ]]; then
    log "Релиз заблокирован: обновите COMPATIBILITY.md, контракт в этом скрипте и код плагина."
    exit 1
fi
log "Контракт совместимости соблюдён."
exit 0
