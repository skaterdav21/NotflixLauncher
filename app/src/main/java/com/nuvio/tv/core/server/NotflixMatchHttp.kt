package com.nuvio.tv.core.server

import com.nuvio.tv.core.match.MatchPhase
import com.nuvio.tv.core.match.NotflixMatchRoom
import fi.iki.elonen.NanoHTTPD
import fi.iki.elonen.NanoHTTPD.IHTTPSession
import fi.iki.elonen.NanoHTTPD.Method
import fi.iki.elonen.NanoHTTPD.Response
import org.json.JSONArray
import org.json.JSONObject

data class MatchWebStrings(
    val langTag: String = "en",
    val namePrompt: String = "What's your name?",
    val join: String = "Join",
    val waiting: String = "Waiting for the TV to start…",
    val inRoom: String = "%1\$d in the room",
    val yes: String = "Yes",
    val no: String = "Nope",
    val done: String = "You've voted on everything! Waiting for the others…",
    val match: String = "MATCH!",
    val lookTv: String = "Look at the TV",
    val ended: String = "This Match session is over",
    val gone: String = "This Match room no longer exists. Scan the code on the TV again.",
    val movie: String = "Movie",
    val series: String = "Series",
    val top: String = "Most voted",
    val full: String = "The room is full",
    val showMore: String? = null,
    val showLess: String? = null,
) {
    fun resolvedShowMore(): String = showMore ?: when (langTag.lowercase().substringBefore('-')) {
        "es" -> "Ver más"
        "fr" -> "Voir plus"
        "de" -> "Mehr anzeigen"
        "it" -> "Mostra di più"
        "pt" -> "Ver mais"
        else -> "Show more"
    }

    fun resolvedShowLess(): String = showLess ?: when (langTag.lowercase().substringBefore('-')) {
        "es" -> "Ver menos"
        "fr" -> "Voir moins"
        "de" -> "Weniger"
        "it" -> "Mostra meno"
        "pt" -> "Ver menos"
        else -> "Show less"
    }
}

/**
 * Match routes on the TV companion server. They use the room token instead of the remote pairing
 * code, so friends who scan the Match QR never get remote control of the TV.
 */
object NotflixMatchHttp {
    @Volatile
    var room: NotflixMatchRoom? = null

    @Volatile
    var strings: () -> MatchWebStrings = { MatchWebStrings() }

    fun handles(uri: String): Boolean = uri == "/match" || uri.startsWith("/api/match/")

    fun serve(session: IHTTPSession, body: () -> JSONObject?): Response {
        val uri = session.uri.orEmpty()
        val current = room
        val token = session.parms["m"]?.trim() ?: body()?.optString("m")?.trim()
        val valid = current != null && token != null && token.equals(current.token, ignoreCase = false)
        if (session.method == Method.GET && uri == "/match") {
            val html = if (valid) page(current!!.token, strings()) else gonePage(strings())
            return NanoHTTPD.newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", html)
        }
        if (!valid) return json(Response.Status.NOT_FOUND, JSONObject().put("ok", false).put("error", "gone"))
        val r = current!!
        return when {
            session.method == Method.POST && uri == "/api/match/join" -> {
                val id = r.join(body()?.optString("name").orEmpty())
                if (id == null) json(Response.Status.OK, JSONObject().put("ok", false).put("error", "full"))
                else json(Response.Status.OK, JSONObject().put("ok", true).put("id", id))
            }
            session.method == Method.GET && uri == "/api/match/deck" -> {
                val cards = JSONArray()
                r.deck.forEach { c ->
                    cards.put(JSONObject().put("title", c.title).put("year", c.year ?: "").put("type", c.type)
                        .put("poster", c.poster ?: "").put("overview", c.overview ?: "")
                        .put("genres", JSONArray(c.genres)))
                }
                json(Response.Status.OK, JSONObject().put("ok", true).put("cards", cards))
            }
            session.method == Method.GET && uri == "/api/match/state" -> {
                val id = session.parms["id"].orEmpty()
                val me = r.touch(id)
                val s = r.snapshot()
                json(Response.Status.OK, JSONObject()
                    .put("ok", true)
                    .put("me", me)
                    .put("phase", s.phase.name)
                    .put("version", s.version)
                    .put("members", s.members.count { it.active })
                    .put("next", r.nextIndexFor(id) ?: JSONObject.NULL)
                    .put("match", s.matchIndex ?: JSONObject.NULL)
                    .put("results", JSONArray(s.results)))
            }
            session.method == Method.POST && uri == "/api/match/vote" -> {
                val b = body()
                val id = b?.optString("id").orEmpty()
                val ok = b != null && r.vote(id, b.optInt("index", -1), b.optBoolean("like"))
                json(Response.Status.OK, JSONObject().put("ok", ok).put("next", r.nextIndexFor(id) ?: JSONObject.NULL))
            }
            else -> json(Response.Status.NOT_FOUND, JSONObject().put("ok", false).put("error", "not_found"))
        }
    }

