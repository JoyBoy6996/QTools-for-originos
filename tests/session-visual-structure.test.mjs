import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
const read=p=>readFileSync(new URL('../'+p,import.meta.url),'utf8');
const presentation=read('src/ReportPresentation.ts'),ui=read('src/PerformanceReport.tsx'),charts=read('src/ReportCharts.tsx'),summary=read('src/SessionSummary.tsx'),module=read('native/QToolsModule.kt'),exporter=read('native/ReportExport.kt'),renderer=read('native/SessionVisualReport.kt');
assert.ok(ui.includes('sessionChart(item,kind,compact)')&&presentation.includes('sessionChart(item,kind)')&&!charts.includes('Show individual cores')&&!ui.includes('quality.individualCpu'));
assert.ok(summary.includes('sessionHeading(item,game,label,customName,summary)')&&presentation.includes('sessionHeading(item,game,label,customName,summary)'));
assert.ok(presentation.includes('sessionSummary(item)')&&presentation.includes('summaryStatusColor')&&presentation.includes('rememberedHidden')&&presentation.includes('renderRuns(s,window,pw)'));
assert.ok(charts.includes('compactPlotHeight(cpuFrequency')&&presentation.includes('compactPlotHeight(cpu,')&&charts.includes('plotMargins(cpuFrequency')&&presentation.includes('plotMargins(cpu,'));
assert.ok(ui.includes('saveVisualReportToDevice')&&ui.includes('exportVisualSession')&&module.includes('fun saveVisualReportToDevice')&&module.includes('fun exportVisualSession'));
assert.ok(exporter.includes('SessionVisualReport.write(context,item,format,file,presentation)')&&renderer.includes('data.getString("sessionId")==item.getString("id")'));
assert.ok(renderer.includes('c.scale(scale,scale)')&&renderer.includes('pngDimensions(layout.width,layout.height(),available)')&&renderer.includes('layout.draw(page.canvas,scale,group)'));
assert.ok(renderer.includes('add(heading());add(summary());add(metrics())')&&renderer.includes('circles.size==3')&&renderer.includes('pageGroups(layout.blocks.map'));
assert.ok(!renderer.includes('1920')&&!renderer.includes('16:9'));
assert.ok(ui.includes('<ReportIcon name="share" label="Share session link" disabled={busy} onPress={()=>actions.current.confirmShare()}/><ReportIcon name="compare"'));
assert.ok(ui.includes("{text:'Share link',onPress:()=>void shareLink()}")&&ui.includes('await cloud.shareSession(item.id,layout)'));
console.log('PASS: shared session presentation, identical chart preferences, explicit share before compare and portrait PNG/PDF rendering');

// Peaks must start at the true baseline in UI and both native export paths:
assert.ok(charts.includes("base.toFixed(2)+' V'+y(point.max,s.unit)"));
assert.ok(renderer.includes('rule(c,xx,base,xx,py(point.getDouble(3)),co,1.5f)'));
const legacyRenderer=read('native/VisualReport.kt');
assert.ok(legacyRenderer.includes('line(xx,py(0.0,s.unit),xx,py(p.max,s.unit)'));
assert.ok(legacyRenderer.includes('"0,1" to 0xff82b6f2.toInt()')&&legacyRenderer.includes('"7" to 0xffe56680.toInt()'));
console.log('PASS: baseline-anchored peaks and legacy export palette');

assert.ok(!charts.includes('point.max>point.min')&&!renderer.includes('getBoolean("range")')&&!legacyRenderer.includes('if(p.max>p.min)line'));
assert.ok(charts.includes('tooltipPointAt(s,cursor)')&&charts.includes('x(value.sampleAt)')&&charts.includes('readings.get(s.id)'));
assert.ok(!charts.includes('Nearest recorded samples')&&!charts.includes('sampleLabel(')&&charts.includes('tickLabel(cursor)')&&charts.includes("'- (missing)'"));

assert.ok(ui.includes("peakLine={kind==='interval'}")&&charts.includes('peakLine?point.max:point.avg'));
