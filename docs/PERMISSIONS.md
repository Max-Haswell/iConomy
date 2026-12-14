# Права iConomy

Права объявлены в `src/resources/plugin.yml` и проверяются через Bukkit SuperPerms
(`iConomy.hasPermissions`). PermissionsEx и другие менеджеры прав работают через
этот же мост; прямой зависимости от Permissions 2.7.4 нет.

## Агрегаты

| Узел | Что даёт |
|---|---|
| `iConomy.*` | все команды (default: op) |
| `iConomy.accounts.*` | только административные команды счетов |
| `iConomy.plus` | пользовательские команды плюс `top`, просмотр чужих балансов |
| `iConomy.user` | баланс, помощь, перевод |

## Узлы команд

`iConomy.help`, `iConomy.holdings`, `iConomy.holdings.others`, `iConomy.top`,
`iConomy.payment`, `iConomy.accounts.create`, `iConomy.accounts.remove`,
`iConomy.accounts.give`, `iConomy.accounts.take`, `iConomy.accounts.set`,
`iConomy.accounts.status`, `iConomy.accounts.status.set`,
`iConomy.accounts.purge`, `iConomy.accounts.empty`.

## Совместимость со старыми конфигами

Начиная с `v7.11` код проверяет `iConomy.*`, но дополнительно принимает
legacy-узлы `iCo.*` (например, `iCo.payment`). Это позволяет не переписывать
старые конфиги PermissionsEx при обновлении плагина.

Консоль (`CommandSender`, не `Player`) считается имеющей все права. Если Bukkit
бросает исключение при проверке права, решение принимается по `player.isOp()`.
