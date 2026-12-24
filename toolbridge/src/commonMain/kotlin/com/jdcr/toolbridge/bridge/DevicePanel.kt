package com.jdcr.toolbridge.bridge

/** 仅 Demo 显式开启。设备结果只显示状态和数量，接口清单仅试调占位方法与固定消息。 */
internal const val DEVICE_PANEL = """
  (() => {
    let panel, root, clip, count = 0, scanUntil = 0;
    const pending = new Map();
    const byId = id => root.getElementById(id);
    window.addEventListener('jdcr.peripheral', () => {
        if (!panel || panel.hidden) return;
        count++;
        if (root) byId('found').textContent = '已发现 ' + count + ' 台';
    });
    window.addEventListener('jdcr.devices', () => {
        if (panel) { panel.hidden = false; return; }
        panel = document.createElement('div');
        panel.style.cssText = 'position:fixed;inset:0;z-index:2147483647;background:#09173975';
        root = panel.attachShadow({mode:'closed'});
        root.innerHTML = `
          <style>
            *{box-sizing:border-box}[hidden]{display:none!important}
            section{position:absolute;inset:3% 4%;max-width:980px;margin:auto;display:flex;flex-direction:column;
            border-radius:16px;background:#f5f7fb;color:#142644;padding:12px;font:14px/1.4 system-ui,sans-serif;text-align:left}
            header,article,nav,aside{display:flex;align-items:center;gap:6px;flex-wrap:wrap}
            header{margin-bottom:6px}#close{margin-left:auto}
            main{min-height:0;flex:1;overflow:auto;overscroll-behavior:contain;touch-action:pan-y}
            article{background:white;border-radius:10px;margin:4px 0;padding:7px}
            b{min-width:48px}button,input,select{font:inherit;min-height:36px;border-radius:8px;padding:5px 9px;border:0}
            button{background:#e9edff;color:#263ca4;cursor:pointer}
            button.primary,button[aria-pressed=true]{background:#3949bc;color:white}
            button:disabled{opacity:.48}input,select{width:176px;border:1px solid #d5daea;background:white;color:#142644}
            output{display:block;color:#23574d;padding:5px;overflow-wrap:anywhere;max-height:26%;overflow:auto}
            img{max-height:72px;border-radius:6px}small{font-size:13px;color:#526584}
            nav>*{flex:1;min-width:110px;width:auto}nav input{flex:2}
            aside{justify-content:space-between;padding:5px 1px}
            #rows article{padding:4px 8px;min-height:42px}
            code{font:13px/1.35 ui-monospace,monospace;overflow-wrap:anywhere;flex:1;min-width:130px}
            .ready{color:#107057}.pending{color:#92540c}
            @media(max-height:380px){
              section{inset:2% 3%;padding:7px;font-size:13px}button,input,select{min-height:32px;padding:4px 7px}
              article{padding:5px}header{margin-bottom:3px}
            }
          </style>
          <section>
            <header>
              <button id="deviceTab" aria-pressed="true">设备自测</button>
              <button id="apiTab" aria-pressed="false">接口清单</button>
              <button id="close">返回编辑器</button>
            </header>
            <main id="devices">
            <article><b>蓝牙</b><input id="uuid" aria-label="服务 UUID" placeholder="服务 UUID（iOS 必填）"/>
              <button id="ble">权限状态</button><button class="primary" id="scan">扫描 15 秒</button><button id="end">停止扫描</button>
              <small id="found">已发现 0 台</small></article>
            <article><b>音频</b><button id="mic">检查状态</button><button class="primary" id="record">录音 3 秒</button>
              <button id="stop">停止录音</button><button id="play" disabled>回放</button><button id="mute">停止播放</button></article>
            <article><b>相机</b><button id="status">检查状态</button>
              <button class="primary" id="capture">预览并拍照</button><img id="photo" hidden alt="本次照片"></article>
            <article><b>编辑</b><button id="list">列表编辑</button><button id="files">会话文件</button>
              <button id="permission">麦克风权限</button><button id="paste">读取剪贴板</button></article>
            </main>
            <div id="filters" hidden>
              <nav>
                <select id="namespace" aria-label="命名空间"><option value="">全部命名空间</option></select>
                <select id="direction" aria-label="调用方向">
                  <option value="">全部方向</option><option value="in">JS → 原生</option><option value="out">原生 → JS</option>
                </select>
                <select id="stage" aria-label="接入状态">
                  <option value="">全部状态</option><option>已接入</option><option>待接入</option><option>只读</option>
                </select>
                <input id="query" type="search" placeholder="搜索方法名" aria-label="搜索方法名" autocomplete="off">
              </nav>
              <aside><small id="summary"></small><button id="toast">发送提示 · dialog.showToast</button></aside>
            </div>
            <main id="rows" hidden></main>
            <output id="result" aria-live="polite">选择一项操作查看 JS 方法和回包</output>
            <output id="response" aria-live="polite" hidden>点「试调」查看占位回包，或发送一条提示。</output>
          </section>`;
        // Android 的 CMP 自测按钮悬浮于 WebView 底部，iOS 工具条位于页面之外。
        if (panelBottom > 0) root.querySelector('section').style.bottom = panelBottom + 'px';
        document.body.appendChild(panel);
        for (const type of ['pointerdown','touchstart','touchmove','touchend','wheel','click','keydown']) {
            panel.addEventListener(type, e => e.stopPropagation());
        }
        byId('close').onclick = () => {
            panel.hidden = true;
            // 仅停止面板发起的操作。扫描在启动回包后仍持续，录放则在结束时回包。
            const stop = (name, data = {}) => {
                try { window.dsBridge.call(name, data, () => {}); } catch (_) { /* 文档销毁时由宿主释放 */ }
            };
            if (pending.has('scan') || Date.now() < scanUntil) stop('bluetooth.stopDiscover');
            if (pending.has('record')) stop('recorder.stopRecord');
            if (pending.has('play')) stop('audio.stop', {id:'preview'});
            scanUntil = 0;
            for (const {timer, button} of pending.values()) {
                clearTimeout(timer);
                button.disabled = false;
            }
            pending.clear();
            message('选择一项操作查看 JS 方法和回包');
            byId('response').textContent = '点「试调」查看占位回包，或发送一条提示。';
            showCatalog(false);
            byId('photo').removeAttribute('src');
            byId('photo').hidden = true;
        };
        const message = s => { byId('result').textContent = s; };
        const errors = {7100:'音频占用',7102:'未授权麦克风',7107:'录音失败',7151:'未授权相机',
            7152:'相机不可用',7160:'蓝牙不可用，请检查权限、开关和 UUID',10000:'已取消',5000:'原生处理失败'};
        function request(id, button, method, args, display, format, next) {
            if (pending.has(id)) return;
            const ds = window.dsBridge;
            const isAsync = async.includes(method);
            // 试调只走占位和固定提示。操作按钮只访问本轮实际启用的能力。
            if (!ds || (id !== 'trial' && (placeholders.includes(method) || !ds.hasNativeMethod(method, isAsync ? 'asyn' : 'syn')))) {
                return display(method + ' · 未接入');
            }
            button.disabled = true;
            display(method + ' · 等待回包…');
            const release = () => {
                if (pending.get(id) !== call) return false;
                pending.delete(id);
                clearTimeout(call.timer);
                button.disabled = false;
                return true;
            };
            const call = {button, timer:setTimeout(() => {
                if (release()) display(method + ' · 回包超时');
            }, id === 'trial' ? 10000 : 95000)};
            pending.set(id, call);
            const done = raw => {
                if (!release()) return;
                try {
                    const reply = typeof raw === 'string' ? JSON.parse(raw) : raw;
                    if (typeof reply.status !== 'number') throw Error();
                    if (next) next(reply);
                    else display(method + ' · ' + reply.status + ' · ' + format(reply));
                } catch (_) { display(method + ' · 回包格式异常'); }
            };
            try {
                const data = args ? args() : {};
                if (isAsync) ds.call(method, data, done);
                else done(ds.call(method, data));
            } catch (_) { if (release()) display(method + ' · 调用异常'); }
        }
        function bind(id, method, args, success) {
            const button = byId(id);
            button.onclick = () => request(id, button, method, args, message, reply =>
                reply.status === 2000 ? (success ? success(reply.body) : '已完成') :
                    (errors[reply.status] || '调用失败'));
        }
        ${METHOD_PANEL}
        bind('list','dialog.openListEditorDialog',() => ({
            type:'globalList', name:'自测列表', list:['苹果','香蕉',3]
        }),b => b.type === 'cancel' ? '已取消' : '已收到 ' + b.list.length + ' 项');
        bind('permission','recorder.checkPermission',null,() => '已授权麦克风');
        bind('paste','device.readText',null,b => b.content ? '已读取文字，不展示内容' : '没有文字');
        byId('files').onclick = async () => {
            const button = byId('files');
            const run = (method, args, expected = 2000) => new Promise((resolve, reject) => {
                request('files', button, method, () => args, message, null, reply => {
                    if (reply.status === expected) resolve(reply.body);
                    else reject(method + ' · ' + reply.status);
                });
            });
            try {
                const dir = await run('files.getStorageDir', {});
                const url = dir.dir + '/check-' + Date.now() + '-' + Math.random().toString(36).slice(2) + '.txt';
                const data = 'KN 文件自测';
                await run('files.fileExists', {url}, 7143);
                await run('files.write', {url, data});
                try {
                    const body = await run('files.read', {url});
                    if (body?.dataUrl !== data) throw '读回内容不一致';
                } finally {
                    await run('files.deleteFilesAtPath', {urls:[url]});
                }
                await run('files.fileExists', {url}, 7143);
                message('会话文件 · 写入、读回校验、删除均通过');
            } catch (error) {
                message('会话文件 · ' + (typeof error === 'string' ? error : '回包格式异常'));
            }
        };
        bind('ble','bluetooth.getPermissionState',null,b =>
            ({102:'设备不支持',103:'缺少定位权限',104:'蓝牙未打开',105:'定位未打开',106:'可用',107:'缺少蓝牙权限'})[b] || '状态 ' + b);
        bind('scan','bluetooth.discover',() => {
            count=0; byId('found').textContent='已发现 0 台';
            const uuid=byId('uuid').value.trim();
            return {services:uuid?[uuid]:[],localNames:[]};
        },() => { scanUntil = Date.now() + 15000; return '已开始扫描'; });
        bind('end','bluetooth.stopDiscover',null,() => { scanUntil = 0; return '已停止'; });
        const state = b => b.enable ? '当前未占用（未申请权限）' : '当前占用';
        bind('mic','recorder.canRecord',null,state);
        bind('record','recorder.startRecord',() => {
            clip = null; byId('play').disabled = true;
            return {duration:3000};
        },b=>{
            clip=b.url; byId('play').disabled=!clip; return '已录制 ' + b.duration + ' 毫秒';
        });
        bind('stop','recorder.stopRecord');
        bind('play','audio.play',()=>({id:'preview',url:clip}),b=> b.status===1?'回放完成':'回放未完成');
        bind('mute','audio.stopAll');
        bind('status','device.getCameraStatusAsync',null,state);
        bind('capture','files.addCameraImage',()=>({type:'actor',stageSize:{width:480,height:360}}),b=>{
            if (!panel.hidden && b.url.startsWith('data:image/jpeg;base64,')) {
                byId('photo').src=b.url; byId('photo').hidden=false;
            }
            return '已收到照片';
        });
    });
  })();
"""
