package com.andserver

import java.io.File

/**
 * Renderizadores HTML5/CSS3/ES6 dedicados para cada tipo especializado de servidor do AndServer:
 * - Galeria de Fotos & Álbuns (gallery)
 * - Caixa de Coleta Segura / Write-Only (dropzone)
 * - Clipboard, Pastebin & Notas (clipboard)
 * - Servidor de Chat em Tempo Real (chat)
 * - Inspetor de Webhooks & Mock API (webhook)
 * - Servidor Proxy HTTP/CONNECT & PAC (proxy)
 * - Monitor de Telemetria & Prometheus (monitor)
 * - Console de API REST & WebSocket (api)
 * - Índice Rápido de Arquivos (files)
 */
object SpecializedWebRenderers {

    private fun pageShell(
        title: String,
        badge: String,
        subtitle: String,
        port: Int,
        accentHex: String = "#10b981",
        extraCss: String = "",
        bodyHtml: String,
        scriptJs: String
    ): String {
        val safeTitle = FormatUtils.escapeHtml(title)
        val safeBadge = FormatUtils.escapeHtml(badge)
        val safeSub = FormatUtils.escapeHtml(subtitle)
        return """<!doctype html><html lang="pt-br"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="theme-color" content="#080b12">
<title>$safeTitle · AndServer</title>
<style>
:root{
  --bg:#080b12;--card:rgba(16,24,39,0.86);--card-alt:rgba(24,34,54,0.78);
  --border:rgba(255,255,255,0.12);--border-subtle:rgba(255,255,255,0.06);
  --accent:$accentHex;--mint:#10b981;--sky:#38bdf8;--violet:#a855f7;--amber:#f59e0b;--rose:#f43f5e;
  --text:#f8fafc;--muted:#94a3b8;--subtle:#64748b;--radius:18px;--radius-sm:12px
}
*{box-sizing:border-box;margin:0;padding:0}
body{font:15px -apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,sans-serif;background:radial-gradient(circle at 50% -10%,rgba(56,189,248,0.12),transparent 55%),var(--bg);color:var(--text);padding:24px 18px 64px;max-width:1100px;margin:0 auto;min-height:100vh;-webkit-font-smoothing:antialiased}
header{display:flex;justify-content:space-between;align-items:center;flex-wrap:wrap;gap:14px;margin-bottom:24px;padding-bottom:18px;border-bottom:1px solid var(--border)}
.badge{display:inline-flex;align-items:center;gap:7px;background:var(--card-alt);border:1px solid var(--border);color:var(--accent);font-size:11px;font-weight:800;letter-spacing:.07em;padding:5px 12px;border-radius:999px;text-transform:uppercase}
.dot{width:7px;height:7px;border-radius:50%;background:var(--accent);box-shadow:0 0 10px var(--accent)}
h1{font-size:25px;font-weight:800;letter-spacing:-.02em;margin-top:6px}
.sub{color:var(--muted);font-size:13px;margin-top:2px}
.card{background:var(--card);backdrop-filter:blur(14px);border:1px solid var(--border);border-radius:var(--radius);padding:18px;margin-bottom:16px;box-shadow:0 10px 30px rgba(0,0,0,0.38)}
h2{font-size:16px;font-weight:700;margin-bottom:12px;display:flex;align-items:center;gap:8px}
.toolbar{display:flex;gap:10px;flex-wrap:wrap;align-items:center;margin-bottom:14px}
input,textarea,select{color:var(--text);background:var(--card-alt);border:1px solid var(--border);border-radius:10px;padding:10px 14px;font:inherit;font-size:14px;outline:none;width:100%}
input:focus,textarea:focus,select:focus{border-color:var(--accent)}
.btn{border:1px solid transparent;border-radius:10px;padding:10px 16px;font-weight:700;font-size:13px;cursor:pointer;display:inline-flex;align-items:center;justify-content:center;gap:6px;text-decoration:none;transition:all .15s;white-space:nowrap}
.btn-primary{background:var(--accent);color:#06090f}
.btn-primary:hover{opacity:.92;transform:translateY(-1px)}
.btn-secondary{background:var(--card-alt);color:var(--text);border-color:var(--border)}
.btn-secondary:hover{border-color:var(--accent)}
.btn-danger{background:rgba(244,63,94,0.16);color:#fda4af;border-color:rgba(244,63,94,0.3);padding:6px 11px;font-size:12px}
.btn-sm{padding:6px 11px;font-size:12px;border-radius:8px}
.grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(220px,1fr));gap:12px}
.stat{background:var(--card-alt);border:1px solid var(--border-subtle);border-radius:var(--radius-sm);padding:14px}
.stat .lbl{font-size:11px;color:var(--subtle);font-weight:700;text-transform:uppercase;letter-spacing:.05em}
.stat .val{font-size:20px;font-weight:800;margin-top:5px;word-break:break-all}
.mono{font-family:ui-monospace,SFMono-Regular,Consolas,monospace}
.muted{color:var(--muted)}
.hidden{display:none!important}
pre{background:rgba(8,11,18,0.85);border:1px solid var(--border-subtle);border-radius:10px;padding:12px;overflow-x:auto;font-size:12.5px;line-height:1.5;color:#e2e8f0}
$extraCss
@media(max-width:640px){body{padding:16px 12px 48px}h1{font-size:21px}.toolbar .btn{flex:1}}
</style></head><body>
<header>
  <div>
    <div class="badge"><span class="dot"></span>$safeBadge · PORTA $port</div>
    <h1>$safeTitle</h1>
    <div class="sub">$safeSub</div>
  </div>
  <div style="display:flex;gap:8px;align-items:center">
    <span class="badge" style="color:var(--mint)"><span class="dot" style="background:var(--mint)"></span>ONLINE</span>
  </div>
</header>
<main>$bodyHtml</main>
<script>$scriptJs</script>
</body></html>"""
    }

