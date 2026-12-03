const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs');
const {JSDOM}=require('jsdom');
const fragment=fs.readFileSync('src/main/resources/templates/fragments/supplier-inventory.html','utf8');
const script=fs.readFileSync('src/main/resources/static/js/supplier-inventory.js','utf8');
const settle=()=>new Promise(r=>setImmediate(r));
function setup(){
 const dom=new JSDOM(fragment,{url:'http://localhost/app/marketplace-skus',runScripts:'outside-only'}),w=dom.window,d=w.document;
 const dialog=d.querySelector('#supplier-inventory-dialog');Object.assign(dialog.dataset,{originAccount:'account',originStore:'store',canEdit:'true'});
 const csrf=d.querySelector('[data-supplier-csrf]');csrf.value='token';csrf.dataset.header='X-CSRF';
 w.HTMLDialogElement.prototype.showModal=function(){this.open=true};w.HTMLDialogElement.prototype.close=function(){this.open=false};
 let enhanced=0;w.NextAiDialogs={enhance(){enhanced++}};
 const requests=[];w.fetch=(url,options)=>new Promise((resolve,reject)=>requests.push({url,options,reject,resolve:data=>resolve({ok:true,status:200,json:async()=>data}),fail:message=>resolve({ok:false,status:400,json:async()=>({error:message})})}));w.eval(script);
 const trigger=d.createElement('button');d.body.append(trigger);
 const data={scope:{account:'account',store:'store',canEdit:true},mode:'DRY_RUN',shippingTemplate:'Vendor',shippingTemplates:[{name:'Vendor',skuCount:1}],eligibleMembers:[{sku:'exact-SKU',state:'VERIFIED'}],config:{id:'config',paused:false,threshold:50,fixedQuantity:3},members:[{sku:'exact-SKU',state:'ACTIVE'}]};
 return {w,d,dialog,requests,trigger,data,enhanced:()=>enhanced,find:s=>d.querySelector(s)};
}
async function open(x,data=x.data){const pending=x.w.NextAiSupplierInventory.open(x.trigger);x.requests.at(-1).resolve(data);await pending;}
function upload(x){const form=x.d.querySelector('#supplier-upload-form');Object.defineProperty(form.elements.file,'files',{value:[new x.w.File(['data'],'daily.xlsx')]});form.reportValidity=()=>true;x.d.querySelector('#supplier-config-form').reportValidity=()=>true;form.dispatchEvent(new x.w.Event('submit',{cancelable:true}));}
test('marketplace load is read-only, human scoped and has no automatic template choice',async()=>{
 const x=setup();await open(x,{...x.data,shippingTemplate:null,config:null,eligibleMembers:[],members:[]});
 assert.doesNotMatch(x.requests[0].url,/sku=/);assert.equal(x.enhanced(),1);assert.equal(x.d.querySelector('[name=shippingTemplate]').value,'');assert.equal(x.find('[data-supplier-fields]').hidden,true);assert.equal(x.find('[data-supplier-import-section]').hidden,true);assert.equal(x.requests.length,1);x.w.close();
});
test('Virtual Inventory Config contains business controls without technical source plumbing or empty status rows',async()=>{
 const x=setup();await open(x);assert.match(x.d.querySelector('#supplier-inventory-title').textContent,/Virtual Inventory Config/);assert.match(fragment,/Masked qty/);
 for(const field of ['customerReference','distributionCenter','timezone','vendorId','basisVerified','observedAt'])assert.equal(x.d.querySelector('[name="'+field+'"]'),null);
 assert.equal(x.find('[data-supplier-snapshot]').hidden,true);assert.equal(x.find('[data-supplier-mode]').textContent,'Simulated');assert.equal(x.find('[data-supplier-save]'),null);x.w.close();
});
test('explicit selection shows zero-member setup without writing or demanding a separate save',async()=>{
 const x=setup();await open(x,{...x.data,shippingTemplate:null,config:null});const select=x.d.querySelector('[name=shippingTemplate]');select.value='Vendor';select.dispatchEvent(new x.w.Event('change'));assert.match(x.requests[1].url,/shippingTemplate=Vendor/);
 x.requests[1].resolve({...x.data,config:null,eligibleMembers:[],members:[]});await settle();assert.equal(x.find('[data-supplier-no-members]'),null);assert.equal(x.find('[data-supplier-upload]').disabled,false);assert.equal(x.requests.length,2);x.w.close();
});
test('Upload inventory is one scoped request and directly refreshes accepted state',async()=>{
 const x=setup();await open(x,{...x.data,config:null});x.d.querySelector('[name=threshold]').value='50';x.d.querySelector('[name=fixedQuantity]').value='2';upload(x);
 assert.equal(x.requests.length,2);const request=x.requests[1],body=request.options.body;assert.equal(request.url,'/app/supplier-inventory/upload');assert.equal(request.options.headers['X-CSRF'],'token');assert.equal(body.get('shippingTemplate'),'Vendor');assert.equal(body.get('maskedQuantity'),'2');assert.equal(body.get('threshold'),'50');assert.equal(body.get('originStore'),'store');assert.equal(body.has('observedAt'),false);assert.equal(body.has('customerReference'),false);
 request.resolve({state:'ACCEPTED',rowCount:20,matchedSkuCount:4,reviewSkuCount:1});await settle();assert.match(x.requests[2].url,/shippingTemplate=Vendor/);x.requests[2].resolve(x.data);await settle();assert.match(x.find('[data-supplier-feedback]').textContent,/Uploaded 20 vendor inventory rows/);assert.match(x.find('[data-supplier-feedback]').textContent,/Simulated/);assert.equal(x.find('[data-supplier-accept]'),null);assert.equal(x.find('[data-supplier-preview-section]'),null);assert.equal(x.requests.length,3);x.w.close();
});
test('pending zero fences duplicate requests and closing; Resume carries no refill',async()=>{
 const x=setup();await open(x,{...x.data,config:{...x.data.config,paused:true}});x.find('[data-supplier-zero]').click();x.find('[data-supplier-zero]').click();assert.equal(x.requests.length,2);x.dialog.dispatchEvent(new x.w.Event('cancel',{cancelable:true}));assert.equal(x.dialog.open,true);assert.deepEqual(JSON.parse(x.requests[1].options.body),{originAccount:'account',originStore:'store'});x.requests[1].resolve({});await settle();x.requests[2].resolve({...x.data,config:{...x.data.config,paused:true}});await settle();x.find('[data-supplier-resume]').click();assert.equal(x.requests[3].url,'/app/supplier-inventory/configs/config/resume');assert.deepEqual(JSON.parse(x.requests[3].options.body),{originAccount:'account',originStore:'store'});x.requests[3].resolve({});await settle();x.requests[4].resolve(x.data);await settle();x.w.close();
});
test('switching templates clears previous source data immediately and rejects stale scope',async()=>{
 const x=setup();await open(x,{...x.data,lastSnapshot:{timeBasis:'UPLOAD_RECEIPT',uploadedAt:'2026-12-02T18:00:00Z'},shippingTemplates:[{name:'Vendor',skuCount:1},{name:'Other',skuCount:0}]});assert.match(x.find('[data-supplier-snapshot]').textContent,/Uploaded/);assert.match(x.find('[data-supplier-snapshot]').textContent,/Supplier stock time not recorded/);
 const select=x.d.querySelector('[name=shippingTemplate]');select.value='Other';select.dispatchEvent(new x.w.Event('change'));assert.equal(x.find('[data-supplier-snapshot]').textContent,'');assert.equal(x.find('[data-supplier-members]'),null);assert.equal(x.find('[data-supplier-import-section]').hidden,true);x.requests[1].resolve({...x.data,scope:{account:'other',store:'store'}});await settle();assert.match(x.find('[data-supplier-feedback]').textContent,/workspace changed/);assert.equal(x.find('[data-supplier-upload]').disabled,true);x.w.close();
});
test('missing automatic context is one actionable message and blocks unsafe preview',async()=>{
 const x=setup();await open(x,{...x.data,setupError:'The catalogue must identify one KEHE supplier location before this file can be used.'});assert.match(x.find('[data-supplier-feedback]').textContent,/catalogue/);assert.equal(x.find('[data-supplier-upload]').disabled,true);x.w.close();
});
test('virtual history remains a separate safe read-only endpoint',async()=>{
 const x=setup();x.trigger.dataset.itemId='order-line';const pending=x.w.NextAiSupplierInventory.orderHistory(x.trigger);assert.equal(x.requests[0].url,'/app/supplier-inventory/orders/order-line/history');x.requests[0].resolve({events:[{kind:'RECEIPT_HELD',source:'<img src=x onerror=alert(1)>'}]});await pending;assert.match(x.find('[data-supplier-history-events]').textContent,/Receipt held/);assert.equal(x.find('[data-supplier-history-events] img'),null);x.w.close();
});
test('pending upload blocks close and duplicate submissions; failure preserves last valid data and inputs',async()=>{
 const x=setup();await open(x,{...x.data,lastSnapshot:{timeBasis:'UPLOAD_RECEIPT',uploadedAt:'2026-12-02T18:00:00Z'}});const last=x.find('[data-supplier-snapshot]').textContent;x.d.querySelector('[name=fixedQuantity]').value='5';upload(x);assert.equal(x.find('[data-supplier-upload]').textContent,'Uploading…');x.d.querySelector('#supplier-upload-form').dispatchEvent(new x.w.Event('submit',{cancelable:true}));assert.equal(x.requests.length,2);x.dialog.dispatchEvent(new x.w.Event('cancel',{cancelable:true}));assert.equal(x.dialog.open,true);x.requests[1].fail('Row 4: quantity is invalid.');await settle();assert.equal(x.find('[data-supplier-snapshot]').textContent,last);assert.equal(x.d.querySelector('[name=fixedQuantity]').value,'5');assert.equal(x.d.querySelector('#supplier-upload-form').elements.file.files[0].name,'daily.xlsx');assert.equal(x.find('[data-supplier-upload]').disabled,false);assert.match(x.find('[data-supplier-feedback]').textContent,/Row 4/);x.w.close();
});