    /** Tells waiting phones the room is over; they show [MatchWebStrings.ended]. */
    fun close() {
        room?.end()
    }

    private fun json(status: Response.Status, body: JSONObject): Response =
        NanoHTTPD.newFixedLengthResponse(status, "application/json", body.toString()).apply {
            addHeader("Cache-Control", "no-store")
        }

    private fun esc(s: String): String = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun gonePage(s: MatchWebStrings): String = """
        <!doctype html><html lang="${esc(s.langTag)}"><head><meta charset="utf-8"/>
        <meta name="viewport" content="width=device-width,initial-scale=1"/><title>Notflix Match</title>
        <style>body{margin:0;background:#0b0b0d;color:#f4f4f5;font-family:-apple-system,BlinkMacSystemFont,sans-serif;padding:40px 24px;text-align:center}
        h1{color:#e50914;letter-spacing:2px}</style></head>
        <body><h1>NOTFLIX MATCH</h1><p>${esc(s.gone)}</p></body></html>
    """.trimIndent()

    private fun page(token: String, s: MatchWebStrings): String {
        val t = JSONObject()
            .put("inRoom", s.inRoom).put("done", s.done).put("ended", s.ended).put("gone", s.gone)
            .put("movie", s.movie).put("series", s.series).put("full", s.full)
            .put("showMore", s.resolvedShowMore()).put("showLess", s.resolvedShowLess())
        return """
<!doctype html>
<html lang="${esc(s.langTag)}">
<head>
<meta charset="utf-8"/>
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no"/>
<meta name="theme-color" content="#0b0b0d"/>
<title>Notflix Match</title>
<style>
*{box-sizing:border-box;-webkit-tap-highlight-color:transparent}
html,body{margin:0;height:100%;background:#0b0b0d;color:#f4f4f5;font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",sans-serif;overflow:hidden}
.screen{position:fixed;inset:0;display:none;flex-direction:column;align-items:center;justify-content:center;padding:24px;text-align:center}
.screen.on{display:flex}
h1{margin:0 0 18px;color:#e50914;font-size:26px;letter-spacing:3px;font-weight:900}
p{color:#c4c4cc;font-size:16px;line-height:1.45;margin:0 0 16px}
input{width:100%;max-width:340px;background:#18181d;border:1px solid #2e2e36;color:#fff;padding:15px;border-radius:12px;font-size:19px;text-align:center;margin-bottom:12px}
.btn{width:100%;max-width:340px;background:#e50914;color:#fff;border:0;border-radius:12px;padding:15px;font-size:17px;font-weight:700}
#vote{justify-content:flex-start;padding:16px 16px 20px}
#top{width:100%;display:flex;justify-content:space-between;color:#9e9ea8;font-size:13px;margin-bottom:10px}
#stack{position:relative;width:100%;max-width:400px;flex:1;min-height:0}
.card{position:absolute;inset:0;border-radius:18px;overflow:hidden;background:#18181d center/cover no-repeat;box-shadow:0 12px 40px rgba(0,0,0,.6);touch-action:none;user-select:none}
.card .shade{position:absolute;left:0;right:0;bottom:0;padding:70px 18px 18px;text-align:left;background:linear-gradient(transparent,rgba(0,0,0,.92) 45%);transition:max-height .2s}
.card .shade.expanded{max-height:78%;overflow-y:auto;padding-top:24px;background:rgba(11,11,13,.94);touch-action:pan-y}
.card h2{margin:0 0 4px;font-size:24px}
.card .meta{color:#bbb;font-size:13px;margin-bottom:6px}
.card .genres{display:flex;flex-wrap:wrap;gap:6px;margin-bottom:8px}
.card .genres span{background:rgba(255,255,255,.14);color:#eee;font-size:11px;font-weight:600;padding:3px 8px;border-radius:999px}
.card .ov{color:#ddd;font-size:13px;line-height:1.4;display:-webkit-box;-webkit-line-clamp:3;-webkit-box-orient:vertical;overflow:hidden}
.card .ov.open{display:block;-webkit-line-clamp:unset;overflow:visible}
.card .more{margin-top:6px;padding:2px 0;background:none;border:0;color:#e50914;font-size:12px;font-weight:700;cursor:pointer}
.stamp{position:absolute;top:28px;padding:6px 14px;border:4px solid;border-radius:10px;font-size:30px;font-weight:900;opacity:0;transform:rotate(-14deg)}
.stamp.y{left:22px;color:#46d369;border-color:#46d369}
.stamp.n{right:22px;color:#e50914;border-color:#e50914;transform:rotate(14deg)}
#actions{display:flex;gap:34px;margin-top:16px}
.round{width:72px;height:72px;border-radius:50%;border:0;font-size:32px;font-weight:900;display:flex;align-items:center;justify-content:center}
.round.n{background:#23232b;color:#e50914}.round.y{background:#e50914;color:#fff}
#labels{display:flex;gap:34px;color:#9e9ea8;font-size:12px;margin-top:6px}#labels span{width:72px}
#match{background:radial-gradient(circle at 50% 40%,#5a0006 0%,#0b0b0d 70%)}
#match .big{font-size:64px;font-weight:900;color:#fff;letter-spacing:4px;text-shadow:0 0 30px #e50914,0 0 60px #e50914;animation:slam .6s cubic-bezier(.2,1.6,.4,1) both}
#match img{width:58%;max-width:240px;border-radius:14px;margin:18px 0 12px;box-shadow:0 0 50px rgba(229,9,20,.7);animation:pop .7s .15s both}
#match h2{margin:0 0 14px}
#match .tv{font-size:20px;font-weight:700;color:#fff;animation:pulse 1.2s infinite}
@keyframes slam{from{transform:scale(3);opacity:0}to{transform:scale(1);opacity:1}}
@keyframes pop{from{transform:scale(.4);opacity:0}to{transform:scale(1);opacity:1}}
@keyframes pulse{50%{opacity:.45}}
#results ol{text-align:left;font-size:18px;padding-left:24px}
</style>
</head>
<body>
<div id="name" class="screen on"><h1>NOTFLIX MATCH</h1><p>${esc(s.namePrompt)}</p>
<input id="nm" maxlength="20" autocomplete="off"/><button class="btn" id="go">${esc(s.join)}</button><p id="err"></p></div>
<div id="wait" class="screen"><h1>NOTFLIX MATCH</h1><p id="waitmsg">${esc(s.waiting)}</p><p id="count"></p></div>
<div id="vote" class="screen"><div id="top"><span id="prog"></span><span id="cnt"></span></div><div id="stack"></div>
<div id="actions"><button class="round n" id="no">✕</button><button class="round y" id="yes">♥</button></div>
<div id="labels"><span>${esc(s.no)}</span><span>${esc(s.yes)}</span></div></div>
<div id="match" class="screen"><div class="big">${esc(s.match)}</div><img id="mimg" alt=""/><h2 id="mtitle"></h2><div class="tv">${esc(s.lookTv)}</div></div>
<div id="results" class="screen"><h1>${esc(s.top)}</h1><ol id="rlist"></ol><p class="tv">${esc(s.lookTv)}</p></div>
<script>
const T=${t}, TOKEN=${JSONObject.quote(token)}, KEY='nfmatch_'+TOKEN;
let id=null, deck=[], next=null, phase=null, busy=false, lastMatch=null;
try{id=localStorage.getItem(KEY)}catch(e){}
const ${'$'}=q=>document.getElementById(q);
function show(s){for(const e of document.querySelectorAll('.screen'))e.classList.toggle('on',e.id===s)}
function api(path,body){const o=body?{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(Object.assign({m:TOKEN},body))}:{};
 return fetch(path+(body?'':(path.includes('?')?'&':'?')+'m='+encodeURIComponent(TOKEN)),o).then(r=>r.json())}
${'$'}('go').onclick=async()=>{const n=${'$'}('nm').value.trim();if(!n)return;${'$'}('go').disabled=true;
 const r=await api('/api/match/join',{name:n}).catch(()=>null);${'$'}('go').disabled=false;
 if(!r||!r.ok){${'$'}('err').textContent=r&&r.error==='full'?T.full:T.gone;return}
 id=r.id;try{localStorage.setItem(KEY,id)}catch(e){}await loadDeck();poll()};
${'$'}('nm').addEventListener('keydown',e=>{if(e.key==='Enter')${'$'}('go').click()});
async function loadDeck(){const r=await api('/api/match/deck');deck=r.cards||[]}
function card(i){const c=deck[i];const el=document.createElement('div');el.className='card';
 if(c.poster)el.style.backgroundImage='url("'+c.poster.replace('w342','w500')+'")';
 el.innerHTML='<div class="stamp y">♥</div><div class="stamp n">✕</div><div class="shade"><h2></h2><div class="meta"></div><div class="genres"></div><div class="ov"></div></div>';
 el.querySelector('h2').textContent=c.title;el.querySelector('.meta').textContent=[c.year,c.type==='series'?T.series:T.movie].filter(Boolean).join(' · ');
 const gEl=el.querySelector('.genres');if(c.genres&&c.genres.length){for(const g of c.genres){const s=document.createElement('span');s.textContent=g;gEl.appendChild(s)}}else{gEl.style.display='none'}
 const ovEl=el.querySelector('.ov');ovEl.textContent=c.overview||'';
 if(c.overview&&c.overview.length>110){const shade=el.querySelector('.shade');const mb=document.createElement('button');mb.type='button';mb.className='more';mb.textContent=T.showMore;
  mb.addEventListener('pointerdown',e=>e.stopPropagation());
  mb.onclick=e=>{e.stopPropagation();const open=ovEl.classList.toggle('open');shade.classList.toggle('expanded',open);mb.textContent=open?T.showLess:T.showMore};
  shade.appendChild(mb)}
 drag(el);return el}
function render(){const st=${'$'}('stack');if(next===null||next===undefined){st.innerHTML='';${'$'}('waitmsg').textContent=T.done;show('wait');return}
 show('vote');${'$'}('prog').textContent=(next+1)+' / '+deck.length;
 if(st.dataset.i==String(next))return;st.dataset.i=next;st.innerHTML='';if(next+1<deck.length){const b=card(next+1);b.style.transform='scale(.95)';st.appendChild(b)}st.appendChild(card(next))}
function drag(el){let x0=null,dx=0;
 el.addEventListener('pointerdown',e=>{x0=e.clientX;el.setPointerCapture(e.pointerId);el.style.transition='none'});
 el.addEventListener('pointermove',e=>{if(x0===null)return;dx=e.clientX-x0;el.style.transform='translateX('+dx+'px) rotate('+dx/18+'deg)';
  el.querySelector('.y').style.opacity=Math.max(0,dx/100);el.querySelector('.n').style.opacity=Math.max(0,-dx/100)});
 el.addEventListener('pointerup',()=>{if(x0===null)return;x0=null;el.style.transition='transform .25s';if(Math.abs(dx)>90)vote(dx>0);else el.style.transform='';dx=0});
 el.addEventListener('pointercancel',()=>{x0=null;dx=0;el.style.transition='transform .25s';el.style.transform='';el.querySelector('.y').style.opacity=0;el.querySelector('.n').style.opacity=0})}
async function vote(like){if(busy||next===null)return;busy=true;const st=${'$'}('stack');const top=st.lastChild;
 if(top){top.style.transition='transform .3s';top.style.transform='translateX('+(like?600:-600)+'px) rotate('+(like?30:-30)+'deg)'}
 if(navigator.vibrate)navigator.vibrate(15);
 const r=await api('/api/match/vote',{id,index:next,like}).catch(()=>null);busy=false;
 if(r&&r.ok){next=r.next;render()}else if(top){top.style.transform=''}}
${'$'}('yes').onclick=()=>vote(true);${'$'}('no').onclick=()=>vote(false);
async function poll(){let r=null;try{r=await api('/api/match/state?id='+encodeURIComponent(id||''))}catch(e){}
 if(r&&!r.ok){${'$'}('waitmsg').textContent=T.gone;show('wait');return}
 if(r){if(!r.me){id=null;try{localStorage.removeItem(KEY)}catch(e){}show('name');return}
  phase=r.phase;${'$'}('count').textContent=T.inRoom.replace('%1${'$'}d',r.members);${'$'}('cnt').textContent=T.inRoom.replace('%1${'$'}d',r.members);
  if(phase==='LOBBY'){show('wait')}
  else if(phase==='VOTING'){lastMatch=null;if(!busy){next=r.next;render()}}
  else if(phase==='MATCH'){const c=deck[r.match]||{};if(lastMatch!==r.match){lastMatch=r.match;if(navigator.vibrate)navigator.vibrate([250,120,250,120,400])}
   ${'$'}('mimg').src=(c.poster||'').replace('w342','w500');${'$'}('mtitle').textContent=c.title||'';show('match')}
  else if(phase==='RESULTS'){lastMatch=-1;const l=${'$'}('rlist');l.innerHTML='';for(const i of r.results){const li=document.createElement('li');li.textContent=(deck[i]||{}).title||'';l.appendChild(li)}show('results')}
  else if(phase==='ENDED'){if(lastMatch===null){${'$'}('waitmsg').textContent=T.ended;${'$'}('count').textContent='';show('wait')}return}}
 setTimeout(poll,1000)}
if(id){loadDeck().then(poll).catch(()=>show('name'))}
</script>
</body>
</html>
""".trimIndent()
    }
}
