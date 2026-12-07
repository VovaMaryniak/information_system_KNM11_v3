// Генерує пояснювальну записку курсової роботи (docs/report/kursova.docx) за вимогами методички:
// Times New Roman 14, інтервал 1,5, абзацний відступ 1,25 см, поля 20/20/30/10 мм,
// заголовки розділів прописними по центру з нової сторінки, номер сторінки праворуч угорі
// (на титульному аркуші не ставиться), рисунки «Рис. 1.1 – …», таблиці «Таблиця 1.1 – …».
//
// Запуск: node docs/report/build.js   (з кореня репозиторію)
// Після відкриття у Word оновіть зміст: правий клік на змісті → «Оновити поле» (або F9).
const fs = require('fs');
const path = require('path');
const {
  Document, Packer, Paragraph, TextRun, ImageRun, Table, TableRow, TableCell, WidthType, AlignmentType,
  BorderStyle, Header, PageNumber, TableOfContents, HeadingLevel, LevelFormat, PageBreak, ShadingType,
  VerticalAlign, LineRuleType,
} = require('docx');

const ROOT = path.resolve(__dirname, '../..');
const OUT = path.join(__dirname, 'kursova.docx');
const FONT = 'Times New Roman';
const SIZE = 28;          // 14 pt
const TABLE_SIZE = 24;    // 12 pt у таблицях
const LINE = 360;         // 1,5 інтервалу
const INDENT = 709;       // 1,25 см
const MM = 56.7;
const PAGE_W = 11906, MARGIN_L = Math.round(30 * MM), MARGIN_R = Math.round(10 * MM);
const TEXT_W = PAGE_W - MARGIN_L - MARGIN_R;   // ≈ 9638 dxa

// Дані титульного аркуша: замініть заглушки на свої
const TITLE = {
  topic: 'Інформаційна система моніторингу стану інтернет-зв’язку в Україні на основі відкритих даних «UA-NetPulse»',
  group: '{{група}}',
  student: '{{Прізвище І. Б.}}',
  supervisor: '{{Прізвище І. Б. керівника}}',
  year: '2026',
};

// Заглушки пишуться як {{текст}} і показуються як [текст] з жовтим підсвічуванням
const PLACEHOLDER = /\{\{[^}]*\}\}/g;

/** Розбирає **жирний** текст і [заглушки] (підсвічуються жовтим) на фрагменти TextRun. */
function runs(text, base = {}) {
  const out = [];
  // Індекси у тексті: x_{i} та x^{2} -> підрядкові/надрядкові символи
  const push = r => {
    const re = /([_^])\{([^}]*)\}/g; let last = 0, m;
    while ((m = re.exec(r.text))) {
      if (m.index > last) out.push(new TextRun({...r, text: r.text.slice(last, m.index)}));
      out.push(new TextRun({...r, text: m[2], subScript: m[1] === '_', superScript: m[1] === '^'}));
      last = re.lastIndex;
    }
    if (last < r.text.length) out.push(new TextRun({...r, text: r.text.slice(last)}));
  };
  text.split(/(\*\*[^*]+\*\*)/).forEach(part => {
    if (!part) return;
    const bold = part.startsWith('**');
    const t = bold ? part.slice(2, -2) : part;
    let last = 0;
    for (const m of t.matchAll(PLACEHOLDER)) {
      if (m.index > last) push({text: t.slice(last, m.index), bold, ...base});
      out.push(new TextRun({text: '[' + m[0].slice(2, -2) + ']', bold, highlight: 'yellow', ...base}));
      last = m.index + m[0].length;
    }
    if (last < t.length) push({text: t.slice(last), bold, ...base});
  });
  return out;
}

const para = (text, opts = {}) => new Paragraph({
  alignment: AlignmentType.JUSTIFIED,
  indent: {firstLine: INDENT},
  ...opts,
  children: runs(text, opts.run),
});

const center = (text, opts = {}) => new Paragraph({alignment: AlignmentType.CENTER, ...opts, children: runs(text, opts.run)});

function cell(text, width, header, keep) {
  return new TableCell({
    width: {size: width, type: WidthType.DXA},
    verticalAlign: VerticalAlign.CENTER,
    shading: header ? {type: ShadingType.CLEAR, color: 'auto', fill: 'EDEDED'} : undefined,
    margins: {top: 40, bottom: 40, left: 90, right: 90},
    children: [new Paragraph({
      alignment: header ? AlignmentType.CENTER : AlignmentType.LEFT,
      keepNext: keep || undefined,
      spacing: {line: 240, lineRule: LineRuleType.AUTO},
      children: runs(text, header ? {size: TABLE_SIZE, bold: true} : {size: TABLE_SIZE}),
    })],
  });
}

