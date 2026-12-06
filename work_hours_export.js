// Окреме збереження та друк табеля робочого часу й годин
function exportWorkLogCSV() {
  const logs = (typeof workLogs !== 'undefined' && Array.isArray(workLogs)) ? workLogs : [];
  const projectName = (document.getElementById('project')?.value || 'Solar-Project').trim();
  const safeName = projectName.toLowerCase().replace(/[^a-zа-яіїєґ0-9-_]+/gi, '-') || 'solar-project';

  const header = ['Дата', 'Працівник / Бригада', 'Початок', 'Кінець', 'Пауза (хв)', 'Відпрацьовано (год)', 'Примітка'];
  let totalMinutes = 0;

  const rows = logs.map(item => {
    const date = item.date || '';
    const worker = item.worker || item.name || '';
    const start = item.start || item.startTime || '';
    const end = item.end || item.endTime || '';
    const pauseMin = Number(item.breakMinutes ?? item.pause ?? 0);
    const hoursNum = Number(item.hours ?? item.totalHours ?? 0);
    totalMinutes += Math.round(hoursNum * 60);

   return [
  date,
  worker,
  start,
  end,
  pauseMin,
  hoursNum.toFixed(2),
(item.note || item.comment || '').replace(/[\r\n]+/g, ' ')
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
  setTimeout(() => { document.body.removeChild(a); URL.revokeObjectURL(url); }, 500);
}

function printWorkLogReport() {
  const logs = (typeof workLogs !== 'undefined' && Array.isArray(workLogs)) ? workLogs : [];
  const projectName = (document.getElementById('project')?.value || 'Об’єкт СЕС').trim();
  const clientName = (document.getElementById('client')?.value || '').trim();
  const address = (document.getElementById('address')?.value || '').trim();

  let totalHours = 0;
  const rowsHtml = logs.map((item, idx) => {
    const h = Number(item.hours ?? item.totalHours ?? 0);
    totalHours += h;
    return `
      <tr>
        <td>${idx + 1}</td>
        <td>${item.date || '-'}</td>
        <td>${item.worker || item.name || '-'}</td>
        <td>${item.start || item.startTime || '-'}</td>
        <td>${item.end || item.endTime || '-'}</td>
        <td>${item.breakMinutes ?? item.pause ?? 0} хв</td>
        <td><b>${h.toFixed(2)} год</b></td>
        <td>${item.note || item.comment || ''}</td>
      </tr>`;
  }).join('');

  const reportHtml = `<!DOCTYPE html>
<html lang="uk">
<head>
<meta charset="UTF-8">
<title>Табель робочого часу — ${projectName}</title>
<style>
  body { font-family: Arial, sans-serif; color: #111; margin: 16mm; font-size: 12px; }
  h1 { font-size: 18px; margin: 0 0 6px; }
  .meta { margin-bottom: 14px; color: #444; line-height: 1.5; }
  table { width: 100%; border-collapse: collapse; margin-top: 8px; }
  th, td { border: 1px solid #888; padding: 6px 8px; text-align: left; }
  th { background: #f0f3f7; font-weight: bold; }
  tfoot td { background: #e8eef5; font-weight: bold; }
</style>
</head>
<body>
  <h1>Облік робочого часу та годин</h1>
  <div class="meta">
    <div><b>Проєкт:</b> ${projectName}</div>
    ${clientName ? `<div><b>Замовник:</b> ${clientName}</div>` : ''}
    ${address ? `<div><b>Адреса:</b> ${address}</div>` : ''}
    <div><b>Дата формування:</b> ${new Date().toLocaleDateString('uk-UA')}</div>
  </div>
  <table>
    <thead>
      <tr>
        <th>№</th>
        <th>Дата</th>
        <th>Працівник</th>
        <th>Початок</th>
        <th>Кінець</th>
        <th>Пауза</th>
        <th>Години</th>
        <th>Примітка</th>
      </tr>
    </thead>
    <tbody>
      ${rowsHtml || '<tr><td colspan="8" style="text-align:center;">Записів робочого часу немає</td></tr>'}
    </tbody>
    <tfoot>
      <tr>
        <td colspan="6" style="text-align:right;">РАЗОМ ВІДПРАЦЬОВАНО:</td>
        <td colspan="2">${totalHours.toFixed(2)} год</td>
      </tr>
    </tfoot>
  </table>
</body>
</html>`;

  if (window.AndroidBridge && typeof window.AndroidBridge.printHtmlReport === 'function') {
    window.AndroidBridge.printHtmlReport(reportHtml, `Табель_${projectName}`);
    return;
  }

  const w = window.open('', '_blank');
  if (w) {
    w.document.write(reportHtml);
    w.document.close();
    w.focus();
    w.print();
  }
}
