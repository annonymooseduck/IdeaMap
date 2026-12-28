const fs=require('fs'),path=require('path'),http=require('http'),assert=require('assert/strict');
const {chromium}=require('playwright');
const root=path.resolve(__dirname,'../app/src/main/assets/mindmap');
const allowed=new Set(['index.html','map.css','map.js','layouts.js','vendor/d3.min.js','vendor/markmap-lib.js','vendor/markmap-view.js','vendor/mermaid.min.js']);
const server=http.createServer((req,res)=>{const name=req.url.slice(1);if(!allowed.has(name)){res.writeHead(403);return res.end();}res.setHeader('Content-Type',name.endsWith('.js')?'application/javascript':name.endsWith('.css')?'text/css':'text/html');res.end(fs.readFileSync(path.join(root,name)));});
(async()=>{
 await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));const origin='http://127.0.0.1:'+server.address().port;
 const browser=await chromium.launch({channel:'msedge',headless:true});
 try {
  const page=await browser.newPage({viewport:{width:390,height:740},hasTouch:true});const requests=[],errors=[];
  await page.addInitScript(()=>{window.savedViews=[];window.IdeaMapViewPrefs={save:json=>window.savedViews.push(JSON.parse(json))};});
  await page.route('**/*',route=>{requests.push(route.request().url());return route.request().url().startsWith(origin+'/')?route.continue():route.abort();});page.on('pageerror',e=>errors.push(String(e)));page.on('console',message=>{if(message.type()==='error')errors.push(message.text());});
  await page.goto(origin+'/index.html');assert.equal(await page.locator('#layout').isDisabled(),true);assert.equal(await page.locator('#suggested').count(),0);
  const bad='</script><img src="https://example.com/leak" onerror="window.ideaMapInjected=true"> Café 🌱 [PERSON_1]';
  const nodes=[{id:'constructor',label:'Garden',tier:0,parent_id:null},{id:'pros',label:'Reused wood',tier:1,parent_id:'constructor'},{id:'cons',label:'Maintenance',tier:1,parent_id:'constructor'},{id:'__proto__',label:bad,tier:2,parent_id:'pros'}].map(n=>({...n,detail:'Detail '+n.label,tags:[],source_quote:n.label}));
  const data={source:nodes.map(n=>n.label).join('\n'),map:{title:'Local layouts',summary:'A fictional comparison',nodes,cross_links:[{from:'pros',to:'cons',relation:'requires care',confidence:'low'}],gaps:[{about_node:'cons',question:'Who maintains it?'}],suggested_layout:'outline'}};
  const encoded=Buffer.from(JSON.stringify(data)).toString('base64');await page.evaluate(s=>window.ideaMap.loadBase64(s),encoded);
  const original=JSON.stringify(data.map);
  await page.context().setOffline(true);
  for(const layout of ['outline','pros_cons','tiers','timeline','flowchart','graph','mind_map']) {
   await page.locator('#layout').selectOption(layout);
   if(['flowchart','graph'].includes(layout)) {
    await page.waitForFunction(()=>document.querySelectorAll('#alternate svg g.node').length===4,{},{timeout:20000});
    assert.match(await page.locator('#alternate svg').textContent(),/requires care/);assert.equal(await page.locator('#alternate svg g.node').last().locator('text').textContent(),bad);assert.equal(await page.locator('#map').isVisible(),false);
    await page.locator('#alternate svg g.node').first().click();await page.locator('#hide-details').click();await page.locator('#alternate svg g.node').first().press('Enter');
   } else if(layout!=='mind_map') await page.locator('#alternate button.node-label').first().click();
   if(layout!=='mind_map'){assert.equal(await page.locator('#detail').isVisible(),true,layout+' '+JSON.stringify(await page.locator('#alternate svg g.node').evaluateAll(nodes=>nodes.map(n=>({id:n.id,data:n.getAttribute('data-id')})))));await page.locator('#hide-details').click();}
   assert.equal(await page.locator('img,iframe').count(),0);assert.equal(await page.evaluate(()=>window.ideaMapInjected),undefined);
   assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth>innerWidth),false);
   if(process.env.IDEAMAP_SCREENSHOTS_DIR)await page.screenshot({path:path.join(process.env.IDEAMAP_SCREENSHOTS_DIR,'layout-'+layout+'.png')});
  }
  await page.locator('#layout').selectOption('pros_cons');
  await page.locator('[data-node-id="pros"] select').selectOption('pro');assert.equal(await page.locator('[data-group="pro"] [data-node-id="pros"]').count(),1);
  await page.locator('#layout').selectOption('tiers');await page.locator('#tier-editor summary').click();await page.locator('#tier-names').fill('Problem\nCauses\nSolutions');await page.locator('#apply-tiers').click();await page.locator('[data-node-id="cons"] select').selectOption('2');
  const saved=await page.evaluate(()=>window.ideaMap.viewState());assert.deepEqual(saved.tiers,['Problem','Causes','Solutions']);assert.equal(saved.groups.pros,'pro');assert.equal(saved.assignments.cons,2);
  await page.evaluate(([s,p])=>window.ideaMap.loadBase64(s,JSON.stringify(p)),[encoded,saved]);assert.equal(await page.locator('#layout').inputValue(),'tiers');assert.equal(await page.locator('[data-group="2"] [data-node-id="cons"]').count(),1);
  await page.locator('#layout').selectOption('outline');assert.equal(await page.locator('#layout').inputValue(),'outline');await page.locator('#collapse').click();assert.equal(await page.locator('#alternate details[open]').count(),0);await page.locator('#expand').click();assert.ok(await page.locator('#alternate details[open]').count()>0);
  await page.setViewportSize({width:740,height:330});assert.ok((await page.locator('main').boundingBox()).height>=240);assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth>innerWidth),false);
  await page.locator('#layout').selectOption('flowchart');await page.waitForFunction(()=>document.querySelectorAll('#alternate svg g.node').length===4);assert.ok((await page.locator('main').boundingBox()).height>=240);
  assert.deepEqual(errors,[]);assert.ok(requests.every(url=>url.startsWith(origin+'/')));assert.equal(JSON.stringify(data.map),original);
  console.log(JSON.stringify({allSevenViews:true,mermaidOffline:true,hostileLabelsAndIdsSafe:true,localAssignmentsAndReload:true,nodeDetails:true,layoutDropdown:true,smallLandscape:true,externalRequests:0}));
 }finally{await browser.close();server.close();}
})().catch(e=>{console.error(e);server.close();process.exitCode=1;});
