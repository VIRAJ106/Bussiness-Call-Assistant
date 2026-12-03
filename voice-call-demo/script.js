'use strict';
const byId = id => document.getElementById(id);
const feed = byId('conversationContainer');
const form = byId('messageForm');
const input = byId('messageInput');
const send = byId('sendButton');
const mic = byId('micButton');
const speech = window.speechSynthesis;
const Recognition = window.SpeechRecognition || window.webkitSpeechRecognition;
let sessionId = null;
let activeRequest = null;
let recognition = null;
let utterance = null;
let generation = 0;
let backendReady = false;

function setStatus(message) { byId('statusText').textContent = message; }
function setBusy(busy) {
    send.disabled = busy || !backendReady;
    mic.disabled = busy || !backendReady || !Recognition;
}
function addMessage(role, text) {
    const row = document.createElement('div');
    row.className = 'message ' + role + '-message';
    const label = document.createElement('div');
    label.className = 'avatar';
    label.textContent = role === 'user' ? 'You' : role === 'error' ? '!' : 'AI';
    const content = document.createElement('div');
    content.className = 'content';
    content.textContent = text;
    row.append(label, content);
    feed.append(row);
    feed.scrollTop = feed.scrollHeight;
}
function speak(text) {
    if (!speech || !window.SpeechSynthesisUtterance || !byId('speakReplies').checked) return;
    speech.cancel();
    utterance = new SpeechSynthesisUtterance(text);
    utterance.lang = 'en-US';
    speech.speak(utterance);
}
async function submitMessage(text) {
    text = text.trim();
    if (!text || activeRequest || !backendReady) return;
    if (recognition) {
        const current = recognition;
        recognition = null;
        current.abort();
    }
    const turn = generation;
    const abort = new AbortController();
    activeRequest = abort;
    const timeout = setTimeout(() => abort.abort(), 45000);
    setBusy(true);
    speech?.cancel();
    addMessage('user', text);
    setStatus('Processing…');
    try {
        const response = await fetch('/v1/voice/chat', {
            method: 'POST',
            headers: {'Content-Type': 'application/json'},
            body: JSON.stringify({sessionId, message: text}),
            signal: abort.signal
        });
        const data = await response.json();
        if (turn !== generation) {
            if (response.ok && data.sessionId) closeSession(data.sessionId);
            return;
        }
        if (!response.ok) {
            if (response.status === 404) sessionId = null;
            throw new Error(data.error || 'The backend returned ' + response.status + '.');
        }
        sessionId = data.sessionId;
        addMessage('assistant', data.reply);
        setStatus('Call active');
        speak(data.reply);
    } catch (error) {
        if (turn !== generation) return;
        addMessage('error', error.name === 'AbortError' ?
            'The request timed out. Check stock before retrying a confirmation.' : error.message);
        setStatus('Please try again');
    } finally {
        clearTimeout(timeout);
        if (activeRequest === abort) {
            activeRequest = null;
            setBusy(false);
        }
    }
}
form.addEventListener('submit', event => {
    event.preventDefault();
    if (activeRequest || !backendReady || !input.value.trim()) return;
    const text = input.value;
    input.value = '';
    void submitMessage(text);
});
mic.addEventListener('click', () => {
    if (!Recognition || activeRequest || recognition) return;
    speech?.cancel();
    const current = new Recognition();
    recognition = current;
    current.lang = 'en-US';
    current.onstart = () => { if (recognition === current) setStatus('Listening…'); };
    current.onresult = event => {
        if (recognition !== current) return;
        recognition = null;
        void submitMessage(event.results[0][0].transcript);
    };
    current.onerror = event => {
        if (recognition !== current) return;
        recognition = null;
        setStatus('Microphone unavailable (' + event.error + '). You can type instead.');
    };
    current.onend = () => {
        if (recognition !== current) return;
        recognition = null;
        setStatus(sessionId ? 'Call active' : 'Ready');
    };
    try { current.start(); }
    catch { recognition = null; setStatus('Could not start the microphone. You can type instead.'); }
});
function closeSession(id) {
    if (id) void fetch('/v1/voice/session/' + encodeURIComponent(id), {method:'DELETE', keepalive:true}).catch(() => {});
}
byId('stopButton').addEventListener('click', () => {
    generation++;
    if (recognition) {
        const current = recognition;
        recognition = null;
        current.abort();
    }
    speech?.cancel();
    closeSession(sessionId);
    sessionId = null;
    // Let an in-flight reply return so its newly created session can be closed.
    activeRequest = null;
    feed.replaceChildren();
    addMessage('assistant', 'Call ended. Type or speak to start a new one.');
    setStatus('Ready for a new call');
    setBusy(false);
});
byId('speakReplies').addEventListener('change', () => { if (!byId('speakReplies').checked) speech?.cancel(); });
addMessage('assistant', 'Welcome to DayClose. Ask about a product or request a temporary stock hold.');
setBusy(false);
fetch('/v1/voice/health').then(response => {
    if (!response.ok) throw new Error('Backend unavailable');
    return response.json();
}).then(data => {
    backendReady = true;
    byId('mode').textContent = data.mode === 'demo' ? 'Local demo • seeded inventory' : data.mode === 'ollama' ? 'Local AI • seeded inventory' : 'OpenAI • inventory service';
    setStatus(Recognition ? 'Ready' : 'Ready. Type a message below.');
    setBusy(false);
}).catch(() => setStatus('Could not reach the DayClose backend. Reload once it is running.'));
