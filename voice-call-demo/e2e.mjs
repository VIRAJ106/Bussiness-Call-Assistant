import assert from 'node:assert/strict';
import {spawn} from 'node:child_process';
import {existsSync, mkdtempSync, readFileSync, readdirSync, rmSync} from 'node:fs';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
import {createServer} from 'node:net';

const browserExe = process.env.CHROME_PATH || [
  'C:/Program Files/Google/Chrome/Application/chrome.exe',
  'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe',
  '/usr/bin/google-chrome', '/usr/bin/chromium'
].find(existsSync);
assert.ok(browserExe, 'Install Chrome or Edge, or set CHROME_PATH.');
const folder = 'services/voice-agent-service/build/libs';
const jar = readdirSync(folder).find(name => name.endsWith('.jar') && !name.endsWith('-plain.jar'));
assert.ok(jar, 'Build the voice-agent-service bootJar first.');
const temp = mkdtempSync(join(tmpdir(), 'dayclose-e2e-'));
const holds = join(temp, 'holds.json');

async function waitFor(check, timeout = 30000) {
    const deadline = Date.now() + timeout;
    while (Date.now() < deadline) {
        const result = await check();
        if (result) return result;
        await new Promise(resolve => setTimeout(resolve, 80));
    }
    throw new Error('Timed out waiting for test condition.');
}

const server = createServer().listen(0, '127.0.0.1');
await new Promise(resolve => server.once('listening', resolve));
const port = server.address().port;
await new Promise(resolve => server.close(resolve));
const base = 'http://127.0.0.1:' + port;
const java = process.env.JAVA_HOME ? join(process.env.JAVA_HOME,'bin','java') : 'java';
let backend, chrome, ws, log = '';
const testMode = process.env.DAYCLOSE_E2E_OLLAMA === '1' ? 'ollama' : 'demo';

