#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Генератор release notes в едином стиле проектов Haswell (как у LWC 4.6.36):

    ### Внесённые изменения
    | # | Описание изменения | Коммит |
    | 1 | **КАТЕГОРИЯ** (`путь/к/файлу`): что именно изменилось. | [abcdef0](.../commit/...) |

    ---

    ### Установка
    1. Скачайте ...
    ...

Главное правило: каждая строка таблицы описывает изменение, внесённое именно
в эту версию. Описания берутся из тела коммита — каждая строка вида «- ...»
становится отдельной строкой таблицы. Если тело коммита пустое, строка
строится из темы коммита и путей изменённых файлов. Шаблонных фраз,
счётчиков файлов и отдельной строки про CI в таблице нет.

Вызывается шагом «Generate release notes» в .github/workflows/release.yml.
Все переменные приходят из окружения:

    V       — версия без префикса, например 7.12        (обязательно)
    TAG     — тег, например v7.12                        (обязательно)
    SHA     — коммит релиза (по умолчанию HEAD)
    PREV    — предыдущий тег, например v7.11 (пусто для первого релиза)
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


def cell(text):
    """Экранирует всё, что может сломать таблицу Markdown."""
    return text.replace('|', r'\|').replace('\n', ' ').strip()


def changed_files(sha):
    out = git('diff-tree', '--root', '--no-commit-id', '--name-only', '-r', sha)
    return [line.strip() for line in out.splitlines() if line.strip()]


# ---------------------------------------------------------------------------
# Коммиты релиза: тема + содержательные строки из тела сообщения
# ---------------------------------------------------------------------------

SEP_REC = '\x1e'
SEP_FIELD = '\x1f'

if PREV:
    log = git('log', '--no-merges', '--reverse',
              '--pretty=format:%H%x1f%B%x1e', '%s..%s' % (PREV, SHA))
else:
    log = git('log', '--no-merges', '-1',
              '--pretty=format:%H%x1f%B%x1e', SHA)

commits = []
for record in log.split(SEP_REC):
    record = record.strip('\n')
    if not record.strip():
        continue
    sha, _, message = record.partition(SEP_FIELD)
    lines = [line.rstrip() for line in message.strip().splitlines()]
    subject = lines[0].strip() if lines else ''
    bullets = [line.strip()[2:].strip() for line in lines[1:]
               if line.strip().startswith('- ')]
    commits.append((sha.strip(), subject, bullets))

if not commits:
    commits = [(SHA, 'Изменения в проекте', [])]


def fallback_description(sha, subject):
    """Если тело коммита пустое — описываем изменение темой коммита и путями."""
    scope, text = split_subject(subject)
    paths = changed_files(sha)
    label = SCOPES.get(scope, GROUPS[category(paths[0])] if paths else GROUPS['other'])
    shown = ', '.join('`%s`' % cell(path) for path in paths[:3])
    if len(paths) > 3:
        shown += ' и ещё %d' % (len(paths) - 3)
    return '**%s**%s: %s' % (
        label, ' (%s)' % shown if shown else '',
        text or 'Изменения в проекте')


rows = []
number = 0
for sha, subject, bullets in commits:
    for text in (bullets or [fallback_description(sha, subject)]):
        number += 1
        link = '[%s](https://github.com/%s/commit/%s)' % (sha[:7], REPO, sha)
        rows.append('| %d | %s | %s |' % (number, cell(text), link))

# ---------------------------------------------------------------------------
# Итоговый документ
# ---------------------------------------------------------------------------

# Заголовки третьего уровня: под ними GitHub не рисует горизонтальных линий.
# Строки таблицы идут подряд: пустая строка разорвала бы таблицу при рендеринге.
# Пункты установки тоже идут подряд — без пустых строк между ними.
notes = """### Внесённые изменения

| # | Описание изменения | Коммит |
|:---:|---|:---:|
{rows}

---

### Установка

1. Скачайте `iConomy-v{V}.jar` из раздела **Assets** ниже.
2. Положите файл в папку `plugins/` вашего сервера.
3. Удалите предыдущую версию `iConomy`, если она имеется.
4. Перезапустите сервер.
""".format(rows='\n'.join(rows), V=V)

with open(OUTPUT, 'w', encoding='utf-8') as handle:
    handle.write(notes)

print('Сформированы release notes для %s (%d строк таблицы) -> %s' % (TAG, number, OUTPUT))
