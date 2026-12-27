package com.nuvio.tv.core.launcher

/**
 * The page the TV serves to a phone on the same Wi-Fi: a short wizard in the look of the TV's first-run screen. It
 * polls the TV's status, so each step moves on by itself as the user flips the switch on the TV; once debugging is on,
 * the whole setup runs at once (Home button, notifications; the background settings and the speed-up compile follow
 * quietly). A phone can't run ADB, so the TV runs the commands on itself (see [LocalAdbSetup]). "More options" keeps
 * only what setup doesn't already do, each with a line saying when you'd want it, plus the commands for a computer.
 */
internal object LauncherSetupPage {

    private data class Tool(val action: DeviceAction, val label: String, val note: String, val confirm: String? = null)

    /** Something not right, or stopping: useful on any TV. */
    private val tools = listOf(
        Tool(DeviceAction.CHECK_HOME, "Check the Home button", "Shows which launcher opens when you press Home."),
        Tool(DeviceAction.RESTORE_ORIGINAL, "Go back to the TV's own launcher", "Home opens the launcher your TV came with again. Do this before uninstalling Notflix.")
    )

    /** Only on Google TV and the Shield, which keep taking Home back. These switch the TV's own launcher off and on. */
    private val stockTools = listOf(
        Tool(
            DeviceAction.DISABLE_STOCK, "Turn off the TV's own launcher",
            "Home then has only Notflix to open, with no override needed on the Shield. If Home ever shows a black screen, turn it back on here.",
            confirm = "Turn off the TV's own launcher? If Home ever shows a black screen, turn it back on from this page."
        ),
        Tool(
            DeviceAction.UNINSTALL_STOCK, "Remove the TV's own launcher",
            "Like turning it off, but it stays off after a restart (a Chromecast turns it back on). Riskier for the same reason.",
            confirm = "Remove the TV's own launcher for this user? If Home ever shows a black screen, turn it back on from this page."
        ),
        Tool(DeviceAction.ENABLE_STOCK, "Turn the TV's own launcher back on", "Undoes both of the above. Use this if Home shows a black screen.")
    )

    fun html(appName: String, sections: List<SetupSection>): String {
        fun toolHtml(list: List<Tool>) = buildString {
            list.forEach { t ->
                append("<button class=\"tool run\" data-action=\"").append(t.action.id).append("\"")
                t.confirm?.let { append(" data-confirm=\"").append(esc(it)).append("\"") }
                append("><b>").append(esc(t.label)).append("</b><span>").append(esc(t.note)).append("</span></button>")
            }
        }
        val reference = buildString {
            sections.forEach { section ->
                append("<h4>").append(esc(section.title)).append("</h4>")
                section.warning?.let { append("<p class=\"warn\">").append(esc(it)).append("</p>") }
                section.commands.forEach { c ->
                    append("<div class=\"cmd\"><b>").append(esc(c.title)).append("</b>")
                    append("<pre>").append(esc(c.command)).append("</pre>")
                    append("<button type=\"button\" class=\"copy\" onclick=\"copyCmd(this)\">Copy</button></div>")
                }
            }
        }
        return TEMPLATE
            .replace("%%TITLE%%", esc(appName))
            .replace("%%TOOLS%%", toolHtml(tools))
            .replace("%%GTV_TOOLS%%", toolHtml(stockTools))
            .replace("%%REFERENCE%%", reference)
    }