    /**
     * 1. GALERIA DE FOTOS & ÁLBUNS (gallery)
     */
    fun renderGalleryPortal(serverName: String, port: Int): String = pageShell(
        title = serverName,
        badge = "🖼️ Galeria Visual",
        subtitle = "Navegue por álbuns, visualize fotos em alta resolução e envie novas imagens.",
        port = port,
        accentHex = "#38bdf8",
        extraCss = """
            .albums{display:flex;gap:8px;flex-wrap:wrap;margin-bottom:16px}
            .chip{border:1px solid var(--border);background:var(--card-alt);color:var(--muted);padding:7px 14px;border-radius:999px;font-size:12px;font-weight:700;cursor:pointer}
            .chip.active{background:var(--accent);color:#06090f;border-color:var(--accent)}
            .photo-grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(180px,1fr));gap:12px}
            .photo-card{background:var(--card-alt);border:1px solid var(--border);border-radius:14px;overflow:hidden;cursor:pointer;transition:transform .18s,border-color .18s;display:flex;flex-direction:column}
            .photo-card:hover{transform:translateY(-3px);border-color:var(--accent)}
            .thumb-wrap{aspect-ratio:4/3;background:#05070c;display:flex;align-items:center;justify-content:center;overflow:hidden;position:relative}
            .thumb-wrap img,.thumb-wrap video{width:100%;height:100%;object-fit:cover}
            .photo-caption{padding:10px 12px;display:flex;justify-content:space-between;align-items:center;gap:8px;font-size:12px}
            .photo-name{overflow:hidden;text-overflow:ellipsis;white-space:nowrap;font-weight:600}
            .lightbox{position:fixed;inset:0;background:rgba(4,7,13,0.92);backdrop-filter:blur(10px);z-index:9999;display:flex;flex-direction:column;align-items:center;justify-content:center;padding:18px}
            .lightbox-media{max-width:94vw;max-height:76vh;display:flex;align-items:center;justify-content:center}
            .lightbox-media img,.lightbox-media video{max-width:94vw;max-height:76vh;border-radius:12px;object-fit:contain}
            .lightbox-bar{margin-top:14px;display:flex;gap:10px;align-items:center;flex-wrap:wrap;justify-content:center}
        """.trimIndent(),
        bodyHtml = """
            <div class="card">
              <div class="toolbar">
                <input id="search" type="search" placeholder="🔍 Buscar foto ou vídeo..." style="flex:1;min-width:180px" oninput="renderGrid()">
                <input id="albumInput" type="text" placeholder="Álbum (opcional, ex: Viagem)" style="max-width:210px">
                <label class="btn btn-primary" style="cursor:pointer">
                  📤 Enviar Fotos
                  <input id="uploader" type="file" accept="image/*,video/*" multiple style="display:none" onchange="uploadPhotos()">
                </label>
                <button class="btn btn-secondary" onclick="loadGallery()">🔄 Atualizar</button>
              </div>
              <div id="uploadMsg" class="muted" style="font-size:13px;margin-bottom:8px"></div>
              <div id="albumsBar" class="albums"></div>
              <div id="galleryGrid" class="photo-grid">Carregando galeria...</div>
            </div>

            <div id="lightbox" class="lightbox hidden">
              <div id="lbTitle" style="font-weight:700;margin-bottom:10px;text-align:center"></div>
              <div id="lbMedia" class="lightbox-media"></div>
              <div class="lightbox-bar">
                <button class="btn btn-secondary btn-sm" onclick="stepPhoto(-1)">◀ Anterior</button>
                <a id="lbDownload" class="btn btn-primary btn-sm" href="#" download>⬇ Baixar Original</a>
                <button class="btn btn-secondary btn-sm" onclick="stepPhoto(1)">Próxima ▶</button>
                <button class="btn btn-danger" onclick="closeLb()">✕ Fechar</button>
              </div>
            </div>
        """.trimIndent(),
        scriptJs = """
            let allItems=[], visibleItems=[], currentAlbum="ALL", currentIdx=0;
            async function loadGallery(){
              try{
                const r=await fetch("/api/gallery");
                const d=await r.json();
                allItems=d.items||[];
                const albums=["ALL",...(d.albums||[])];
                const bar=document.querySelector("#albumsBar");
                bar.replaceChildren();
                albums.forEach(a=>{
                  const b=document.createElement("button");
                  b.className="chip"+(currentAlbum===a?" active":"");
                  b.textContent=a==="ALL"?"Todos ("+allItems.length+")":"📁 "+a;
                  b.onclick=()=>{currentAlbum=a;loadGallery();};
                  bar.append(b);
                });
                renderGrid();
              }catch(e){document.querySelector("#galleryGrid").textContent="Erro ao carregar galeria.";}
            }
            function renderGrid(){
              const q=document.querySelector("#search").value.toLowerCase();
              visibleItems=allItems.filter(x=>(currentAlbum==="ALL"||x.album===currentAlbum)&&x.name.toLowerCase().includes(q));
              const g=document.querySelector("#galleryGrid");
              g.replaceChildren();
              if(!visibleItems.length){
                g.innerHTML='<div class="muted" style="grid-column:1/-1;padding:28px;text-align:center">Nenhuma foto ou vídeo neste álbum. Use o botão "Enviar Fotos" acima!</div>';
                return;
              }
              visibleItems.forEach((item,idx)=>{
                const card=document.createElement("div");
                card.className="photo-card";
                card.onclick=()=>openLb(idx);
                const wrap=document.createElement("div");
                wrap.className="thumb-wrap";
                if(item.isVideo){
                  const v=document.createElement("video");
                  v.src=item.url;v.muted=true;v.preload="metadata";
                  wrap.append(v);
                }else{
                  const img=document.createElement("img");
                  img.src=item.url;img.loading="lazy";img.alt=item.name;
                  wrap.append(img);
                }
                const cap=document.createElement("div");
                cap.className="photo-caption";
                const nm=document.createElement("span");nm.className="photo-name";nm.textContent=item.name;
                const sz=document.createElement("span");sz.className="muted";sz.textContent=item.sizeFormatted;
                cap.append(nm,sz);
                card.append(wrap,cap);
                g.append(card);
              });
            }
            function openLb(idx){
              if(!visibleItems.length)return;
              currentIdx=(idx+visibleItems.length)%visibleItems.length;
              const item=visibleItems[currentIdx];
              document.querySelector("#lbTitle").textContent=item.name+" ("+(currentIdx+1)+"/"+visibleItems.length+") · "+item.sizeFormatted;
              const box=document.querySelector("#lbMedia");
              box.replaceChildren();
              if(item.isVideo){
                const v=document.createElement("video");v.src=item.url;v.controls=true;v.autoplay=true;box.append(v);
              }else{
                const img=document.createElement("img");img.src=item.url;box.append(img);
              }
              const dl=document.querySelector("#lbDownload");
              dl.href=item.downloadUrl||item.url;dl.setAttribute("download",item.name);
              document.querySelector("#lightbox").classList.remove("hidden");
            }
            function stepPhoto(d){openLb(currentIdx+d);}
            function closeLb(){document.querySelector("#lightbox").classList.add("hidden");document.querySelector("#lbMedia").replaceChildren();}
            document.addEventListener("keydown",e=>{
              if(document.querySelector("#lightbox").classList.contains("hidden"))return;
              if(e.key==="Escape")closeLb();
              if(e.key==="ArrowRight")stepPhoto(1);
              if(e.key==="ArrowLeft")stepPhoto(-1);
            });
            async function uploadPhotos(){
              const files=document.querySelector("#uploader").files;
              const album=document.querySelector("#albumInput").value.trim().replace(/[^a-zA-Z0-9._ -]/g,"_");
              const msg=document.querySelector("#uploadMsg");
              for(const f of files){
                const dest=(album?album+"/":"")+f.name;
                msg.textContent="Enviando "+dest+"...";
                await fetch("/api/files/"+dest.split("/").map(encodeURIComponent).join("/"),{method:"PUT",body:f});
              }
              msg.textContent="Envio concluído!";
              loadGallery();
            }
            loadGallery();
        """.trimIndent()
    )