function table({caption, widths, header, rows}) {
  const scale = TEXT_W / widths.reduce((a, b) => a + b, 0);
  const w = widths.map(x => Math.floor(x * scale));
  const total = w.reduce((a, b) => a + b, 0);
  const border = {style: BorderStyle.SINGLE, size: 4, color: '000000'};
  // Короткі таблиці (до 6 рядків) не розриваються; довші переносяться з повтором рядка заголовка
  const keep = rows.length <= 6;
  return [
    new Paragraph({keepNext: true, spacing: {before: 120}, children: runs(caption)}),
    new Table({
      width: {size: total, type: WidthType.DXA},
      columnWidths: w,
      borders: {top: border, bottom: border, left: border, right: border, insideHorizontal: border, insideVertical: border},
      rows: [
        new TableRow({tableHeader: true, children: header.map((h, i) => cell(h, w[i], true, keep))}),
        ...rows.map((r, k) => new TableRow({cantSplit: true, children: r.map((c, i) => cell(c, w[i], false, keep && k < rows.length - 1))})),
      ],
    }),
    new Paragraph({spacing: {after: 0}, children: []}),
  ];
}

function figure({file, width, caption}) {
  const buf = fs.readFileSync(path.join(ROOT, file));
  // Розмір PNG з заголовка IHDR
  const pw = buf.readUInt32BE(16), ph = buf.readUInt32BE(20);
  const cm = Math.min(width || 16, 16.5);
  const wPx = Math.round(cm / 2.54 * 96), hPx = Math.round(wPx * ph / pw);
  return [
    new Paragraph({alignment: AlignmentType.CENTER, keepNext: true, spacing: {before: 120, line: 240, lineRule: LineRuleType.AUTO},
      children: [new ImageRun({type: 'png', data: buf, transformation: {width: wPx, height: hPx}})]}),
    center(caption, {spacing: {after: 120}}),
  ];
}

/** Формула: розмітка x_{i}, x^{2}, x_i; курсив; номер (4.1) праворуч. */
function mathRuns(src, size = SIZE) {
  const out = [];
  const re = /([_^])(\{[^}]*\}|.)/g;
  let last = 0, m;
  const plain = t => t && out.push(new TextRun({text: t, italics: true, size}));
  while ((m = re.exec(src))) {
    plain(src.slice(last, m.index));
    const t = m[2].startsWith('{') ? m[2].slice(1, -1) : m[2];
    out.push(new TextRun({text: t, italics: true, size, subScript: m[1] === '_', superScript: m[1] === '^'}));
    last = re.lastIndex;
  }
  plain(src.slice(last));
  return out;
}

function equation({eq, n}) {
  // Рядок без номера (перший рядок довгої формули) тримається разом із наступним
  return new Paragraph({
    tabStops: [{type: 'center', position: Math.round(TEXT_W / 2)}, {type: 'right', position: TEXT_W}],
    spacing: {before: 60, after: 60},
    keepLines: true,
    keepNext: !n,
    children: [new TextRun('\t'), ...mathRuns(eq), new TextRun(n ? '\t(' + n + ')' : '')],
  });
}

/** «де …» — пояснення позначень формули. */
function where(items) {
  return items.map(([sym, desc], i) => new Paragraph({
    alignment: AlignmentType.JUSTIFIED,
    indent: {left: INDENT + 567, hanging: 567},
    children: [new TextRun(i === 0 ? 'де ' : ''), ...mathRuns(sym), ...runs(' – ' + desc + (i === items.length - 1 ? '.' : ';'))],
  }));
}

/** Лістинг коду: підпис над кодом, моноширинний шрифт 10 pt, одинарний інтервал. */
function code({caption, lines}) {
  const MAXW = 80;
  lines.forEach(l => { if (l.length > MAXW) throw new Error('Рядок лістингу задовгий: ' + l); });
  return [
    new Paragraph({keepNext: true, spacing: {before: 120}, children: runs(caption)}),
    ...lines.map((l, i) => new Paragraph({
      keepNext: i < lines.length - 1, keepLines: true,
      spacing: {line: 240, lineRule: LineRuleType.AUTO, before: 0, after: i === lines.length - 1 ? 120 : 0},
      shading: {type: ShadingType.CLEAR, color: 'auto', fill: 'F2F2F2'},
      children: [new TextRun({text: l || ' ', font: 'Courier New', size: 20})],
    })),
  ];
}

