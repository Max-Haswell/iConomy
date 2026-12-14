# Резервное копирование и восстановление

**Перед любым обновлением остановите сервер и скопируйте каталог
`plugins/iConomy/` целиком.** Экономика хранит деньги — восстановление из
неполной копии означает потерю балансов.

## MiniDB (по умолчанию)

Файлы: `accounts.mini`, `transactions.mini` (если включено логирование).

- Бэкап: `cp plugins/iConomy/accounts.mini accounts.mini.bak`.
- Восстановление: остановить сервер, вернуть файл, запустить сервер.
- С `v7.15` запись идёт через временный файл и атомарный `rename`, поэтому
  обрыв потока при сохранении не оставляет обрезанный `accounts.mini`.

## SQL (H2 / SQLite / MySQL / PostgreSQL)

- H2/SQLite: скопируйте файл базы из `plugins/iConomy/` или каталога,
  указанного в `System.Database.URL`.
- MySQL: `mysqldump <база> <таблица> <таблица>_transactions > dump.sql`.
- PostgreSQL: `pg_dump -t <таблица> -t <таблица>_transactions <база> > dump.sql`.
- Восстановление выполняйте на остановленном сервере, затем проверьте
  `/money top` и несколько балансов вручную.

Имена таблиц проходят whitelist-валидацию (`Queried.safeTableName`), поэтому
опасное имя из конфига не попадёт в SQL.

## InventoryDB

Деньги лежат в `<мир>/players/*.dat` (`getWorldFolder()/players`). Копируйте
**весь каталог**, а не только изменённые файлы: плагин сохраняет Forge/NBT-теги,
чары, лор и слоты брони. На современных ядрах файлы называются UUID, а не ником;
`v7.17` сопоставляет их через `OfflinePlayer.getUniqueId()`. Файл `.bak` рядом
с данными игрока — резервная копия последней записи.

## OrbDB

Баланс хранится в опыте онлайн-игрока. Полноценного офлайн-бэкапа режим не
имеет; для рабочего сервера рекомендуется `MiniDB` или `H2DB`.

## Импорт старых данных

`tools/import-mini.py` преобразует `accounts.mini` в SQL-вставки:

```bash
python3 tools/import-mini.py accounts.mini --table iConomy > import.sql
python3 tools/import-mini.py --self-test
```

Пошаговая миграция MiniDB → SQL описана в [MIGRATION.md](MIGRATION.md).
