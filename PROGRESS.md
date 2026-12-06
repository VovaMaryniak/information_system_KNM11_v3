# PROGRESS — UA-NetPulse

## Етапи
- [x] 0. Пробні запити до API, фікстури в `src/test/resources/api-samples/`
- [x] 1. Каркас Spring Boot, `/dashboard` з картою України
- [x] 2. Колектори: IODA → RIPE Atlas (статуси + msm 7000 + ping msm 1001) → RIPEstat
- [x] 3. Нормалізація сутностей, геопривʼязка зондів (JTS), вирівнювання рядів (10 хв)
- [x] 4. БД (Flyway, H2/PostgreSQL), upsert без дублікатів
- [x] 5. Детектори: threshold, robust-z, CUSUM, STL
- [x] 6. Злиття: union, majority, weighted; оцінка достовірності
- [x] 7. Планувальник, backfill, fetch_log, POST /api/collect
- [x] 8. Аналітика: індекс здоров'я, статистика, теплова карта, джерела, сповіщення, експорт
- [x] 9. REST API + Swagger UI, повний UI (карта, програвач, таймлайн, сторінка події)
- [x] 10. Модуль експериментів (CLI, знімки, метрики, синтетичний тест, XChart)
- [x] 11. Тести (unit, WireMock, @DataJpaTest), JaCoCo ≥ 70%
- [x] 12. docs/ (UML, ER, методи), README, Dockerfile, docker-compose

## Поточна робота
Див. git log.

## Відомі проблеми
- RIPEstat `bgp-update-activity` інколи відповідає 502/таймаутом (на боці сервісу); колектор продовжує роботу.
- Результати ping Atlas мають великий обсяг: історія за замовчуванням 3 дні (`netpulse.atlas.ping-history-days`).
- Тайли OSM на карті завантажуються з tile.openstreetmap.org (потрібен інтернет у браузері).

## Наступний крок
Модуль експериментів.


## Стан на 05.12.2026

- Живий прогін за 90 днів (H2):
  - IODA: 1,30 млн спостережень;
  - Atlas: 814 зондів, 425 тис. подій стану;
  - Atlas ping: 3 доби;
  - RIPEstat: історія маршрутизації за 90 днів, bgp-update-activity за 7 діб;
  - результат: 22 329 подій (12 комбінацій методів), 180 сповіщень.
- Знімок `data/snapshot-2026-12-05` (7,6 МБ). Експерименти: `results/`.
- Тести: 110 (unit, WireMock, @DataJpaTest, @SpringBootTest+MockMvc).
  Покриття рядків JaCoCo — 90 %. Інтеграційні тести проходять також на PostgreSQL 16.
- Docker-образ перевірено з профілем prod на PostgreSQL 16: міграція Flyway, health UP, /dashboard 200.

## Відомі обмеження

- RIPEstat часто повертає 502 або тайм-аут на bgp-update-activity. Тому під час
  backfill ця історія обмежена 7 добами (`netpulse.ripestat.updates-history-days`).
  Сигнал не використовується для виявлення.
- Історія пінгів Atlas (msm 1001) обмежена 3 добами через обсяг даних.
- Еталон експериментів = події IODA + ручний список. IODA водночас є одним
  із джерел, тому стратегії, що спираються на IODA, мають перевагу.
  Синтетичний тест від цього не залежить.
- `data/ground-truth/incidents.csv` — порожній шаблон, його заповнює автор.

## UX-переробка інтерфейсу (06.12.2026)

Аудит і план: `docs/ux-audit.md`.

- [x] 1. Мова, терміни, форматування: `HumanFormatter` (27 тестів), `messages_uk.properties`,
      пороги `netpulse.ui.*` в `application.yml`, людські поля в API
      (`statusLabel`, `summaryText`, `durationText`, `confidenceLabel`, …)
- [ ] 2. Головна сторінка «Що зараз» (`/api/overview`)
- [ ] 3. Графіки і карта
- [ ] 4. Навігація, стани, адаптивність
- [ ] 5. «Як це працює» і «Для дослідника»
- [ ] 6. Скріншоти й README
