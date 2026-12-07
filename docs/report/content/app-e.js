// Додаток Д. Фрагменти програмного коду
module.exports = [
  {h1: 'ДОДАТОК Д', sub: 'Фрагменти програмного коду'},
  {code: {
    caption: 'Лістинг Д.1 – Політика повторних запитів (скорочено)',
    lines: [
      'RetryTemplate t = new RetryTemplate();',
      't.setRetryPolicy(new SimpleRetryPolicy(cfg.getMaxAttempts(), Map.of(',
      '        HttpServerErrorException.class, true,   // 5xx',
      '        ResourceAccessException.class, true,    // таймаут, обрив',
      '        TooManyRequestsException.class, true,   // HTTP 429',
      '        HttpClientErrorException.class, false), // інші 4xx',
      '        true));',
      'ExponentialBackOffPolicy backOff = new ExponentialBackOffPolicy();',
      'backOff.setInitialInterval(cfg.getBackoff().toMillis());',
      'backOff.setMultiplier(2.0);',
      'backOff.setMaxInterval(60_000);',
      't.setBackOffPolicy(backOff);',
    ],
  }},
  {code: {
    caption: 'Лістинг Д.2 – Ідемпотентний пакетний запис точок ряду (скорочено)',
    lines: [
      'String sql = postgres',
      '    ? "INSERT INTO signal_point (entity_key, signal, ts, source, val,"',
      '      + " filled) VALUES (?,?,?,?,?,?) ON CONFLICT (entity_key, signal,"',
      '      + " ts) DO UPDATE SET val = EXCLUDED.val, filled = EXCLUDED.filled"',
      '    : "MERGE INTO signal_point (entity_key, signal, ts, source, val,"',
      '      + " filled) KEY (entity_key, signal, ts) VALUES (?,?,?,?,?,?)";',
      'for (int i = 0; i < rows.size(); i += BATCH) {',
      '    var chunk = rows.subList(i, Math.min(rows.size(), i + BATCH));',
      '    jdbc.batchUpdate(sql, chunk, chunk.size(), (ps, r) -> { ... });',
      '}',
    ],
  }},
  {code: {
    caption: 'Лістинг Д.3 – Запуск експериментів',
    lines: [
      'java -jar app.jar snapshot --days=90',
      'java -jar app.jar experiment --detectors=all --fusion=all \\',
      '     --snapshot=data/snapshot-2026-12-05 --seed=42 --synthetic=true',
    ],
  }},
];
