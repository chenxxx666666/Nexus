// Run with Node and Playwright. Set BROWSER_PATH to use an existing Chromium browser.
const {chromium} = require('playwright');
const assert = require('node:assert/strict');
const path = require('node:path');
const {pathToFileURL} = require('node:url');
const url = pathToFileURL(path.resolve(__dirname, '../app/index.html')).href;
const errors = [];

async function home(browser, width, height, dark, reduced, native) {
  const page = await browser.newPage({isMobile: true, hasTouch: true, viewport: {width, height},
    colorScheme: dark ? 'dark' : 'light', reducedMotion: reduced ? 'reduce' : 'no-preference'});
  page.setDefaultTimeout(3500);
  page.on('pageerror', e => errors.push(e.message));
  if (native) await page.addInitScript(() => {
    window.opens = [];
    window.NexusBridge = {openInBrowser: u => opens.push(u), openBrowserPanel: p => opens.push(p),
      scan: () => opens.push('scan'), checkUpdates: () => opens.push('update'), migrateHistory() {}};
  });
  await page.goto(url);
  await page.waitForFunction(() => document.getAnimations().length === 0);
  assert.equal(await page.evaluate(() => document.documentElement.scrollWidth), width);
  assert.equal(await page.locator('html').getAttribute('data-theme'), dark ? 'dark' : 'light');
  assert.equal(await page.locator('.tile-link').count(), 14);
  assert.equal(await page.evaluate(() => document.getAnimations().length), 0);
  return page;
}