    /**
     * 2. CAIXA DE COLETA SEGURA / DROPZONE (dropzone - Write-Only)
     */
    fun renderDropzonePortal(serverName: String, port: Int): String = pageShell(
        title = serverName,
        badge = "📥 Caixa de Coleta Segura",
        subtitle = "Envio protegido (Write-Only): seus arquivos são entregues diretamente ao dispositivo sem expor arquivos de terceiros.",
        port = port,
        accentHex = "#10b981",
        extraCss = """
            .drop-box{border:2px dashed rgba(16,185,129,0.45);border-radius:18px;padding:42px 20px;text-align:center;background:rgba(16,185,129,0.05);cursor:pointer;position:relative;transition:all .2s}
            .drop-box.over{background:rgba(16,185,129,0.14);border-color:var(--mint);transform:scale(1.01)}
            .drop-box input{position:absolute;inset:0;opacity:0;cursor:pointer;width:100%;height:100%}
            .receipt{display:flex;justify-content:space-between;align-items:center;padding:10px 12px;border-bottom:1px solid var(--border-subtle);font-size:13px}
        """.trimIndent(),
        bodyHtml = """
            <div class="card">
              <h2>📤 Enviar Arquivos para este Dispositivo</h2>
              <div style="margin-bottom:12px">
                <input id="senderTag" type="text" placeholder="Seu nome ou identificador (opcional, cria pasta própria)">
              </div>
              <div id="dropArea" class="drop-box">
                <input id="fileInput" type="file" multiple onchange="sendFiles()">
                <div style="font-size:40px;margin-bottom:10px">📥</div>
                <div style="font-size:17px;font-weight:700">Arraste arquivos aqui ou toque para selecionar</div>
                <div class="muted" style="font-size:13px;margin-top:6px">Até 500 MB por arquivo · Arquivos existentes nunca são sobrescritos</div>
              </div>
              <div id="statusText" style="margin-top:14px;font-weight:700;color:var(--mint);font-size:14px"></div>
            </div>
            <div class="card">
              <h2>✅ Comprovantes desta Sessão</h2>
              <div id="receipts" class="muted" style="font-size:13px">Nenhum arquivo enviado nesta sessão ainda.</div>
            </div>
        """.trimIndent(),
        scriptJs = """
            const box=document.querySelector("#dropArea");
            ["dragenter","dragover"].forEach(ev=>box.addEventListener(ev,e=>{e.preventDefault();box.classList.add("over")}));
            ["dragleave","drop"].forEach(ev=>box.addEventListener(ev,e=>{e.preventDefault();box.classList.remove("over")}));
            box.addEventListener("drop",e=>{
              if(e.dataTransfer&&e.dataTransfer.files.length){
                document.querySelector("#fileInput").files=e.dataTransfer.files;
                sendFiles();
              }
            });
            const sentList=[];
            async function sendFiles(){
              const files=document.querySelector("#fileInput").files;
              const tag=document.querySelector("#senderTag").value.trim().replace(/[^a-zA-Z0-9._ -]/g,"_");
              const st=document.querySelector("#statusText");
              for(const f of files){
                st.textContent="⏳ Enviando "+f.name+"...";
                const path=(tag?tag+"/":"")+f.name;
                const r=await fetch("/api/files/"+path.split("/").map(encodeURIComponent).join("/"),{method:"PUT",body:f});
                if(r.ok){
                  const res=await r.json();
                  sentList.unshift({name:res.saved||f.name,bytes:f.size,time:new Date().toLocaleTimeString()});
                  st.textContent="✅ Entregue com sucesso: "+(res.saved||f.name);
                }else{
                  st.textContent="❌ Falha ao enviar "+f.name;
                }
                renderReceipts();
              }
            }
            function renderReceipts(){
              const box=document.querySelector("#receipts");
              box.replaceChildren();
              sentList.forEach(item=>{
                const row=document.createElement("div");
                row.className="receipt";
                const left=document.createElement("span");
                left.textContent="📄 "+item.name;
                const right=document.createElement("span");
                right.className="mono muted";
                right.textContent=(item.bytes/1024).toFixed(1)+" KB · "+item.time;
                row.append(left,right);
                box.append(row);
              });
            }
        """.trimIndent()
    )

