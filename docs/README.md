# Технічні матеріали UA-NetPulse

| Матеріал | Файли |
|---|---|
| Діаграма варіантів використання | `uml/use-case.puml` → `img/use-case.png` |
| Діаграма компонентів | `uml/components.puml` → `img/components.png` |
| Діаграма класів | `uml/classes.puml` → `img/classes.png` |
| Діаграма послідовності: збір і аналіз | `uml/sequence-collect.puml` → `img/sequence-collect.png` |
| Діаграма послідовності: експерименти | `uml/sequence-experiment.puml` → `img/sequence-experiment.png` |
| ER-діаграма БД | `uml/er.puml` → `img/er.png` (схема: `src/main/resources/db/migration/V1__init.sql`) |
| Архітектура за шарами | `uml/architecture.puml` → `img/architecture.png` |
| Контекстна діаграма | `uml/context.puml` → `img/context.png` |
| Діаграма потоків даних | `uml/dfd.puml` → `img/dfd.png` |
| Діаграма розгортання | `uml/deployment.puml` → `img/deployment.png` |
| Курсова робота (чернетка) | `report/kursova.docx`, генерується `node docs/report/build.js` |
| Методи, формули, псевдокод | `methods.md` |
| Таблиці й графіки експериментів | `../results/summary.md`, `../results/*.csv`, `../results/*.png` |
| UX-аудит і план переробки інтерфейсу | `ux-audit.md` |
| Скріншоти інтерфейсу | `screenshots/ui-*.png` (перелік нижче) |
| Звіт покриття JaCoCo | `jacoco/index.html` |

Архітектурна діаграма в Mermaid міститься в кореневому `README.md`.

PNG перегенеровуються командою з каталогу `docs/` (потрібен
`plantuml.jar`; більшість діаграм використовує вбудовану розкладку smetana, а `components.puml` — Graphviz):

```bash
java -jar plantuml.jar -tpng -o ../img uml/*.puml
```

| Скріншот | Сторінка |
|---|---|
| `ui-now.png`, `ui-mobile-now.png` | «Що зараз» (ноутбук, телефон) |
| `ui-tooltip.png` | підказка ⓘ |
| `ui-mobile-menu.png` | меню на телефоні |
| `ui-map.png`, `ui-mobile-map.png` | «Карта» з графіком Харківської області за тиждень |
| `ui-outages.png`, `ui-mobile-outages.png` | «Збої»: фільтри, часова шкала, список, теплова карта |
| `ui-outage.png` | окремий збій |
| `ui-outage-research.png` | окремий збій у режимі дослідника (технічні деталі) |
| `ui-providers.png`, `ui-regions.png` | рейтинги провайдерів і областей |
| `ui-how.png` | «Як це працює» |
| `ui-research.png` | «Для дослідника» |
| `research-maintenance.png` | «Для дослідника» → «Обслуговування»: ручний збір і резервні копії бази |
| `ui-swagger.png` | Swagger UI |

Скріншоти зроблено на даних за 90 днів (05.09–06.12.2026). Попередження про
RIPEstat на них справжнє: останній збір RIPEstat перервали під час зйомки. Підкладка
OpenStreetMap у середовищі зйомки була недоступна, тому карта показує лише
полігони областей і зонди. У звичайному браузері підкладка відображається.