async function gestures(browser) {
  const page = await home(browser, 390, 844, false, false, true);
  const cdp = await page.context().newCDPSession(page);
  const touch = (type, x, y) => cdp.send('Input.dispatchTouchEvent', {type: 'touch' + type,
    touchPoints: x === undefined ? [] : [{x, y, id: 1}]});
  const cards = page.locator('.tile-link');
  const labels = () => page.locator('.tile-link .tile-label').allTextContents();
  const before = await labels();
  const a = await cards.first().boundingBox(), b = await cards.nth(2).boundingBox();
  const ax = a.x + a.width / 2, ay = a.y + a.height / 2;
  await touch('Start', ax, ay);
  await page.waitForSelector('.tile.is-dragging');
  for (let i = 1; i <= 6; i++) await touch('Move', ax + (b.x - a.x) * i / 6, ay);
  await touch('End');
  await page.waitForTimeout(300);
  const after = [before[1], before[2], before[0], ...before.slice(3)];
  assert.deepEqual(await labels(), after);
  assert.deepEqual(await page.evaluate(() => opens), []);
  assert.equal(await page.evaluate(() => document.getAnimations().length), 0);
  await touch('Start', ax, ay);
  await page.waitForSelector('.tile.is-dragging');
  await touch('Move', ax + 100, ay);
  await touch('Cancel');
  await page.waitForTimeout(300);
  assert.deepEqual(await labels(), after);
  await page.locator('.tile-del').first().tap();
  assert.equal(await cards.count(), 13);
  await page.locator('#toast button').tap();
  assert.deepEqual(await labels(), after);
  await page.reload();
  await page.waitForTimeout(400);
  assert.deepEqual(await labels(), after);
  console.log('PASS long press, one-gesture reorder, cancel, delete, undo and persistence');

  await page.tap('.tile-add');
  assert.equal(await page.evaluate(() => document.activeElement.tagName), 'INPUT');
  await page.keyboard.press('Escape');
  await page.waitForTimeout(380);
  assert.equal(await page.evaluate(() => sheet.contains(document.activeElement)), false);
  await page.tap('.tile-add');
  await page.locator('.field input').first().fill('Example');
  await page.locator('.field input').last().fill('example.com');
  await page.tap('#sheet .btn-primary');
  assert.equal((await labels()).at(-1), 'Example');
  await page.tap('#editBtn');
  await cards.last().tap();
  await page.locator('.field input').first().fill('Test');
  await page.tap('#sheet .btn-primary');
  assert.equal((await labels()).at(-1), 'Test');
  await page.tap('#editDone');
  await page.tap('#moreBtn');
  await page.getByText('主题', {exact:true}).tap();
  await page.getByText('深色', {exact:true}).tap();
  assert.equal(await page.locator('html').getAttribute('data-theme'), 'dark');
  assert.equal(await page.evaluate(() => window.__nexusBack()), '1');
  assert.equal(await page.locator('#sheet > :last-child h2').textContent(), '首页设置');
  for (const distance of [16, 154]) {
    await page.waitForTimeout(320);
    const handle = await page.locator('.sheet-handle').boundingBox();
    await touch('Start', 190, handle.y + 14);
    await touch('Move', 190, handle.y + 14 + distance);
    await page.waitForTimeout(60);
    await touch('End');
    assert.equal(await page.locator('#sheet.open').count(), distance < 20 ? 1 : 0);
  }
  await page.locator('#sheet').waitFor({state:'hidden'});
  await page.tap('#historyBtn');
  await page.tap('#browserMenuEntry');
  await page.tap('#scanBtn');
  await page.tap('[data-engine=bing]');
  await page.fill('#searchInput', 'hello world');
  await page.tap('.search-go');
  const opens = await page.evaluate(() => window.opens);
  assert.deepEqual(opens.slice(0,3), ['history','menu','scan']);
  assert.match(opens[3], /bing.*hello%20world/);
  console.log('PASS form, rapid exit, theme, nested back, swipe, bridge dispatch and search');

  await page.fill('#searchInput', 'henu');
  assert.equal(await page.locator('.suggestion').count(), 3);
  await page.locator('.suggestion').first().tap();
  assert.equal(await page.evaluate(() => opens.at(-1)), 'https://xk.henu.edu.cn/');
  await page.fill('#searchInput', 'github');
  await page.keyboard.press('ArrowDown');
  await page.keyboard.press('Enter');
  assert.equal(await page.evaluate(() => opens.at(-1)), 'https://github.com/');
  await page.tap('#clearSearch');
  assert.equal(await page.locator('#searchInput').inputValue(), '');
  await page.tap('#moreBtn');
  await page.getByRole('switch', {name:'紧凑布局'}).tap();
  await page.getByRole('switch', {name:'减少首页动效'}).tap();
  await page.reload();
  assert.equal(await page.locator('html.compact.less-motion').count(), 1);
  assert.equal(await page.evaluate(() => document.getAnimations().length), 0);
  assert.equal((await page.locator('.tile').first().boundingBox()).height, 66);
  console.log('PASS local shortcut suggestions, keyboard selection, compact mode and motion preference');

  await page.evaluate(() => localStorage.setItem('nexus.shortcuts.v1', JSON.stringify(
    Array.from({length:80}, (_,i) => ({name:'Long name '+i, url:'https://example.com/'+i})))));
  await page.reload();
  await page.waitForTimeout(400);
  await touch('Start', ax, ay);
  for (let i = 1; i <= 8; i++) await touch('Move', ax, ay - 28 * i);
  await touch('End');
  await page.waitForFunction(() => document.querySelector('main').scrollTop > 0);
  assert.equal(await page.locator('.grid.editing').count(), 0);
  await page.close();
  console.log('PASS normal vertical scroll over 80 shortcuts');
}

