/* Offline views of validated cached JSON. Model text is never executable markup. */
(() => {
  'use strict';
  const api = window.ideaMap, originalLoad = api.loadBase64;
  const el = id => document.getElementById(id);
  const layouts = new Set(['mind_map','outline','flowchart','graph','pros_cons','timeline','tiers']);
  let data, state, drawing = 0, resetZoom = () => {}, busy = false;
  const text = (tag, value, className) => { const n=document.createElement(tag); n.textContent=String(value); if(className)n.className=className; return n; };
  function normalize(raw={}) {
    const tiers=Array.isArray(raw.tiers)?raw.tiers.filter(x=>typeof x==='string' && x.trim() && x.length<=60).slice(0,8):[];
    const result={layout:layouts.has(raw.layout)?raw.layout:'mind_map',tiers:tiers.length?tiers:['Context','Ideas','Details'],groups:Object.create(null),assignments:Object.create(null)};
    for(const node of data.map.nodes){
      if(['pro','con','context'].includes(raw.groups?.[node.id]))result.groups[node.id]=raw.groups[node.id];
      if(Number.isInteger(raw.assignments?.[node.id]) && raw.assignments[node.id]>=0 && raw.assignments[node.id]<result.tiers.length)result.assignments[node.id]=raw.assignments[node.id];
    }
    return result;
  }
  function save() { try { window.IdeaMapViewPrefs?.save(JSON.stringify(state)); } catch (_) { el('status').textContent='View preferences could not be saved.'; } }
  function token(node) { return 'n-' + data.map.nodes.indexOf(node); }
  function select(node) { api.select(token(node), true); }
  function nodeButton(node) {
    const button = text('button', node.label, 'node-label');
    button.dataset.nodeToken = token(node);
    if (api.audioAvailable(node)) {
      button.classList.add('linked-audio');
      button.setAttribute('aria-label', node.label + ', source audio available');
    }
    return button;
  }
  function card(node) {
    const box=text('article','','node-card'); box.dataset.nodeId=node.id;
    const button=nodeButton(node);button.onclick=()=>select(node);box.append(button);
    if(node.detail)box.append(text('p',node.detail));
    return box;
  }
  function info(message){el('alternate').append(text('p',message,'view-note'));}
  function option(value,label){const o=text('option',label);o.value=value;return o;}
  function choose(node,choices,value,onChange){const input=document.createElement('select');input.setAttribute('aria-label','Group for '+node.label);for(const [v,label] of choices)input.append(option(v,label));input.value=String(value);input.onchange=()=>onChange(input.value);return input;}
  function outline() {
    info('Saved parent/child hierarchy. Use the arrows to fold branches; tap a label for details and its source quote.');
    const children=new Map();for(const n of data.map.nodes){const a=children.get(n.parent_id)||[];a.push(n);children.set(n.parent_id,a);}
    function branch(n){
      const items=children.get(n.id)||[];
      if(!items.length)return card(n);
      const d=document.createElement('details');d.open=true;d.className='outline-branch';
      const summary=document.createElement('summary');const b=nodeButton(n);b.onclick=e=>{e.preventDefault();select(n);};summary.append(b);d.append(summary);
      if(n.detail)d.append(text('p',n.detail));
      for(const child of items)d.append(branch(child));return d;
    }
    el('alternate').append(branch(children.get(null)[0]));
  }
  function grouped(tiers) {
    info(tiers?'Assign existing ideas to your own tiers. Initial columns follow saved hierarchy depth; assignments stay local.':'Assign ideas to Pros, Cons or Context. Initial ideas are unassigned; the app does not infer a position.');
    if(tiers){
      const editor=document.createElement('details');editor.id='tier-editor';editor.append(text('summary','Edit tier names'));
      const label=text('label','One tier per line (up to eight)');label.htmlFor='tier-names';editor.append(label);
      const input=document.createElement('textarea');input.id='tier-names';input.value=state.tiers.join('\n');input.maxLength=487;input.rows=4;editor.append(input);
      const apply=text('button','Apply tiers');apply.id='apply-tiers';apply.onclick=()=>{const names=input.value.split('\n').map(x=>x.trim()).filter(Boolean);if(!names.length || names.length>8 || names.some(x=>x.length>60)){el('status').textContent='Use 1–8 tier names, each up to 60 characters.';return;}state.tiers=names;state=normalize(state);save();render();};editor.append(apply);el('alternate').append(editor);
    }
    const choices=tiers?state.tiers.map((name,i)=>[String(i),name]):[['pro','Pros'],['con','Cons'],['context','Unassigned / context']];
    const board=text('div','','board');const columns=new Map();
    for(const [key,label] of choices){const column=text('section','','column');column.dataset.group=key;column.append(text('h2',label));columns.set(key,column);board.append(column);}
    for(const n of data.map.nodes){
      const value=tiers?String(state.assignments[n.id]??Math.min(n.tier,state.tiers.length-1)):(state.groups[n.id]||'context');
      const c=card(n);c.append(choose(n,choices,value,v=>{if(tiers)state.assignments[n.id]=Number(v);else state.groups[n.id]=v;save();render();}));columns.get(value).append(c);
    }
    for(const column of columns.values())if(column.children.length===1)column.append(text('p','No ideas assigned.','empty-column'));
    el('alternate').append(board);
  }
  // Mermaid's entity syntax escapes model-supplied grammar delimiters. IDs and grammar are app-owned.
  const entity = value => String(value).replace(/[&#"<>\\\r\n\[\]{}|;`]/g,c=>'#'+c.codePointAt(0)+';');
  function mermaidSource(map,graph=false) {
    const ids=new Map(map.nodes.map((n,i)=>[n.id,'m'+i]));const lines=['flowchart '+(graph?'LR':'TB')];
    for(const n of map.nodes)lines.push(ids.get(n.id)+'["'+entity(n.label)+'"]');
    for(const n of map.nodes)if(n.parent_id!==null)lines.push(ids.get(n.parent_id)+' --> '+ids.get(n.id));
    for(const link of map.cross_links)lines.push(ids.get(link.from)+' -. "'+entity(link.relation+' ('+link.confidence+')')+'" .-> '+ids.get(link.to));
    return lines.join('\n');
  }
  async function diagram(graph,version) {
    info('Arrows show saved parent/child links. Dashed arrows show explicit cross-links with confidence. Pinch to zoom and drag to pan.');
    const canvas=text('div','','diagram');el('alternate').append(canvas);
    mermaid.initialize({startOnLoad:false,securityLevel:'strict',htmlLabels:false,fontFamily:'system-ui,sans-serif',maxTextSize:250000,maxEdges:400,suppressErrorRendering:true,flowchart:{useMaxWidth:false},theme:'dark'});
    const result=await mermaid.render('saved-diagram-'+version,mermaidSource(data.map,graph));
    if(version!==drawing)return;
    canvas.innerHTML=result.svg; // Only strict-mode Mermaid output; never raw note HTML.
    const svg=canvas.querySelector('svg');
    // Preserve visible literal text even when Mermaid splits numeric escapes
    // across line spans. Assign only textContent into the generated SVG.
    function literalRows(label,value) {
      const rows=Array.from(label.querySelectorAll('.text-outer-tspan'));
      if(!rows.length){label.textContent=value;return;}
      const chars=Array.from(value),size=Math.max(1,Math.ceil(chars.length/rows.length));
      rows.forEach((row,i)=>{row.textContent=chars.slice(i*size,(i+1)*size).join('');});
    }
    for(const label of svg.querySelectorAll('text')) {
      const original=label.textContent;
      const decoded=original.replace(/&#(\d+);/g,(match,n)=>{const code=Number(n);return code<=0x10ffff?String.fromCodePoint(code):match;});
      if(decoded!==original)literalRows(label,decoded);
    }
    for(const item of svg.querySelectorAll('g.node')) {
      const match=item.id.match(/-flowchart-m(\d+)-/),label=item.querySelector('text');
      if(match && label){
        const node=data.map.nodes[Number(match[1])];literalRows(label,node.label);
        item.dataset.nodeToken = token(node);
        if (api.audioAvailable(node)) item.classList.add('linked-audio');
        item.setAttribute('tabindex','0');item.setAttribute('role','button');item.setAttribute('aria-label',node.label);
        item.addEventListener('keydown',event=>{if(event.key==='Enter' || event.key===' '){event.preventDefault();select(node);}});
      }
    }
    svg.removeAttribute('style');svg.setAttribute('width','100%');svg.setAttribute('height','100%');svg.setAttribute('aria-label',graph?'Saved concept graph':'Saved hierarchy flowchart');
    const old=Array.from(svg.children).filter(n=>n.tagName.toLowerCase()==='g');const group=document.createElementNS('http://www.w3.org/2000/svg','g');old.forEach(n=>group.append(n));svg.append(group);
    const zoom=d3.zoom().scaleExtent([0.2,8]).on('zoom',e=>group.setAttribute('transform',e.transform));d3.select(svg).call(zoom);
    resetZoom=()=>d3.select(svg).call(zoom.transform,d3.zoomIdentity);
    svg.addEventListener('click',event=>{const item=event.target.closest('g.node');if(!item)return;const match=(item.getAttribute('data-id')||'').match(/^m(\d+)$/)||(item.id||'').match(/-flowchart-m(\d+)-/);if(match && data.map.nodes[Number(match[1])])select(data.map.nodes[Number(match[1])]);});
  }
  async function render() {
    const version=++drawing,layout=state.layout;busy=true;el('layout').value=layout;
    document.body.classList.toggle('alternate-view',layout!=='mind_map');el('map').hidden=layout!=='mind_map';el('alternate').hidden=layout==='mind_map';el('alternate').replaceChildren();el('detail').hidden=true;el('details-button').setAttribute('aria-expanded','false');
    for(const id of ['expand','collapse'])el(id).disabled=!['mind_map','outline'].includes(layout);
    el('status').classList.remove('error');el('status').textContent='Offline · '+data.map.nodes.length+' nodes · '+el('layout').selectedOptions[0].textContent;
    try {
      if(layout==='outline')outline();
      else if(layout==='pros_cons' || layout==='tiers')grouped(layout==='tiers');
      else if(layout==='timeline') {info('Ideas in saved JSON order. Dates and chronological ordering are not inferred.');const list=text('ol','','sequence');for(const n of data.map.nodes){const item=document.createElement('li');item.append(card(n));list.append(item);}el('alternate').append(list);}
      else if(layout==='flowchart' || layout==='graph')await diagram(layout==='graph',version);
      else await api.showMindMap();
      if (version === drawing) {
        api.decorateMapLabels();
        document.documentElement.dataset.ready = 'true';
      }
    }catch(_){if(version===drawing){el('alternate').replaceChildren(text('p','This view could not be drawn. Choose Outline or Mind map; the saved JSON is intact.','error'));el('status').textContent='View error · choose another layout';}}
    finally{if(version===drawing)busy=false;}
  }
  el('layout').onchange=()=>{if(!state)return;state.layout=el('layout').value;save();render();};
  el('suggested').onclick=()=>{if(!data)return;state.layout=layouts.has(data.map.suggested_layout)?data.map.suggested_layout:'mind_map';save();render();};
  document.querySelector('nav').addEventListener('click',event=>{
    if(!data || state.layout==='mind_map' || !['fit','expand','collapse'].includes(event.target.id))return;
    event.preventDefault();event.stopImmediatePropagation();
    if(event.target.id==='fit'){resetZoom();el('alternate').scrollTo(0,0);el('detail').hidden=true;}
    else if(state.layout==='outline')el('alternate').querySelectorAll('details').forEach(n=>{n.open=event.target.id==='expand';});
  },true);
  api.loadBase64=async(encoded,preferences,viewport)=>{
    document.body.classList.remove('alternate-view');
    el('map').hidden = false;
    await originalLoad.call(api,encoded);
    if(document.documentElement.dataset.ready==='error')return;
    api.restoreViewport(viewport);
    data=JSON.parse(new TextDecoder().decode(Uint8Array.from(atob(encoded),c=>c.charCodeAt(0))));
    state=normalize(preferences?JSON.parse(preferences):(data.view||{}));el('layout').disabled=false;el('suggested').disabled=false;el('suggested').textContent='Suggested: '+String(data.map.suggested_layout).replaceAll('_',' ');await render();
  };
  api.mermaidSource=mermaidSource;
  api.viewState=()=>JSON.parse(JSON.stringify(state));
})();
