package com.forbidad4tieba.hook.feature.ui

/** Only this module-owned script runs. It has no Java bridge and fetches intercepted local chunks. */
internal object NativeOfflineReaderScript {
    // Keep a bounded strip in one document. Prepare its next window while the drag is in progress.
    val photoSource = """
        (() => {
          'use strict';
          const strip = document.getElementById('photos');
          if (!strip) return;
          const viewport = window.visualViewport;
          const controller = new AbortController(), scrollEnd = 'onscrollend' in strip;
          let current = Number(strip.dataset.current), windowPath = location.pathname;
          let touching = false, multitouch = false, rebasing = false, loading = false, closed = false, timer = 0, pending = null;
          let gesture = 0, failed = null, queued = false;
          const zoomed = () => viewport && viewport.scale > 1.02;
          const center = () => { strip.scrollLeft = current * strip.clientWidth; };
          const selected = () => strip.children[Math.round(strip.scrollLeft / strip.clientWidth)];
          const predicted = () => {
            const offset = strip.scrollLeft / strip.clientWidth;
            const index = touching && offset > current + .15 ? Math.ceil(offset) :
              touching && offset < current - .15 ? Math.floor(offset) : Math.round(offset);
            return strip.children[index];
          };
          const nodeFor = (value, preload) => {
            const existing = Array.from(strip.children).find(node => node.dataset.path === value.path);
            if (existing) return existing;
            const node = document.createElement('div'), image = document.createElement('img');
            node.className = 'photo'; node.dataset.path = value.path;
            image.alt = ''; image.draggable = false; image.decoding = 'async'; image.dataset.source = value.source;
            if (preload) image.src = value.source;
            node.append(image);
            return node;
          };
          const zoom = () => {
            strip.classList.toggle('zoomed', !!zoomed());
            if (zoomed()) { clearTimeout(timer); center(); }
          };
          const prepare = async () => {
            if (closed || rebasing || multitouch || zoomed() || !strip.clientWidth) return;
            const path = predicted()?.dataset.path;
            if (!path || path === windowPath || pending?.path === path || loading ||
                failed && failed.path === path && failed.gesture === gesture) return;
            pending = null; loading = true;
            const requestGesture = gesture;
            try {
              const response = await fetch('/chunk' + path, {signal:controller.signal, cache:'no-store'});
              if (!response.ok) throw new Error('Local photo window unavailable');
              const data = await response.json();
              if (!Array.isArray(data.panes) || data.panes.length < 1 || data.panes.length > 5 ||
                  !Number.isInteger(data.current) || !data.panes[data.current] || data.panes[data.current].path !== path ||
                  new Set(data.panes.map(value => value.path)).size !== data.panes.length) {
                throw new Error('Unexpected photo window');
              }
              // Only the latest selected window owns preloaded nodes. A reversal cannot publish stale panes.
              if (!closed && data.panes.some(value => value.path === selected()?.dataset.path)) {
                const missing = data.panes.filter(value => !Array.from(strip.children).some(node => node.dataset.path === value.path));
                missing.sort((a, b) => Math.abs(data.panes.indexOf(a) - data.current) - Math.abs(data.panes.indexOf(b) - data.current));
                const preload = new Set(missing.slice(0, 2));
                pending = {path, data, nodes:data.panes.map(value => nodeFor(value, preload.has(value)))};
              }
              failed = null;
            } catch (error) {
              failed = {path, gesture:requestGesture};
            } finally { loading = false; }
            if (!closed) { settle(); prepare(); }
          };
          const settle = () => {
            clearTimeout(timer);
            if (touching || multitouch || rebasing || closed || zoomed() || !strip.clientWidth) return;
            const index = Math.round(strip.scrollLeft / strip.clientWidth), pane = strip.children[index];
            if (!pane || Math.abs(strip.scrollLeft - index * strip.clientWidth) > 2) return;
            const path = pane.dataset.path;
            current = index;
            if (location.pathname !== path) history.replaceState(null, '', path);
            if (path === windowPath) { pending = null; return; }
            if (failed && failed.path === path && failed.gesture === gesture) return;
            if (pending && pending.data.panes.some(value => value.path === path)) {
              const {nodes, path:preparedPath} = pending;
              pending = null; rebasing = true; strip.classList.add('rebasing');
              // Surviving images stay attached, including the visible image and its decoded neighbour.
              const keep = new Set(nodes);
              Array.from(strip.children).forEach(node => { if (!keep.has(node)) node.remove(); });
              nodes.forEach((node, index) => { if (strip.children[index] !== node) strip.insertBefore(node, strip.children[index] || null); });
              nodes.forEach(node => { const image = node.querySelector('img'); if (!image.hasAttribute('src')) image.src = image.dataset.source; });
              current = nodes.findIndex(node => node.dataset.path === path);
              strip.dataset.current = String(current); windowPath = preparedPath; center();
              requestAnimationFrame(() => { strip.classList.remove('rebasing'); rebasing = false; prepare(); });
              return;
            }
            prepare();
          };
          strip.addEventListener('scrollend', settle, {passive:true});
          strip.addEventListener('scroll', () => {
            if (!queued) { queued = true; requestAnimationFrame(() => { queued = false; prepare(); }); }
            if (!scrollEnd) { clearTimeout(timer); timer = setTimeout(settle, 80); }
          }, {passive:true});
          strip.addEventListener('touchstart', event => {
            gesture++; failed = null;
            touching = true; clearTimeout(timer);
            if (event.touches.length > 1) { multitouch = true; center(); }
          }, {passive:true});
          const end = event => {
            touching = event.touches.length > 0;
            if (touching) return;
            if (multitouch) center();
            multitouch = false; zoom(); requestAnimationFrame(settle);
          };
          strip.addEventListener('touchend', end, {passive:true});
          strip.addEventListener('touchcancel', event => { center(); end(event); }, {passive:true});
          if (viewport) viewport.addEventListener('resize', zoom, {passive:true});
          addEventListener('resize', () => { center(); zoom(); }, {passive:true});
          addEventListener('pagehide', () => { closed = true; pending = null; clearTimeout(timer); controller.abort(); }, {once:true});
          center();
          requestAnimationFrame(() => { center(); strip.style.visibility = 'visible'; });
        })();
    """.trimIndent()

