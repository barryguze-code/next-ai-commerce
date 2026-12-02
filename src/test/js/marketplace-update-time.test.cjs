const {test}=require('node:test'),assert=require('node:assert/strict'),vm=require('node:vm'),fs=require('node:fs');
const context={window:{},document:{querySelectorAll(){return []}},Intl,Date};vm.runInNewContext(fs.readFileSync('src/main/resources/static/js/marketplace-update-time.js','utf8'),context);const format=context.window.NextAiMarketplaceUpdateTime.format;
test('today Pacific omits date even across UTC midnight',()=>assert.equal(format('2026-12-03T01:05:00Z',new Date('2026-12-03T02:00:00Z')),'5:05 PM'));
test('each older timestamp keeps its own date',()=>assert.equal(format('2026-11-21T01:05:00Z',new Date('2026-12-03T02:00:00Z')),'11/20/26 · 5:05 PM'));
test('summer uses Pacific daylight time',()=>assert.equal(format('2026-07-02T19:30:00Z',new Date('2026-07-02T20:00:00Z')),'12:30 PM'));
test('winter uses Pacific standard time',()=>assert.equal(format('2026-12-02T19:30:00Z',new Date('2026-12-02T20:00:00Z')),'11:30 AM'));
test('unknown or malformed time never fabricates an update',()=>{assert.equal(format(null),null);assert.equal(format('not-a-date'),null);});