function abbr(items) {
  return items.map(([a, d]) => new Paragraph({
    tabStops: [{type: 'left', position: 2000}],
    indent: {left: 2000, hanging: 2000},
    children: [new TextRun({text: a}), new TextRun({text: '\t– ' + d})],
  }));
}

function render(blocks) {
  const out = [];
  for (const b of blocks) {
    if (b.h1) {
      out.push(new Paragraph({heading: HeadingLevel.HEADING_1, pageBreakBefore: true, spacing: b.sub ? {after: 0} : undefined,
        children: [new TextRun(b.h1)]}));
      if (b.sub) out.push(center('**' + b.sub + '**', {spacing: {after: 240}}));
    }
    else if (b.h2) out.push(new Paragraph({heading: HeadingLevel.HEADING_2, children: [new TextRun(b.h2)]}));
    else if (b.p) out.push(para(b.p));
    else if (b.list) b.list.forEach(t => out.push(new Paragraph({alignment: AlignmentType.JUSTIFIED, numbering: {reference: 'dash', level: 0}, children: runs(t)})));
    else if (b.nlist) {
      const ref = 'num' + (numId++);
      numRefs.push(ref);
      b.nlist.forEach(t => out.push(new Paragraph({alignment: AlignmentType.JUSTIFIED, numbering: {reference: ref, level: 0}, children: runs(t)})));
    }
    else if (b.table) out.push(...table(b.table));
    else if (b.fig) out.push(...figure(b.fig));
    else if (b.abbr) out.push(...abbr(b.abbr));
    else if (b.eq) out.push(equation(b));
    else if (b.where) out.push(...where(b.where));
    else if (b.code) out.push(...code(b.code));
    else if (b.sources) b.sources.forEach((t, i) => out.push(new Paragraph({alignment: AlignmentType.JUSTIFIED,
      indent: {firstLine: INDENT}, children: [new TextRun(`${i + 1}. ${t}`)]})));
  }
  return out;
}

let numId = 1;
const numRefs = [];

function titlePage() {
  const blank = n => Array.from({length: n}, () => new Paragraph({children: []}));
  const right = (t, opts = {}) => new Paragraph({indent: {left: 5100}, ...opts, children: runs(t, opts.run)});
  return [
    center('Міністерство освіти і науки України'),
    center('Національний університет «Львівська політехніка»'),
    ...blank(1),
    right('Кафедра автоматизованих систем управління'),
    ...blank(4),
    center('**КУРСОВА РОБОТА**', {run: {size: 32}}),
    center('з курсу'),
    center('«Інноваційні інформаційні технології»'),
    ...blank(1),
    center('на тему:'),
    center('**' + TITLE.topic + '**'),
    ...blank(4),
    right('Виконав:'),
    right('студент групи ' + TITLE.group),
    right(TITLE.student),
    ...blank(1),
    right('Керівник роботи:'),
    right(TITLE.supervisor),
    ...blank(1),
    right('________   ____________________'),
    right('(оцінка)          (підпис керівника)', {run: {size: 20}}),
    ...blank(5),
    center('Львів – ' + TITLE.year),
  ];
}

const contentDir = path.join(__dirname, 'content');
// Файли розділів (00-…, 01-…) ідуть перед списком джерел, додатки (app-…) — після нього
const files = fs.readdirSync(contentDir).filter(f => f.endsWith('.js')).sort();
const load = list => list.flatMap(f => require(path.join(contentDir, f)));
const blocks = load(files.filter(f => !f.startsWith('app-')));
const appendices = load(files.filter(f => f.startsWith('app-')));

// Посилання [@ключ; @ключ2] → [1, 2] у порядку першої появи; невідомий ключ — помилка збирання
const SOURCES = require('./sources');
const order = [];
function cite(text) {
  return text.replace(/\[(@[^\]]+)\]/g, (_, keys) => '[' + keys.split(/;\s*/).map(k => {
    const key = k.trim().replace(/^@/, '');
    if (!SOURCES[key]) throw new Error('Unknown source: ' + key);
    if (!order.includes(key)) order.push(key);
    return order.indexOf(key) + 1;
  }).join(', ') + ']');
}
const deep = v => typeof v === 'string' ? cite(v) : Array.isArray(v) ? v.map(deep)
  : v && typeof v === 'object' ? Object.fromEntries(Object.entries(v).map(([k, x]) => [k, k === 'file' ? x : deep(x)])) : v;