test('threshold help is inclusive and matching table is absent',()=>{const x=setup();for(const name of ['threshold','fixedQuantity'])assert.equal(x.d.querySelector('[name='+name+']').getAttribute('aria-describedby'),'supplier-threshold-help');assert.match(x.d.getElementById('supplier-threshold-help').textContent,/At or above/);assert.equal(x.find('[data-supplier-members-section]'),null);assert.equal(x.find('[data-table-widget="supplier-members"]'),null);x.w.close();});
test('upload transport failure reports uncertain outcome and preserves inputs',async()=>{const x=setup();await open(x);upload(x);x.requests[1].reject(new TypeError('Failed to fetch'));await settle();assert.equal(x.find('[data-supplier-feedback]').textContent,'Upload could not be completed. Check its status before retrying.');assert.equal(x.d.querySelector('[name=threshold]').value,'50');assert.equal(x.d.querySelector('[name=fixedQuantity]').value,'3');assert.equal(x.d.querySelector('#supplier-upload-form').elements.file.files.length,1);assert.equal(x.find('[data-supplier-upload]').disabled,false);assert.equal(x.requests.length,2);x.w.close();});

test('initial config transport failure stays unconfigured with fields hidden',async()=>{const x=setup();const pending=x.w.NextAiSupplierInventory.open(x.trigger);x.requests[0].reject(new TypeError('Failed to fetch'));await pending;assert.equal(x.find('[data-supplier-feedback]').textContent,'Could not connect. Try again when the application is available.');assert.equal(x.find('[data-supplier-fields]').hidden,true);assert.equal(x.find('[data-supplier-upload]').disabled,true);assert.equal(x.requests.length,1);x.w.close();});
