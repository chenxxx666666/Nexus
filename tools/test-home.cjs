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
      scan: () => opens.push('scan'), migrateHistory() {}};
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
  assert.equal(await page.locator('#sheet h2').textContent(), 'Nexus');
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
  await page.locator('.suggestion').nth(1).tap();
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
    await gestures(browser);
    await history(browser);
    assert.deepEqual(errors, []);
  } finally { await browser.close(); }
})().catch(e => { console.error(e, errors); process.exitCode = 1; });
