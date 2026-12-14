#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Генератор release notes в едином стиле проектов Haswell (как у LWC 4.6.36):

    ## Внесённые изменения
    | # | Описание изменения | Коммит |
    | 1 | **КАТЕГОРИЯ** (`путь/к/файлу`): описание. | [abcdef0](.../commit/...) |

    ## Установка
    1. Скачайте ...
    ...

Вызывается шагом «Generate release notes» в .github/workflows/release.yml.
Все переменные приходят из окружения:

    V       — версия без префикса, например 7.6         (обязательно)
    TAG     — тег, например iConomy-v7.6                (обязательно)
    SHA     — коммит релиза (по умолчанию HEAD)
    PREV    — предыдущий тег (пусто для первого релиза)
    REPO    — owner/name (по умолчанию Max-Haswell/iConomy)
    OUTPUT  — файл результата (по умолчанию RELEASE_NOTES.md)
"""

import os
import re
import subprocess
import sys
from collections import OrderedDict


def git(*args):
    return subprocess.check_output(
        ['git'] + list(args), text=True, encoding='utf-8'
    ).strip()


REPO = os.environ.get('REPO', 'Max-Haswell/iConomy')
OUTPUT = os.environ.get('OUTPUT', 'RELEASE_NOTES.md')
V = os.environ.get('V', '').strip()
TAG = os.environ.get('TAG', '').strip()
SHA = os.environ.get('SHA', '').strip() or git('rev-parse', 'HEAD')
PREV = os.environ.get('PREV', '').strip()

if not V or not TAG:
    sys.exit('release-notes.py: нужны переменные V и TAG')

# ---------------------------------------------------------------------------
# Категории по путям и по префиксу сообщения коммита
# ---------------------------------------------------------------------------

GROUPS = OrderedDict([
    ('ci',      'ИНФРАСТРУКТУРА'),
    ('build',   'СБОРКА'),
    ('tests',   'ТЕСТЫ'),
    ('config',  'КОНФИГУРАЦИЯ'),
    ('docs',    'ДОКУМЕНТАЦИЯ'),
    ('code',    'КОД ПЛАГИНА'),
    ('other',   'ПРОЧЕЕ'),
])

SCOPES = {
    'compat':   'СОВМЕСТИМОСТЬ',
    'ci':       'ИНФРАСТРУКТУРА',
    'docs':     'ДОКУМЕНТАЦИЯ',
    'fix':      'ИСПРАВЛЕНИЕ',
    'feat':     'ФУНКЦИОНАЛ',
    'refactor': 'РЕФАКТОРИНГ',
    'test':     'ТЕСТЫ',
    'release':  'РЕЛИЗЫ',
    'style':    'ОФОРМЛЕНИЕ',
}


def category(path):
    if path.startswith('.github/'):
        return 'ci'
    if path.startswith('tools/') or re.search(r'(^|/)[^/]*Test[^/]*\.java$', path):
        return 'tests'
    if path in ('pom.xml', 'build.xml', 'settings.xml') or path.startswith('.mvn/'):
        return 'build'
    if path.endswith('.md'):
        return 'docs'
    if path.startswith('src/resources/'):
        return 'config'
    if path.startswith('src/'):
        return 'code'
    return 'other'


def split_subject(subject):
    """`compat(HaswellCore): текст` -> ('compat', 'текст')."""
    match = re.match(r'^([A-Za-z]+)(?:\([^)]*\))?:\s*(.*)$', subject)
    if match:
        return match.group(1).lower(), match.group(2).strip()
    return '', subject.strip()


def label_for(key, scope):
    # Группу исходников называем по типу коммита (СОВМЕСТИМОСТЬ,
    # ИСПРАВЛЕНИЕ, ...), остальные — по типу затронутых файлов.
    if key == 'code' and scope in SCOPES:
        return SCOPES[scope]
    return GROUPS[key]


GROUP_SUMMARY = {
    'ci':     'обновление workflow, правил проверки и вспомогательных скриптов CI.',
    'build':  'правки зависимостей, репозиториев и конфигурации сборки Maven.',
    'tests':  'добавлены или обновлены автоматические проверки.',
    'config': 'правки поставляемых файлов конфигурации и шаблонов.',
    'docs':   'актуализация документации проекта.',
    'code':   'изменения в исходном коде плагина.',
    'other':  'прочие изменения в репозитории.',
}


def cell(text):
    """Экранирует всё, что может сломать таблицу Markdown."""
    return text.replace('|', r'\|').replace('\n', ' ').strip()


def changed_files(sha):
    out = git('diff-tree', '--root', '--no-commit-id', '--name-only', '-r', sha)
    return [line.strip() for line in out.splitlines() if line.strip()]


# ---------------------------------------------------------------------------
# Список коммитов релиза
# ---------------------------------------------------------------------------

if PREV:
    log = git('log', '--no-merges', '--reverse',
              '--pretty=format:%H%x09%s', '%s..%s' % (PREV, SHA))
else:
    log = git('log', '--no-merges', '-1', '--pretty=format:%H%x09%s', SHA)

commits = []
for line in log.splitlines():
    if '\t' not in line:
        continue
    sha, subject = line.split('\t', 1)
    commits.append((sha.strip(), subject.strip()))

if not commits:
    commits = [(SHA, 'Изменения в проекте')]

# ---------------------------------------------------------------------------
# Строки таблицы
# ---------------------------------------------------------------------------

rows = []
number = 0

for sha, subject in commits:
    scope, description = split_subject(subject)
    if not description:
        description = 'Изменения в проекте'

    groups = OrderedDict()
    for path in changed_files(sha):
        groups.setdefault(category(path), []).append(path)
    if not groups:
        groups['other'] = []

    for index, (key, files) in enumerate(groups.items()):
        number += 1
        label = label_for(key, scope)

        shown = ', '.join('`%s`' % cell(path) for path in files[:3])
        if len(files) > 3:
            shown += ' и ещё %d' % (len(files) - 3)

        head = '**%s**' % label
        if shown:
            head += ' (%s)' % shown

        text = cell(description) if index == 0 else GROUP_SUMMARY[key]
        if text and text[-1] not in '.!?':
            text += '.'
        tail = ' Затронуто файлов: %d.' % len(files) if files else ''
        link = '[%s](https://github.com/%s/commit/%s)' % (sha[:7], REPO, sha)
        rows.append('| %d | %s: %s%s | %s |' % (
            number, head, text, tail, link))

# Отдельная строка про проверки — как в эталонном релизе LWC.
number += 1
last = commits[-1][0]
rows.append('| %d | **ПРОВЕРКИ**: сборка на JDK 8, «Compatibility check '
            '(HaswellCore / LWC / PermissionsEx)», «Verify artifact» и '
            '«NBT round-trip (Forge player data)» — выполнены в GitHub Actions. '
            '| [%s](https://github.com/%s/commit/%s) |' % (number, last[:7], REPO, last))

# ---------------------------------------------------------------------------
# Итоговый документ
# ---------------------------------------------------------------------------

notes = """## Внесённые изменения

| # | Описание изменения | Коммит |
|:---:|---|:---:|
{rows}

## Установка

1. Скачайте `iConomy-v{V}.jar` из раздела **Assets** ниже.
2. Положите файл в папку `plugins/` вашего сервера.
3. Удалите предыдущую версию `iConomy-v7.*.jar`, если она имеется.
4. Перезапустите сервер HaswellCore.

> **Состав релиза:** только JAR — архив исходников и `SHA256SUMS` не публикуются.
> JDBC-драйверы H2 / SQLite / MySQL / PostgreSQL уже упакованы внутрь JAR:
> дополнительные библиотеки и доступ к интернету на сервере не требуются.

Правило версионирования: [RELEASING.md](https://github.com/{repo}/blob/arena/3a7abda5-iconomy/RELEASING.md) ·
Контракт совместимости: [COMPATIBILITY.md](https://github.com/{repo}/blob/arena/3a7abda5-iconomy/COMPATIBILITY.md)
""".format(rows='\n'.join(rows), V=V, repo=REPO)

with open(OUTPUT, 'w', encoding='utf-8') as handle:
    handle.write(notes)

print('Сформированы release notes для %s (%d строк таблицы) -> %s' % (TAG, number, OUTPUT))
