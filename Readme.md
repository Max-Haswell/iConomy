# iConomy

Economy based core plugin for Bukkit (ветка `7.1`, версия кода 7.1).

## Релизы

**Каждое изменение в репозитории автоматически собирает новый релиз.**
Базовая версия — `iConomy-v7.1`; при каждом следующем изменении номер увеличивается:
`iConomy-v7.1` → `iConomy-v7.2` → `iConomy-v7.3` → …

Полное правило, устройство workflow, состав артефактов и способы пропустить/переопределить
версию описаны в **[RELEASING.md](RELEASING.md)**. Механика:
[`.github/workflows/release.yml`](.github/workflows/release.yml) и
[`.github/scripts/next-version.sh`](.github/scripts/next-version.sh).

Последний выпуск: https://github.com/Max-Haswell/iConomy/releases/latest

## Сборка локально

Нужны JDK 8 и Maven. Bukkit 1.7.9-R0.2 подтягивается из зеркал, перечисленных в `pom.xml`
(исходные репозитории 2015 года недоступны). JDBC-драйверы H2/SQLite/MySQL/PostgreSQL
упаковываются в JAR: на сервере HaswellCore плагин работает без интернета и без
дополнительных библиотек.

```bash
mvn -B clean package -DskipTests
# target/iConomy-v7.1.jar
```

## Документация

- [ANALYSIS.md](ANALYSIS.md) — анализ кода: архитектура, дефекты, безопасность, план исправлений.
- [RELEASING.md](RELEASING.md) — политика автоматических релизов и версионирования.
- [COMPATIBILITY.md](COMPATIBILITY.md) — совместимость с HaswellCore, LWC и PermissionsEx (обязательная проверка при изменениях).