async function clockAndTones(browser) {
  const page = await home(browser, 320, 568, false, true, true);
  await page.clock.setFixedTime(new Date(2026, 11, 12, 18, 41));
  await page.reload();
  assert.equal(await page.locator('.clock-main').textContent(), '18:41');
  assert.equal(await page.locator('#dateText').textContent(), '2026年12月12日 星期六');
  await page.clock.setFixedTime(new Date(2026, 11, 13, 0, 5));
  await page.evaluate(() => document.dispatchEvent(new Event('visibilitychange')));
  assert.equal(await page.locator('.clock-main').textContent(), '00:05');
  assert.equal(await page.locator('#dateText').getAttribute('datetime'), '2026-12-13');
  console.log('PASS reference time, zero padding and date rollover on resume');

  const first = page.locator('.tile').first();
  const stored = () => page.evaluate(() => JSON.parse(localStorage.getItem('nexus.shortcuts.v1')));
  const pick = label => page.getByText(label, {exact: true}).tap();
  const save = () => page.tap('#sheet .btn-primary');
  const preview = page.locator('.editor-title .tile-icon');
  const openFirst = () => first.locator('.tile-link').tap();
  assert.equal(await first.getAttribute('data-tone'), 'blue');
  await page.tap('#editBtn');
  await openFirst();
  assert.ok(await page.getByRole('radio', {name:'自动'}).isChecked());
  for (const [label, tone] of [['红色','rose'], ['黑色','slate'], ['蓝色','blue'], ['橙色','amber']]) {
    await pick(label);
    assert.ok(await page.getByRole('radio', {name:label}).isChecked());
    assert.equal(await preview.getAttribute('data-tone'), tone);
  }
  await pick('取消');
  assert.equal(await first.getAttribute('data-tone'), 'blue');
  await openFirst();
  await pick('橙色');
  await save();
  assert.equal(await first.getAttribute('data-tone'), 'amber');
  assert.equal((await stored())[0].tone, 'amber');
  await first.locator('.tile-del').tap();
  await page.tap('#toast button');
  assert.equal(await first.getAttribute('data-tone'), 'amber');
  await page.reload();
  await page.emulateMedia({colorScheme:'dark'});
  await page.waitForSelector('html[data-theme=dark]');
  await page.tap('#editBtn');
  await openFirst();
  assert.ok(await page.getByRole('radio', {name:'橙色'}).isChecked());
  await page.getByLabel('名称').fill('新名字');
  await page.getByLabel('网址', {exact:true}).fill('github.com/test');
  assert.equal(await preview.textContent(), '新');
  await save();
  assert.equal(await first.getAttribute('data-tone'), 'amber');
  await openFirst();
  await pick('自动');
  assert.equal(await preview.getAttribute('data-tone'), 'slate');
  await save();
  assert.equal(await first.getAttribute('data-tone'), 'slate');
  assert.equal((await stored())[0].tone, undefined);
  await page.tap('#editDone');
  await page.tap('.tile-add');
  await page.getByLabel('名称').fill('Test');
  await page.getByLabel('网址', {exact:true}).fill('github.com/another');
  await pick('蓝色');
  await save();
  assert.equal((await stored()).at(-1).tone, 'blue');
  console.log('PASS four colors, live preview, cancel, save, undo, reload, edit, automatic and add');

  await page.tap('#moreBtn');
  await pick('备份与恢复');
  const backup = JSON.parse(Buffer.from(await page.locator('.backup-area').inputValue(), 'base64').toString());
  assert.equal(backup.shortcuts.at(-1).tone, 'blue');
  backup.shortcuts[1].tone = 'unknown';
  await page.evaluate(code => {
    Object.defineProperty(navigator, 'clipboard', {value: {readText: async () => code}});
    localStorage.removeItem('nexus.shortcuts.v1');
  }, Buffer.from(JSON.stringify(backup)).toString('base64'));
  page.once('dialog', dialog => dialog.accept());
  await pick('从剪贴板恢复');
  await page.waitForSelector('#sheet', {state:'hidden'});
  const restored = await stored();
  assert.equal(restored.at(-1).tone, 'blue');
  assert.equal(restored[0].tone, undefined);
  assert.equal(restored[1].tone, undefined);
  await page.reload();
  assert.equal(await page.locator('.tile[data-url="https://github.com/another"]').getAttribute('data-tone'), 'blue');
  await page.close();
  console.log('PASS shortcut color backup, restore and legacy or unknown tone fallback');
}