async function startBackend() {
    backend = spawn(java, ['-jar', join(folder, jar), '--spring.profiles.active=demo', '--server.port=' + port,
        '--dayclose.mode=' + testMode, '--dayclose.demo.holds-file=' + holds],
        {windowsHide:true, stdio:['ignore','pipe','pipe']});
    backend.on('error', error => { log += String(error); });
    for (const stream of [backend.stdout, backend.stderr]) stream.on('data', data => { log += data.toString(); });
    await waitFor(async () => {
        try { return (await (await fetch(base + '/v1/voice/health')).json()).mode === testMode; }
        catch { return false; }
    });
}
async function stopBackend() {
    if (backend && backend.exitCode === null && backend.signalCode === null) {
        const done = new Promise(resolve => backend.once('exit',resolve));
        backend.kill();
        await done;
    }
}
try {
    await startBackend();
    chrome = spawn(browserExe, ['--headless=new','--disable-gpu','--no-first-run','--no-default-browser-check',
        '--remote-debugging-port=0','--user-data-dir=' + join(temp,'profile'),'about:blank'],
        {windowsHide:true,stdio:'ignore'});
    const debugFile = join(temp,'profile','DevToolsActivePort');
    const debugPort = await waitFor(() => {
        if (!existsSync(debugFile)) return false;
        return Number(readFileSync(debugFile,'utf8').split(/\r?\n/)[0]);
    });
    const pages = await (await fetch('http://127.0.0.1:' + debugPort + '/json/list')).json();
    ws = new WebSocket(pages.find(page => page.type === 'page').webSocketDebuggerUrl);
    await new Promise((resolve,reject) => {
        ws.addEventListener('open',resolve,{once:true});
        ws.addEventListener('error',reject,{once:true});
    });
    let id = 0;
    const pending = new Map();
    ws.addEventListener('message', event => {
        const data = JSON.parse(event.data);
        if (pending.has(data.id)) {
            const [resolve,reject] = pending.get(data.id);
            pending.delete(data.id);
            if (data.error) reject(new Error(data.error.message)); else resolve(data.result);
        }
    });
    const cdp = (method,params={}) => new Promise((resolve,reject) => {
        const seq = ++id;
        pending.set(seq,[resolve,reject]);
        ws.send(JSON.stringify({id:seq,method,params}));
    });
    const run = async expression => {
        const result = await cdp('Runtime.evaluate',{expression,returnByValue:true});
        if (result.exceptionDetails) throw new Error(result.exceptionDetails.exception.description);
        return result.result.value;
    };
    await cdp('Page.navigate',{url:base});
    await waitFor(() => run("document.querySelector('#mode')?.textContent.includes('Local')"));
    await run("document.querySelector('#speakReplies').checked = false");
    const send = async (text, expected) => {
        const n = await run("document.querySelectorAll('.assistant-message').length");
        await run("document.querySelector('#messageInput').value = " + JSON.stringify(text) +
            "; document.querySelector('#sendButton').click()");
        const reply = await waitFor(() => run("document.querySelectorAll('.assistant-message').length > " + n +
            " && Array.from(document.querySelectorAll('.assistant-message .content')).at(-1).textContent"));
        assert.match(reply, expected);
        return reply;
    };
    if (testMode === 'ollama') {
        const modelReply = await (await fetch(base + '/v1/voice/chat', {
            method:'POST',headers:{'content-type':'application/json'},
            body: JSON.stringify({message:'Could you check whether your wireless earbuds are on the shelf?'})
        })).json();
        assert.equal(modelReply.usedLocalModel, true);
        assert.match(modelReply.reply, /AirPods Pro has 12/);
        await send('Could you check whether your wireless earbuds are on the shelf?', /AirPods Pro has 12/);
        console.log('PASS: real local Ollama interpretation reaches inventory through the Java backend.');
    }
    await send('Do you have iPhone 15 Pro?', /5 unit\(s\) available/);
    await send('Reserve two', /confirm: hold 2/);
    assert.ok(!existsSync(holds), 'A prompt alone must not reserve stock');
    await send('No', /haven.t placed a hold/);
    await send('Reserve two', /confirm: hold 2/);
    await send('Yes', /30-minute hold.*reference.*not a confirmed order/);
    assert.equal(JSON.parse(readFileSync(holds,'utf8'))[0].quantity, 2);
    await send('Yes', /no hold waiting/i);
    const old = await run('sessionId');
    await run("document.querySelector('#stopButton').click()");
    await waitFor(async () => (await fetch(base + '/v1/voice/chat', {
        method:'POST',headers:{'content-type':'application/json'},
        body:JSON.stringify({sessionId:old,message:'hello'})
    })).status === 404);
    await send('Check iPhone 15 Pro', /3 unit\(s\) available/);
    await send('Reserve 4', /can.t hold 4/);
    await send('Do you have iPhone 14?', /out of stock/);
    await send('Do you have iPhone 99?', /don.t see that product/);
    await stopBackend();
    await startBackend();
    await cdp('Page.navigate',{url:base});
    await waitFor(() => run("document.querySelector('#mode')?.textContent.includes('Local')"));
    await run("document.querySelector('#speakReplies').checked = false");
    await send('Check iPhone 15 Pro', /3 unit\(s\) available/);

    // Verify browser speech wiring with a synthetic transcript and spoken-reply capture.
    await cdp('Page.enable');
    await cdp('Page.addScriptToEvaluateOnNewDocument',{source:`
        window.SpeechRecognition = class {
            start() {
                this.onstart?.();
                setTimeout(() => this.onresult?.({results:[[{transcript:'Do you have iPad Air?'}]]}), 20);
            }
            abort() {}
        };
        window.spoken = [];
        window.speechSynthesis.speak = utterance => window.spoken.push(utterance.text);
    `});
    await cdp('Page.navigate',{url:base + '/?speech-test=1'});
    await waitFor(() => run("Boolean(window.spoken) && document.querySelector('#micButton')?.disabled === false"));
    await run("document.querySelector('#micButton').click()");
    const spoken = await waitFor(() => run('window.spoken.at(-1)'));
    assert.match(spoken,/iPad Air has 8/);
    console.log('PASS: synthetic speech recognition reaches the backend and its reply reaches speech synthesis.');
    console.log('PASS: Chrome UI → Java API → confirmed hold → persisted inventory after restart; cancellation, duplicate confirmation, oversell prevention, unknown stock and call reset verified.');
} catch (error) {
    console.error(log.split(/\r?\n/).filter(line => !line.trim().startsWith('at ')).slice(-30).join('\n'));
    throw error;
} finally {
    if (ws) ws.close();
    if (chrome) chrome.kill();
    await stopBackend();
    try { rmSync(temp,{recursive:true,force:true}); } catch { /* Chromium may hold temporary files briefly. */ }
}
