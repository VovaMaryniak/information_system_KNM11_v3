# UA-NetPulse

Інформаційна система збору й аналізу даних про стан інтернет-зв'язку в Україні.
Вона читає лише публічні агреговані дані з трьох відкритих API без реєстрації,
ключів і токенів. Власних вимірювань (сканування, пінгування тощо) система не робить.

| Джерело | Що береться | Ендпоінти |
|---|---|---|
| [IODA v2](https://api.ioda.inetintel.cc.gatech.edu/v2/) | BGP, active probing, telescope, Google TR; події та алерти IODA | `/entities/query`, `/signals/raw/{type}/{code}`, `/outages/events`, `/outages/alerts` |
| [RIPE Atlas](https://atlas.ripe.net/api/v2/) | зонди в UA, історія підключень, вбудовані пінги до k-root | `/probes/?country_code=UA`, `/measurements/7000/results`, `/measurements/1001/results` |
| [RIPEstat](https://stat.ripe.net/docs/data_api) | видимість і кількість префіксів, активність BGP-оновлень | `country-resource-list`, `as-overview`, `routing-status`, `routing-history`, `visibility`, `bgp-update-activity` |

Приклади реальних відповідей лежать у `src/test/resources/api-samples/`.

## Архітектура

```mermaid
flowchart LR
    subgraph APIs["Публічні API (без ключів)"]
        IODA[IODA v2]
        ATLAS[RIPE Atlas]
        RIPE[RIPEstat]
    end
    subgraph App["UA-NetPulse · Spring Boot 3 · Java 21"]
        COL["collector<br/>RestClient · retry · rate limit"]
        NORM["normalizer<br/>сутності · JTS point-in-polygon<br/>сітка 10 хв · базовий рівень"]
        DET["detection<br/>threshold · robust-z · CUSUM · STL"]
        FUS["fusion<br/>union · majority · weighted<br/>confidence 0..1"]
        AN["analytics<br/>індекс здоров'я · стійкість<br/>теплова карта · сповіщення"]
        WEB["web<br/>REST /api/** · Swagger<br/>Thymeleaf /dashboard"]
        SCH["scheduler<br/>@Scheduled · backfill · fetch_log"]
        EXP["experiments<br/>CLI · знімки · метрики · XChart"]
    end
    DB[("PostgreSQL / H2<br/>Flyway")]
    UI["Браузер<br/>Leaflet · Chart.js"]
    FILES[/"data/snapshot-*<br/>results/*.csv, *.png"/]

    IODA & ATLAS & RIPE --> COL
    SCH --> COL --> NORM --> DB
    SCH --> DET --> DB
    SCH --> FUS --> DB
    DB --> AN --> WEB --> UI
    DB --> EXP --> FILES
```

UML-діаграми (джерела PlantUML і PNG) — у `docs/uml/` та `docs/img/`.
Методи з формулами — `docs/methods.md`.

## Запуск

Вимоги: Java 21 і Maven 3.9 (або Docker).

```bash
mvn -B package
```

```bash
java -jar target/app.jar
```

Профіль `dev` (за замовчуванням) зберігає дані у файловій базі H2 `./data/db/`.
Під час першого запуску система завантажує історію за 90 днів. Найдовше триває
RIPEstat: його API відповідає повільно й іноді повертає 502.

Після запуску відкрийте:

- <http://localhost:8083/dashboard> — інтерфейс;
- <http://localhost:8083/swagger-ui.html> — документація API;
- <http://localhost:8083/h2-console> — консоль БД (JDBC URL `jdbc:h2:file:./data/db/netpulse`).

Запуск із PostgreSQL через Docker:

```bash
docker compose up --build
```

Запуск із наявним PostgreSQL:

```bash
SPRING_PROFILES_ACTIVE=prod DB_URL=jdbc:postgresql://localhost:5432/netpulse DB_USER=netpulse DB_PASSWORD=netpulse java -jar target/app.jar
```

Профіль `offline` використовує H2 у пам'яті й вимикає планувальник. Він
призначений для тестів і демонстрацій без мережі.

### Розклад збору

| Колектор | Період | Що збирає |
|---|---|---|
| `ioda` | кожні 10 хв | сигнали країни, 27 областей і 7 провайдерів; події й алерти IODA |
| `atlas` | кожні 10 хв | зонди UA: знімок статусів та історія підключень (msm 7000) |
| `atlas-ping` | кожні 30 хв | пінги до k-root (msm 1001); історія за 3 доби через великий обсяг |
| `ripestat` | кожні 30 хв | видимість, кількість префіксів, BGP-оновлення провайдерів |

Після кожного збору запускаються виявлення аномалій, злиття подій і перевірка
сповіщень. Кожен запуск записується в `fetch_log`. Помилка одного джерела не
зупиняє інших.

Ручний запуск збору:

```bash
curl -X POST "localhost:8083/api/collect?source=all"
```

`source` приймає значення `all`, `ioda`, `atlas` або `ripe`. Параметр
`mode=backfill` запускає повторне завантаження історії.

### Провайдери

Список провайдерів задається в `application.yml` (`netpulse.providers`):

| ASN | Провайдер |
|---|---|
| AS15895 | Kyivstar |
| AS6849 | Ukrtelecom |
| AS21497 | Vodafone Ukraine |
| AS34058 | lifecell |
| AS25229 | Volia |
| AS3326 | Datagroup |
| AS13188 | Triolan |

## REST API

| Метод | Шлях | Опис |
|---|---|---|
| GET | `/api/status` | стан системи, останні дані за сигналами, стан колекторів |
| GET | `/api/entities` | сутності: країна, області, провайдери |
| GET | `/api/probes?region=&asn=&status=` | зонди RIPE Atlas |
| GET | `/api/signals?entity=&signal=&from=&to=` | часові ряди |
| GET | `/api/map?at=&detector=&fusion=` | стан для карти: індекс здоров'я, зонди, активні збої |
| GET | `/api/outages?from=&to=&region=&asn=&detector=&fusion=&minConfidence=` | події відключень |
| GET | `/api/outages/{id}` | подія з внесками джерел |
| GET | `/api/analytics/providers` | рейтинг стійкості провайдерів |
| GET | `/api/analytics/regions` | статистика областей |
| GET | `/api/analytics/sources` | порівняння джерел: перше виявлення, затримка, унікальні події |
| GET | `/api/analytics/heatmap` | теплова карта «день тижня × година» |
| GET | `/api/analytics/health?at=` | індекс здоров'я 0–100 |
| GET | `/api/alerts?active=` | сповіщення |
| GET | `/api/fetch-log` | журнал завантажень |
| GET | `/api/export.csv`, `/api/export.geojson` | експорт подій |
| POST | `/api/collect?source=all\|ioda\|atlas\|ripe` | ручний запуск збору |
| POST | `/api/snapshot?days=90` | знімок даних для експериментів |

Помилки повертаються у форматі RFC 7807 (`ProblemDetail`):

- 400 — некоректні параметри;
- 404 — об'єкт не знайдено.

## Експерименти

```bash
curl -X POST "localhost:8083/api/snapshot?days=90"
```

```bash
java -jar target/app.jar experiment --detectors=all --fusion=all --snapshot=data/snapshot-YYYY-MM-DD
```

Знімок можна також зробити без запуску вебсервера:

```bash
java -jar target/app.jar snapshot --days=90 --out=data/snapshot-YYYY-MM-DD
```

Додаткові параметри CLI:

| Параметр | За замовчуванням |
|---|---|
| `--out` | `results` |
| `--seed` | `42` |
| `--synthetic` | — |
| `--sensitivity` | — |
| `--ground-truth` | `data/ground-truth/incidents.csv` |
| `--tolerance` | `30` (хв) |
| `--weighted-threshold` | `0.75` |

Результати записуються в `results/` (CSV, Markdown і PNG):

- зведена таблиця 4 детектори × 3 стратегії (P / R / F1 / затримка / IoU / хибні тривоги на тиждень);
- аналіз чутливості;
- внесок джерел;
- локальні збої, які бачить лише Atlas;
- синтетичний тест;
- кейси.

Еталон для порівняння: події IODA плюс ручні інциденти з
`data/ground-truth/incidents.csv` (формат описано в заголовку файлу).

## Тести

```bash
mvn -B verify
```

Команда запускає:

- unit-тести детекторів, злиття, нормалізації та метрик;
- WireMock-тести колекторів (повтори, 429, часткові збої);
- `@DataJpaTest`;
- наскрізний `@SpringBootTest` + MockMvc.

Перевірка JaCoCo вимагає покриття рядків ≥ 70 %. Звіт генерується в
`target/site/jacoco/index.html`, копія лежить у `docs/jacoco/`.

## Структура

```
src/main/java/ua/knm/netpulse/
  collector/      колектори API, HTTP-клієнт, DTO (record)
  normalizer/     сутності, геоприв'язка, вирівнювання, базовий рівень
  detection/      4 детектори аномалій
  fusion/         кластеризація, 3 стратегії, достовірність
  domain/         JPA-сутності
  repository/     Spring Data + SignalStore (JDBC upsert)
  scheduler/      конвеєр і розклад
  analytics/      індекс здоров'я, статистика, сповіщення, експорт
  experiments/    CLI, знімки, метрики, синтетика, графіки
  web/            REST і UI
  config/         властивості, OpenAPI, планувальник
docs/             UML, ER, методи, результати, скріншоти, звіт JaCoCo
data/ground-truth/incidents.csv   ручна розмітка інцидентів
```