async function defaultLayout(browser) {
  const page = await home(browser, 360, 768, false, true, true);
  const expected = ['DeepSeek','B站','MCHOSE','Nowcoder','Zhihuishu','GitHub','Luogu','LittleSkin',
    'Chaoxing','HENU XK','HENU','LeetCode','HENU Kit','WE Learn'];
  const cards = page.locator('.tile:not(.tile-add)');
  const verify = async () => {
    assert.deepEqual(await cards.locator('.tile-label').allTextContents(), expected);
    assert.deepEqual(await cards.evaluateAll(els => els.map(el => el.dataset.tone)),
      expected.map((_, i) => ['blue','rose','amber','slate'][i % 4]));
  };
  await verify();
  const initial = await page.evaluate(() => JSON.parse(localStorage.getItem('nexus.shortcuts.v1')));
  const old = ['B站','DeepSeek','GitHub','MCHOSE','LittleSkin','HENU','HENU XK','HENU Kit',
    'WE Learn','Luogu','Chaoxing','Zhihuishu','Nowcoder','LeetCode'].map(name =>
      ({name, url: initial.find(x => x.name === name).url}));
  const seed = async list => {
    await page.evaluate(data => {
      localStorage.clear();
      localStorage.setItem('nexus.shortcuts.v1', JSON.stringify(data));
    }, list);
    await page.reload();
  };
  await seed(old);
  await verify();
  old[1].tone = 'slate';
  await seed(old);
  assert.deepEqual(await page.evaluate(() => JSON.parse(localStorage.getItem('nexus.shortcuts.v1'))), old);
  await page.tap('#moreBtn');
  page.once('dialog', dialog => dialog.accept());
  await page.getByText('恢复默认快捷方式', {exact:true}).tap();
  await page.reload();
  await verify();
  await page.close();
  console.log('PASS 14 default names and colors, clean upgrade, preserving edits and reset');
}

async function viewportFit(browser) {
  const page = await home(browser, 360, 768, false, true, true);
  const cdp = await page.context().newCDPSession(page);
  const swipeUp = async () => {
    for (let y = 560; y >= 380; y -= 30) {
      await cdp.send('Input.dispatchTouchEvent', {type: y === 560 ? 'touchStart' : 'touchMove',
        touchPoints: [{x: 140, y, id: 1}]});
    }
    await cdp.send('Input.dispatchTouchEvent', {type:'touchEnd', touchPoints:[]});
  };
  const main = page.locator('main');
  const overflow = () => main.evaluate(m => m.scrollHeight - m.clientHeight);
  for (const [width, height] of [[320,568],[360,640],[360,701],[360,761],[390,844],[412,915],[360,768]]) {
    await page.setViewportSize({width,height});
    assert.equal(await overflow(), 0, `four rows at ${width}x${height}`);
    const add = await page.locator('.tile-add').boundingBox();
    const fab = await page.locator('#browserMenuEntry').boundingBox();
    assert.ok(add.y + add.height < height && (fab.y < add.y || fab.y > add.y + add.height));
  }
  await swipeUp();
  assert.equal(await main.evaluate(m => m.scrollTop), 0);
  await page.evaluate(() => { window.__nexusHomeTheme(true); window.__nexusHomeEngine(true); });
  assert.equal(await page.locator('html').getAttribute('data-theme'), 'dark');
  assert.equal(await page.locator('.engine-switch').getAttribute('data-active'), 'bing');
  await page.evaluate(() => localStorage.setItem('nexus.shortcuts.v1', JSON.stringify(
    Array.from({length:19}, (_,i) => ({name:'Item '+i, url:'https://example.com/'+i})))));
  await page.reload();
  assert.ok(await overflow() > 0);
  await swipeUp();
  await page.waitForFunction(() => document.querySelector('main').scrollTop > 0);
  await main.evaluate(m => m.scrollTop = m.scrollHeight);
  const add = await page.locator('.tile-add').boundingBox();
  assert.ok(add.y + add.height < (await page.locator('#browserMenuEntry').boundingBox()).y);
  await page.setViewportSize({width:412,height:915});
  assert.equal(await overflow(), 0);
  assert.equal(await main.evaluate(m => m.scrollTop), 0);
  await page.close();
  console.log('PASS four fixed rows, five-row overflow and resize, menu clearance, live native settings');
}

