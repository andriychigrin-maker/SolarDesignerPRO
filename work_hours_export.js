function escapeHtml(value) {
  return String(value ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

function toSafeNumber(val, fallback = 0) {
  const n = Number(val);
  return Number.isFinite(n) ? n : fallback;
}

// Збереження табеля робочого часу у CSV
function exportWorkLogCSV() {
  const logs = (typeof workLogs !== 'undefined' && Array.isArray(workLogs)) ? workLogs : [];
  const projectName = (document.getElementById('project')?.value || 'Solar-Project').trim();
  const safeName = projectName.toLowerCase().replace(/[^a-zа-яіїєґ0-9-_]+/gi, '-') || 'solar-project';

  const header = ['Дата', 'Працівник / Бригада', 'Початок', 'Кінець', 'Пауза (хв)', 'Відпрацьовано (год)', 'Примітка'];
  let totalMinutes = 0;

  const rows = logs.map(item => {
    const date = item?.date || '';
    const worker = item?.worker || item?.name || '';
    const start = item?.start || item?.startTime || '';
    const end = item?.end || item?.endTime || '';
    const pauseMin = toSafeNumber(item?.breakMinutes ?? item?.pause, 0);
    const hoursNum = toSafeNumber(item?.hours ?? item?.totalHours, 0);
    totalMinutes += Math.round(hoursNum * 60);

    return [
      date,
      worker,
      start,
      end,
      pauseMin,
      hoursNum.toFixed(2),
      String(item?.note || item?.comment || '').replace(/[\r\n]+/g, ' ')
    ]
      .map(v => `"${String(v).replace(/"/g, '""')}"`)
      .join(';');
  });

  const totalHoursStr = (totalMinutes / 60).toFixed(2);
  rows.push(`"РАЗОМ";"";"";"";"";"${totalHoursStr}";""`);

  const csvContent = '\uFEFF' + [header.join(';'), ...rows].join('\n');
  const fileName = `${safeName}-work-hours.csv`;

  if (window.AndroidBridge && typeof window.AndroidBridge.saveTextFile === 'function') {
    window.AndroidBridge.saveTextFile(csvContent, fileName, 'text/csv');
    return;
  }

  const url = URL.createObjectURL(new Blob([csvContent], { type: 'text/csv;charset=utf-8;' }));
  const a = document.createElement('a');
  a.href = url;
  a.download = fileName;
  document.body.appendChild(a);
  a.click();
  setTimeout(() => {
    document.body.removeChild(a);
    URL.revokeObjectURL(url);
  }, 500);
}

const WORK_LOG_I18N = {
  uk: {
    locale: 'uk-UA',
    docTitle: 'Табель робочого часу',
    heading: 'Облік робочого часу та годин',
    project: 'Проєкт',
    client: 'Замовник',
    address: 'Адреса',
    generatedAt: 'Дата формування',
    summaryByWorker: 'Підсумок по працівниках / бригадах',
    colNum: '№',
    colDate: 'Дата',
    colWorker: 'Працівник / Бригада',
    colStart: 'Початок',
    colEnd: 'Кінець',
    colPause: 'Пауза',
    colHours: 'Години',
    colEntries: 'Записів',
    colNote: 'Примітка',
    unitMin: 'хв',
    unitHours: 'год',
    empty: 'Записів робочого часу немає',
    totalWorked: 'РАЗОМ ВІДПРАЦЬОВАНО:',
    unspecifiedWorker: 'Не вказано',
    defaultProject: 'Об’єкт СЕС',
    filePrefix: 'Табель'
  },
  de: {
    locale: 'de-DE',
    docTitle: 'Stundennachweis',
    heading: 'Arbeitszeit- und Stundennachweis',
    project: 'Projekt',
    client: 'Auftraggeber',
    address: 'Adresse',
    generatedAt: 'Erstellt am',
    summaryByWorker: 'Zusammenfassung nach Mitarbeiter / Team',
    colNum: 'Nr.',
    colDate: 'Datum',
    colWorker: 'Mitarbeiter / Team',
    colStart: 'Beginn',
    colEnd: 'Ende',
    colPause: 'Pause',
    colHours: 'Stunden',
    colEntries: 'Einträge',
    colNote: 'Bemerkung',
    unitMin: 'Min.',
    unitHours: 'Std.',
    empty: 'Keine Zeiteinträge vorhanden',
    totalWorked: 'GESAMT GEARBEITET:',
    unspecifiedWorker: 'Nicht angegeben',
    defaultProject: 'PV-Anlage',
    filePrefix: 'Stundennachweis'
  }
};

function resolveReportLang(explicitLang) {
  const candidate = (
    explicitLang ||
    window.currentLang ||
    window.appLang ||
    document.documentElement?.lang ||
    'uk'
  )
    .toString()
    .toLowerCase();

  return candidate.startsWith('de') ? 'de' : 'uk';
}

// Друк / експорт табеля робочого часу з розбивкою по працівниках та мовами uk / de
function printWorkLogReport(explicitLang) {
  const lang = resolveReportLang(explicitLang);
  const t = WORK_LOG_I18N[lang];

  const logs = (typeof workLogs !== 'undefined' && Array.isArray(workLogs)) ? workLogs : [];
  const projectName = (document.getElementById('project')?.value || t.defaultProject).trim();
  const clientName = (document.getElementById('client')?.value || '').trim();
  const address = (document.getElementById('address')?.value || '').trim();

  let totalMinutes = 0;
  let totalPauseMinutes = 0;
  const workerStats = new Map();

  const rowsHtml = logs.map((item, idx) => {
    const h = toSafeNumber(item?.hours ?? item?.totalHours, 0);
    const pauseMin = toSafeNumber(item?.breakMinutes ?? item?.pause, 0);
    const rowMinutes = Math.round(h * 60);
    const workerRaw = (item?.worker || item?.name || '').trim();
    const workerKey = workerRaw || t.unspecifiedWorker;

    totalMinutes += rowMinutes;
    totalPauseMinutes += pauseMin;

    const currentStat = workerStats.get(workerKey) || {
      worker: workerKey,
      entries: 0,
      minutes: 0,
      pauseMinutes: 0
    };
    currentStat.entries += 1;
    currentStat.minutes += rowMinutes;
    currentStat.pauseMinutes += pauseMin;
    workerStats.set(workerKey, currentStat);

    return `
      <tr>
        <td>${idx + 1}</td>
        <td>${escapeHtml(item?.date || '-')}</td>
        <td>${escapeHtml(workerKey)}</td>
        <td>${escapeHtml(item?.start || item?.startTime || '-')}</td>
        <td>${escapeHtml(item?.end || item?.endTime || '-')}</td>
        <td>${escapeHtml(pauseMin)} ${escapeHtml(t.unitMin)}</td>
        <td><b>${h.toFixed(2)} ${escapeHtml(t.unitHours)}</b></td>
        <td>${escapeHtml(item?.note || item?.comment || '')}</td>
      </tr>`;
  }).join('');

  const summaryRowsHtml = Array.from(workerStats.values())
    .map((stat, idx) => {
      const workerHours = (stat.minutes / 60).toFixed(2);
      return `
        <tr>
          <td>${idx + 1}</td>
          <td><b>${escapeHtml(stat.worker)}</b></td>
          <td>${stat.entries}</td>
          <td>${stat.pauseMinutes} ${escapeHtml(t.unitMin)}</td>
          <td><b>${workerHours} ${escapeHtml(t.unitHours)}</b></td>
        </tr>`;
    })
    .join('');

  const totalHoursStr = (totalMinutes / 60).toFixed(2);
  const safeProjectTitle = escapeHtml(projectName);
  const formattedDate = escapeHtml(new Date().toLocaleDateString(t.locale));

  const reportHtml = `<!DOCTYPE html>
<html lang="${lang}">
<head>
<meta charset="UTF-8">
<title>${escapeHtml(t.docTitle)} — ${safeProjectTitle}</title>
<style>
  body { font-family: Arial, sans-serif; color: #111; margin: 16mm; font-size: 12px; }
  h1 { font-size: 18px; margin: 0 0 6px; }
  h2 { font-size: 14px; margin: 20px 0 8px; }
  .meta { margin-bottom: 14px; color: #444; line-height: 1.5; }
  table { width: 100%; border-collapse: collapse; margin-top: 8px; }
  th, td { border: 1px solid #888; padding: 6px 8px; text-align: left; }
  th { background: #f0f3f7; font-weight: bold; }
  tfoot td { background: #e8eef5; font-weight: bold; }
</style>
</head>
<body>
  <h1>${escapeHtml(t.heading)}</h1>
  <div class="meta">
    <div><b>${escapeHtml(t.project)}:</b> ${safeProjectTitle}</div>
    ${clientName ? `<div><b>${escapeHtml(t.client)}:</b> ${escapeHtml(clientName)}</div>` : ''}
    ${address ? `<div><b>${escapeHtml(t.address)}:</b> ${escapeHtml(address)}</div>` : ''}
    <div><b>${escapeHtml(t.generatedAt)}:</b> ${formattedDate}</div>
  </div>

  <table>
    <thead>
      <tr>
        <th>${escapeHtml(t.colNum)}</th>
        <th>${escapeHtml(t.colDate)}</th>
        <th>${escapeHtml(t.colWorker)}</th>
        <th>${escapeHtml(t.colStart)}</th>
        <th>${escapeHtml(t.colEnd)}</th>
        <th>${escapeHtml(t.colPause)}</th>
        <th>${escapeHtml(t.colHours)}</th>
        <th>${escapeHtml(t.colNote)}</th>
      </tr>
    </thead>
    <tbody>
      ${rowsHtml || `<tr><td colspan="8" style="text-align:center;">${escapeHtml(t.empty)}</td></tr>`}
    </tbody>
    <tfoot>
      <tr>
        <td colspan="6" style="text-align:right;">${escapeHtml(t.totalWorked)}</td>
        <td colspan="2">${totalHoursStr} ${escapeHtml(t.unitHours)}</td>
      </tr>
    </tfoot>
  </table>

  <h2>${escapeHtml(t.summaryByWorker)}</h2>
  <table>
    <thead>
      <tr>
        <th>${escapeHtml(t.colNum)}</th>
        <th>${escapeHtml(t.colWorker)}</th>
        <th>${escapeHtml(t.colEntries)}</th>
        <th>${escapeHtml(t.colPause)}</th>
        <th>${escapeHtml(t.colHours)}</th>
      </tr>
    </thead>
    <tbody>
      ${summaryRowsHtml || `<tr><td colspan="5" style="text-align:center;">${escapeHtml(t.empty)}</td></tr>`}
    </tbody>
    <tfoot>
      <tr>
        <td colspan="3" style="text-align:right;">${escapeHtml(t.totalWorked)}</td>
        <td>${totalPauseMinutes} ${escapeHtml(t.unitMin)}</td>
        <td>${totalHoursStr} ${escapeHtml(t.unitHours)}</td>
      </tr>
    </tfoot>
  </table>
</body>
</html>`;

  if (window.AndroidBridge && typeof window.AndroidBridge.printHtmlReport === 'function') {
    window.AndroidBridge.printHtmlReport(reportHtml, `${t.filePrefix}_${projectName}`);
    return;
  }

  const w = window.open('', '_blank');
  if (w) {
    w.document.open();
    w.document.write(reportHtml);
    w.document.close();
    w.focus();
    w.print();
  }
  }