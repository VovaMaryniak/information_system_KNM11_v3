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
        WEB["web<br/>REST /api/** · Swagger<br/>Thymeleaf: 8 сторінок"]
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

- <http://localhost:8083/> — інтерфейс (сторінка «Що зараз»);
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

### Резервні копії бази

Для файлової бази H2 (профіль `dev`) система робить копію щодня о 03:30 за київським часом
командою H2 `BACKUP TO`. Копії лежать у `./data/backup/` під назвою `netpulse-РРРР-ММ-ДД-ГГХХ.zip`.
Зберігаються лише 5 останніх копій, старіші видаляються.

Копію можна зробити й вручну: сторінка «Для дослідника», блок «Обслуговування», кнопка
«Зробити копію бази зараз». Там само є список копій, і кожну можна завантажити.

Налаштування (`application.yml`, розділ `netpulse.backup`):

| Параметр | За замовчуванням | Значення |
|---|---|---|
| `enabled` | `true` | щоденна копія за розкладом |
| `dir` | `data/backup` | каталог копій |
| `cron` | `0 30 3 * * *` | розклад (київський час) |
| `keep` | `5` | скільки останніх копій зберігати |

Відновлення з копії:

1. Зупиніть програму.
2. Перенесіть поточний файл `data/db/netpulse.mv.db` в інше місце (на випадок, якщо він ще знадобиться).
3. Розпакуйте копію в `data/db/`. В архіві один файл, `netpulse.mv.db`:

```bash
unzip data/backup/netpulse-2026-12-07-0330.zip -d data/db/
```

4. Запустіть програму. Дані, зібрані після створення копії, система дозавантажить сама.

Для PostgreSQL (профіль `prod`) вбудоване копіювання не працює, кнопка повідомляє про це.
Копію робить сама СУБД:

```bash
pg_dump -Fc -U netpulse netpulse > netpulse.dump
```

```bash
pg_restore -c -U netpulse -d netpulse netpulse.dump
```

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

## Інтерфейс

Інтерфейс розрахований на людину без технічної підготовки. Усі тексти українською
(`src/main/resources/messages_uk.properties`), час — київський, технічні терміни
замінено зрозумілими назвами з поясненням у підказці ⓘ. Технічні дані (UTC, коди
ISO і AS, сирі значення, метод) видно лише в режимі «Для дослідника».

| Сторінка | Адреса | Що показує |
|---|---|---|
| Що зараз | `/` | речення-підсумок, картки (стан України, активні збої, найстабільніший і найпроблемніший провайдер, час оновлення), карта, активні збої; автооновлення кожні 60 с |
| Карта | `/map?region=&period=&mp=` | карта з програвачем історії; панель області з графіком «Як змінювався зв’язок…?» і списком збоїв |
| Збої | `/outages?period=&region=&provider=&conf=&state=` | фільтри (зберігаються в адресі), часова шкала, список від найсерйозніших, теплова карта |
| Окремий збій | `/outages/{id}` | опис одним реченням, картки з підказками, графік, хто і коли помітив, датчики |
| Провайдери, Області | `/providers`, `/regions` (`?entity=&period=`) | рейтинг за часом без збоїв; клік відкриває графік і збої |
| Як це працює | `/how-it-works` | джерела, статуси й пороги, як визначається збій, впевненість, обмеження, словник |
| Для дослідника | `/research` | детектор і злиття, UTC, сирі події й сигнали, порівняння джерел, журнал збору, результати експериментів |

Старі адреси `/dashboard` і `/events/{id}` перенаправляються на нові.

Статус території визначається за індексом стану 0–100. Пороги задаються в
`application.yml` (`netpulse.ui`):

| Статус | Індекс | Колір та іконка |
|---|---|---|
| Норма | 80–100 | зелений ✓ |
| Погіршення | 50–79 | жовтий ! |
| Серйозний збій | 20–49 | помаранчевий ▲ |
| Немає зв’язку | 0–19 | червоний ✕ |

Статус збою визначається за глибиною падіння (індекс = 100 − падіння, %); збій
щонайменше «Погіршення». Впевненість: висока ≥ 0,7, середня ≥ 0,4, інакше низька.
Публічні сторінки показують збої із середньою і високою впевненістю
(`public-min-confidence`).

Усе форматування для людини (тривалості «2 год 10 хв», відмінки «1 година / 2 години /
5 годин», «−42 % від норми», «12 з 30 датчиків офлайн», відносний час, речення-опис
збою) зосереджено в класі `ua.knm.netpulse.ui.HumanFormatter` (покрито тестами).

| Ноутбук | Телефон |
|---|---|
| ![Що зараз](docs/screenshots/ui-now.png) | ![Що зараз на телефоні](docs/screenshots/ui-mobile-now.png) |

Інші скріншоти: `docs/screenshots/`.

## REST API

REST API не змінено, лише доповнено. Поруч із сирими полями відповіді мають людські:
`statusKey`, `statusLabel`, `confidenceLabel`, `durationText`, `whenText`, `dropText`,
`summaryText` тощо.

| Метод | Шлях | Опис |
|---|---|---|
| GET | `/api/overview` | зведення для «Що зараз»: підсумок, статус країни, активні збої, провайдери тижня, попередження про джерела |
| GET | `/api/status` | стан системи, останні дані за сигналами, стан колекторів |
| GET | `/api/entities` | сутності: країна, області, провайдери |
| GET | `/api/probes?region=&asn=&status=` | зонди RIPE Atlas |
| GET | `/api/signals?entity=&signal=&from=&to=` | часові ряди |
| GET | `/api/map?at=&detector=&fusion=` | стан для карти: індекс здоров'я, зонди, активні збої |
| GET | `/api/outages?from=&to=&region=&asn=&entity=&detector=&fusion=&minConfidence=` | події відключень |
| GET | `/api/outages/{id}` | подія з внесками джерел |
| GET | `/api/analytics/providers` | рейтинг стійкості провайдерів |
| GET | `/api/analytics/regions` | статистика областей |
| GET | `/api/analytics/sources` | порівняння джерел: перше виявлення, затримка, унікальні події |
| GET | `/api/analytics/heatmap` | теплова карта «день тижня × година» |
| GET | `/api/analytics/health?at=` | індекс здоров'я 0–100 |
| GET | `/api/alerts?active=` | сповіщення |
| GET | `/api/fetch-log` | журнал завантажень |
| GET | `/api/research/experiments`, `/api/research/files/{name}` | результати експериментів із `results/` |
| GET | `/api/export.csv`, `/api/export.geojson` | експорт подій |
| POST | `/api/collect?source=all\|ioda\|atlas\|ripe` | ручний запуск збору |
| POST | `/api/snapshot?days=90` | знімок даних для експериментів |
| GET | `/api/admin/backups` | список резервних копій БД |
| POST | `/api/admin/backup` | зробити резервну копію зараз (лише файлова H2, інакше 501) |
| GET | `/api/admin/backups/{name}` | завантажити копію |

Помилки повертаються у форматі RFC 7807 (`ProblemDetail`):

- 400 — некоректні параметри;
- 404 — об'єкт не знайдено;
- 409 — дія вже виконується (наприклад, ручний збір чи копіювання);
- 501 — резервне копіювання не підтримується для цієї СУБД.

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
  admin/          резервні копії БД
  config/         властивості, OpenAPI, планувальник
docs/             UML, ER, методи, результати, скріншоти, звіт JaCoCo
data/ground-truth/incidents.csv   ручна розмітка інцидентів
```
