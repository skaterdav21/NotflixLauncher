package com.nuvio.tv.core.launcher

/**
 * The page the TV serves to a phone on the same Wi-Fi: a short wizard in the look of the TV's first-run screen. On first
 * run it opens with Nuvio sign-in, so the account syncs while the rest runs, then offers Setup Sync and YouTube with
 * Music ([PhoneAccountBridge]); each opens the service's own page, so no password is ever typed here.
 * It polls the TV's status, so each step moves on by itself as the user flips the switch on the TV; once debugging is on, the whole setup runs at once (Home button,
 * notifications; the background settings and the speed-up compile follow quietly). A phone can't run ADB, so the TV runs
 * the commands on itself (see [LocalAdbSetup]). "More options" has Run setup again and the commands for a computer; the
 * other launcher tools are on the TV, in Settings → Launcher → Advanced Launcher Options.
 */
internal object LauncherSetupPage {

    fun html(appName: String, sections: List<SetupSection>): String {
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
            .replace("%%REFERENCE%%", reference)
    }

    internal fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private const val TEMPLATE = """<!doctype html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>%%TITLE%% setup</title>
<style>
*{box-sizing:border-box}html{background:#080707}
body{margin:0;font-family:-apple-system,Roboto,Inter,sans-serif;color:#f5f5f1;background:radial-gradient(130% 60% at 50% -10%,#3d0a0f 0%,#160809 50%,#080707 100%) fixed;-webkit-tap-highlight-color:transparent}
.wrap{max-width:440px;min-height:100vh;min-height:100dvh;margin:0 auto;padding:28px 24px 24px;display:flex;flex-direction:column}
.brand{display:block;width:150px;height:auto;font-weight:800;font-size:17px}
.dots{display:flex;gap:6px;margin:22px 0 0}
.dots i{flex:1;height:3px;border-radius:2px;background:rgba(255,255,255,.14)}.dots i.on{background:#f5f5f1}
.page{padding:36px 0 28px}
.ico{margin:0 0 16px}
.ico svg{display:block;width:34px;height:34px;fill:none;stroke:#f5f5f1;stroke-width:1.7;stroke-linecap:round;stroke-linejoin:round}
h1{font-size:28px;line-height:1.2;margin:0 0 12px;font-weight:700;text-wrap:balance}
p{color:#c8c8c8;font-size:16px;line-height:1.5;margin:0 0 20px}
#doneMsg{white-space:pre-line}#debugTitle{text-transform:capitalize}
.small{font-size:13.5px;color:#a8a8a8}.warn{color:#f3c579;font-size:13px}
button,a{font:inherit;border:0;cursor:pointer;text-decoration:none}
.primary{display:block;width:100%;padding:16px;border-radius:30px;font-size:17px;font-weight:700;color:#fff;background:#e50914;margin:0;text-align:center}
.primary.off{opacity:.45;pointer-events:none}
.quiet{width:100%;padding:16px;background:none;color:#b9b0cd;font-size:16px;font-weight:600;margin:4px 0 0}
.wait{display:flex;gap:12px;align-items:center;color:#c8c8c8;font-size:15px}
.spin{width:16px;height:16px;border:2px solid rgba(255,255,255,.2);border-top-color:#f5f5f1;border-radius:50%;animation:s 1s linear infinite;flex:none}@keyframes s{to{transform:rotate(360deg)}}
.steps{display:flex;flex-direction:column;gap:20px;margin:4px 0 24px}
.step{display:flex;gap:14px;align-items:flex-start;opacity:.5}
.step .ic{width:24px;height:24px;border-radius:50%;border:2px solid rgba(255,255,255,.25);flex:none;display:flex;align-items:center;justify-content:center}
.step b{display:block;font-size:16px;font-weight:600;line-height:24px}.step span{display:block;font-size:14px;color:#b9b0cd;margin-top:2px;line-height:1.45}
.step.now{opacity:1}.step.now .ic{border-top-color:#e50914;animation:s 1s linear infinite}
.step.ok{opacity:1}.step.ok .ic{border:0;background:#e50914}
.step.ok .ic:after{content:'';width:9px;height:5px;border-left:2px solid #fff;border-bottom:2px solid #fff;transform:rotate(-45deg) translate(1px,-1px)}
.step.no{opacity:1}.step.no .ic{border:0;color:#f3c579;font-size:22px}.step.no .ic:after{content:'\26A0'}
.ask{background:rgba(243,197,121,.10);border-radius:14px;padding:14px 16px;color:#f3d79c;font-size:15px;line-height:1.45;margin:0 0 20px}
#code{font-size:32px;letter-spacing:12px;text-indent:12px;text-align:center;width:100%;padding:14px 0;border-radius:20px;border:1px solid rgba(255,255,255,.15);background:rgba(255,255,255,.06);color:#fff;font-family:inherit}
.chip{color:#b9b0cd;font-size:14px;margin:14px 0 0;text-align:center}.chip b{color:#fff;letter-spacing:1px;white-space:nowrap;user-select:all;-webkit-user-select:all}
.err{color:#ff9a90;font-size:14px;line-height:1.4;min-height:20px;margin:10px 0}.err:empty.fold{display:none}
details{margin-top:auto;border-top:1px solid rgba(255,255,255,.08);padding-top:16px}summary{font-size:15px;color:#b9b0cd;cursor:pointer;font-weight:600}
details details{margin-top:14px}
.tips{margin:0 0 24px;padding-left:20px;color:#c8c8c8;font-size:15px;line-height:1.5}.tips li{margin:0 0 10px}
h4{font-size:12px;letter-spacing:.12em;text-transform:uppercase;color:#a8a8a8;margin:22px 0 8px;font-weight:700}
.cmd{background:rgba(0,0,0,.3);border-radius:12px;padding:12px;margin:8px 0}.cmd b{font-size:13px}
pre{background:rgba(0,0,0,.4);border-radius:8px;padding:8px;margin:6px 0;font-size:12px;white-space:pre-wrap;word-break:break-all;color:#d6d6d6}
.copy{font-size:13px;padding:6px 14px;border-radius:8px;background:#fff;color:#111}
.hide{display:none!important}
</style></head><body><div class="wrap">
<img class="brand" src="/logo.png" alt="%%TITLE%%">
<div class="dots hide" id="dots"><i></i><i></i><i></i><i></i></div>

<div id="welcome" class="page">
<div class="ico"><svg viewBox="0 0 24 24"><rect x="3" y="4" width="18" height="13" rx="2.5"/><path d="M8 21h8"/></svg></div><h1>Make Notflix Your Home Screen</h1>
<p>About two minutes. Your phone tells you what to switch on at the TV; everything else happens by itself.</p>
<button class="primary" id="start">Start</button>
</div>

<div id="signin" class="page hide">
<div class="ico"><svg viewBox="0 0 24 24"><circle cx="12" cy="8" r="4"/><path d="M4.5 20.5c1-4 4-5.5 7.5-5.5s6.5 1.5 7.5 5.5"/></svg></div><h1>Sign In to Notflix</h1>
<p>Brings your add-ons, library and watch progress to this TV, and gets them loading while you finish the setup. You can also do it later in the TV's Settings.</p>
<a class="primary off" id="signBtn">Sign In</a>
<button class="quiet" id="signSkip">Skip Sign-In</button>
<p class="small">Sign-in opens in a new tab. Once it says “Device linked”, close that tab to come back here; this page carries on by itself.</p>
</div>

<div id="account" class="page hide">
<div class="acc" id="iconSync"><div class="ico"><svg viewBox="0 0 24 24"><path d="M20 11A8 8 0 0 0 5.5 6.5L4 8M4 4v4h4M4 13a8 8 0 0 0 14.5 4.5L20 16M20 20v-4h-4"/></svg></div></div><div class="acc" id="iconYoutube"><div class="ico"><svg viewBox="0 0 24 24"><rect x="2.5" y="5" width="19" height="14" rx="4"/><path d="M10.5 9.3v5.4l4.5-2.7z" fill="#fff"/></svg></div></div><h1 id="accTitle"></h1>
<p id="accBody"></p>
<div class="err fold" id="accErr"></div>
<a class="primary" id="accYes"></a>
<div class="chip" id="accCodeBox">Code <b id="accCode"></b></div>
<button class="quiet" id="accNo">Skip</button>
<p class="small">The code is copied when you tap, so paste it if the page asks for one. Then come back to this tab.</p>
</div>

<div id="dev" class="page hide">
<div class="ico"><svg viewBox="0 0 24 24"><rect x="3" y="4" width="18" height="13" rx="2.5"/><path d="M8 21h8"/></svg></div><h1>Turn On Developer Options</h1>
<p id="devPath"></p>
<div class="wait"><div class="spin"></div>Waiting for the TV</div>
</div>

<div id="debug" class="page hide">
<div class="ico"><svg viewBox="0 0 24 24"><rect x="2.5" y="7" width="19" height="10" rx="5"/><circle cx="16.5" cy="12" r="2"/></svg></div><h1 id="debugTitle"></h1>
<p id="debugPath"></p>
<div class="wait"><div class="spin"></div>Waiting for the TV</div>
</div>

<div id="pair" class="page hide">
<div class="ico"><svg viewBox="0 0 24 24"><rect x="3" y="6" width="18" height="12" rx="3"/><path d="M8 12v.01M12 12v.01M16 12v.01"/></svg></div><h1>Enter the Pairing Code</h1>
<p id="pairHint"></p>
<input id="code" inputmode="numeric" maxlength="6" autocomplete="one-time-code" placeholder="000000">
<div class="err" id="codeErr"></div>
<button class="primary" id="pairBtn">Pair</button>
</div>

<div id="work" class="page hide">
<div class="ico"><svg viewBox="0 0 24 24"><rect x="3" y="4" width="18" height="13" rx="2.5"/><path d="M8 21h8"/></svg></div><h1>Almost Done</h1>
<div class="ask hide" id="tunnel">Your TV is showing a <b>Connection request</b> from Notflix. It only lets the setup reach this TV and closes when setup ends. On the remote, press <b>Down</b>, then <b>OK</b>.</div>
<div class="ask hide" id="allow">Your TV is asking <b>Allow debugging?</b> Tick <b>Always allow</b>, then choose <b>Allow</b> with your remote. If nothing is highlighted, press <b>Down</b> first.</div>
<div class="steps">
<div class="step" data-s="connect"><div class="ic"></div><div><b>Connecting to Your TV</b><span>Through the debugging switch you just turned on.</span></div></div>
<div class="step" data-s="home"><div class="ic"></div><div><b>Taking Over the Home Button</b><span>So pressing Home on your remote opens Notflix.</span></div></div>
<div class="step" data-s="notifications"><div class="ic"></div><div><b>Allowing Notifications</b><span>So the bell on Notflix's Home shows your TV's notifications.</span></div></div>
<div class="step" data-s="checks"><div class="ic"></div><div><b>Checking Your TV</b><span>What it can play and your internet speed, so Notflix picks streams that play smoothly. About 10 seconds.</span></div></div>
</div>
</div>

<div id="done" class="page hide">
<div class="ico"><svg viewBox="0 0 24 24"><path d="M5 12.5l4.5 4.5L19 7.5"/></svg></div><h1>You're All Set</h1>
<p id="doneMsg"></p>
<p class="small">You can switch debugging off again on the TV if you like. Leaving it on lets Notflix stay fast after updates.</p>
</div>

<div id="fail" class="page hide">
<div class="ico"><svg viewBox="0 0 24 24"><path d="M12 7v6M12 17v.01"/><circle cx="12" cy="12" r="9.5"/></svg></div><h1>Setup Didn't Finish</h1>
<p id="failMsg"></p>
<div class="steps" id="failChecks">
<div class="step" id="failDev"><div class="ic"></div><div><b></b><span></span></div></div>
<div class="step" id="failDebug"><div class="ic"></div><div><b></b><span></span></div></div>
</div>
<h4>Try This</h4>
<ul class="tips">
<li>On the TV, choose <b>?</b> on the setup screen, then <b>Check TV Settings</b>. When it says <b>Ready for Launch!</b>, you're good to go.</li>
<li>Put your phone and the TV on the same Wi-Fi. Turn off any VPN on the phone, and don't use a guest network.</li>
<li class="tWireless">Pairing codes change every time. Type the one on the TV right now, and leave its box open while you pair.</li>
<li class="tNetwork">If the TV asks <b>Allow debugging?</b>, tick <b>Always allow</b>, then choose <b>Allow</b> with the remote.</li>
<li>Still stuck? Switch debugging off and on again on the TV, then try again.</li>
</ul>
<button class="primary" id="retry">Try Again</button>
</div>

<details id="more"><summary>More options</summary>
<button class="quiet" id="rerun">Run Setup Again</button>
<p class="small">Repeats every step. Safe to do any time, for example after an update or if Home stops opening Notflix. More launcher tools are on the TV, in Settings → Launcher → Advanced Launcher Options.</p>
<details><summary>Use a computer instead</summary>%%REFERENCE%%</details>
</details>
</div>
<script>
var signTab=null,tabFor='',accId='',lostSince=0,info=null,started=false,asked=false,setupDone=false,signinDone=false,signSince=0,last='',steps=['connect','home','notifications','checks'];
function el(i){return document.getElementById(i)}
function show(id){['welcome','dev','debug','pair','work','signin','account','done','fail'].forEach(function(s){el(s).classList.toggle('hide',s!==id)});
 el('more').classList.toggle('hide',['welcome','done','fail'].indexOf(id)<0);
 var at=id==='signin'?0:id==='account'?(accId==='sync'?1:2):id==='welcome'||id==='fail'?-1:3;
 el('dots').classList.toggle('hide',at<0);el('dots').querySelectorAll('i').forEach(function(i,n){i.className=n<=at?'on':''})}
function post(url,body){return fetch(url,{method:'POST',headers:{'Content-Type':'application/x-www-form-urlencoded'},body:body||''}).then(function(r){return r.json()})}
function runSetup(code){asked=true;setupDone=false;post('/api/setup',code?('code='+code):'').then(function(d){if(d.state==='failed'&&code){el('codeErr').textContent=d.message;asked=false}})}
function ticks(step){var i=steps.indexOf(step==='allow'||step==='tunnel'?'connect':step);
 document.querySelectorAll('#work .step').forEach(function(row,n){row.className='step'+(n<i?' ok':(n===i?' now':''))});
 el('allow').classList.toggle('hide',step!=='allow');el('tunnel').classList.toggle('hide',step!=='tunnel')}
function render(d){
 last=d.state==='working'?(d.step||'connect'):d.state;info=d;lostSince=0;
 if(signTab&&tabFor!==(d.signInPending?'nuvio':(d.account?d.account.id:''))){try{signTab.close()}catch(e){}signTab=null;window.focus()}
 if(!started){el('start').textContent=d.setUpBefore?'Run Setup Again':'Start';return}
 // First run: Nuvio sign-in comes first (or Skip), so the account syncs on the TV while the rest runs.
 if(d.signInPending&&!signinDone&&d.state==='idle'){signIn(d);return}
 if(d.accountsPending&&d.state==='idle'){if(d.account)account(d.account);return}
 if(d.state==='working'){show('work');ticks(d.step||'connect');return}
 if(d.state==='needs_code'){show('pair');el('pairHint').innerHTML=d.pairingOpen?'Enter the code shown on the TV.':'On the TV, under Wireless debugging, choose <b>Pair device with pairing code</b>. A code appears; type it here.';asked=false;return}
 if(d.state==='done'){setupDone=true;show('done');el('doneMsg').textContent=(d.message||'').replace(/\n/g,'\n\n');return}
 if(d.state==='failed'){fail(d.message||'',d);return}
 if(!d.devOptions){show('dev');el('devPath').textContent=d.devPath;return}
 if(!d.debugging){show('debug');el('debugTitle').textContent='Turn On '+d.debugName;el('debugPath').textContent=d.debugPath;return}
 if(!asked){show('work');ticks('connect');runSetup()}}
// What to check, with the TV's own answer about each switch. Without an answer (d missing) only the tips show.
function fail(msg,d){
 show('fail');el('failMsg').textContent=msg;el('failChecks').classList.toggle('hide',!d);var w=(d||info||{}).wireless;
 document.querySelectorAll('.tWireless').forEach(function(t){t.classList.toggle('hide',!w)});
 document.querySelectorAll('.tNetwork').forEach(function(t){t.classList.toggle('hide',!!w)});
 if(!d)return;row('failDev',d.devOptions,'Developer options',d.devPath);row('failDebug',d.debugging,d.debugName,d.debugPath)}
function row(id,on,name,path){var e=el(id);e.className='step '+(on?'ok':'no');e.querySelector('b').textContent=name+(on?' is on':' is off');e.querySelector('span').textContent=on?'':path}
function signIn(d){
 if(!signSince)signSince=Date.now();show('signin');var u=d.signInUrl;
 // Greyed out until the link arrives, so nothing moves under your finger.
 var b=el('signBtn');b.classList.toggle('off',!u);if(u)b.href=u}
// The optional accounts, one after the other. The service's code is already here, so one tap copies it and opens the page.
var ACC={sync:{title:'Sync This TV?',body:'Keeps your settings, playlists and logins the same on all your devices, and brings them back if you reset this TV. They\'re saved in your own Google Drive.',locked:'Keeps your settings, playlists and logins the same on all your devices, and brings them back if you reset this TV. They\'re locked before they\'re saved, so only your own devices can open them.',yes:'Turn On Sync'},
youtube:{title:'Connect YouTube and Music',body:'Brings your subscriptions, playlists and liked songs to nuTube and Music, with one Google sign-in. You can also do it later on the TV.',yes:'Connect'}};
function account(a){
 var t=ACC[a.id],ready=!!(a.link&&a.code),busy=a.started&&!ready&&!a.message;accId=a.id;show('account');
 el('iconSync').classList.toggle('hide',a.id!=='sync');el('iconYoutube').classList.toggle('hide',a.id==='sync');
 el('accTitle').textContent=t.title;el('accBody').textContent=a.locked?t.locked:t.body;el('accErr').textContent=ready?'':(a.message||'');
 el('accCode').textContent=a.code||'';el('accCodeBox').style.visibility=ready?'visible':'hidden';
 var y=el('accYes');y.classList.toggle('off',busy);y.textContent=!ready&&a.message?'Try Again':t.yes;
 if(ready)y.href=a.link;else y.removeAttribute('href')}
function answer(yes){post('/api/account','id='+accId+'&yes='+(yes?1:0)).then(poll).catch(poll)}
// No answer from the TV. While you're in its Settings, or while it connects, it's only out of reach: keep asking. The
// last steps can restart Notflix, so give those a while too, then say plainly that the phone couldn't confirm them.
function unreachable(){
 if(setupDone||!started)return;
 if(!lostSince)lostSince=Date.now();var gone=Date.now()-lostSince;
 if(last==='needs_code'){el('pairHint').innerHTML='Can\'t reach the TV right now. Keep this page open: once the TV shows the code, type it here.';return}
 if(gone<5000||((last==='home'||last==='notifications'||last==='checks')&&gone<40000))return;
 if(last==='home'||last==='notifications'||last==='checks')fail('Notflix restarted on the TV while finishing, so this page can\'t confirm the last steps. Look at the TV: its setup screen puts a check next to everything that is on.');
 else fail('Can\'t reach the TV right now. Keep this page open, with Notflix open on the TV: it carries on when the TV answers.')}
var timer=0;
function poll(){clearTimeout(timer);var stop=window.AbortController?new AbortController():null,limit=setTimeout(function(){if(stop)stop.abort()},6000);
 fetch('/api/status',stop?{signal:stop.signal}:{}).then(function(r){return r.json()}).then(render).catch(unreachable)
 .then(function(){clearTimeout(limit);clearTimeout(timer);timer=setTimeout(poll,1000)})}
document.addEventListener('visibilitychange',function(){if(!document.hidden)poll()});
// Opened from here, the sign-in tab can be closed from here too, which brings this page back.
// Not Notflix's: its site cuts a tab off from the page that opened it (Cross-Origin-Opener-Policy) and takes no return
// address, so that step says to come back.
function openTab(e,a,what){var t=window.open(a.href,'nuvioSignIn');if(t){e.preventDefault();signTab=t;tabFor=what}}
el('signBtn').onclick=function(e){openTab(e,this,'nuvio')};
el('accYes').onclick=function(e){if(!this.href){e.preventDefault();this.classList.add('off');answer(true);return}
 fb(el('accCode').textContent,function(){});openTab(e,this,accId)};
el('accNo').onclick=function(){answer(false)};
el('signSkip').onclick=function(){signinDone=true;post('/api/skip-signin')};
el('start').onclick=function(){started=true;el('welcome').classList.add('hide')};
el('retry').onclick=function(){asked=false;show('work');ticks('connect');runSetup()};
el('rerun').onclick=function(){started=true;asked=false;el('more').open=false;show('work');ticks('connect');runSetup();window.scrollTo(0,0)};
el('code').oninput=function(){this.value=this.value.replace(/\D/g,'').slice(0,6);el('codeErr').textContent=''};
el('pairBtn').onclick=function(){var c=el('code').value;if(c.length!==6){el('codeErr').textContent='Enter the 6-digit code.';return}
 show('work');ticks('connect');runSetup(c)};
function copyCmd(btn){var t=btn.parentNode.querySelector('pre').innerText;
var done=function(){btn.textContent='Copied';setTimeout(function(){btn.textContent='Copy'},1500)};
if(navigator.clipboard&&window.isSecureContext){navigator.clipboard.writeText(t).then(done,function(){fb(t,done)})}else{fb(t,done)}}
function fb(t,done){var a=document.createElement('textarea');a.value=t;document.body.appendChild(a);a.select();try{document.execCommand('copy');done()}catch(e){}document.body.removeChild(a)}
poll();
</script></body></html>"""
}