// Підрахунок для вступу: {{#fig}}, {{#tab}}, {{#src}}, {{#app}} → «N рисунків» тощо
function plural(n, forms) {
  const a = n % 10, b = n % 100;
  return n + ' ' + forms[a === 1 && b !== 11 ? 0 : a >= 2 && a <= 4 && (b < 12 || b > 14) ? 1 : 2];
}
const mapStrings = (v, f) => typeof v === 'string' ? f(v) : Array.isArray(v) ? v.map(x => mapStrings(x, f))
  : v && typeof v === 'object' ? Object.fromEntries(Object.entries(v).map(([k, x]) => [k, k === 'file' ? x : mapStrings(x, f)])) : v;
const all = [...blocks, ...appendices];
const COUNTS = () => ({
  '{{#fig}}': plural(all.filter(b => b.fig).length, ['рисунок', 'рисунки', 'рисунків']),
  '{{#tab}}': plural(all.filter(b => b.table).length, ['таблицю', 'таблиці', 'таблиць']),
  '{{#src}}': plural(order.length, ['джерело', 'джерела', 'джерел']),
  '{{#app}}': plural(appendices.filter(b => b.h1).length, ['додаток', 'додатки', 'додатків']),
});
const cited0 = deep(blocks);
const citedApp = deep(appendices);
const counts = COUNTS();
const cited = mapStrings(cited0, t => t.replace(/\{\{#\w+\}\}/g, m => counts[m] ?? m));
const sourceBlocks = [{h1: 'СПИСОК ВИКОРИСТАНИХ ДЖЕРЕЛ'}, {sources: order.map(k => SOURCES[k])}];
const unused = Object.keys(SOURCES).filter(k => !order.includes(k));
if (unused.length) console.warn('Sources not cited yet:', unused.join(', '));

const body = [
  ...titlePage(),
  new Paragraph({heading: HeadingLevel.HEADING_1, pageBreakBefore: true, children: [new TextRun('ЗМІСТ')]}),
  new TableOfContents('Зміст', {hyperlink: true, headingStyleRange: '1-2'}),
  ...render(cited),
  ...render(sourceBlocks),
  ...render(citedApp),
];

const doc = new Document({
  creator: TITLE.student,
  title: 'Курсова робота: ' + TITLE.topic,
  styles: {
    default: {document: {run: {font: FONT, size: SIZE}, paragraph: {spacing: {line: LINE, before: 0, after: 0}}}},
    paragraphStyles: [
      {id: 'Heading1', name: 'Heading 1', basedOn: 'Normal', next: 'Normal', quickFormat: true,
        run: {font: FONT, size: SIZE, bold: true, allCaps: true},
        paragraph: {alignment: AlignmentType.CENTER, spacing: {before: 0, after: 240, line: LINE}, keepNext: true, outlineLevel: 0}},
      {id: 'Heading2', name: 'Heading 2', basedOn: 'Normal', next: 'Normal', quickFormat: true,
        run: {font: FONT, size: SIZE, bold: true},
        paragraph: {indent: {firstLine: INDENT}, spacing: {before: 240, after: 120, line: LINE}, keepNext: true, outlineLevel: 1}},
    ],
  },
  numbering: {
    config: [
      {reference: 'dash', levels: [{level: 0, format: LevelFormat.BULLET, text: '–', alignment: AlignmentType.LEFT,
        style: {paragraph: {indent: {left: INDENT + 360, hanging: 360}}}}]},
      ...Array.from({length: 40}, (_, i) => ({reference: 'num' + (i + 1), levels: [{level: 0, format: LevelFormat.DECIMAL,
        text: '%1)', alignment: AlignmentType.LEFT, style: {paragraph: {indent: {left: INDENT + 360, hanging: 360}}}}]})),
    ],
  },
  features: {updateFields: true},
  sections: [{
    properties: {
      titlePage: true,
      page: {
        size: {width: PAGE_W, height: 16838},
        margin: {top: Math.round(20 * MM), bottom: Math.round(20 * MM), left: MARGIN_L, right: MARGIN_R, header: 567},
      },
    },
    headers: {
      first: new Header({children: [new Paragraph({children: []})]}),
      default: new Header({children: [new Paragraph({alignment: AlignmentType.RIGHT,
        children: [new TextRun({children: [PageNumber.CURRENT]})]})]}),
    },
    children: body,
  }],
});

Packer.toBuffer(doc).then(buf => {
  fs.writeFileSync(OUT, buf);
  console.log('Written', path.relative(ROOT, OUT), (buf.length / 1024).toFixed(0) + ' KB');
});
