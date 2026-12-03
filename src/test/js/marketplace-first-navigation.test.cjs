const {test}=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm');
const source=fs.readFileSync('src/main/resources/static/js/table-data-tools.js','utf8');
test('Marketplace server page is not loaded a second time to reconcile the saved row count',()=>{
 const start=source.indexOf('    if(hasPreference&&size!==preferredSize'),end=source.indexOf('    const summary=',start);assert.ok(start>0&&end>start);
 const navigations=[];vm.runInNewContext("(()=>{"+source.slice(start,end)+"})()",{hasPreference:true,size:25,preferredSize:50,root:{dataset:{tableWidget:'marketplace-skus'}},URL,location:{href:'http://local.test/app/marketplace-skus',replace:url=>navigations.push(String(url))}});
 assert.deepEqual(navigations,[]);
});