    /**
     * 3. CLIPBOARD, PASTEBIN & NOTAS (clipboard)
     */
    fun renderClipboardPortal(serverName: String, port: Int, wsToken: String): String = pageShell(
        title = serverName,
        badge = "📋 Clipboard & Pastebin",
        subtitle = "Compartilhe textos, códigos, links e comandos instantaneamente entre dispositivos.",
        port = port,
        accentHex = "#a855f7",
        extraCss = """
            .clip-card{background:var(--card-alt);border:1px solid var(--border);border-radius:14px;padding:14px;margin-bottom:12px}
            .clip-head{display:flex;justify-content:space-between;align-items:center;gap:10px;flex-wrap:wrap;margin-bottom:8px}
            .clip-title{font-weight:700;font-size:14px;display:flex;align-items:center;gap:6px}
        """.trimIndent(),
        bodyHtml = """
            <div class="card">
              <h2>➕ Novo Texto / Snippet</h2>
              <div style="display:grid;gap:10px">
                <input id="clipTitle" type="text" placeholder="Título opcional (ex: Link da Reunião, Comando ADB, Chave SSH...)">
                <textarea id="clipContent" rows="5" class="mono" placeholder="Cole ou digite aqui qualquer texto, código ou link..."></textarea>
                <div class="toolbar" style="margin-bottom:0">
                  <button class="btn btn-primary" onclick="publishClip()">📋 Publicar no Clipboard</button>
                  <button class="btn btn-secondary" onclick="pasteFromLocal()">📥 Colar da Área de Transferência</button>
                  <span id="clipMsg" class="muted" style="font-size:13px"></span>
                </div>
              </div>
            </div>
            <div class="card">
              <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:12px">
                <h2 style="margin:0">🗂️ Itens Compartilhados</h2>
                <button class="btn btn-secondary btn-sm" onclick="loadClips()">🔄 Atualizar</button>
              </div>
              <div id="clipsList">Carregando notas...</div>
            </div>
        """.trimIndent(),
        scriptJs = """
            async function pasteFromLocal(){
              try{
                const t=await navigator.clipboard.readText();
                if(t)document.querySelector("#clipContent").value=t;
              }catch(e){alert("Permita acesso à área de transferência ou use Ctrl+V.");}
            }
            async function publishClip(){
              const title=document.querySelector("#clipTitle").value.trim();
              const content=document.querySelector("#clipContent").value;
              if(!content.trim())return;
              const r=await fetch("/api/clips",{method:"POST",headers:{"Content-Type":"application/json"},body:JSON.stringify({title,content})});
              if(r.ok){
                document.querySelector("#clipTitle").value="";
                document.querySelector("#clipContent").value="";
                document.querySelector("#clipMsg").textContent="Publicado!";
                loadClips();
              }
            }
            async function togglePin(id){await fetch("/api/clips/"+id+"/pin",{method:"POST"});loadClips();}
            async function deleteClip(id){await fetch("/api/clips/"+id,{method:"DELETE"});loadClips();}
            async function loadClips(){
              const r=await fetch("/api/clips");
              const items=await r.json();
              const box=document.querySelector("#clipsList");
              box.replaceChildren();
              if(!items.length){
                box.innerHTML='<div class="muted" style="padding:18px;text-align:center">Nenhum texto compartilhado ainda.</div>';
                return;
              }
              items.forEach(item=>{
                const card=document.createElement("div");card.className="clip-card";
                const head=document.createElement("div");head.className="clip-head";
                const tt=document.createElement("div");tt.className="clip-title";
                tt.textContent=(item.pinned?"📌 ":"📄 ")+(item.title||"Snippet #"+item.id)+" · "+new Date(item.createdAt).toLocaleTimeString();
                const acts=document.createElement("div");acts.style.display="flex";acts.style.gap="6px";acts.style.flexWrap="wrap";

                const copyBtn=document.createElement("button");copyBtn.className="btn btn-primary btn-sm";copyBtn.textContent="📋 Copiar";
                copyBtn.onclick=()=>{navigator.clipboard.writeText(item.content);copyBtn.textContent="✅ Copiado!";setTimeout(()=>copyBtn.textContent="📋 Copiar",1500);};

                const rawBtn=document.createElement("a");rawBtn.className="btn btn-secondary btn-sm";rawBtn.href="/raw/"+item.id;rawBtn.target="_blank";rawBtn.textContent="RAW";

                const pinBtn=document.createElement("button");pinBtn.className="btn btn-secondary btn-sm";pinBtn.textContent=item.pinned?"Desafixar":"📌 Fixar";
                pinBtn.onclick=()=>togglePin(item.id);

                const delBtn=document.createElement("button");delBtn.className="btn btn-danger";delBtn.textContent="Excluir";
                delBtn.onclick=()=>deleteClip(item.id);

                acts.append(copyBtn,rawBtn,pinBtn,delBtn);
                head.append(tt,acts);
                const pre=document.createElement("pre");pre.className="mono";pre.textContent=item.content;
                card.append(head,pre);
                box.append(card);
              });
            }
            function connectWs(){
              const proto=location.protocol==="https:"?"wss://":"ws://";
              const ws=new WebSocket(proto+location.host+"/ws?token=$wsToken");
              ws.onmessage=e=>{try{const d=JSON.parse(e.data);if(d.type&&d.type.startsWith("clip_"))loadClips();}catch(_){}};
              ws.onclose=()=>setTimeout(connectWs,3000);
            }
            loadClips();connectWs();
        """.trimIndent()
    )