    internal fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private const val TEMPLATE = """<!doctype html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>%%TITLE%% setup</title>
<style>
*{box-sizing:border-box}
body{margin:0;min-height:100vh;font-family:-apple-system,Roboto,Inter,sans-serif;color:#f5f5f1;background:radial-gradient(130% 70% at 0% 0%,#3d0a0f 0%,#160809 45%,#080707 100%) fixed}
.wrap{max-width:440px;margin:0 auto;padding:28px 22px 60px}
.brand{display:flex;align-items:center;gap:12px;margin-bottom:34px}
.brand .w{font-weight:800;letter-spacing:.06em;font-size:19px;line-height:1}.brand .w small{display:block;font-size:10px;letter-spacing:.35em;color:#e50914;margin-top:4px;font-weight:700}
.small{font-size:13px;color:#a8a8a8;margin:0 0 6px;letter-spacing:.02em}
h1{font-size:30px;line-height:1.15;margin:0 0 12px;font-weight:700}
p{color:#c8c8c8;font-size:16px;line-height:1.5;margin:0 0 18px}
#doneMsg{white-space:pre-line}
.warn{color:#f3c579;font-size:13px}
button{font:inherit;border:0;cursor:pointer}
.primary{width:100%;padding:16px;border-radius:16px;font-size:17px;font-weight:700;color:#fff;background:linear-gradient(100deg,#e50914,#b20710);margin:10px 0}
.wait{display:flex;gap:12px;align-items:center;background:rgba(255,255,255,.06);border:1px solid rgba(255,255,255,.08);border-radius:14px;padding:14px 16px;color:#c8c8c8;font-size:15px;margin:16px 0}
.spin{width:18px;height:18px;border:2px solid rgba(255,255,255,.2);border-top-color:#e50914;border-radius:50%;animation:s 1s linear infinite;flex:none}@keyframes s{to{transform:rotate(360deg)}}
.steps{display:flex;flex-direction:column;gap:12px;margin:18px 0}
.step{display:flex;gap:14px;align-items:flex-start;padding:14px 16px;border-radius:16px;background:rgba(255,255,255,.04);border:1px solid rgba(255,255,255,.06);opacity:.55}
.step .ic{width:26px;height:26px;border-radius:50%;border:2px solid rgba(255,255,255,.25);flex:none;display:flex;align-items:center;justify-content:center;margin-top:1px}
.step b{display:block;font-size:16px;font-weight:600}.step span{display:block;font-size:13.5px;color:#a8a8a8;margin-top:3px;line-height:1.4}
.step.now{opacity:1;border-color:rgba(229,9,20,.5);background:rgba(229,9,20,.10)}.step.now .ic{border-color:transparent;border-top-color:#e50914;border-right-color:#e50914;animation:s 1s linear infinite}
.step.ok{opacity:1}.step.ok .ic{border:0;background:linear-gradient(135deg,#e50914,#e50914)}
.step.ok .ic:after{content:'';width:9px;height:5px;border-left:2px solid #fff;border-bottom:2px solid #fff;transform:rotate(-45deg) translate(1px,-1px)}
.ask{background:rgba(243,197,121,.10);border:1px solid rgba(243,197,121,.35);border-radius:14px;padding:14px 16px;color:#f3d79c;font-size:15px;line-height:1.45;margin:4px 0 6px}
#code{font-size:30px;letter-spacing:12px;text-align:center;width:100%;padding:14px;border-radius:16px;border:1px solid rgba(255,255,255,.15);background:rgba(255,255,255,.06);color:#fff;font-family:inherit}
.err{color:#ff9a90;font-size:14px;min-height:1.3em;margin:8px 0}
.big{width:64px;height:64px;border-radius:50%;background:linear-gradient(135deg,#e50914,#e50914);display:flex;align-items:center;justify-content:center;margin:6px 0 20px}
.big:after{content:'';width:22px;height:11px;border-left:4px solid #fff;border-bottom:4px solid #fff;transform:rotate(-45deg) translate(2px,-3px)}
details{margin-top:34px;border-top:1px solid rgba(255,255,255,.08);padding-top:16px}summary{font-size:15px;color:#ff4d57;cursor:pointer;font-weight:600}
h4{font-size:12px;letter-spacing:.12em;text-transform:uppercase;color:#a8a8a8;margin:22px 0 8px;font-weight:700}
.tool{display:block;width:100%;text-align:left;padding:14px 16px;border-radius:14px;background:rgba(255,255,255,.05);border:1px solid rgba(255,255,255,.08);color:#f5f5f1;margin:8px 0}
.tool b{display:block;font-size:15px}.tool span{display:block;font-size:13px;color:#a8a8a8;margin-top:4px;line-height:1.4;font-weight:400}
#toolmsg,.out{white-space:pre-wrap;font-size:14px;color:#eeeeee;background:rgba(229,9,20,.10);border:1px solid rgba(229,9,20,.3);border-radius:12px;padding:12px;margin:12px 0;display:none}
.cmd{background:rgba(0,0,0,.3);border-radius:12px;padding:12px;margin:8px 0}.cmd b{font-size:13px}
pre{background:rgba(0,0,0,.4);border-radius:8px;padding:8px;margin:6px 0;font-size:12px;white-space:pre-wrap;word-break:break-all;color:#d6d6d6}
.copy{font-size:13px;padding:6px 14px;border-radius:8px;background:#fff;color:#111}
.hide{display:none}
</style></head><body><div class="wrap">
<div class="brand">
<svg width="44" height="34" viewBox="0 0 44 34" aria-hidden="true"><defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#e50914"/><stop offset="1" stop-color="#a03ff0"/></linearGradient></defs><rect x="2" y="2" width="40" height="26" rx="3" fill="none" stroke="url(#g)" stroke-width="2.5"/><path d="M18 9l10 6-10 6z" fill="url(#g)"/><rect x="16" y="31" width="12" height="2" rx="1" fill="#e50914"/></svg>
<div class="w">NUVIO TV<small>LAUNCHER</small></div>
</div>

<div id="welcome">
<h1>Make Notflix your Home screen</h1>
<p>About two minutes. Your phone tells you what to switch on at the TV; everything else happens by itself.</p>
<button class="primary" id="start">Start</button>
</div>

<div id="dev" class="hide">
<p class="small">Step 1 of 3</p><h1>Turn on Developer options</h1>
<p id="devPath"></p>
<div class="wait"><div class="spin"></div>Waiting for the TV</div>
</div>

<div id="debug" class="hide">
<p class="small">Step 2 of 3</p><h1 id="debugTitle"></h1>
<p id="debugPath"></p>
<div class="wait"><div class="spin"></div>Waiting for the TV</div>
</div>

<div id="pair" class="hide">
<p class="small">Step 3 of 3</p><h1>Enter the pairing code</h1>
<p id="pairHint"></p>
<input id="code" inputmode="numeric" maxlength="6" autocomplete="one-time-code" placeholder="000000">
<div class="err" id="codeErr"></div>
<button class="primary" id="pairBtn">Pair</button>
</div>

<div id="work" class="hide">
<p class="small">Setting up</p><h1>Almost done</h1>
<div class="ask hide" id="allow">Your TV is asking <b>Allow debugging?</b> Tick <b>Always allow</b>, then choose <b>Allow</b> with your remote.</div>
<div class="steps">
<div class="step" data-s="connect"><div class="ic"></div><div><b>Connecting to your TV</b><span>Through the debugging switch you just turned on.</span></div></div>
<div class="step" data-s="home"><div class="ic"></div><div><b>Taking over the Home button</b><span>So pressing Home on your remote opens Notflix.</span></div></div>
<div class="step" data-s="notifications"><div class="ic"></div><div><b>Allowing notifications</b><span>So the bell on Notflix's Home shows your TV's notifications.</span></div></div>
<div class="step" data-s="checks"><div class="ic"></div><div><b>Checking your TV</b><span>What it can play and your internet speed, so Notflix picks streams that play smoothly. About 10 seconds.</span></div></div>
</div>
</div>

<div id="signin" class="hide">
<p class="small">Last step, optional</p><h1>Sign in to Nuvio</h1>
<p>Brings your add-ons, library and watch progress to this TV. You can also do it later in the TV's Settings.</p>
<a class="primary" id="signBtn" target="_blank" rel="noopener" style="display:block;text-align:center;text-decoration:none;opacity:.5;pointer-events:none">Sign in</a>
<button class="tool" id="signSkip" style="text-align:center"><b>Skip for now</b></button>
</div>

<div id="done" class="hide">
<div class="big"></div>
<h1>You're all set</h1>
<p id="doneMsg"></p>
<p class="small">You can switch debugging off again on the TV if you like. Leaving it on lets Notflix stay fast after updates.</p>
</div>

<div id="fail" class="hide">
<p class="small">Something went wrong</p><h1>Setup didn't finish</h1>
<p id="failMsg"></p>
<button class="primary" id="retry">Try again</button>
</div>

<details id="more"><summary>More options</summary>
<div id="toolmsg"></div>
<h4>Something not right?</h4>
<button class="tool" id="rerun"><b>Run setup again</b><span>Repeats every step. Safe to do any time, for example after an update or if Home stops opening Notflix.</span></button>
%%TOOLS%%
<div id="gtv" class="hide">
<h4>If the TV keeps taking Home back</h4>
%%GTV_TOOLS%%
</div>
<details><summary>Use a computer instead</summary>%%REFERENCE%%</details>
</details>
</div>
<script>
var started=false,asked=false,toolRun=false,toolOut='toolmsg',setupDone=false,doneMsg='',signinDone=false,signSince=0,last='',steps=['connect','home','notifications','checks'];
function el(i){return document.getElementById(i)}
function show(id){['welcome','dev','debug','pair','work','signin','done','fail'].forEach(function(s){el(s).classList.toggle('hide',s!==id)})}
function post(url,body){return fetch(url,{method:'POST',headers:{'Content-Type':'application/x-www-form-urlencoded'},body:body||''}).then(function(r){return r.json()})}
function runSetup(code){asked=true;setupDone=false;post('/api/setup',code?('code='+code):'').then(function(d){if(d.state==='failed'&&code){el('codeErr').textContent=d.message;asked=false}})}
function ticks(step){var i=steps.indexOf(step==='allow'?'connect':step);
 document.querySelectorAll('.step').forEach(function(row,n){row.className='step'+(n<i?' ok':(n===i?' now':''))});
 el('allow').classList.toggle('hide',step!=='allow')}
function render(d){
 last=d.state==='working'?(d.step||'connect'):d.state;
 el('gtv').classList.toggle('hide',!d.stockTools);
 if(toolRun){if(d.state==='working')return;toolRun=false;el(toolOut).style.display='block';el(toolOut).textContent=d.message||'Done.';return}
 if(d.tool){if(setupDone){afterDone(d);return}d.state='idle'}
 if(!started){el('start').textContent=d.setUpBefore?'Run setup again':'Start';return}
 if(d.state==='working'){show('work');ticks(d.step||'connect');return}
 if(d.state==='needs_code'){show('pair');el('pairHint').innerHTML=d.pairingOpen?'Enter the code shown on the TV.':'On the TV, under Wireless debugging, choose <b>Pair device with pairing code</b>. A code appears; type it here.';asked=false;return}
 if(d.state==='done'){if(!setupDone){setupDone=true;doneMsg=d.message||''}afterDone(d);return}
 if(d.state==='failed'){show('fail');el('failMsg').textContent=d.message||'';return}
 if(!d.devOptions){show('dev');el('devPath').textContent=d.devPath;return}
 if(!d.debugging){show('debug');el('debugTitle').textContent='Turn on '+d.debugName;el('debugPath').textContent=d.debugPath;return}
 if(!asked){show('work');ticks('connect');runSetup()}}
// First run: Nuvio sign-in on the phone (or Skip), then "You're all set" with the extras.
function afterDone(d){
 if(d.firstRun&&!signinDone){
  if(d.signedIn){signinDone=true}else{
   if(!signSince)signSince=Date.now();show('signin');var u=d.signInUrl;
   // The button stays where it is (greyed out until the sign-in link arrives), so nothing moves under your finger.
   var b=el('signBtn');b.style.opacity=u?'1':'.5';b.style.pointerEvents=u?'auto':'none';if(u)b.href=u;
   b.textContent=u?'Sign in':(Date.now()-signSince>25000?'Sign in later in the TV\'s Settings':'Sign in');return}}
 show('done');el('doneMsg').textContent=doneMsg}
// The TV stopped answering while a tool ran: say so instead of "Working…" for good.
function lost(){if(!toolRun)return false;toolRun=false;el(toolOut).textContent='Lost the connection to the TV. Make sure Notflix is open on the TV, then try again.';return true}
// The TV not answering means it finished only once the setup was past Home (that step can restart Notflix). Before
// that (waiting for a code while you're in the TV's Settings, or connecting) it's only out of reach: keep asking.
function poll(){fetch('/api/status').then(function(r){return r.json()}).then(render).catch(function(){
 if(lost()||setupDone||!started)return;
 if(last==='notifications'||last==='checks'){show('done');el('doneMsg').textContent='The TV has finished. Press Home on your remote to open Notflix.';setupDone=true;return}
 if(last==='needs_code')el('pairHint').innerHTML='Can\'t reach the TV right now. Keep this page open: once the TV shows the code, type it here.';
 else{show('fail');el('failMsg').textContent='Can\'t reach the TV right now. Keep this page open, with Notflix open on the TV: it carries on when the TV answers.'}})
 .then(function(){setTimeout(poll,1000)})}
el('signSkip').onclick=function(){signinDone=true;post('/api/skip-signin');show('done');el('doneMsg').textContent=doneMsg};
el('start').onclick=function(){started=true;el('welcome').classList.add('hide')};
el('retry').onclick=function(){asked=false;show('work');ticks('connect');runSetup()};
el('rerun').onclick=function(){started=true;asked=false;el('more').open=false;show('work');ticks('connect');runSetup();window.scrollTo(0,0)};
el('code').oninput=function(){this.value=this.value.replace(/\D/g,'').slice(0,6);el('codeErr').textContent=''};
el('pairBtn').onclick=function(){var c=el('code').value;if(c.length!==6){el('codeErr').textContent='Enter the 6-digit code.';return}
 show('work');ticks('connect');runSetup(c)};
document.querySelectorAll('button.run').forEach(function(b){b.onclick=function(){var c=b.getAttribute('data-confirm');if(c&&!confirm(c))return;
 toolOut=b.getAttribute('data-out')||'toolmsg';toolRun=true;el(toolOut).style.display='block';el(toolOut).textContent='Working…';
 post('/api/run','action='+encodeURIComponent(b.getAttribute('data-action'))).then(function(d){if(d.state==='failed'){toolRun=false;el(toolOut).textContent=d.message}},lost)}});
function copyCmd(btn){var t=btn.parentNode.querySelector('pre').innerText;
var done=function(){btn.textContent='Copied';setTimeout(function(){btn.textContent='Copy'},1500)};
if(navigator.clipboard&&window.isSecureContext){navigator.clipboard.writeText(t).then(done,function(){fb(t,done)})}else{fb(t,done)}}
function fb(t,done){var a=document.createElement('textarea');a.value=t;document.body.appendChild(a);a.select();try{document.execCommand('copy');done()}catch(e){}document.body.removeChild(a)}
poll();
</script></body></html>"""
}
