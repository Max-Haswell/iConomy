# Команды iConomy

Основная команда — `/money` (алиасы `/iConomy`, `/iCo`). Разбор идёт через
`com.iCo.command.Parser`; успешная команда возвращает `true`, поэтому Bukkit не
показывает usage из `plugin.yml`.

| Команда | Алиас | Что делает | Право |
|---|---|---|---|
| `/money` | — | показывает свой баланс | `iConomy.holdings` |
| `/money <имя>` | — | показывает баланс другого игрока | `iConomy.holdings.others` |
| `/money help [команда]` | `-h`, `-?` | справка по командам | `iConomy.help` |
| `/money top` | `-t` | список самых богатых счетов | `iConomy.top` |
| `/money pay <имя> <сумма>` | `-p` | перевод со своего счёта | `iConomy.payment` |
| `/money create <имя>` | `-c` | создать счёт | `iConomy.accounts.create` |
| `/money remove <имя>` | `-r` | удалить счёт | `iConomy.accounts.remove` |
| `/money give <имя> <сумма>` | `-g` | зачислить сумму | `iConomy.accounts.give` |
| `/money take <имя> <сумма>` | `-take` | списать сумму | `iConomy.accounts.take` |
| `/money set <имя> <сумма>` | `-s` | установить баланс | `iConomy.accounts.set` |
| `/money status <имя> [статус]` | `-u` | посмотреть/изменить скрытый статус | `iConomy.accounts.status`, `iConomy.accounts.status.set` |
| `/money purge` | `-x` | удалить счета со стартовым балансом | `iConomy.accounts.purge` |
| `/money empty` | `-e` | очистить все счета | `iConomy.accounts.empty` |

**Исправлено в `v7.15`:** алиас `-t` больше не принадлежит одновременно `top` и
`take`. Теперь `-t` — только `/money top`, а списание вызывается `/money -take`.
Суммы во всех командах проходят через `Handler.positiveAmount`: отрицательные,
`NaN` и бесконечные значения отклоняются.

Все сообщения берутся из `Template.yml`; аргументы шаблона очищаются при каждом
`Template.set()`, поэтому значения прошлой команды не попадают в следующую.

**Статус счёта:** `0` — видимый, `1` — скрытый (не попадает в `/money top`).
Именно так код читает `status`; старое описание в `plugin.yml` утверждало
обратное и исправлено в `v7.17`.

**`/money remove` на InventoryDB/OrbDB:** деньги лежат в `players/*.dat` или в
опыте, сам носитель удалить нельзя. Счёт обнуляется и помечается удалённым в
`accounts.mini`, поэтому не появляется заново в `/money top`, `/money` и
списке счетов до явного повторного создания.
