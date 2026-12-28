/* All data is cached JSON. No fetch, external links or dynamic plugins. */
(() => {
  'use strict';
  let mm, model, selected, viewport, lookup = new Map(), controlsBusy = false;
  let loading = false, resize, viewportCheckPending = false;
  let needsMeasure = false, lastCanvasSize = '';
  const compact = () => document.documentElement.classList.contains('split-map');
  const el = id => document.getElementById(id);
  const words = text => (String(text).match(/[\p{L}\p{N}]+(?:['’][\p{L}\p{N}]+)*/gu) || [])
    .map(word => word.toLowerCase().replaceAll('’', "'"));
  function quoteMatches(source, quote) {
    if (!String(quote).trim()) return false;
    if (source.includes(quote)) return true;
    const input = words(source), query = words(quote);
    return query.length > 0 && input.some((_, start) => start + query.length <= input.length && query.every((word, j) => word === input[start + j]));
  }
  const groundedNode = (data, node) => (data.mergedQuoteNodes || []).includes(node.id) || quoteMatches(data.source, node.source_quote);
  const audioAvailable = node => Boolean(window.IdeaMapAudio && (model.audioNodes || []).includes(node.id) && groundedNode(model, node));

  // Markmap owns folding, label measurement, pan and zoom. On narrow map
  // panes, use its measured labels in a top-to-bottom tree.
  class AdaptiveMarkmap extends markmap.Markmap {
    _relayout() {
      super._relayout();
      const vertical = this.svg.node().clientWidth < 600;
      this.svg.attr('data-direction', vertical ? 'vertical' : 'horizontal');
      if (!vertical || !this.state.data) return;
      const tree = d3.hierarchy(this.state.data, node => node.payload?.fold ? null : node.children);
      const nodes = tree.descendants();
      this.visibleNodes = new Set(nodes.map(node => node.data));
      const {spacingHorizontal, spacingVertical} = this.options;
      const width = d3.max(nodes, node => node.data.state.rect.width);
      const height = d3.max(nodes, node => node.data.state.rect.height);
      d3.tree().nodeSize([width + spacingVertical, height + spacingHorizontal])(tree);
      for (const node of nodes) {
        const rect = node.data.state.rect;
        rect.x = node.x - rect.width / 2;
        rect.y = node.y;
      }
      this.state.rect = {
        x1: d3.min(nodes, node => node.data.state.rect.x),
        y1: 0,
        x2: d3.max(nodes, node => node.data.state.rect.x + node.data.state.rect.width),
        y2: d3.max(nodes, node => node.data.state.rect.y + node.data.state.rect.height),
      };
    }

    async renderData(origin) {
      await super.renderData(origin);
      if (!this.state.data) return;
      if (this.svg.attr('data-direction') === 'vertical') {
        const connector = d3.linkVertical();
        this.g.selectAll('path.markmap-link')
          .filter(edge => this.visibleNodes.has(edge.source) && this.visibleNodes.has(edge.target))
          .interrupt().attr('d', edge => {
          const source = edge.source.state.rect, target = edge.target.state.rect;
          return connector({
            source: [source.x + source.width / 2, source.y + source.height],
            target: [target.x + target.width / 2, target.y],
          });
        });
      }
      decorateMapLabels();
    }
  }

  function decorateMapLabels() {
    el('map').querySelectorAll('.markmap-node a').forEach(link => {
      const token = link.getAttribute('href').slice(1);
      const node = lookup.get(token);
      const hasAudio = node && audioAvailable(node);
      link.classList.toggle('linked-audio', Boolean(hasAudio));
      if (hasAudio) link.setAttribute('aria-label', node.label + ', source audio available');
      if (selected === token) link.setAttribute('aria-current', 'true');
      else link.removeAttribute('aria-current');
    });
    el('alternate').querySelectorAll('[data-node-token]').forEach(label => {
      if (label.dataset.nodeToken === selected) label.setAttribute('aria-current', 'true');
      else label.removeAttribute('aria-current');
    });
  }

  function error() { el('status').textContent = 'Unable to render this saved map. Go back to view its JSON.'; el('status').classList.add('error'); }
  function walk(node, fn, depth = 0) { fn(node, depth); (node.children || []).forEach(c => walk(c, fn, depth + 1)); }
  // Numeric entities prevent labels becoming Markdown syntax, HTML, images or links.
  const literal = text => Array.from(String(text).replace(/\s+/g, ' '), c => `&#${c.codePointAt(0)};`).join('');
  function markdown(data) {
    if (!Array.isArray(data.nodes) || data.nodes.length < 1 || data.nodes.length > 100) throw Error('nodes');
    const byId = new Map(), children = new Map();
    data.nodes.forEach((node, i) => {
      if (byId.has(node.id)) throw Error('duplicate');
      byId.set(node.id, {node, token: 'n-' + i});
      const list = children.get(node.parent_id) || []; list.push(node); children.set(node.parent_id, list);
    });
    const roots = children.get(null) || []; if (roots.length !== 1) throw Error('root');
    const seen = new Set(), lines = []; lookup = new Map();
    function visit(node, depth) {
      if (seen.has(node.id) || depth > 99) throw Error('cycle'); seen.add(node.id);
      const token = byId.get(node.id).token; lookup.set(token, node);
      const label = `[${literal(node.label)}](#${token})`;
      lines.push(depth === 0 ? '# ' + label : '  '.repeat(depth - 1) + '- ' + label);
      (children.get(node.id) || []).forEach(child => visit(child, depth + 1));
    }
    visit(roots[0], 0); if (seen.size !== data.nodes.length) throw Error('disconnected');
    return lines.join('\n');
  }
  function treeNode(token) {
    let found; walk(mm.state.data, item => { if (item.content.includes('href="#' + token + '"')) found = item; }); return found;
  }
  function showDetails(show) {
    el('detail').hidden = !show;
    el('details-button').setAttribute('aria-expanded', String(show));
  }
  function select(token, open = false) {
    const node = lookup.get(token); if (!node) return;
    if (open && selected !== token) el('detail').scrollTop = 0;
    selected = token;
    if (open) {
      showDetails(true);
      window.IdeaMapAudio?.select?.(node.id);
      saveViewport();
    }
    decorateMapLabels();
    el('node-label').textContent = node.label;
    el('node-detail').textContent = node.detail || '';
    const canPlay = audioAvailable(node);
    el('play-source').hidden = !canPlay;
    el('play-source').textContent = model.sharedAudioTimeline ? 'Show in Audio' : 'Play source section';
    el('play-source').onclick = () => { if (canPlay) window.IdeaMapAudio.play(node.id); };
    el('audio-note').textContent = canPlay ? 'Source timing is approximate.' : model.hasRecording ? 'No unique audio match for this quote. The full recording is available in the Audio tab.' : '';
    el('quote').textContent = node.source_quote;
    el('warning').classList.toggle('formatting', groundedNode(model, node));
    el('warning').textContent = !groundedNode(model, node) ? 'This quote changes words or could not be found in the selected transcript. Review this node.' : ((model.mergedQuoteNodes || []).includes(node.id) || model.source.includes(node.source_quote)) ? '' : 'Matches the transcript wording; formatting differs.';
    const item = treeNode(token); el('toggle').hidden = !(item && item.children && item.children.length);
    el('toggle').textContent = item && item.payload && item.payload.fold ? 'Expand branch' : 'Collapse branch';
    el('related').replaceChildren();
    (model.map.cross_links || []).filter(link => link.from === node.id || link.to === node.id).forEach(link => {
      const otherId = link.from === node.id ? link.to : link.from;
      const other = model.map.nodes.find(n => n.id === otherId);
      const line = document.createElement('p');
      line.textContent = `${link.from === node.id ? 'To' : 'From'} ${other ? other.label : otherId}: ${link.relation} (${link.confidence} confidence)`;
      el('related').appendChild(line);
    });
  }
  function fitMap() {
    // Alternate views hide this SVG. Fitting a zero-size viewport produces NaN
    // transforms and Android treats the resulting console error as load failure.
    const bounds = el('map').getBoundingClientRect();
    if (!mm || bounds.width <= 0 || bounds.height <= 0) return;
    return mm.fit().then(() => { viewport = currentViewport(); });
  }

  function currentViewport() {
    const map = el('map');
    const nodeId = lookup.get(selected)?.id;
    if (!mm || map.clientWidth <= 0 || map.clientHeight <= 0) {
      return viewport && {...viewport, nodeId};
    }
    const {x, y, k} = d3.zoomTransform(map);
    return {
      nodeId, k, direction: map.dataset.direction,
      x: (map.clientWidth / 2 - x) / k,
      y: (map.clientHeight / 2 - y) / k,
    };
  }

  function saveViewport() {
    viewport = currentViewport();
    if (viewport) window.IdeaMapViewPrefs?.saveViewport?.(JSON.stringify(viewport));
  }

  function viewportShowsLabel(map, transform) {
    return mm.g.selectAll('g.markmap-node').data().some(node => {
      const {x, y, width, height} = node.state.rect;
      if (width <= 0 || height <= 0) return false;
      const left = transform.applyX(x), top = transform.applyY(y);
      const right = transform.applyX(x + width), bottom = transform.applyY(y + height);
      const visibleWidth = Math.min(right, map.clientWidth) - Math.max(left, 0);
      const visibleHeight = Math.min(bottom, map.clientHeight) - Math.max(top, 0);
      return visibleWidth >= Math.min(8, right - left) && visibleHeight >= Math.min(8, bottom - top);
    });
  }

  function applyViewport(candidate) {
    const map = el('map');
    if (!mm || map.clientWidth <= 0 || map.clientHeight <= 0 || !candidate ||
      (candidate.direction && candidate.direction !== map.dataset.direction) ||
      ![candidate.x, candidate.y, candidate.k].every(Number.isFinite) ||
      candidate.k < 0.01 || candidate.k > 100) return false;
    const {x, y, k} = candidate;
    const transform = d3.zoomIdentity.translate(map.clientWidth / 2 - x * k, map.clientHeight / 2 - y * k).scale(k);
    if (!viewportShowsLabel(map, transform)) return false;
    mm.svg.call(mm.zoom.transform, transform);
    viewport = currentViewport();
    return true;
  }

  function restoreViewport(candidate) {
    if (!candidate) return;
    for (const [token, node] of lookup) {
      if (node.id === candidate.nodeId) {
        select(token);
        break;
      }
    }
    applyViewport(candidate);
  }

  async function showMindMap() {
    const map = el('map');
    if (!mm || map.clientWidth <= 0 || map.clientHeight <= 0) return;
    const direction = map.clientWidth < 600 ? 'vertical' : 'horizontal';
    const {x1, y1, x2, y2} = mm.state.rect;
    const size = [map.clientWidth, map.clientHeight].join('x');
    const changed = size !== lastCanvasSize;
    lastCanvasSize = size;
    const measure = needsMeasure;
    needsMeasure = false;
    if (measure || map.dataset.direction !== direction || x2 <= x1 || y2 <= y1) await mm.setData();
    if (measure || (compact() && changed) || !applyViewport(viewport)) await fitMap();
  }

  async function action(fn) {
    if (!mm || controlsBusy) return; controlsBusy = true;
    try { await fn(); if (selected) select(selected); } catch (_) { error(); }
    finally {
      controlsBusy = false;
      if (viewportCheckPending) requestViewportCheck();
    }
  }
  async function load(data) {
    loading = true;
    try {
      model = data; selected = undefined; viewport = undefined; showDetails(false);
      const text = markdown(data.map);
      const transformer = new markmap.Transformer([]);
      transformer.md.set({html:false,linkify:false,typographer:false,maxNesting:500});
      const { root } = transformer.transform(text);
      let transformedCount = 0; walk(root, () => { transformedCount++; });
      if (transformedCount !== data.map.nodes.length) throw Error('Incomplete hierarchy');
      if (mm) mm.destroy();
      mm = new AdaptiveMarkmap(el('map'), {
        duration: 0, maxWidth: 220, paddingX: 12, spacingVertical: 18, spacingHorizontal: 36,
        initialExpandLevel: -1, zoom: true, pan: true,
      });
      mm.zoom.on('end.viewport', event => { if (event.sourceEvent) saveViewport(); });
      mm.svg.on('wheel.viewport', () => requestAnimationFrame(saveViewport));
      await mm.setData(root); await fitMap();
      el('title').textContent = data.map.title;
      el('summary').textContent = data.map.summary;
      el('gaps').replaceChildren();
      (data.map.gaps || []).forEach((gap, index) => {
        const grounded = (data.groundedMergeQuestions || []).includes(index) || quoteMatches(data.source, gap.question);
        const resolved = (data.resolvedMergeQuestions || []).includes(index);
        const li = document.createElement('li');
        li.textContent = (resolved ? 'Resolved · ' : grounded ? '' : 'AI suggestion · needs review: ') + gap.question;
        el('gaps').appendChild(li);
      });
      const warnings = data.map.nodes.filter(n => !groundedNode(data, n)).length;
      el('status').textContent = `Offline · ${data.map.nodes.length} nodes · Pinch to zoom, drag to pan${warnings ? ' · Quote warnings' : ''}`;
      el('status').classList.remove('error');
      select(lookup.keys().next().value);
      document.documentElement.dataset.ready = 'true';
    } catch (_) { error(); document.documentElement.dataset.ready = 'error'; }
    finally {
      loading = false;
      if (viewportCheckPending) requestViewportCheck();
    }
  }
  el('map').addEventListener('click', event => {
    const link = event.target.closest('a'); if (!link) { requestAnimationFrame(() => { if (selected) select(selected); }); return; }
    event.preventDefault(); event.stopPropagation();
    const href = link.getAttribute('href') || ''; if (/^#n-\d+$/.test(href)) select(href.slice(1), true);
  });
  el('details-button').onclick = () => showDetails(el('detail').hidden);
  el('hide-details').onclick = () => showDetails(false);
  el('full-width').onclick = () => window.IdeaMapEmbedded?.openFullWidth();
  el('fit').onclick = () => { showDetails(false); action(async () => { await fitMap(); saveViewport(); }); };
  el('expand').onclick = () => action(async () => { showDetails(false); walk(mm.state.data, n => { n.payload = {...n.payload,fold:0}; }); await mm.setData(); await fitMap(); });
  el('collapse').onclick = () => action(async () => { showDetails(false); walk(mm.state.data, (n,d) => { n.payload = {...n.payload,fold:d === 0 ? 0 : 1}; }); await mm.setData(); await fitMap(); });
  el('toggle').onclick = () => action(async () => { const item = treeNode(selected); if (item) { await mm.toggleNode(item); await fitMap(); } });
  function requestViewportCheck() {
    viewportCheckPending = true;
    clearTimeout(resize);
    resize = setTimeout(() => {
      if (!viewportCheckPending || loading || controlsBusy) return;
      viewportCheckPending = false;
      action(showMindMap);
    }, 120);
  }

  new ResizeObserver(requestViewportCheck).observe(el('map'));
  window.ideaMap = {
    setEmbeddedMode(inSplit = false) {
      document.documentElement.classList.add('embedded-map');
      if (compact() === inSplit) return;
      document.documentElement.classList.toggle('split-map', inSplit);
      el('full-width').hidden = !inSplit;
      needsMeasure = true;
      requestViewportCheck();
    },
    requestViewportCheck,
    loadBase64(encoded) { return load(JSON.parse(new TextDecoder().decode(Uint8Array.from(atob(encoded), c => c.charCodeAt(0))))); },
    // Pure conversion is also exercised by browser regression tests.
    markdown, select, audioAvailable, decorateMapLabels, restoreViewport, showMindMap
  };
})();