    private val imageSource = """
        (() => {
          'use strict';
          const density = parseFloat(getComputedStyle(document.documentElement).getPropertyValue('--reader-host-density')) || devicePixelRatio;
          const size = (image, widths) => {
            if (image.closest('.preview-reply')) return;
            const meme = image.dataset.meme === 'true';
            const width = Number(image.getAttribute('width')) || image.naturalWidth;
            const height = Number(image.getAttribute('height')) || image.naturalHeight;
            const content = image.closest('.content');
            if (!content || !meme && (width <= 0 || height <= 0)) return;
            if (!widths.has(content)) widths.set(content, Math.round(content.getBoundingClientRect().width * devicePixelRatio));
            const max = widths.get(content);
            if (max <= 0) return;
            let w = width, h = height;
            if (meme) {
              // Native image memes use a square physical-pixel box without density enlargement.
              const saved = Math.max(Number(image.getAttribute('width')), Number(image.getAttribute('height')));
              w = h = Math.min(saved > 0 ? saved : max, max);
            } else if (image.closest('.opener')) {
              // Main-floor rich images fit inside a width by width*1.618 box before density enlargement.
              const limit = Math.floor(max * 1.618);
              if (h > limit) { w = Math.floor(w * limit / h); h = limit; }
              if (w > max) { h = Math.floor(h * max / w); w = max; }
              if (w < max && density > 1) {
                const scaled = w * density;
                const target = scaled > max ? max : Math.floor(Math.min(scaled, max * .68));
                h = Math.floor(h * target / w); w = target;
              }
            } else {
              // The host's reply strategy preserves small pictures and expands larger ones to the content width.
              if (density > 1) w = width * density <= max * .5 ? Math.floor(width * density) : max;
              w = Math.min(w, max); h = Math.min(4096, Math.floor(height * w / width));
            }
            return [image, w / devicePixelRatio, h / devicePixelRatio];
          };
          const apply = value => {
            if (!value) return;
            value[0].style.width = value[1] + 'px';
            value[0].style.height = value[2] + 'px';
          };
          window.readerSizeImages = root => {
            const widths = new Map();
            // Finish layout reads before the first size write invalidates layout.
            Array.from(root.querySelectorAll('.content-image'), image => size(image, widths)).forEach(apply);
          };
          document.addEventListener('load', event => {
            if (event.target.matches && event.target.matches('.content-image')) apply(size(event.target, new Map()));
          }, true);
          addEventListener('resize', () => window.readerSizeImages(document), {passive:true});
          window.readerSizeImages(document);
        })();
    """.trimIndent()

