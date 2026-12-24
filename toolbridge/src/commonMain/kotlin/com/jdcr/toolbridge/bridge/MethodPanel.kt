package com.jdcr.toolbridge.bridge

/** 仅嵌入 DEVICE_PANEL。以当前文档的实际方法集为准，双向同名方法分两行展示。 */
internal const val METHOD_PANEL = """
        const entries = methods.map(name => ({
            name, direction:'in', stage:placeholders.includes(name) ? '待接入' : '已接入'
        })).concat(outbound.map(name => ({name, direction:'out', stage:'只读'})));
        entries.sort((a, b) => a.name.localeCompare(b.name));
        const namespace = byId('namespace');
        for (const name of new Set(entries.map(entry => entry.name.split('.')[0]))) {
            namespace.add(new Option(name, name));
        }
        // 列表只允许向占位处理器传空对象。真实设备必须走设备页的专用参数和授权流程。
        function trial(button, name) {
            const toast = name === 'dialog.showToast';
            if (!methods.includes(name) || (!toast && !placeholders.includes(name))) return;
            request('trial', button, name, toast ? () => ({text:'JS 消息已送达'}) : null,
                text => { byId('response').textContent = text; }, reply => JSON.stringify(reply));
        }
        const toast = byId('toast');
        toast.hidden = !methods.includes('dialog.showToast') || placeholders.includes('dialog.showToast');
        toast.onclick = () => trial(toast, 'dialog.showToast');
        const rows = byId('rows');
        function renderMethods() {
            const direction = byId('direction').value;
            const stage = byId('stage').value;
            const query = byId('query').value.trim().toLowerCase();
            rows.textContent = '';
            rows.scrollTop = 0;
            const fragment = document.createDocumentFragment();
            for (const entry of entries) {
                const name = entry.name;
                if (namespace.value && name.split('.')[0] !== namespace.value) continue;
                if (direction && entry.direction !== direction) continue;
                if (stage && entry.stage !== stage) continue;
                if (query && !name.toLowerCase().includes(query)) continue;
                const row = document.createElement('article');
                const label = document.createElement('code');
                label.textContent = name;
                const route = document.createElement('small');
                route.textContent = entry.direction === 'out' ? '原生 → JS' :
                    'JS → 原生 · ' + (async.includes(name) ? '异步' : '同步');
                const state = document.createElement('small');
                state.textContent = entry.stage;
                state.className = entry.direction === 'out' ? '' : entry.stage === '已接入' ? 'ready' : 'pending';
                row.append(label, route, state);
                if (entry.direction === 'in' && placeholders.includes(name)) {
                    const button = document.createElement('button');
                    button.textContent = '试调';
                    button.setAttribute('aria-label', '试调 ' + name);
                    button.onclick = () => trial(button, name);
                    row.append(button);
                }
                fragment.append(row);
            }
            const total = fragment.childElementCount;
            byId('summary').textContent = total + ' / ' + entries.length + ' 条 · 已接入含简化实现';
            if (total) rows.append(fragment);
            else rows.textContent = '没有匹配的接口，请调整筛选条件。';
        }
        function showCatalog(open) {
            byId('apiTab').setAttribute('aria-pressed', String(open));
            byId('deviceTab').setAttribute('aria-pressed', String(!open));
            byId('devices').hidden = byId('result').hidden = open;
            byId('filters').hidden = rows.hidden = byId('response').hidden = !open;
            if (open && !rows.childElementCount) renderMethods();
        }
        byId('apiTab').onclick = () => showCatalog(true);
        byId('deviceTab').onclick = () => showCatalog(false);
        namespace.onchange = byId('direction').onchange = byId('stage').onchange = renderMethods;
        byId('query').oninput = renderMethods;
"""
