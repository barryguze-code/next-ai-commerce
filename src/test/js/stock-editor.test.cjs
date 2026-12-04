const {test}=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const path=require('node:path');
const {chromium}=require('playwright');
const root=path.resolve('src/main/resources');
const fragment=fs.readFileSync(path.join(root,'templates/fragments/stock-editor.html'),'utf8').replace(/<script[^>]*>[\s\S]*?<\/script>/g,'');
const options={items:[{id:'item-a',name:'Ginger',itemCode:'381005',expirationRequired:true,defaultLocationId:'main'},{id:'item-b',name:'Turmeric',expirationRequired:false,defaultLocationId:'main'}],locations:[{id:'main',code:'MAIN',name:'Main storage',status:'ACTIVE'}]};
test('shared editor supports zero stock, explicit expiration, component selection and CSRF',async()=>{
  const browser=await chromium.launch({headless:true,...(process.env.TEST_BROWSER_CHANNEL?{channel:process.env.TEST_BROWSER_CHANNEL}:{})});
  try{
    const page=await browser.newPage();let submitted;
    await page.route('**/*',async route=>{
      const url=new URL(route.request().url());
      if(url.pathname==='/app/inventory/adjustment-options')return route.fulfill({json:options});
      if(url.pathname==='/app/inventory/adjustment-positions')return route.fulfill({json:[]});
      if(url.pathname==='/app/inventory/adjustments/inline'){submitted=new URLSearchParams(route.request().postData());return route.fulfill({json:{message:'Saved'}})}
      return route.fulfill({contentType:'text/html',body:fragment});
    });
    await page.goto('http://stock.test/');
    await page.locator('#stock-editor form').evaluate(form=>{const input=document.createElement('input');input.type='hidden';input.name='_csrf';input.value='fixture-token';form.append(input)});
    await page.evaluate(()=>window.NextAiInventoryTable={refresh:async()=>{window.inventoryRefreshed=true}});
    await page.addScriptTag({path:path.join(root,'static/js/stock-editor.js')});
    await page.evaluate(()=>openSharedInventoryAdjustment({dataset:{item:'item-a'}}));
    await page.getByRole('button',{name:'Save adjustment',exact:true}).waitFor();
    await page.locator('[name=amount]').fill('6');
    await page.locator('[name=expirationDate]').fill('2027-01-16');
    assert.match(await page.locator('[data-stock-balance]').textContent(),/0 on hand/);
    await page.getByRole('button',{name:'Save adjustment',exact:true}).click();
    await page.waitForFunction(()=>!document.getElementById('stock-editor').open);
    assert.equal(await page.evaluate(()=>window.inventoryRefreshed),true);
    assert.equal(submitted.get('itemId'),'item-a');assert.equal(submitted.get('quantityChange'),'6');
    assert.equal(submitted.get('expirationDate'),'2027-01-16');assert.equal(submitted.get('_csrf'),'fixture-token');
    assert.equal(await page.locator('#stock-editor').evaluate(d=>d.open),false);
  }finally{await browser.close()}
});

test('manual receiving creates a document and never posts an uninvoiced receipt',async()=>{
 const browser=await chromium.launch({headless:true});try{
  const page=await browser.newPage();let posted,receiptPosts=0;
  const manual=fs.readFileSync(path.join(root,'templates/fragments/manual-packing-list.html'),'utf8');
  await page.route('**/*',route=>{const url=new URL(route.request().url());
   if(url.pathname==='/app/catalog/product-search')return route.fulfill({json:[{id:'item-a',name:'Ginger',accountSku:'381005'}]});
   if(url.pathname==='/app/receiving/manual-options')return route.fulfill({json:{items:url.searchParams.has('itemIds')?[{id:'item-a',name:'Ginger',sku:'381005',caseConfirmed:false}]:[],vendors:[{id:'vendor',name:'Vendor'}],warehouses:[{id:'tx',name:'TX',activeLocationCount:1}],singleWarehouseId:'tx'}});
   if(url.pathname==='/app/receiving/manual-packing-list'){posted=route.request().postDataJSON();return route.fulfill({status:400,json:{message:'Fixture stops before saving document.'}});}
   if(url.pathname.includes('/receipts')){receiptPosts++;return route.fulfill({status:410,json:{message:'Use packing list'}});}
   return route.fulfill({contentType:'text/html',body:fragment+manual});
  });
  await page.goto('https://stock.test/');
  for(const file of ['case-unit-fields.js','manual-packing-list.js','stock-editor.js'])await page.addScriptTag({path:path.join(root,'static/js/'+file)});
  await page.evaluate(()=>openSharedInventoryReceipt());
  await page.locator('[data-manual-search]').fill('381005');await page.getByRole('option',{name:/Ginger.*381005/}).click();
  await page.locator('[data-manual-vendor-info]').filter({hasText:'Vendor · Vendor'}).waitFor();assert.equal(await page.locator('[data-manual-vendor]').inputValue(),'vendor');await page.waitForFunction(()=>!document.querySelector('[data-manual-packing-form]').hasAttribute('aria-busy'));
  await page.locator('[data-manual-lines] [data-case-unit=each]').fill('24');
  assert.deepEqual(await page.locator('[data-manual-packing-form]').evaluate(f=>[...f.elements].filter(e=>e.willValidate&&!e.checkValidity()).map(e=>({name:e.outerHTML,message:e.validationMessage}))),[]);
  await page.getByRole('button',{name:'Create packing list',exact:true}).click();await page.getByText('Fixture stops before saving document.').waitFor();
  assert.equal(posted.lines[0].quantity,24);assert.equal(posted.warehouseId,'tx');assert.equal(posted.reference,undefined);assert.equal(posted.lines[0].unit,'EA');assert.equal(receiptPosts,0);assert.equal(await page.locator('#stock-editor').evaluate(d=>d.open),false);
 }finally{await browser.close()}
});

test('zero-stock catalogue result opens item movement history from its title',async()=>{
  const browser=await chromium.launch({headless:true,...(process.env.TEST_BROWSER_CHANNEL?{channel:process.env.TEST_BROWSER_CHANNEL}:{})});
  try{
    const page=await browser.newPage();
    await page.route('**/*',async route=>{
      const url=new URL(route.request().url());
      if(url.pathname==='/app/catalog/product-search')return route.fulfill({json:[{id:'item-a',name:'Cheese Farmer',vendorItemCode:'789826'}]});
      return route.fulfill({contentType:'text/html',body:fragment+'<input id="inventory-search"><table class="available-inventory-table"><thead><tr>'+Array(8).fill('<th></th>').join('')+'</tr></thead><tbody></tbody></table>'});
    });
    await page.goto('http://stock.test/');
    await page.evaluate(()=>window.NextAiInventoryTable={refresh:async()=>{window.inventoryRefreshed=true}});
    await page.addScriptTag({path:path.join(root,'static/js/stock-editor.js')});
    await page.evaluate(()=>{window.openInventoryHistory=row=>window.__openedItem=row.dataset.item});
    await page.addScriptTag({path:path.join(root,'static/js/stock-entry-points.js')});
    await page.locator('#inventory-search').fill('789826');
    const title=page.getByRole('button',{name:'Open inventory details for Cheese Farmer'});
    await title.click();
    assert.equal(await page.evaluate(()=>window.__openedItem),'item-a');
  }finally{await browser.close()}
});