    /**
     * 4. SERVIDOR DE CHAT EM TEMPO REAL (chat)
     */
    fun renderChatPortal(serverName: String, port: Int, wsToken: String): String = pageShell(
        title = serverName,
        badge = "💬 Chat em Tempo Real",
        subtitle = "Sala de mensagens instantâneas e envio de arquivos via WebSocket seguro.",
        port = port,
        accentHex = "#10b981",
        extraCss = """
            .chat-feed{height:55vh;min-height:320px;overflow-y:auto;display:flex;flex-direction:column;gap:10px;padding:12px;background:rgba(6,9,15,0.65);border:1px solid var(--border-subtle);border-radius:14px;margin-bottom:12px}
            .msg{max-width:82%;padding:10px 14px;border-radius:14px;background:var(--card-alt);border:1px solid var(--border-subtle);align-self:flex-start}
            .msg.mine{background:rgba(16,185,129,0.16);border-color:rgba(16,185,129,0.35);align-self:flex-end}
            .msg-meta{font-size:11px;color:var(--subtle);margin-bottom:4px;font-weight:700}
            .msg-text{font-size:14px;line-height:1.45;white-space:pre-wrap;word-break:break-word}
        """.trimIndent(),
        bodyHtml = """
            <div class="card">
              <div class="toolbar">
                <input id="nick" type="text" placeholder="Seu apelido" style="max-width:220px">
                <span id="wsBadge" class="muted" style="font-size:12px">Conectando...</span>
                <div style="flex:1"></div>
                <button class="btn btn-danger" onclick="clearChat()">Limpar Histórico</button>
              </div>
              <div id="feed" class="chat-feed"></div>
              <form id="chatForm" style="display:flex;gap:8px;flex-wrap:wrap">
                <input id="msgInput" type="text" placeholder="Digite sua mensagem e pressione Enter..." style="flex:1;min-width:200px" autocomplete="off">
                <label class="btn btn-secondary" style="cursor:pointer">
                  📎 Anexo
                  <input id="chatFile" type="file" style="display:none" onchange="sendAttachment()">
                </label>
                <button class="btn btn-primary" type="submit">Enviar ➤</button>
              </form>
            </div>
        """.trimIndent(),
        scriptJs = """
            const nickInput=document.querySelector("#nick");
            nickInput.value=localStorage.getItem("andserver_nick")||("Usuário-"+Math.floor(100+Math.random()*900));
            nickInput.onchange=()=>localStorage.setItem("andserver_nick",nickInput.value.trim());

            function appendMsg(m){
              const feed=document.querySelector("#feed");
              const div=document.createElement("div");
              const mine=m.sender===nickInput.value.trim();
              div.className="msg"+(mine?" mine":"");
              const meta=document.createElement("div");
              meta.className="msg-meta";
              meta.textContent=m.sender+" · "+new Date(m.timestamp).toLocaleTimeString();
              const txt=document.createElement("div");
              txt.className="msg-text";
              txt.textContent=m.text||"";
              div.append(meta,txt);
              if(m.attachmentUrl){
                const a=document.createElement("a");
                a.href=m.attachmentUrl;a.target="_blank";
                a.className="btn btn-secondary btn-sm";
                a.style.marginTop="8px";
                a.textContent="📎 "+(m.attachmentName||"Abrir Anexo");
                div.append(a);
              }
              feed.append(div);
              feed.scrollTop=feed.scrollHeight;
            }
            async function loadHistory(){
              const r=await fetch("/api/chat");
              const list=await r.json();
              document.querySelector("#feed").replaceChildren();
              list.forEach(appendMsg);
            }
            document.querySelector("#chatForm").onsubmit=async e=>{
              e.preventDefault();
              const inp=document.querySelector("#msgInput");
              const text=inp.value.trim();
              if(!text)return;
              localStorage.setItem("andserver_nick",nickInput.value.trim());
              inp.value="";
              await fetch("/api/chat",{method:"POST",headers:{"Content-Type":"application/json"},body:JSON.stringify({sender:nickInput.value.trim()||"Anônimo",text})});
            };
            async function sendAttachment(){
              const f=document.querySelector("#chatFile").files[0];
              if(!f)return;
              const dest="chat/"+Date.now()+"_"+f.name;
              const up=await fetch("/api/files/"+dest.split("/").map(encodeURIComponent).join("/"),{method:"PUT",body:f});
              if(up.ok){
                await fetch("/api/chat",{method:"POST",headers:{"Content-Type":"application/json"},body:JSON.stringify({
                  sender:nickInput.value.trim()||"Anônimo",
                  text:"Enviou um arquivo:",
                  attachmentUrl:"/files/"+dest.split("/").map(encodeURIComponent).join("/"),
                  attachmentName:f.name
                })});
              }
            }
            async function clearChat(){
              if(!confirm("Apagar histórico de mensagens da sala?"))return;
              await fetch("/api/chat",{method:"DELETE"});
              loadHistory();
            }
            function connectWs(){
              const proto=location.protocol==="https:"?"wss://":"ws://";
              const ws=new WebSocket(proto+location.host+"/ws?token=$wsToken");
              ws.onopen=()=>document.querySelector("#wsBadge").textContent="🟢 Conectado em tempo real";
              ws.onmessage=e=>{
                try{
                  const d=JSON.parse(e.data);
                  if(d.type==="chat_message"&&d.item)appendMsg(d.item);
                  if(d.type==="chat_cleared")document.querySelector("#feed").replaceChildren();
                }catch(_){}
              };
              ws.onclose=()=>{document.querySelector("#wsBadge").textContent="Reconectando...";setTimeout(connectWs,2500);};
            }
            loadHistory();connectWs();
        """.trimIndent()
    )

