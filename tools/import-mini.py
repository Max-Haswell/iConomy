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

TABLE_RE = re.compile(r'[A-Za-z_][A-Za-z0-9_]*')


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
    # Обратный слеш трактуется по-разному разными SQL-серверами. Не выдаём
    # переносимый на вид SQL, который на некоторых из них меняет имя счёта.
    if "\\" in str(value) or "\x00" in str(value):
        raise ValueError('Имя счёта содержит неподдерживаемый символ')
    return str(value).replace("'", "''")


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


def balance_literal(value):
    """Повреждённый баланс нельзя незаметно заменить нулём при миграции."""
    try:
        parsed = float(value)
    except (TypeError, ValueError) as ex:
        raise ValueError('Некорректный баланс: %r' % value) from ex
    if not math.isfinite(parsed):
        raise ValueError('Неконечный баланс: %r' % value)
    return repr(parsed)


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
    if not TABLE_RE.fullmatch(table):
        raise ValueError('Недопустимое имя таблицы: %r' % table)
    columns = 'username, balance, status' + (', uuid' if with_uuid else '')
    seen = set()
    for line in lines:
        parsed = parse_line(line)
        if parsed is None:
            continue
        name, balance, status, removed = parsed
        # removed:1 — метка удалённого счёта InventoryDB/OrbDB; импорт
        # воскрешал бы его в SQL-базе.
        if integer(removed, '0') == '1':
            continue
        # Queried SQL сохраняет и ищет имена в нижнем регистре (Locale.US).
        # Иначе импортированные Bob/O'Brien не будут найдены по запросам плагина.
        name = name.lower()
        if not name or len(name) > 32:
            raise ValueError('Имя счёта пустое или длиннее SQL-поля username: %r' % name)
        if name in seen:
            raise ValueError('Повторяющееся имя счёта после нормализации: %r' % name)
        seen.add(name)
        uuid_value = 'NULL' if with_uuid else None
        tail = ', ' + uuid_value if with_uuid else ''
        yield ("INSERT INTO %s (%s) VALUES ('%s', %s, %s%s);"
               % (table, columns, escape(name), balance_literal(balance), integer(status, '0'), tail))


def self_test():
    assert parse_line('Bob balance:30.0 status:0') == ('Bob', '30.0', '0', '0')
    assert parse_line('Best}+{Player balance:12.5 status:1') == ('Best Player', '12.5', '1', '0')
    assert parse_line('Bob	balance:30.0') == ('Bob', '30.0', '0', '0')
    assert parse_line('') is None
    assert parse_line('balance:30.0') is None
    out = list(generate(['Bob balance:30.0 status:0'], 'iConomy'))
    assert out == ["INSERT INTO iConomy (username, balance, status, uuid) VALUES ('bob', 30.0, 0, NULL);"]
    out = list(generate(["O'Brien balance:1"], 'iCo', with_uuid=False))
    assert out == ["INSERT INTO iCo (username, balance, status) VALUES ('o''brien', 1.0, 0);"]
    assert list(generate(['Ghost balance:30 removed:1'], 'iCo')) == []
    assert number('NaN') == '0'
    assert number('Infinity') == '0'
    assert number('1_0') == '10.0'
    assert number(' 1 ') == '1.0'
    assert integer('1.9') == '1'
    assert integer('9007199254740993') == '9007199254740993'
    try:
        escape('a\\b')
    except ValueError:
        pass
    else:
        raise AssertionError('Обратный слеш не должен импортироваться неоднозначно')
    import sqlite3
    db = sqlite3.connect(':memory:')
    db.execute('CREATE TABLE iCo (username VARCHAR(32) UNIQUE, balance REAL, status INTEGER)')
    for sql in generate(["Bob balance:30", "O'Brien balance:1"], 'iCo', False):
        db.execute(sql)
    assert db.execute('SELECT balance FROM iCo WHERE username=?', ('bob',)).fetchone() == (30.0,)
    assert db.execute('SELECT balance FROM iCo WHERE username=?', ("o'brien",)).fetchone() == (1.0,)
    for rows, table in [(['Bob balance:1', 'bob balance:2'], 'iCo'),
                        (['Bob balance:1'], 'iCo\n'),
                        (['x' * 33 + ' balance:1'], 'iCo'),
                        (['bob balance:NaN'], 'iCo'),
                        (['bob balance:broken'], 'iCo')]:
        try:
            list(generate(rows, table))
        except ValueError:
            pass
        else:
            raise AssertionError('Ожидался отказ при некорректном импорте')
    try:
        list(generate(['Bob balance:1'], 'iCo; DROP TABLE x'))
    except ValueError:
        pass
    else:
        raise AssertionError('Имя таблицы не прошло валидацию')
    # Проверяем именно CLI: при ошибке во второй строке stdout должен быть пустым.
    import os
    import subprocess
    import tempfile
    with tempfile.TemporaryDirectory() as directory:
        source = os.path.join(directory, 'accounts.mini')
        for content in (b'A balance:1\nb balance:NaN\n',
                        b'A balance:1\nb balance:2\xff\n',
                        b'A balance:1\na balance:2\n'):
            with open(source, 'wb') as handle:
                handle.write(content)
            result = subprocess.run([sys.executable, __file__, source],
                                    stdout=subprocess.PIPE, stderr=subprocess.PIPE)
            assert result.returncode != 0 and result.stdout == b''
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

    try:
        # Не выводим частичный SQL, если ошибка находится в конце файла.
        with open(args.file, encoding='utf-8', errors='strict') as handle:
            statements = list(generate(handle, args.table, not args.without_uuid))
    except (OSError, UnicodeError, ValueError) as ex:
        parser.error(str(ex))
    for statement in statements:
        print(statement)
    return 0


if __name__ == '__main__':
    sys.exit(main())
