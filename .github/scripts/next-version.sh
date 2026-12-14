#!/usr/bin/env bash
# Вычисляет следующую версию релиза по тегам v7.N.
# Правило: базовая версия 7.1 (когда тегов нет), каждый следующий релиз +1 к минорной части.
#   7.1 -> 7.2 -> ... -> 7.9 -> 7.10 -> 7.11 ...
# Используется как людьми, так и .github/workflows/release.yml — логика в одном месте.
set -euo pipefail

PREFIX="v"
MAJOR="7"

# В CI теги уже приходят с actions/checkout (fetch-depth: 0), но подтянем явно,
# чтобы два последовавших друг за другом запуска не получили одинаковую версию.
git fetch --quiet --force origin '+refs/tags/*:refs/tags/*' 2>/dev/null || true

last=$(git tag -l "${PREFIX}${MAJOR}.*" \
    | sed -nE "s/^${PREFIX}${MAJOR}\.([0-9]+)$/\1/p" \
    | sort -n \
    | tail -n 1)

if [[ -z "${last}" ]]; then
    echo "${MAJOR}.1"
else
    echo "${MAJOR}.$((10#${last} + 1))"
fi
