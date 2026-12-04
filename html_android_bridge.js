// Вставте ці 3 функції у solar_designer_pro.html замість старих saveProject(), exportPNG() та printPage():

function saveProject(){
  persistAutosave();
  const data = projectData();
  const jsonStr = JSON.stringify(data, null, 2);
  const safeName = ($('project').value || 'solar-project')
    .trim()
    .toLowerCase()
    .replace(/[^a-zа-яіїєґ0-9-_]+/gi, '-')
    .replace(/^-+|-+$/g, '') || 'solar-project';
  const fileName = `${safeName}.json`;

  if (window.AndroidBridge && typeof window.AndroidBridge.saveTextFile === 'function') {
    window.AndroidBridge.saveTextFile(jsonStr, fileName, 'application/json');
    return;
  }

  const url = URL.createObjectURL(new Blob([jsonStr], {type: 'application/json'}));
  const a = document.createElement('a');
  a.href = url;
  a.download = fileName;
  a.style.display = 'none';
  document.body.appendChild(a);
  a.click();
  setTimeout(() => {
    document.body.removeChild(a);
    URL.revokeObjectURL(url);
  }, 500);
}

// У кінці exportPNG() замість a.click() використайте:
// const dataUrl = out.toDataURL('image/png');
// if (window.AndroidBridge && typeof window.AndroidBridge.saveBase64File === 'function') {
//   window.AndroidBridge.saveBase64File(dataUrl, 'SolarDesignerPRO.png', 'image/png');
//   return;
// }

function printPage(size){
  if (window.AndroidBridge && typeof window.AndroidBridge.printPage === 'function') {
    preparePrintFrame();
    setTimeout(() => window.AndroidBridge.printPage(), 200);
    return;
  }
  let s = document.createElement('style');
  s.id = 'printSize';
  const maxCanvasH = size === 'A3' ? '205mm' : '142mm';
  const subH = size === 'A3' ? '72mm' : '76mm';
  s.textContent = `@media print{@page{size:${size} landscape;margin:8mm}#drawing{height:calc(100vh - ${subH})!important;max-height:${maxCanvasH}!important}}`;
  document.head.appendChild(s);
  preparePrintFrame();
  requestAnimationFrame(() => {
    window.print();
    setTimeout(() => {
      s.remove();
      resizeCanvas();
    }, 2000);
  });
}
