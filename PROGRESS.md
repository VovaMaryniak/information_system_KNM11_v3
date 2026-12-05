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
- [ ] 10. Модуль експериментів (CLI, знімки, метрики, синтетичний тест, XChart)
- [ ] 11. Тести (unit, WireMock, @DataJpaTest), JaCoCo ≥ 70%
- [ ] 12. docs/ (UML, ER, методи), README, Dockerfile, docker-compose

## Поточна робота
Див. git log.

## Відомі проблеми
- RIPEstat `bgp-update-activity` інколи відповідає 502/таймаутом (на боці сервісу); колектор продовжує роботу.
- Результати ping Atlas мають великий обсяг: історія за замовчуванням 3 дні (`netpulse.atlas.ping-history-days`).
- Тайли OSM на карті завантажуються з tile.openstreetmap.org (потрібен інтернет у браузері).

## Наступний крок
Модуль експериментів.