    /**
     * 5. INSPETOR DE WEBHOOKS & MOCK API (webhook)
     */
    fun renderWebhookPortal(serverName: String, port: Int, wsToken: String): String = pageShell(
        title = serverName,
        badge = "🪝 Webhook & Mock Studio",
        subtitle = "Inspecione payloads HTTP ao vivo e crie endpoints REST simulados diretamente no celular.",
        port = port,
        accentHex = "#f59e0b",
        extraCss = """
            .hook-item{background:var(--card-alt);border:1px solid var(--border);border-radius:12px;padding:12px;margin-bottom:10px}
            .method-pill{font-size:11px;font-weight:800;padding:3px 8px;border-radius:6px;background:rgba(245,158,11,0.2);color:#fcd34d}
        """.trimIndent(),
        bodyHtml = """
            <div class="card">
              <h2>🎯 Endpoint de Captura Instantânea</h2>
              <p class="muted" style="font-size:13px;margin-bottom:10px">Envie qualquer requisição HTTP (GET, POST, PUT, DELETE) para <code>/hook/...</code> para inspecionar cabeçalhos e JSON em tempo real:</p>
              <pre id="curlSample" class="mono"></pre>
            </div>

            <div class="card">
              <h2>🧪 Criar Rota Mock REST Customizada</h2>
              <div class="grid" style="margin-bottom:10px">
                <input id="mockPath" type="text" placeholder="Caminho (ex: /mock/usuarios)">
                <select id="mockStatus">
                  <option value="200">HTTP 200 OK</option>
                  <option value="201">HTTP 201 Created</option>
                  <option value="400">HTTP 400 Bad Request</option>
                  <option value="401">HTTP 401 Unauthorized</option>
                  <option value="404">HTTP 404 Not Found</option>
                  <option value="500">HTTP 500 Server Error</option>
                </select>
              </div>
              <textarea id="mockBody" rows="3" class="mono" placeholder='{"id": 1, "nome": "AndServer Mock", "ativo": true}'></textarea>
              <div class="toolbar" style="margin-top:10px;margin-bottom:0">
                <button class="btn btn-primary" onclick="saveMock()">➕ Salvar Endpoint Mock</button>
              </div>
              <div id="mocksList" style="margin-top:12px"></div>
            </div>

            <div class="card">
              <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:12px">
                <h2 style="margin:0">📡 Requisições Capturadas (<span id="hookCount">0</span>)</h2>
                <div style="display:flex;gap:8px">
                  <button class="btn btn-secondary btn-sm" onclick="loadHooks()">🔄 Atualizar</button>
                  <button class="btn btn-danger" onclick="clearHooks()">Limpar</button>
                </div>
              </div>
              <div id="hooksList">Aguardando requisições...</div>
            </div>
        """.trimIndent(),
        scriptJs = """
            document.querySelector("#curlSample").textContent='curl -k -X POST '+location.origin+'/hook/pagamento -H "Content-Type: application/json" -d \'{"evento":"aprovado","valor":149.90}\'';
            async function saveMock(){
              let path=document.querySelector("#mockPath").value.trim();
              if(!path)return;
              if(!path.startsWith("/"))path="/"+path;
              const statusCode=Number(document.querySelector("#mockStatus").value);
              const responseBody=document.querySelector("#mockBody").value||'{"ok":true}';
              await fetch("/api/mocks",{method:"POST",headers:{"Content-Type":"application/json"},body:JSON.stringify({path,statusCode,responseBody})});
              document.querySelector("#mockPath").value="";
              loadMocks();
            }
            async function deleteMock(path){
              await fetch("/api/mocks?path="+encodeURIComponent(path),{method:"DELETE"});
              loadMocks();
            }
            async function loadMocks(){
              const r=await fetch("/api/mocks");
              const list=await r.json();
              const box=document.querySelector("#mocksList");
              box.replaceChildren();
              list.forEach(m=>{
                const row=document.createElement("div");
                row.style.cssText="display:flex;justify-content:space-between;align-items:center;padding:8px 0;border-bottom:1px solid var(--border-subtle);font-size:13px";
                const a=document.createElement("a");a.href=m.path;a.target="_blank";a.className="mono";a.style.color="var(--accent)";
                a.textContent=m.path+"  [HTTP "+m.statusCode+"]";
                const del=document.createElement("button");del.className="btn btn-danger";del.textContent="Remover";
                del.onclick=()=>deleteMock(m.path);
                row.append(a,del);box.append(row);
              });
            }
            async function loadHooks(){
              const r=await fetch("/api/webhooks");
              const list=await r.json();
              document.querySelector("#hookCount").textContent=list.length;
              const box=document.querySelector("#hooksList");
              box.replaceChildren();
              if(!list.length){
                box.innerHTML='<div class="muted" style="padding:18px;text-align:center">Nenhum webhook capturado ainda. Execute o comando cURL acima para testar!</div>';
                return;
              }
              list.forEach(h=>{
                const div=document.createElement("div");div.className="hook-item";
                const top=document.createElement("div");
                top.style.cssText="display:flex;justify-content:space-between;align-items:center;gap:8px;flex-wrap:wrap;margin-bottom:8px";
                top.innerHTML='<span class="mono"><span class="method-pill">'+h.method+'</span> <strong>'+h.path+(h.query?'?'+h.query:'')+'</strong></span><span class="muted" style="font-size:12px">'+h.clientIp+' · '+new Date(h.timestamp).toLocaleTimeString()+'</span>';
                const pre=document.createElement("pre");pre.className="mono";
                let bodyFormatted=h.body||"(sem corpo)";
                try{bodyFormatted=JSON.stringify(JSON.parse(h.body),null,2);}catch(_){}
                pre.textContent="Headers: "+JSON.stringify(h.headers)+"\n\nBody:\n"+bodyFormatted;
                div.append(top,pre);
                box.append(div);
              });
            }
            async function clearHooks(){await fetch("/api/webhooks",{method:"DELETE"});loadHooks();}
            function connectWs(){
              const proto=location.protocol==="https:"?"wss://":"ws://";
              const ws=new WebSocket(proto+location.host+"/ws?token=$wsToken");
              ws.onmessage=e=>{try{const d=JSON.parse(e.data);if(d.type==="webhook")loadHooks();}catch(_){}};
              ws.onclose=()=>setTimeout(connectWs,3000);
            }
            loadMocks();loadHooks();connectWs();
        """.trimIndent()
    )

