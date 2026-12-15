#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Импорт старых балансов из accounts.mini в SQL-бэкенд iConomy.

Формат MiNiDB (см. com.iCo.IO.mini.Arguments):

    <name> balance:30.0 status:0

Пробелы в значениях кодируются как ``}+{``. Утилита читает файл и печатает
SQL-вставки в stdout; применение к живой базе остаётся за администратором.

    python3 tools/import-mini.py plugins/iConomy/accounts.mini \
        --table iConomy > import.sql

Для старой схемы без колонки uuid:

    python3 tools/import-mini.py accounts.mini --table iCo --without-uuid

Самопроверка:

    python3 tools/import-mini.py --self-test
"""

import argparse
import math
import re
import sys

TABLE_RE = re.compile(r'^[A-Za-z_][A-Za-z0-9_]*$')


def parse_line(line):
    """Строка -> (имя, balance, status) либо None для пустой/битой строки."""
    parts = [part for part in re.split(r'\s+', line.strip()) if part]
    if not parts or ':' in parts[0]:
        return None

    name = parts[0].replace('}+{', ' ')
    values = {}
    for token in parts[1:]:
        if ':' not in token:
            continue
        key, value = token.split(':', 1)
        values[key.replace('}+{', ' ')] = value.replace('}+{', ' ')
    return (name, values.get('balance', '0'), values.get('status', '0'),
            values.get('removed', '0'))


def escape(value):
    # Обратный слеш в MySQL без NO_BACKSLASH_ESCAPES тоже служит экранированием.
    return str(value).replace("\\", "\\\\").replace("'", "''")


def number(value, default='0'):
    try:
        parsed = float(value)
        # NaN / Infinity проходят float(), но являются невалидным SQL-литералом.
        if not math.isfinite(parsed):
            return default
        # str(value) оставлял Python-специфичные формы ("1_0", " 1 "),
        # которые SQL не понимает; repr(float) всегда канонический литерал.
        return repr(parsed)
    except (TypeError, ValueError):
        return default


def integer(value, default='0'):
    # float() терял точность целых длиннее 2^53 (например 9007199254740993).
    try:
        return str(int(str(value).strip(), 10))
    except (TypeError, ValueError):
        try:
            parsed = float(value)
            if not math.isfinite(parsed):
                return default
            return str(int(parsed))
        except (TypeError, ValueError, OverflowError):
            return default


def generate(lines, table, with_uuid=True):
    if not TABLE_RE.match(table):
        raise ValueError('Недопустимое имя таблицы: %r' % table)
    columns = 'username, balance, status' + (', uuid' if with_uuid else '')
    for line in lines:
        parsed = parse_line(line)
        if parsed is None:
            continue
        name, balance, status, removed = parsed
        # removed:1 — метка удалённого счёта InventoryDB/OrbDB; импорт
        # воскрешал бы его в SQL-базе.
        if integer(removed, '0') == '1':
            continue
        uuid_value = 'NULL' if with_uuid else None
        tail = ', ' + uuid_value if with_uuid else ''
        yield ("INSERT INTO %s (%s) VALUES ('%s', %s, %s%s);"
               % (table, columns, escape(name), number(balance), integer(status, '0'), tail))


def self_test():
    assert parse_line('Bob balance:30.0 status:0') == ('Bob', '30.0', '0', '0')
    assert parse_line('Best}+{Player balance:12.5 status:1') == ('Best Player', '12.5', '1', '0')
    assert parse_line('Bob	balance:30.0') == ('Bob', '30.0', '0', '0')
    assert parse_line('') is None
    assert parse_line('balance:30.0') is None
    out = list(generate(['Bob balance:30.0 status:0'], 'iConomy'))
    assert out == ["INSERT INTO iConomy (username, balance, status, uuid) VALUES ('Bob', 30.0, 0, NULL);"]
    out = list(generate(["O'Brien balance:1"], 'iCo', with_uuid=False))
    assert out == ["INSERT INTO iCo (username, balance, status) VALUES ('O''Brien', 1.0, 0);"]
    assert list(generate(['Ghost balance:30 removed:1'], 'iCo')) == []
    assert number('NaN') == '0'
    assert number('Infinity') == '0'
    assert number('1_0') == '10.0'
    assert number(' 1 ') == '1.0'
    assert integer('1.9') == '1'
    assert integer('9007199254740993') == '9007199254740993'
    assert escape('a\\b') == 'a\\\\b'
    try:
        list(generate(['Bob balance:1'], 'iCo; DROP TABLE x'))
    except ValueError:
        pass
    else:
        raise AssertionError('Имя таблицы не прошло валидацию')
    print('import-mini.py: self-test OK')


def main():
    parser = argparse.ArgumentParser(description='Импорт accounts.mini в SQL iConomy')
    parser.add_argument('file', nargs='?', help='путь к accounts.mini')
    parser.add_argument('--table', default='iConomy', help='имя SQL-таблицы')
    parser.add_argument('--without-uuid', action='store_true',
                        help='не вставлять колонку uuid (схема до v7.15)')
    parser.add_argument('--self-test', action='store_true', help='запустить встроенные проверки')
    args = parser.parse_args()

    if args.self_test:
        self_test()
        return 0
    if not args.file:
        parser.error('нужен путь к accounts.mini либо --self-test')

    with open(args.file, encoding='utf-8', errors='replace') as handle:
        for statement in generate(handle, args.table, not args.without_uuid):
            print(statement)
    return 0


if __name__ == '__main__':
    sys.exit(main())
