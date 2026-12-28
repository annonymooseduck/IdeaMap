const fs=require('fs'), path=require('path'), http=require('http'), assert=require('assert/strict');
const {chromium}=require('playwright');
const root=path.join(process.argv[2] || path.resolve(__dirname,'..'),'app/src/main/assets/mindmap');
const allowed=new Set(['index.html','map.css','map.js','layouts.js','vendor/mermaid.min.js','vendor/d3.min.js','vendor/markmap-lib.js','vendor/markmap-view.js']);
const server=http.createServer((req,res)=>{
 const name=req.url.slice(1);if(!allowed.has(name)){res.writeHead(404);res.end();return;}
 res.setHeader('Content-Type',name.endsWith('.js')?'application/javascript':name.endsWith('.css')?'text/css':'text/html');res.end(fs.readFileSync(path.join(root,name)));
});
(async()=>{
 await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
 const origin='http://127.0.0.1:'+server.address().port;
 const browser=await chromium.launch({...(process.env.IDEAMAP_TEST_BROWSER ? {executablePath:process.env.IDEAMAP_TEST_BROWSER} : {channel:'msedge'}),headless:true});
 try{
 const page=await browser.newPage({viewport:{width:390,height:740},hasTouch:true});const requests=[],errors=[];
 await page.route('**/*',route=>{requests.push(route.request().url());return route.request().url().startsWith(origin+'/')?route.continue():route.abort();});
 page.on('pageerror',e=>errors.push(String(e)));
 await page.goto(origin+'/index.html');
 await page.evaluate(()=>{
  window.played=[];
  window.selectedSources=[];
  window.IdeaMapAudio={play:id=>window.played.push(id),select:id=>window.selectedSources.push(id)};
 });
 const bad='</script><img src="https://example.com/leak" onerror="window.ideaMapInjected=true"> [PERSON_1] & café 🌱';
 const nodes=[
 {id:'root',label:'Garden & growing',parent_id:null,tier:0},
 {id:'beds',label:'Raised beds',parent_id:'root',tier:1},
 {id:'wood',label:'Reused wood',parent_id:'beds',tier:2},
 {id:'tools',label:'Borrow tools',parent_id:'wood',tier:3},
 {id:'water',label:'Rainwater',parent_id:'root',tier:1},
 {id:'safe',label:bad,parent_id:'water',tier:2}].map(n=>({...n,detail:n.label,tags:[],source_quote:n.label}));
 const source=nodes.slice(0,-1).map(n=>n.label).join('. ');
 const data={source,audioNodes:['beds'],hasRecording:true,map:{title:'Fictional garden',summary:'Safe offline map.',nodes,cross_links:[{from:'beds',to:'water',relation:'shares space with',confidence:'low'}],gaps:[{about_node:'water',question:'Who waters it?'}],suggested_layout:'mind_map'}};
 await page.evaluate(encoded=>window.ideaMap.loadBase64(encoded),Buffer.from(JSON.stringify(data)).toString('base64'));
 assert.equal(await page.locator('html').getAttribute('data-ready'),'true');
 assert.equal(await page.locator('#detail').isVisible(),false);
 assert.equal(await page.locator('#map').getAttribute('data-direction'),'vertical');
 assert.deepEqual(await page.evaluate(()=>window.selectedSources),[]);
 const fullMapHeight=(await page.locator('#map').boundingBox()).height;
 assert.ok(fullMapHeight>500);
 await page.locator('#details-button').click();
 assert.equal((await page.locator('#map').boundingBox()).height,fullMapHeight);
 await page.locator('#hide-details').click();
 assert.equal(await page.locator('#detail').isVisible(),false);
 assert.equal(await page.locator('svg a').count(),6);
 assert.equal(await page.locator('svg a[href="#n-5"]').textContent(),bad);
 assert.equal(await page.locator('img,iframe').count(),0);assert.equal(await page.evaluate(()=>window.ideaMapInjected),undefined);
 await page.locator('svg a[href="#n-1"]').click();assert.equal(await page.locator('#node-label').textContent(),'Raised beds');
 assert.match(await page.locator('#related').textContent(),/low confidence/);
 assert.deepEqual(await page.evaluate(()=>window.selectedSources),['beds']);
 await page.locator('#play-source').click();assert.deepEqual(await page.evaluate(()=>window.played),['beds']);
 await page.locator('#toggle').click();await page.waitForTimeout(150);assert.equal(await page.locator('svg a').count(),4);
 await page.locator('#expand').click();await page.waitForTimeout(150);assert.equal(await page.locator('svg a').count(),6);
 await page.locator('#collapse').click();await page.waitForTimeout(150);assert.equal(await page.locator('svg a').count(),3);
 await page.locator('#expand').click();await page.waitForTimeout(150);
 await page.locator('svg a[href="#n-5"]').click();assert.equal(await page.locator('#play-source').isVisible(),false);assert.match(await page.locator('#warning').textContent(),/changes words|could not be found/);
 await page.locator('#fit').click();await page.waitForTimeout(150);
 if(process.env.IDEAMAP_SCREENSHOTS_DIR) await page.screenshot({path:path.join(process.env.IDEAMAP_SCREENSHOTS_DIR,'map-portrait.png')});
 const selectionsBeforeResize=await page.evaluate(()=>window.selectedSources.length);
 await page.setViewportSize({width:740,height:390});await page.waitForTimeout(250);
 assert.equal(await page.locator('#map').getAttribute('data-direction'),'horizontal');
 assert.equal(await page.evaluate(()=>window.selectedSources.length),selectionsBeforeResize);
 assert.ok((await page.locator('header').boundingBox()).height<=60);
 assert.ok((await page.locator('#map').boundingBox()).height>=330);
 assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth>innerWidth),false);
 if(process.env.IDEAMAP_SCREENSHOTS_DIR) await page.screenshot({path:path.join(process.env.IDEAMAP_SCREENSHOTS_DIR,'map-landscape.png')});
 assert.deepEqual(errors,[]);assert.ok(requests.every(url=>url.startsWith(origin+'/')));
 await page.context().setOffline(true);await page.locator('#collapse').click();await page.waitForTimeout(150);
 assert.equal(await page.locator('svg a').count(),3);
 await page.setViewportSize({width:740,height:330});await page.waitForTimeout(250);
 assert.ok((await page.locator('#map').boundingBox()).height>=80);
 assert.ok((await page.locator('#map').boundingBox()).height>=270);
 await page.locator('#details-button').click();
 const panel=await page.locator('#detail').boundingBox();assert.ok(panel.y+panel.height<=331);
 assert.ok(panel.height<=149);
 await page.locator('#hide-details').click();
 // A saved pan position may fit neither the first split viewport nor its resized bounds.
 await page.setViewportSize({width:300,height:170});
 await page.evaluate(()=>window.ideaMap.setEmbeddedMode());
 await page.evaluate(encoded=>window.ideaMap.loadBase64(encoded,undefined,{
  nodeId:'beds',x:10000,y:10000,k:1,direction:'vertical'
 }),Buffer.from(JSON.stringify(data)).toString('base64'));
 const labelInCanvas=()=>page.evaluate(()=>{
  const map=document.getElementById('map').getBoundingClientRect();
  return [...document.querySelectorAll('#map .markmap-node a')].some(label=>{
   const b=label.getBoundingClientRect();
   return b.width>0 && b.height>0 && b.left<map.right && b.right>map.left &&
    b.top<map.bottom && b.bottom>map.top;
  });
 });
 assert.equal(await labelInCanvas(),true,'A stale saved viewport must not hide the entire map in a short pane');
 assert.ok((await page.locator('#map').boundingBox()).height>=115,'Embedded controls leave room for the map');
 const preservedScale=await page.evaluate(()=>{
  const map=document.getElementById('map');
  const {x,y,k}=d3.zoomTransform(map);
  const enlargedScale=k*1.2;
  window.ideaMap.restoreViewport({
   nodeId:'beds',direction:map.dataset.direction,k:enlargedScale,
   x:(map.clientWidth/2-x)/k,y:(map.clientHeight/2-y)/k,
  });
  return enlargedScale;
 });
 assert.equal(await page.evaluate(()=>d3.zoomTransform(document.getElementById('map')).k),preservedScale);
 await page.setViewportSize({width:285,height:160});
 await page.evaluate(()=>window.ideaMap.showMindMap());
 assert.equal(await page.evaluate(()=>d3.zoomTransform(document.getElementById('map')).k),preservedScale);
 assert.equal(await labelInCanvas(),true);
 assert.equal(await page.locator('svg a[aria-current="true"]').textContent(),'Raised beds');
 assert.equal(await page.evaluate(()=>window.selectedSources.length),selectionsBeforeResize);
 // A short split pane gives the selected note its own scrolling region while keeping the map visible.
 await page.setViewportSize({width:290,height:180});
 await page.evaluate(()=>window.ideaMap.setEmbeddedMode(true));
 await page.waitForFunction(()=>document.documentElement.classList.contains('split-map'));
 assert.equal(await page.locator('#layout').isVisible(),true);
 assert.deepEqual(await page.locator('nav button:visible').allTextContents(),['Full-width map']);
 await page.evaluate(()=>{ window.IdeaMapEmbedded = {openFullWidth:()=>{ window.fullWidthOpened = true; }}; });
 await page.locator('#full-width').click();
 assert.equal(await page.evaluate(()=>window.fullWidthOpened),true);
 assert.equal(await page.locator('#suggested').count(),0);
 await page.waitForFunction(()=>getComputedStyle(document.getElementById('map')).fontSize==='13px');
 await page.locator('svg a[href="#n-1"]').click();
 assert.equal(await page.locator('#node-label').textContent(),'Raised beds');
 const sections=await page.evaluate(()=>{
  const canvas=document.getElementById('map').getBoundingClientRect();
  const detail=document.getElementById('detail');
  return {canvasHeight:canvas.height,nonoverlap:canvas.bottom<=detail.getBoundingClientRect().top+1,
   scrollable:detail.scrollHeight>detail.clientHeight};
 });
 assert.ok(sections.canvasHeight>=24 && sections.nonoverlap && sections.scrollable);
 await page.locator('#detail').hover();
 await page.mouse.wheel(0,240);
 await page.waitForFunction(()=>document.getElementById('detail').scrollTop>0);
 await page.locator('#play-source').click();
 assert.equal((await page.evaluate(()=>window.played)).at(-1),'beds');
 await page.evaluate(()=>window.ideaMap.setEmbeddedMode(false));
 await page.setViewportSize({width:740,height:330});
 const quoteFixture={source:"We’ll use CPU, not GPU.",audioNodes:['quote'],hasRecording:true,map:{title:'Quotes',summary:'Quote check',nodes:[{id:'quote',label:'CPU choice',detail:'',tags:[],parent_id:null,tier:0,source_quote:"we'll use cpu not gpu"}],cross_links:[],gaps:[{about_node:'quote',question:"we'll use cpu not gpu"},{about_node:'quote',question:'Which model should we buy?'}],suggested_layout:'outline'}};
 await page.evaluate(encoded=>window.ideaMap.loadBase64(encoded),Buffer.from(JSON.stringify(quoteFixture)).toString('base64'));
 assert.equal(await page.locator('#gaps li').nth(0).innerText(),"we'll use cpu not gpu");
 assert.match(await page.locator('#gaps li').nth(1).innerText(),/AI suggestion · needs review:/);
 await page.locator('svg a').click();assert.match(await page.locator('#warning').textContent(),/formatting differs/);
 assert.equal(await page.locator('#play-source').isVisible(),true);
 assert.equal(await page.locator('#suggested').count(),0);
 quoteFixture.map.nodes[0].source_quote='we will use GPU';
 await page.evaluate(encoded=>window.ideaMap.loadBase64(encoded),Buffer.from(JSON.stringify(quoteFixture)).toString('base64'));
 await page.locator('svg a').click();assert.match(await page.locator('#warning').textContent(),/changes words/);
 assert.equal(await page.locator('#play-source').isVisible(),false);
 const deepNodes=Array.from({length:30},(_,i)=>({id:'d'+i,label:'Level '+i,detail:'',tags:[],parent_id:i?'d'+(i-1):null,tier:i,source_quote:'source'}));
 await page.evaluate(encoded=>window.ideaMap.loadBase64(encoded),Buffer.from(JSON.stringify({source:'source',map:{title:'Deep tree',summary:'Depth test',nodes:deepNodes,cross_links:[],gaps:[],suggested_layout:'mind_map'}})).toString('base64'));
 assert.equal(await page.locator('svg a').count(),30);
 console.log(JSON.stringify({deepHierarchy30:true,nodes:6,collapseExpand:true,detailsQuotes:true,htmlInjectionBlocked:true,externalRequests:requests.filter(u=>!u.startsWith(origin+'/')).length,offlineInteraction:true,portraitAndLandscape:true,splitViewportRecovery:true,splitNodeScroll:true}));
 }finally{await browser.close();server.close();}
})().catch(error=>{console.error(error);server.close();process.exitCode=1;});
