# Технічні матеріали UA-NetPulse

| Матеріал | Файли |
|---|---|
| Діаграма варіантів використання | `uml/use-case.puml` → `img/use-case.png` |
| Діаграма компонентів | `uml/components.puml` → `img/components.png` |
| Діаграма класів | `uml/classes.puml` → `img/classes.png` |
| Діаграма послідовності: збір і аналіз | `uml/sequence-collect.puml` → `img/sequence-collect.png` |
| Діаграма послідовності: експерименти | `uml/sequence-experiment.puml` → `img/sequence-experiment.png` |
| ER-діаграма БД | `uml/er.puml` → `img/er.png` (схема: `src/main/resources/db/migration/V1__init.sql`) |
| Методи, формули, псевдокод | `methods.md` |
| Таблиці й графіки експериментів | `../results/summary.md`, `../results/*.csv`, `../results/*.png` |
| Скріншоти інтерфейсу | `screenshots/ui-*.png` |
| Звіт покриття JaCoCo | `jacoco/index.html` |

Архітектурна діаграма в Mermaid міститься в кореневому `README.md`.

PNG перегенеровуються командою з каталогу `docs/` (потрібен
`plantuml.jar`; Graphviz не потрібен, бо використовується розкладка smetana):

```bash
java -jar plantuml.jar -tpng -o ../img uml/*.puml
```

Скріншоти зроблено на даних за 90 днів (05.09–05.12.2026). Підкладка
OpenStreetMap у середовищі зйомки була недоступна, тому карта показує лише
полігони областей і зонди. У звичайному браузері підкладка відображається.