    /**
     * 6. SERVIDOR PROXY HTTP/CONNECT & PAC (proxy)
     */
    fun renderProxyPortal(serverName: String, port: Int, scheme: String): String = pageShell(
        title = serverName,
        badge = "🔀 Proxy HTTP & CONNECT",
        subtitle = "Use este dispositivo Android como servidor Proxy HTTP/HTTPS e Gateway PAC na rede.",
        port = port,
        accentHex = "#38bdf8",
        bodyHtml = """
            <div class="card">
              <h2>⚙️ Dados de Configuração do Proxy</h2>
              <div class="grid">
                <div class="stat"><div class="lbl">Host / IP do Proxy</div><div id="pHost" class="val mono">—</div></div>
                <div class="stat"><div class="lbl">Porta TCP</div><div class="val mono">$port</div></div>
                <div class="stat"><div class="lbl">Script Automático (PAC)</div><div id="pPac" class="val mono" style="font-size:13px">—</div></div>
              </div>
              <p class="muted" style="font-size:13px;margin-top:14px;line-height:1.5">
                Configure nas opções de Wi-Fi do seu computador, Smart TV ou outro celular usando <strong>Proxy Manual</strong> (Host + Porta acima) ou <strong>Configuração Automática de Proxy (URL PAC)</strong>. Suporta túneis HTTPS via <code>CONNECT</code> e encaminhamento HTTP.
              </p>
            </div>
            <div class="card">
              <h2>🌐 Testador Rápido de Gateway HTTP</h2>
              <div class="toolbar">
                <input id="testUrl" type="url" value="https://api.ipify.org?format=json" placeholder="https://exemplo.com" style="flex:1">
                <button class="btn btn-primary" onclick="runFetch()">Testar via Proxy</button>
              </div>
              <pre id="proxyOut" class="mono">Clique em "Testar via Proxy" para requisitar a URL através deste dispositivo...</pre>
            </div>
        """.trimIndent(),
        scriptJs = """
            document.querySelector("#pHost").textContent=location.hostname;
            document.querySelector("#pPac").textContent="$scheme://"+location.host+"/proxy.pac";
            async function runFetch(){
              const u=document.querySelector("#testUrl").value.trim();
              if(!u)return;
              const out=document.querySelector("#proxyOut");
              out.textContent="Consultando "+u+" via AndServer...";
              try{
                const r=await fetch("/fetch?url="+encodeURIComponent(u));
                const txt=await r.text();
                out.textContent="HTTP "+r.status+"\n\n"+txt.slice(0,4000);
              }catch(e){out.textContent="Erro: "+e.message;}
            }
        """.trimIndent()
    )

    /**
     * 7. MONITOR DE TELEMETRIA & PROMETHEUS (monitor)
     */
    fun renderMonitorPortal(serverName: String, port: Int): String = pageShell(
        title = serverName,
        badge = "📊 Monitor IoT & Prometheus",
        subtitle = "Telemetria em tempo real de CPU, RAM, Bateria, Temperatura, Disco e exportação OpenMetrics.",
        port = port,
        accentHex = "#a855f7",
        extraCss = """
            .bar-bg{width:100%;height:9px;background:rgba(255,255,255,0.08);border-radius:99px;overflow:hidden;margin-top:8px}
            .bar-fill{height:100%;background:linear-gradient(90deg,var(--mint),var(--sky));border-radius:99px;transition:width .4s}
        """.trimIndent(),
        bodyHtml = """
            <div class="card">
              <h2>⚡ Sinais Vitais do Dispositivo</h2>
              <div class="grid">
                <div class="stat"><div class="lbl">Modelo / Android</div><div id="mDevice" class="val" style="font-size:16px">—</div></div>
                <div class="stat"><div class="lbl">Bateria & Térmico</div><div id="mBattery" class="val">—</div></div>
                <div class="stat"><div class="lbl">Memória RAM</div><div id="mRam" class="val" style="font-size:16px">—</div><div class="bar-bg"><div id="mRamBar" class="bar-fill" style="width:0%"></div></div></div>
                <div class="stat"><div class="lbl">Armazenamento</div><div id="mDisk" class="val" style="font-size:16px">—</div><div class="bar-bg"><div id="mDiskBar" class="bar-fill" style="width:0%"></div></div></div>
                <div class="stat"><div class="lbl">Núcleos de CPU</div><div id="mCpu" class="val">—</div></div>
                <div class="stat"><div class="lbl">Tempo Ativo (Uptime)</div><div id="mUptime" class="val mono">—</div></div>
              </div>
            </div>
            <div class="card">
              <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:10px">
                <h2 style="margin:0">📈 Endpoint Prometheus (<code>GET /metrics</code>)</h2>
                <a class="btn btn-secondary btn-sm" href="/metrics" target="_blank">Abrir /metrics</a>
              </div>
              <pre id="promBox" class="mono">Carregando métricas...</pre>
            </div>
        """.trimIndent(),
        scriptJs = """
            function fmtBytes(b){return b>=1073741824?(b/1073741824).toFixed(1)+" GB":b>=1048576?(b/1048576).toFixed(1)+" MB":(b/1024).toFixed(1)+" KB";}
            async function poll(){
              try{
                const t=await(await fetch("/api/telemetry")).json();
                document.querySelector("#mDevice").textContent=t.device+" (Android "+t.android+")";
                document.querySelector("#mBattery").textContent=t.batteryPercent+"% · "+(t.batteryTempCelsius||0).toFixed(1)+"°C"+(t.isCharging?" ⚡":"");
                const ramPct=t.ramTotalBytes>0?Math.round((t.ramUsedBytes*100)/t.ramTotalBytes):0;
                document.querySelector("#mRam").textContent=fmtBytes(t.ramUsedBytes)+" / "+fmtBytes(t.ramTotalBytes)+" ("+ramPct+"%)";
                document.querySelector("#mRamBar").style.width=ramPct+"%";
                const diskUsed=t.storageTotalBytes-t.storageFreeBytes;
                const diskPct=t.storageTotalBytes>0?Math.round((diskUsed*100)/t.storageTotalBytes):0;
                document.querySelector("#mDisk").textContent=fmtBytes(t.storageFreeBytes)+" livres ("+diskPct+"% usado)";
                document.querySelector("#mDiskBar").style.width=diskPct+"%";
                document.querySelector("#mCpu").textContent=t.processors+" cores";
                document.querySelector("#mUptime").textContent=t.uptimeSeconds+"s";

                const m=await(await fetch("/metrics")).text();
                document.querySelector("#promBox").textContent=m;
              }catch(_){}
            }
            poll();setInterval(poll,3000);
        """.trimIndent()
    )

