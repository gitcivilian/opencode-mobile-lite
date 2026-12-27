// UI smoke test: read the local service; intercept writes so shared chats aren't changed.
import { spawn, execFileSync } from 'node:child_process';
import { once } from 'node:events';
import fs from 'node:fs/promises';
import path from 'node:path';
const temp = await fs.mkdtemp(path.join(process.env.LOCALAPPDATA, 'Temp', 'opencode', 'web-check-'));
const edge = path.join(process.env['ProgramFiles(x86)'], 'Microsoft', 'Edge', 'Application', 'msedge.exe');
const start = spawn(edge, ['--headless=new', '--remote-debugging-port=0', '--user-data-dir=' + temp, '--no-first-run', 'about:blank'], { stdio: ['ignore', 'ignore', 'pipe'] });
let ws;
try {
  const endpoint = await new Promise((resolve, reject) => {
    const timer = setTimeout(() => reject(new Error('DevTools not available')), 10000);
    start.stderr.on('data', d => {
      const m = String(d).match(/DevTools listening on ws:\/\/127\.0\.0\.1:(\d+)/);
      if (m) { clearTimeout(timer); resolve('http://127.0.0.1:' + m[1]); }
    });
  });
  const tab = (await (await fetch(endpoint + '/json/list')).json()).find(t => t.type === 'page');
  ws = new WebSocket(tab.webSocketDebuggerUrl);
  await once(ws, 'open');
  let id = 0;
  const pending = new Map();
  let intercept = () => {};
  ws.addEventListener('message', e => {
    const x = JSON.parse(e.data);
    if (x.id) { pending.get(x.id)?.(x.result); pending.delete(x.id); }
    if (x.method === 'Fetch.requestPaused') intercept(x.params);
  });
  const cdp = (method, params = {}) => new Promise(resolve => {
    const key = ++id;
    pending.set(key, resolve);
    ws.send(JSON.stringify({ id: key, method, params }));
  });
  const evaluate = async expression => (await cdp('Runtime.evaluate', { expression, awaitPromise: true, returnByValue: true }))?.result?.value;
  const awaitCondition = async expression => {
    const deadline = Date.now() + 15000;
    do {
      if (await evaluate(expression)) return;
      await new Promise(resolve => setTimeout(resolve, 200));
    } while (Date.now() < deadline);
    throw new Error('Expected UI did not appear: ' + expression);
  };
  await cdp('Emulation.setDeviceMetricsOverride', { width: 393, height: 760, deviceScaleFactor: 2, mobile: true });
  const remote = process.env.OPENCODE_TEST_ORIGIN;
  const originOverride = remote && new URL(remote);
  if (originOverride && (originOverride.protocol !== 'https:' || originOverride.origin !== remote || !/^https:\/\/[a-z0-9.-]+$/i.test(remote))) throw new Error('Invalid metered test origin');
  const pair = execFileSync(process.env.ComSpec, ['/d', '/c', 'opencode pair' + (remote ? ` --url ${remote}` : '')], { encoding: 'utf8', stdio: ['ignore', 'pipe', 'ignore'] }).match(/https?:\/\/[a-zA-Z0-9.:-]+\/auth\/connect\/[A-Za-z0-9._~-]+/)?.[0];
  if (!pair) throw new Error('Missing local sign-in');
  await cdp('Emulation.setScriptExecutionDisabled', {value:true});
  await cdp('Page.navigate', { url: pair });
  const origin = new URL(pair).origin;
  await awaitCondition(`location.origin===${JSON.stringify(origin)} && !location.pathname.startsWith('/auth/connect/') && document.readyState==='complete'`);
  await cdp('Emulation.setScriptExecutionDisabled', {value:false});

  const asset = await fs.readFile(new URL('../assets/workspace.html', import.meta.url));
  const writes = [];
  const reads = new Map();
  let liveMessage, chatForm;
  let realFormPath;
  let answered = false, settled = false;
  intercept = ({request, requestId}) => {
    const url = new URL(request.url), pathname = url.pathname;
    const fulfill = (body, type) => cdp('Fetch.fulfillRequest', { requestId, responseCode: 200,
      responseHeaders: [{name:'Content-Type',value:type}], body: Buffer.from(body).toString('base64') });
    const json = data => fulfill(JSON.stringify(data), 'application/json');
    if (pathname === '/__mobile_lite__/') return fulfill(asset, 'text/html; charset=utf-8');
    if (realFormPath && (pathname === realFormPath + '/reply' || pathname === realFormPath || pathname === realFormPath.slice(0, realFormPath.lastIndexOf('/')))) return cdp('Fetch.continueRequest', {requestId});
    if (request.method !== 'GET') {
      if (pathname.endsWith('/permission/test-permission/reply')) settled = true;
      if (pathname.endsWith('/form/test-form/reply')) answered = true;
      if (pathname.endsWith('/form/live-question/reply')) chatForm = undefined;
      writes.push({path:pathname, data:JSON.parse(request.postData || '{}')});
      if (/\/form\/[^/]+\/reply$/.test(pathname)) return cdp('Fetch.fulfillRequest', {requestId,responseCode:204});
      return json({});
    }
    reads.set(pathname, (reads.get(pathname) || 0) + 1);
    if (pathname === '/api/model') return json({data:[
      {id:'hidden',providerID:'test',name:'Disabled model',enabled:false},
      {id:'lite-test',providerID:'test',name:'Test model',enabled:true,variants:[{id:'low'}]},
    ]});
    if (pathname === '/api/fs/list') {
      const directory = url.searchParams.get('location[directory]') || 'C:\\Laptop';
      return json({location:{directory},data:directory.endsWith('\\Work') ? [] : [{type:'directory',path:'Work\\'},{type:'file',path:'skip.txt'}]});
    }
    if (liveMessage && pathname === `/api/session/${liveMessage.id}/message`) return json(liveMessage.reply);
    if (pathname.startsWith('/api/session/') && pathname.endsWith('/form')) return json({data:chatForm ? [chatForm] : []});
    if (pathname === '/api/permission/request') return json({data: settled ? [] : [{id:'test-permission',sessionID:'test',action:'read',resources:['example.txt']}]});
    if (pathname === '/api/form') return json({data: answered ? [] : [{id:'test-form',sessionID:'test',title:'Test question',fields:[{key:'pick',type:'string',required:true,options:[{value:'a',label:'Option A'}]}]}]});
    return cdp('Fetch.continueRequest', {requestId});
  };
  await cdp('Fetch.enable', { patterns: ['/__mobile_lite__/*', '/api/*'].map(p => ({ urlPattern: origin + p })) });
  await cdp('Page.navigate', { url: origin + '/__mobile_lite__/' });
  await awaitCondition(`!!document.querySelector('main article button') && document.querySelector('h1').textContent==='Laptop sessions'`);
  await evaluate(`(() => {
    Object.defineProperty(document, 'hidden', {get: () => false});
    window.setWorkspaceActive(true);
    window.EventSource = class {
      constructor() { window.testStream = this; setTimeout(() => { if (!this.closed) this.onopen?.(); }, 0); }
      close() { this.closed = true; }
      send(data) { if (!this.closed) this.onmessage?.({data:JSON.stringify(data)}); }
    };
  })()`);
  await evaluate(`document.querySelector('main article button').click()`);
  await awaitCondition(`!!document.querySelector('textarea') && document.querySelector('#status').textContent===''`);
  await awaitCondition(`!!document.querySelector('main article .text')`);
  const sessionId = await evaluate('session.id');
  const byText = text => `[...document.querySelectorAll('main button')].find(n=>n.textContent===${JSON.stringify(text)})`;
  if (reads.has('/api/model')) throw new Error('Models should not load before opening the picker');
  await evaluate(`[...document.querySelectorAll('main form button')].find(n=>n.textContent.toLowerCase().includes('model')).click()`);
  await awaitCondition(`!!document.querySelector('main form select')`);
  if (await evaluate(`document.querySelector('main form').textContent.includes('Disabled model')`)) throw new Error('Disabled model offered');
  await evaluate(`(()=>{const [model, variant]=document.querySelectorAll('main form select'); model.value='0'; model.onchange(); variant.value='low'; (${byText('Use model')}).click();})()`);
  await awaitCondition(`Boolean(${byText('Model: Test model · low')})`);
  await evaluate(`(()=>{const file=document.querySelector('input[type=file]'); const data=new DataTransfer(); data.items.add(new File([new Uint8Array([1,2,3])], 'fixture.png', {type:'image/png'})); file.files=data.files; file.onchange(); file.form.requestSubmit();})()`);
  await awaitCondition(`document.querySelector('input[type=file]').files.length===0`);
  if (writes[0]?.path !== `/api/session/${sessionId}/model` || writes[0].data.model.id !== 'lite-test' || writes[0].data.model.providerID !== 'test' || writes[0].data.model.variant !== 'low') throw new Error('Incorrect model switch payload');
  if (writes[1]?.path !== `/api/session/${sessionId}/prompt` || writes[1].data.files[0].uri !== 'data:image/png;base64,AQID') throw new Error('Incorrect image prompt payload');
  writes.length = 0;
  console.log('PASS: model list loads on demand, variant switch and image attachment (mock writes)');
  await awaitCondition(`!!window.testStream`);
  await evaluate(`window.testStream.send(${JSON.stringify({type:'session.text.delta',data:{sessionID:sessionId,assistantMessageID:'fixture',delta:'Test live preview'}})})`);
  await awaitCondition(`document.querySelector('main').textContent.includes('Test live preview')`);
  liveMessage = {id:sessionId,reply:{data:[{id:'fixture',type:'assistant',time:{completed:1},content:[
    {type:'text',text:'Test completed reply'}, {type:'tool',name:'Test tool',state:{status:'completed',content:[
      {type:'file',mime:'image/png',uri:'data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+/ZuoAAAAASUVORK5CYII='}]}},
  ]}],cursor:{}}};
  await evaluate(`window.testStream.send(${JSON.stringify({type:'session.text.ended',data:{sessionID:sessionId}})})`);
  await awaitCondition(`document.querySelector('main').textContent.includes('Test completed reply') && !document.querySelector('main').textContent.includes('Test live preview')`);
  await evaluate(`[...document.querySelectorAll('details')].find(n=>n.textContent.includes('Test tool')).open=true`);
  const showImage = `[...document.querySelectorAll('button')].find(n=>n.textContent==='Show image')`;
  await awaitCondition(`Boolean(${showImage}) && !document.querySelector('main img')`);
  await evaluate(`(${showImage}).click()`);
  await awaitCondition(`Boolean(document.querySelector('main img')?.naturalWidth)`);
  console.log('PASS: batched live preview, tool output, and tap-to-load image (fixture)');
  chatForm = {id:'live-question',sessionID:sessionId,title:'Questions',metadata:{kind:'question'},fields:[
    {key:'q0',title:'Phone test',type:'string',custom:true,options:[{value:'Blue',label:'Blue'},{value:'Green',label:'Green'}]},
  ]};
  await evaluate(`window.testStream.send(${JSON.stringify({type:'form.created',data:{form:chatForm}})})`);
  await awaitCondition(`!document.querySelector('#request-banner').hidden && !document.querySelector('#chat-requests').hidden && document.querySelectorAll('#chat-requests input[type=radio]').length===2`);
  await evaluate(`document.querySelector('#request-banner').click()`);
  await awaitCondition(`document.querySelector('#chat-requests').hidden`);
  await evaluate(`document.querySelector('#request-banner').click()`);
  await awaitCondition(`!document.querySelector('#chat-requests').hidden`);
  await evaluate(`document.querySelector('#chat-requests form').requestSubmit()`);
  await awaitCondition(`document.querySelector('#answer-status').textContent.includes('Select an answer')`);
  if (writes.length) throw new Error('Empty question answer was submitted');
  await evaluate(`(()=>{const choice=document.querySelector('#chat-requests input[value="1"]');choice.click();choice.form.requestSubmit();})()`);
  await awaitCondition(`document.querySelector('#request-banner').hidden`);
  await awaitCondition(`document.querySelector('#answer-status').textContent==='Answer sent.'`);
  if (writes[0]?.path !== `/api/session/${sessionId}/form/live-question/reply` || writes[0].data.answer.q0 !== 'Green') throw new Error('Incorrect live chat question reply');
  writes.length = 0;
  console.log('PASS: live chat question banner, visible choices, and reply (fixture)');
  const testSession = process.env.OPENCODE_TEST_SESSION;
  if (/^ses_[A-Za-z0-9]+$/.test(testSession || '')) {
    const localPair = execFileSync(process.env.ComSpec, ['/d','/c','opencode pair'], {encoding:'utf8',stdio:['ignore','pipe','ignore']})
      .match(/http:\/\/127\.0\.0\.1:\d+\/auth\/connect\/[A-Za-z0-9._~-]+/)[0];
    const login = await fetch(localPair, {redirect:'manual',headers:{accept:'text/html'}});
    const headers = {cookie:login.headers.get('set-cookie').split(';')[0],'content-type':'application/json'};
    const local = (apiPath, options = {}) => fetch(new URL(apiPath, localPair), {headers,signal:AbortSignal.timeout(8000),...options});
    const base = `/api/session/${testSession}`;
    const info = (await (await local(base)).json()).data;
    for (const multiple of [false, true]) {
      const created = await local(base + '/form', {method:'POST',body:JSON.stringify({
        title:'Mobile answer integration test', metadata:{kind:'question'}, fields:[{
          key:'q0',title:'Pick a color',type:multiple ? 'multiselect' : 'string',custom:true,
          options:['Blue','Green','Orange'].map(color => ({label:color,value:color})),
        }],
      })});
      if (!created.ok) throw new Error('Cannot create integration form: HTTP ' + created.status);
      const form = (await created.json()).data;
      realFormPath = base + '/form/' + form.id;
      try {
        await evaluate(`viewChat(${JSON.stringify(info)})`);
        await awaitCondition(`!document.querySelector('#chat-requests').hidden && document.querySelector('#chat-requests').textContent.includes('Mobile answer integration test')`);
        await evaluate(`(()=>{const inputs=document.querySelectorAll('#chat-requests input[type=${multiple ? 'checkbox' : 'radio'}]');inputs[1].click();${multiple ? 'inputs[2].click();' : ''}inputs[1].form.requestSubmit();})()`);
        await awaitCondition(`document.querySelector('#answer-status').textContent==='Answer sent.'`);
        const state = (await (await local(realFormPath)).json()).data.state;
        if (state.status !== 'answered' || JSON.stringify(state.answer.q0) !== JSON.stringify(multiple ? ['Green','Orange'] : 'Green')) throw new Error('OpenCode did not store the selected answer');
      } finally {
        const state = (await (await local(realFormPath)).json()).data.state;
        if (state.status === 'pending') await local(realFormPath, {method:'DELETE'});
        realFormPath = undefined;
      }
    }
    console.log('PASS: real OpenCode stored single and multiple answers sent by the mobile UI' + (remote ? ' over the metered route' : ''));
  }
  await evaluate(`document.querySelector('#projects').click()`);
  await awaitCondition(`window.testStream.closed`);
  await awaitCondition(`document.querySelector('h1').textContent==='Laptop projects' && !!document.querySelector('main article button')`);
  await evaluate(`document.querySelector('main article button').click()`);
  await awaitCondition(`[...document.querySelectorAll('main button')].some(n=>n.textContent==='New chat') && document.querySelector('#status').textContent===''`);
  console.log('PASS: authenticated sessions, chat history, and project navigation');
  await evaluate(`document.querySelector('#projects').click()`);
  await awaitCondition(`document.querySelector('h1').textContent==='Laptop projects' && !!document.querySelector('main article button')`);
  if (reads.get('/api/project') !== 1) throw new Error('Reopening projects should reuse the recent result');
  await evaluate(`refreshWorkspace()`);
  await awaitCondition(`!!document.querySelector('main article button') && document.querySelector('#status').textContent===''`);
  if (reads.get('/api/project') !== 2) throw new Error('Refresh should fetch projects again');
  console.log('PASS: recent lists are reused and Refresh fetches again');
  await evaluate(`(${byText('Add project')}).click()`);
  await awaitCondition(`Boolean(${byText('Work')})`);
  if (await evaluate(`Boolean(${byText('skip.txt')})`)) throw new Error('Files should not be offered as project folders');
  await evaluate(`(${byText('Work')}).click()`);
  await awaitCondition(`Boolean(${byText('Use this folder')}) && document.querySelector('main input').value.endsWith('Work')`);
  await evaluate(`(${byText('Use this folder')}).click()`);
  await awaitCondition(`Boolean(${byText('New chat')}) && document.querySelector('h1').textContent==='Work sessions'`);
  await evaluate(`document.querySelector('#projects').click()`);
  await awaitCondition(`Boolean(${byText('Work')})`);
  console.log('PASS: Lite folder picker and saved project shortcut');
  await evaluate(`document.querySelector('#requests').click()`);
  const pick = `document.querySelector('main select')`;
  await awaitCondition(`!!${pick}`);
  await evaluate(`(()=>{${pick}.value='0';${pick}.form.requestSubmit();})()`);
  const deny = `[...document.querySelectorAll('main button')].find(n=>n.textContent==='Deny')`;
  await awaitCondition(`!${pick} && Boolean(${deny})`);
  await evaluate(`(${deny}).click()`);
  await awaitCondition(`document.querySelector('main').textContent.includes('No pending requests')`);
  if (writes.length !== 2 || writes[0].data.answer?.pick !== 'a' || writes[1].data.decision !== 'reject') throw new Error('Incorrect reply payload');
  if (reads.get('/api/permission/request') !== 3 || reads.get('/api/form') !== 3) throw new Error('Pending requests should always be fetched');
  console.log('PASS: question and permission reply payloads (mock requests only)');
} finally {
  ws?.close();
  if (start.exitCode === null) { start.kill(); await once(start, 'exit'); }
  await fs.rm(temp, { recursive: true, force: true }).catch(() => {});
}