async function keyboard(browser) {
  for (const [width,height] of [[360,768],[320,568],[412,915]]) {
    const page = await home(browser,width,height,false,true,true);
    const measure = () => page.evaluate(() => ['.clock','.tile','.tile-icon','#searchForm','.topbar'].map(s => {
      const r = document.querySelector(s).getBoundingClientRect();
      return [r.width,r.height,r.x];
    }));
    const initial = await measure();
    for (let i=0; i<2; i++) {
      await page.focus('#searchInput');
      for (const h of [height-35, height-126, Math.floor(height*.56)]) {
        await page.setViewportSize({width,height:h});
        await page.waitForFunction(h => document.documentElement.style.getPropertyValue('--ime')===h+'px',height-h);
        assert.deepEqual(await measure(), initial);
      }
      assert.equal(await page.evaluate(() => __nexusHomeIdle()),false);
      await page.fill('#searchInput','henu');
      await page.waitForFunction(() => suggestions.getBoundingClientRect().bottom <= innerHeight);
      assert.equal(await page.locator('.suggestion').count(),3);
      if (width >= 360) assert.equal(await page.locator('main').evaluate(m => m.scrollTop),0);
      await page.keyboard.press('ArrowUp');
      await page.waitForFunction(() => document.querySelector('[aria-selected=true]').getBoundingClientRect().bottom <= innerHeight);
      await page.fill('#searchInput','');
      await page.locator('#searchInput').blur();
      await page.setViewportSize({width,height:height-100});
      await page.waitForFunction(() => document.documentElement.style.getPropertyValue('--ime')==='100px');
      assert.deepEqual(await measure(),initial);
      await page.setViewportSize({width,height});
      await page.waitForFunction(() => __nexusHomeIdle());
      assert.deepEqual(await measure(),initial);
      assert.equal(await page.locator('main').evaluate(m => m.scrollTop),0);
    }
    await page.getByRole('button',{name:'首页设置'}).tap();
    await page.getByText('检查更新',{exact:true}).tap();
    await page.getByRole('button',{name:'浏览器菜单'}).tap();
    assert.deepEqual(await page.evaluate(() => opens),['update','menu']);
    await page.close();
  }
  console.log('PASS repeated keyboard resize, stable geometry, suggestion clearance, separate settings and menu');
}

async function history(browser) {
  const page = await home(browser, 320, 568, true, true, false);
  await page.evaluate(() => localStorage.setItem('nexus.history.v1', JSON.stringify(
    Array.from({length:500}, (_,i) => ({title:'Entry '+i, url:'https://example.com/'+i, timestamp:Date.now()-i*1000})))));
  await page.reload();
  await page.tap('#historyBtn');
  assert.equal(await page.locator('.h-item').count(), 24);
  assert.equal(await page.evaluate(() => document.getAnimations().length), 0);
  await page.locator('.h-list').evaluate(el => el.scrollTop = el.scrollHeight);
  await page.waitForSelector('.h-item:nth-child(48)');
  await page.locator('.h-del').nth(22).tap();
  assert.equal(await page.locator('.h-item').count(), 47);
  assert.ok(await page.locator('.h-list').evaluate(el => el.scrollTop > 0));
  assert.equal(await page.evaluate(() => JSON.parse(localStorage.getItem('nexus.history.v1')).length), 499);
  await page.tap('.sheet-handle');
  await page.tap('#editBtn');
  assert.equal(await page.evaluate(() => document.getAnimations().length), 0);
  await page.close();
  console.log('PASS reduced motion, 500-entry history paging, delete without losing scroll');
}

(async () => {
  const browser = await chromium.launch({executablePath: process.env.BROWSER_PATH});
  try {
    await defaultLayout(browser);
    await viewportFit(browser);
    await keyboard(browser);
    await gestures(browser);
    await history(browser);
    await clockAndTones(browser);
    assert.deepEqual(errors, []);
  } finally { await browser.close(); }
})().catch(e => { console.error(e, errors); process.exitCode = 1; });