    /**
     * 8. CONSOLE DE API REST & WEBSOCKET (api)
     */
    fun renderApiPortal(serverName: String, port: Int): String = pageShell(
        title = serverName,
        badge = "⚡ Servidor de API REST",
        subtitle = "Console interativo para exploração de endpoints JSON, automações e telemetria.",
        port = port,
        accentHex = "#10b981",
        bodyHtml = """
            <div class="card">
              <h2>🚀 Testador Rápido de Rotas JSON</h2>
              <div class="toolbar">
                <button class="btn btn-primary btn-sm" onclick="callApi('/api/status')">GET /api/status</button>
                <button class="btn btn-secondary btn-sm" onclick="callApi('/api/system')">GET /api/system</button>
                <button class="btn btn-secondary btn-sm" onclick="callApi('/api/telemetry')">GET /api/telemetry</button>
                <button class="btn btn-secondary btn-sm" onclick="callApi('/api/files')">GET /api/files</button>
                <button class="btn btn-secondary btn-sm" onclick="callApi('/api/media')">GET /api/media</button>
                <button class="btn btn-secondary btn-sm" onclick="callApi('/health')">GET /health</button>
              </div>
              <pre id="apiResult" class="mono">Selecione uma rota acima para inspecionar o payload JSON...</pre>
            </div>
        """.trimIndent(),
        scriptJs = """
            async function callApi(route){
              const box=document.querySelector("#apiResult");
              const t0=performance.now();
              const r=await fetch(route);
              const elapsed=Math.round(performance.now()-t0);
              const data=await r.json();
              box.textContent="// "+route+" · HTTP "+r.status+" · "+elapsed+" ms\n"+JSON.stringify(data,null,2);
            }
            callApi('/api/status');
        """.trimIndent()
    )

    /**
     * 9. ÍNDICE DIRETO DE ARQUIVOS (files)
     */
    fun renderFastFilesPortal(serverName: String, dir: File, root: File, port: Int, allowed: (String) -> Boolean): String {
        val rel = dir.relativeTo(root).invariantSeparatorsPath
        val rows = dir.listFiles()
            ?.sortedWith(compareByDescending<File> { it.isDirectory }.thenBy { it.name.lowercase() })
            .orEmpty()
            .filter { it.isDirectory || allowed(it.name) }
            .joinToString("") { file ->
                val child = if (rel.isEmpty()) file.name else "$rel/${file.name}"
                val href = if (file.isDirectory) "/public/${FormatUtils.urlPath(child)}/" else "/files/${FormatUtils.urlPath(child)}"
                val icon = MimeTypes.getFileIcon(file.name, file.isDirectory)
                val sizeLabel = if (file.isFile) FormatUtils.formatBytes(file.length()) else "Pasta"
                """<div class="f-row"><a class="f-link" href="$href"><span>$icon</span><span>${FormatUtils.escapeHtml(file.name)}${if (file.isDirectory) "/" else ""}</span></a><span class="muted mono" style="font-size:12px">$sizeLabel</span></div>"""
            }

        return pageShell(
            title = serverName,
            badge = "📁 Índice de Arquivos",
            subtitle = "Caminho atual: /${rel}",
            port = port,
            accentHex = "#10b981",
            extraCss = """
                .f-row{display:flex;justify-content:space-between;align-items:center;padding:11px 8px;border-bottom:1px solid var(--border-subtle);gap:12px}
                .f-row:last-child{border-bottom:none}
                .f-link{color:var(--text);text-decoration:none;font-weight:600;display:flex;align-items:center;gap:10px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
                .f-link:hover{color:var(--mint)}
            """.trimIndent(),
            bodyHtml = """
                <div class="card">
                  <div class="toolbar">
                    <input id="q" type="search" placeholder="🔍 Filtrar nesta pasta..." style="flex:1" oninput="filterList()">
                    <label class="btn btn-primary btn-sm" style="cursor:pointer">
                      ⬆ Upload Rápido
                      <input id="up" type="file" multiple style="display:none" onchange="quickUpload()">
                    </label>
                    <a class="btn btn-secondary btn-sm" href="/api/zip?path=${FormatUtils.urlPath(rel)}">📦 Baixar ZIP</a>
                  </div>
                  <div id="list">${rows.ifEmpty { """<div class="muted" style="padding:22px;text-align:center">Pasta vazia.</div>""" }}</div>
                </div>
            """.trimIndent(),
            scriptJs = """
                function filterList(){
                  const v=document.querySelector("#q").value.toLowerCase();
                  document.querySelectorAll(".f-row").forEach(r=>r.classList.toggle("hidden",!r.textContent.toLowerCase().includes(v)));
                }
                async function quickUpload(){
                  const base=${"\"" + FormatUtils.escapeJson(rel) + "\""};
                  for(const f of document.querySelector("#up").files){
                    const p=(base?base+"/":"")+f.name;
                    await fetch("/api/files/"+p.split("/").map(encodeURIComponent).join("/"),{method:"PUT",body:f});
                  }
                  location.reload();
                }
            """.trimIndent()
        )
    }
}
