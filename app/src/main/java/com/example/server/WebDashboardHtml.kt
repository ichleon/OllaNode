package com.example.server

object WebDashboardHtml {
    const val HTML: String = """<!DOCTYPE html>
<html lang="de">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>OllaNode Web-UI</title>
<style>
:root{--bg:#0A0E12;--surf:#11171F;--raised:#18212C;--border:#1F2D3A;--green:#00E676;--cyan:#00E5FF;--amber:#FFB300;--red:#FF5252;--txt:#E6F1F5;--muted:#7E95A8;--mono:'JetBrains Mono','Fira Code',ui-monospace,Menlo,Consolas,monospace;--sans:Inter,-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif}
*{box-sizing:border-box;margin:0;padding:0}
body{background:var(--bg);color:var(--txt);font-family:var(--sans);min-height:100vh;display:flex;flex-direction:column}
header{background:var(--surf);border-bottom:1px solid var(--border);padding:14px 20px;display:flex;flex-wrap:wrap;align-items:center;justify-content:space-between;gap:12px}
.brand{display:flex;align-items:center;gap:10px;font-family:var(--mono);font-weight:700;font-size:17px;letter-spacing:.3px}
.dot{width:10px;height:10px;border-radius:50%;background:var(--green);box-shadow:0 0 10px var(--green)}
.pills{display:flex;gap:8px;flex-wrap:wrap;font-family:var(--mono);font-size:11px}
.pill{background:var(--raised);border:1px solid var(--border);padding:5px 10px;border-radius:999px;color:var(--muted)}
.pill strong{color:var(--cyan)}
nav{display:flex;gap:6px;padding:10px 20px 0;background:var(--surf);border-bottom:1px solid var(--border)}
nav button{background:none;border:none;color:var(--muted);padding:10px 14px;cursor:pointer;font-size:13px;font-weight:600;border-bottom:2px solid transparent;transition:.15s}
nav button.active{color:var(--green);border-bottom-color:var(--green)}
main{flex:1;max-width:1060px;width:100%;margin:0 auto;padding:18px 20px;display:flex;flex-direction:column;gap:14px}
.panel{display:none;flex-direction:column;gap:14px}
.panel.active{display:flex}
.card{background:var(--surf);border:1px solid var(--border);border-radius:12px;padding:16px}
.card h3{font-size:13px;text-transform:uppercase;letter-spacing:1px;color:var(--cyan);font-family:var(--mono);margin-bottom:10px}
.row{display:flex;gap:10px;flex-wrap:wrap;align-items:center}
.chat-box{background:#080B0F;border:1px solid var(--border);border-radius:10px;padding:14px;min-height:320px;max-height:56vh;overflow-y:auto;display:flex;flex-direction:column;gap:12px;font-family:var(--mono);font-size:13px;line-height:1.55}
.msg{padding:10px 12px;border-radius:8px;white-space:pre-wrap;word-break:break-word}
.msg.user{background:var(--raised);border-left:3px solid var(--cyan);align-self:flex-end;max-width:85%}
.msg.assistant{background:#0C1419;border-left:3px solid var(--green);align-self:flex-start;max-width:92%}
.msg.err{background:#2A1012;border-left:3px solid var(--red);color:#FF9E9E}
.meta{font-size:10px;color:var(--muted);margin-top:6px}
input,select,textarea{background:var(--raised);border:1px solid var(--border);color:var(--txt);border-radius:8px;padding:10px 12px;font-family:var(--mono);font-size:13px;outline:none}
input:focus,select:focus,textarea:focus{border-color:var(--cyan)}
button.btn{background:var(--green);color:#032111;border:none;border-radius:8px;padding:10px 16px;font-weight:700;cursor:pointer;font-size:13px;font-family:var(--sans)}
button.btn:disabled{opacity:.5;cursor:not-allowed}
button.btn-sec{background:var(--raised);color:var(--txt);border:1px solid var(--border);border-radius:8px;padding:8px 12px;cursor:pointer;font-size:12px;font-family:var(--mono)}
button.btn-sec:hover{border-color:var(--cyan);color:var(--cyan)}
button.btn-del{background:#2A1012;color:var(--red);border:1px solid #592024;border-radius:8px;padding:7px 11px;cursor:pointer;font-size:12px}
table{width:100%;border-collapse:collapse;font-family:var(--mono);font-size:12px}
th,td{text-align:left;padding:9px 8px;border-bottom:1px solid var(--border)}
th{color:var(--muted);font-weight:600;font-size:11px;text-transform:uppercase}
.badge{padding:2px 7px;border-radius:4px;font-size:10px;font-weight:700}
.b-ok{background:#0B2E1E;color:var(--green)}
.b-warn{background:#332506;color:var(--amber)}
.b-err{background:#381214;color:var(--red)}
.b-get{background:#092A33;color:var(--cyan)}
pre.snip{background:#080B0F;border:1px solid var(--border);padding:12px;border-radius:8px;overflow-x:auto;font-family:var(--mono);font-size:12px;color:var(--green)}
.stats{display:grid;grid-template-columns:repeat(auto-fit,minmax(170px,1fr));gap:10px}
.stat{background:var(--raised);border:1px solid var(--border);border-radius:10px;padding:12px}
.stat .k{font-size:10px;color:var(--muted);font-family:var(--mono);text-transform:uppercase}
.stat .v{font-size:19px;font-weight:700;font-family:var(--mono);color:var(--txt);margin-top:4px}
.muted{color:var(--muted);font-size:12px}
</style>
</head>
<body>
<header>
  <div class="brand"><span class="dot" id="sdot"></span><span>OllaNode</span></div>
  <div class="pills">
    <span class="pill">MODELL: <strong id="pModel">—</strong></span>
    <span class="pill">RAM: <strong id="pRam">—</strong></span>
    <span class="pill">UPTIME: <strong id="pUp">—</strong></span>
    <span class="pill">REQ: <strong id="pReq">0</strong></span>
  </div>
</header>
<nav>
  <button class="active" data-tab="chat">Terminal / Chat</button>
  <button data-tab="models">Modelle</button>
  <button data-tab="logs">Live-Logs</button>
  <button data-tab="api">API &amp; Snippets</button>
</nav>
<main>
  <section class="panel active" id="tab-chat">
    <div class="card">
      <div class="row" style="margin-bottom:10px;justify-content:space-between">
        <div class="row">
          <select id="modelSelect"><option value="">Kein Modell geladen</option></select>
          <label class="muted">Temp <input id="tempInput" type="number" min="0" max="2" step="0.1" value="0.7" style="width:72px;padding:6px 8px"></label>
        </div>
        <button class="btn-sec" id="clearChatBtn">Verlauf leeren</button>
      </div>
      <div class="chat-box" id="chatBox">
        <div class="muted">&gt; Bereit. Stelle eine Frage an dein lokales Android-Modell.</div>
      </div>
      <div class="row" style="margin-top:12px">
        <input id="promptInput" style="flex:1" placeholder="Prompt eingeben… (Enter zum Senden)">
        <button class="btn" id="sendBtn">Senden</button>
        <button class="btn-del" id="stopBtn" style="display:none">Stop</button>
      </div>
    </div>
  </section>

  <section class="panel" id="tab-models">
    <div class="card">
      <h3>Installierte GGUF-Modelle</h3>
      <div id="modelsList" class="muted">Lade…</div>
    </div>
    <div class="card">
      <h3>Modell laden / Pull via URL oder Tag</h3>
      <div class="row">
        <input id="pullTag" placeholder="Tag (z.B. smollm2:135m)" style="min-width:200px">
        <input id="pullUrl" placeholder="Optionale direkte .gguf URL" style="flex:1;min-width:220px">
        <button class="btn" id="pullBtn">Pull starten</button>
      </div>
      <div id="pullStatus" class="muted" style="margin-top:8px;font-family:var(--mono)"></div>
    </div>
  </section>

  <section class="panel" id="tab-logs">
    <div class="card">
      <div class="row" style="justify-content:space-between;margin-bottom:10px">
        <h3 style="margin:0">API Request Monitor (Echtzeit)</h3>
        <button class="btn-sec" id="refreshLogsBtn">Aktualisieren</button>
      </div>
      <div style="overflow-x:auto">
        <table>
          <thead><tr><th>Zeit</th><th>Methode</th><th>Pfad</th><th>Client</th><th>Status</th><th>Latenz</th></tr></thead>
          <tbody id="logsBody"></tbody>
        </table>
      </div>
    </div>
  </section>

  <section class="panel" id="tab-api">
    <div class="stats" id="statusGrid"></div>
    <div class="card">
      <h3>curl Schnelltest</h3>
      <pre class="snip" id="curlSnip"></pre>
      <div style="margin-top:8px"><button class="btn-sec" onclick="copyText(curlSnip.textContent)">Kopieren</button></div>
    </div>
    <div class="card">
      <h3>Python (ollama SDK)</h3>
      <pre class="snip" id="pySnip"></pre>
      <div style="margin-top:8px"><button class="btn-sec" onclick="copyText(pySnip.textContent)">Kopieren</button></div>
    </div>
  </section>
</main>
<script>
const base = location.origin;
let abortCtrl = null;
const qs = id => document.getElementById(id);

document.querySelectorAll('nav button').forEach(b => {
  b.addEventListener('click', () => {
    document.querySelectorAll('nav button').forEach(x => x.classList.remove('active'));
    document.querySelectorAll('.panel').forEach(x => x.classList.remove('active'));
    b.classList.add('active');
    qs('tab-' + b.dataset.tab).classList.add('active');
    if (b.dataset.tab === 'models') loadModels();
    if (b.dataset.tab === 'logs') loadLogs();
  });
});

function fmtBytes(b){
  if(!b||b<=0) return '—';
  const u=['B','KB','MB','GB'];let i=0;while(b>=1024&&i<u.length-1){b/=1024;i++;}
  return b.toFixed(i>1?2:0)+' '+u[i];
}
function fmtUp(s){
  const h=Math.floor(s/3600),m=Math.floor((s%3600)/60),sec=s%60;
  return (h>0?h+'h ':'')+m+'m '+sec+'s';
}
async function copyText(t){
  try{await navigator.clipboard.writeText(t);}catch(_){}
}

async function refreshStatus(){
  try{
    const r = await fetch(base+'/api/status');
    const d = await r.json();
    qs('pModel').textContent = d.loaded_model || 'keines';
    qs('pRam').textContent = d.ram_used_mb + ' / ' + d.ram_total_mb + ' MB';
    qs('pUp').textContent = fmtUp(d.uptime_seconds||0);
    qs('pReq').textContent = d.total_requests||0;
    const m = d.loaded_model || 'modell:tag';
    qs('curlSnip').textContent = 'curl ' + base + '/api/generate -d \'{"model":"' + m + '","prompt":"Erkläre Docker kurz","stream":false}\'';
    qs('pySnip').textContent = "from ollama import Client\nclient = Client(host='" + base + "')\nres = client.generate(model='" + m + "', prompt='Hallo vom PC!')\nprint(res['response'])";
    qs('statusGrid').innerHTML =
      '<div class="stat"><div class="k">Host / Port</div><div class="v" style="font-size:15px">' + d.local_ip + ':' + d.port + '</div></div>' +
      '<div class="stat"><div class="k">Aktive Anfragen</div><div class="v">' + (d.active_requests||0) + '</div></div>' +
      '<div class="stat"><div class="k">Gesamt Requests</div><div class="v">' + (d.total_requests||0) + '</div></div>' +
      '<div class="stat"><div class="k">WakeLock / WiFi</div><div class="v" style="font-size:15px;color:' + (d.wake_lock?'var(--green)':'var(--muted)') + '">' + (d.wake_lock?'AKTIV':'AUS') + '</div></div>';
  }catch(_){}
}

async function loadModels(){
  try{
    const [tRes, pRes] = await Promise.all([fetch(base+'/api/tags'), fetch(base+'/api/ps')]);
    const tags = (await tRes.json()).models || [];
    const loaded = ((await pRes.json()).models || []).map(x => x.name);
    const sel = qs('modelSelect');
    const prev = sel.value;
    sel.innerHTML = tags.length ? tags.map(m => '<option value="' + m.name + '">' + m.name + (loaded.includes(m.name)?' ● RAM':'') + '</option>').join('') : '<option value="">Kein Modell installiert</option>';
    if(loaded.length) sel.value = loaded[0]; else if(prev) sel.value = prev;
    if(!tags.length){
      qs('modelsList').innerHTML = '<div class="muted">Keine Modelle auf dem Gerät. Starte unten einen Pull oder importiere in der App eine .gguf-Datei.</div>';
      return;
    }
    qs('modelsList').innerHTML = '<table><thead><tr><th>Tag</th><th>Größe</th><th>Quant</th><th>Status</th><th>Aktion</th></tr></thead><tbody>' +
      tags.map(m => {
        const isOn = loaded.includes(m.name);
        const btn = isOn
          ? '<button class="btn-sec" onclick="unloadModel()">Entladen</button>'
          : '<button class="btn-sec" onclick="loadModel(\'' + m.name + '\')">Laden</button>';
        return '<tr>' +
          '<td style="color:var(--cyan)">' + m.name + '</td>' +
          '<td>' + fmtBytes(m.size) + '</td>' +
          '<td>' + (m.details && m.details.quantization_level ? m.details.quantization_level : 'GGUF') + '</td>' +
          '<td>' + (isOn ? '<span class="badge b-ok">IM RAM</span>' : '<span class="muted">Disk</span>') + '</td>' +
          '<td class="row">' + btn + '<button class="btn-del" onclick="deleteModel(\'' + m.name + '\')">Löschen</button></td></tr>';
      }).join('') + '</tbody></table>';
  }catch(e){
    qs('modelsList').textContent = 'Fehler beim Laden: '+e.message;
  }
}

async function loadModel(name){
  await fetch(base+'/api/load',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({model:name})});
  await refreshStatus(); await loadModels();
}
async function unloadModel(){
  await fetch(base+'/api/unload',{method:'POST'});
  await refreshStatus(); await loadModels();
}
async function deleteModel(name){
  if(!confirm('Modell '+name+' wirklich löschen?')) return;
  await fetch(base+'/api/delete',{method:'DELETE',headers:{'Content-Type':'application/json'},body:JSON.stringify({model:name})});
  await refreshStatus(); await loadModels();
}

async function loadLogs(){
  try{
    const r = await fetch(base+'/api/logs');
    const logs = (await r.json()).logs || [];
    qs('logsBody').innerHTML = logs.map(l => {
      const t = new Date(l.timestamp).toLocaleTimeString('de-DE');
      const mc = l.method==='GET'?'b-get':l.method==='DELETE'?'b-err':'b-warn';
      const sc = l.status_code>=400?'var(--red)':'var(--green)';
      return '<tr><td class="muted">' + t + '</td><td><span class="badge ' + mc + '">' + l.method + '</span></td><td>' + l.path + '</td><td class="muted">' + l.client_ip + '</td><td style="color:' + sc + ';font-weight:700">' + l.status_code + '</td><td class="muted">' + l.latency_ms + ' ms</td></tr>';
    }).join('') || '<tr><td colspan="6" class="muted">Keine Einträge</td></tr>';
  }catch(_){}
}

qs('pullBtn').onclick = async () => {
  const model = qs('pullTag').value.trim();
  const url = qs('pullUrl').value.trim();
  if(!model){qs('pullStatus').textContent='Bitte Modell-Tag angeben.';return;}
  qs('pullStatus').textContent='Starte Download…';
  try{
    const r = await fetch(base+'/api/pull',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({model,url,stream:true})});
    const reader = r.body.getReader();
    const dec = new TextDecoder();
    let buf='';
    while(true){
      const {value,done}=await reader.read();
      if(done) break;
      buf += dec.decode(value,{stream:true});
      const lines=buf.split('\n'); buf=lines.pop();
      for(const ln of lines){
        if(!ln.trim()) continue;
        try{
          const j=JSON.parse(ln);
          if(j.error){qs('pullStatus').textContent='Fehler: '+j.error;}
          else if(j.total){qs('pullStatus').textContent=j.status + ': ' + fmtBytes(j.completed||0) + ' / ' + fmtBytes(j.total);}
          else{qs('pullStatus').textContent=j.status||'Läuft…';}
        }catch(_){}
      }
    }
    loadModels();
  }catch(e){qs('pullStatus').textContent='Fehler: '+e.message;}
};

async function sendPrompt(){
  const prompt = qs('promptInput').value.trim();
  const model = qs('modelSelect').value;
  if(!prompt) return;
  const box = qs('chatBox');
  const uDiv = document.createElement('div'); uDiv.className='msg user'; uDiv.textContent=prompt; box.appendChild(uDiv);
  const aDiv = document.createElement('div'); aDiv.className='msg assistant'; aDiv.textContent='▌'; box.appendChild(aDiv);
  qs('promptInput').value=''; box.scrollTop = box.scrollHeight;
  qs('sendBtn').style.display='none'; qs('stopBtn').style.display='inline-block';
  abortCtrl = new AbortController();
  const t0 = performance.now();
  let full=''; let tokens=0;
  try{
    const res = await fetch(base+'/api/generate',{
      method:'POST',
      headers:{'Content-Type':'application/json'},
      signal: abortCtrl.signal,
      body:JSON.stringify({model,prompt,stream:true,options:{temperature:parseFloat(qs('tempInput').value)||0.7}})
    });
    if(!res.ok){
      const err = await res.json().catch(()=>({error:'HTTP '+res.status}));
      aDiv.className='msg err'; aDiv.textContent = err.error || ('Fehler '+res.status);
    }else{
      const reader = res.body.getReader(); const dec = new TextDecoder(); let buf='';
      while(true){
        const {value,done}=await reader.read(); if(done) break;
        buf += dec.decode(value,{stream:true});
        const lines = buf.split('\n'); buf = lines.pop();
        for(const ln of lines){
          if(!ln.trim()) continue;
          const j = JSON.parse(ln);
          if(j.error){aDiv.className='msg err'; aDiv.textContent=j.error;}
          if(j.response){full+=j.response;tokens++;aDiv.textContent=full+'▌';box.scrollTop=box.scrollHeight;}
          if(j.done){
            const sec = Math.max((performance.now()-t0)/1000,0.01);
            aDiv.textContent=full;
            const m=document.createElement('div');m.className='meta';m.textContent=tokens + ' Tokens · ' + (tokens/sec).toFixed(1) + ' tok/s · ' + sec.toFixed(1) + 's';
            aDiv.appendChild(m);
          }
        }
      }
    }
  }catch(e){
    if(e.name!=='AbortError'){aDiv.className='msg err';aDiv.textContent=e.message;}
    else{aDiv.textContent=full+' [abgebrochen]';}
  }finally{
    qs('sendBtn').style.display='inline-block'; qs('stopBtn').style.display='none'; abortCtrl=null; refreshStatus();
  }
}

qs('sendBtn').onclick = sendPrompt;
qs('stopBtn').onclick = () => { if(abortCtrl) abortCtrl.abort(); };
qs('promptInput').addEventListener('keydown', e => { if(e.key==='Enter') sendPrompt(); });
qs('clearChatBtn').onclick = () => { qs('chatBox').innerHTML='<div class="muted">&gt; Verlauf geleert.</div>'; };
qs('refreshLogsBtn').onclick = loadLogs;

refreshStatus(); loadModels(); loadLogs();
setInterval(() => {
  refreshStatus();
  if(qs('tab-logs').classList.contains('active')) loadLogs();
}, 2500);
</script>
</body>
</html>"""
}
