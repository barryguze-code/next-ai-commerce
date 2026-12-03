const {test}=require('node:test'),assert=require('node:assert/strict'),{chromium}=require('playwright');
const markup='<table class="sku-table"><thead><tr><th data-column="product-details">Product</th><th data-column="available">Available</th></tr></thead><tbody><tr><td><details class="sku-family" data-family-url="/family?account=A&store=S&sku=P"><summary>Associated child variations</summary></details></td></tr></tbody></table>';
const body='<div class="sku-family-body"><table class="sku-family-table"><thead><tr></tr></thead><tbody><tr><td data-column="product-details">Exact child</td><td data-column="available">3</td></tr></tbody></table></div>';
async function fixture(fn){const browser=await chromium.launch({headless:true});try{const page=await browser.newPage();await page.setContent(markup);await page.evaluate(()=>{window.calls=[];window.NextAiMarketplaceRows={enhance:()=>window.enhanced=(window.enhanced||0)+1};window.fetch=(url,options)=>new Promise(resolve=>window.calls.push({url,options,resolve}));});await page.addScriptTag({path:'src/main/resources/static/js/marketplace-sku-families.js'});await fn(page);}finally{await browser.close();}}
async function resolve(page,ok=true){await page.evaluate(({body,ok})=>window.calls.at(-1).resolve({ok,redirected:false,text:async()=>body}),{body,ok});}
test('families load only on disclosure, coalesce, preserve collapsed state and initialize once',()=>fixture(async page=>{
 assert.equal(await page.evaluate(()=>calls.length),0);await page.locator('summary').click();await page.waitForFunction(()=>calls.length===1);
 assert.equal(await page.locator('[data-family-disclosure]').getAttribute('aria-busy'),'true');await page.locator('summary').click();await resolve(page);await page.waitForFunction(()=>window.enhanced===1);
 assert.equal(await page.locator('[data-family-disclosure]').isVisible(),false);await page.locator('summary').click();assert.equal(await page.evaluate(()=>calls.length),1);assert.equal(await page.locator('.sku-family-table tbody').textContent(),'Exact child3');assert.equal(await page.evaluate(()=>enhanced),1);
 assert.equal(await page.evaluate(()=>calls[0].options.cache),'no-store');
}));
test('changed family scope cannot insert a late response',()=>fixture(async page=>{
 await page.locator('summary').click();await page.waitForFunction(()=>calls.length===1);await page.locator('details').evaluate(e=>e.dataset.familyUrl='/family?account=B&store=T&sku=P');await resolve(page);await page.waitForFunction(()=>!document.querySelector('[data-family-disclosure]').hasAttribute('aria-busy'));assert.equal(await page.locator('.sku-family-table').count(),0);assert.equal(await page.evaluate(()=>window.enhanced||0),0);
}));
test('failed loads remain closable and retry on reopening',()=>fixture(async page=>{
 await page.locator('summary').click();await page.waitForFunction(()=>calls.length===1);await resolve(page,false);await page.getByText('Unable to load variations. Close and reopen to retry.').waitFor();await page.locator('summary').click();await page.locator('summary').click();await page.waitForFunction(()=>calls.length===2);await resolve(page);await page.waitForFunction(()=>window.enhanced===1);
}));