    val source = imageSource + "\n" + """
        (() => {
          'use strict';
          const stream = document.getElementById('reader-stream');
          if (!stream) return;
          const before = document.getElementById('reader-before'), after = document.getElementById('reader-after');
          const status = document.getElementById('reader-status');
          const initial = Number(stream.dataset.page);
          const base = location.pathname.substring(0, location.pathname.lastIndexOf('/') + 1);
          const path = n => base + n + '.html';
          let low = initial, high = initial, previous = stream.dataset.previous || null, next = stream.dataset.next || null;
          let topGap = 0, bottomGap = 0, loading = false, failed = null, direction = 1, lastY = scrollY, queued = false;
          const batches = () => Array.from(stream.querySelectorAll(':scope > .reader-batch'));
          const controller = new AbortController();
          let trackPosition = !location.hash;
          addEventListener('pointerdown', () => { trackPosition = true; }, {passive:true});
          addEventListener('wheel', () => { trackPosition = true; }, {passive:true});
          const gap = () => { before.style.height = topGap + 'px'; after.style.height = bottomGap + 'px'; };
          const anchor = () => batches().find(node => node.getBoundingClientRect().bottom > 0);
          const retain = (node, top) => { if (node && node.isConnected) scrollBy(0, node.getBoundingClientRect().top - top); };
          const label = () => { status.textContent = failed ? stream.dataset.error : (!next ? stream.dataset.end : ''); };
          window.readerResetGaps = () => {
            window.readerSizeImages(document);
            const held = anchor(), top = held ? held.getBoundingClientRect().top : 0;
            topGap = 0; bottomGap = 0; gap(); retain(held, top); schedule();
          };
          async function load(side) {
            const target = side < 0 ? previous : next;
            if (loading || !target) return;
            loading = true; failed = null; label();
            try {
              const response = await fetch('/chunk' + target, {signal: controller.signal, cache: 'no-store'});
              if (!response.ok) throw new Error('Local chunk unavailable');
              const data = await response.json();
              const expected = side < 0 ? low - 1 : high + 1;
              if (data.page !== expected) throw new Error('Unexpected page');
              const node = document.createElement('div');
              node.className = 'reader-batch'; node.dataset.page = String(data.page); node.innerHTML = data.html;
              const held = anchor(), top = held ? held.getBoundingClientRect().top : 0;
              if (side < 0) before.after(node); else after.before(node);
              window.readerSizeImages(node);
              if (side < 0) {
                low = data.page; previous = data.previous;
                topGap = Math.max(0, topGap - node.getBoundingClientRect().height);
              } else {
                high = data.page; next = data.next;
                bottomGap = Math.max(0, bottomGap - node.getBoundingClientRect().height);
              }
              const rows = batches();
              if (rows.length > 5) {
                const removed = side < 0 ? rows[rows.length - 1] : rows[0];
                const height = removed.getBoundingClientRect().height;
                if (side < 0) { bottomGap += height; high--; next = path(high + 1); }
                else { topGap += height; low++; previous = path(low - 1); }
                removed.remove();
              }
              // A fast scroll can cross several released batches without another scroll event.
              gap(); retain(held, top); label(); schedule();
            } catch (error) {
              if (error.name !== 'AbortError') { failed = side; label(); }
            } finally { loading = false; }
          }
          function check() {
            queued = false;
            const rows = batches(); if (!rows.length) return;
            const visible = rows.find(node => node.getBoundingClientRect().bottom > 64);
            if (visible && trackPosition) {
              const current = path(Number(visible.dataset.page));
              if (location.pathname !== current) history.replaceState(null, '', current);
            }
            if (loading || failed) return;
            const edge = Math.max(320, innerHeight);
            if (direction < 0 && rows[0].getBoundingClientRect().top > -edge && previous) load(-1);
            else if (rows[rows.length - 1].getBoundingClientRect().bottom < innerHeight + edge && next) load(1);
          }
          function schedule() { if (!queued) { queued = true; requestAnimationFrame(check); } }
          addEventListener('scroll', () => { if (scrollY !== lastY) direction = scrollY < lastY ? -1 : 1; lastY = scrollY; schedule(); }, {passive:true});
          addEventListener('resize', schedule);
          stream.addEventListener('load', schedule, true);
          status.addEventListener('click', () => { if (failed) load(failed); });
          addEventListener('pagehide', () => controller.abort(), {once:true});
          label(); schedule();
        })();
    """.trimIndent()
}
