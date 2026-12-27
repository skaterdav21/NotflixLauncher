package com.nuvio.tv.core.server

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import com.nuvio.tv.R
import com.nuvio.tv.core.server.ThemeUploadServer.Companion.title
import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.domain.model.AppSkin
import com.nuvio.tv.ui.theme.NuvioSkins
import com.nuvio.tv.ui.theme.ThemeColorPalette
import com.nuvio.tv.ui.theme.ThemeFile
import com.nuvio.tv.ui.theme.UserTheme
import java.util.Locale
import org.json.JSONObject

/** The page a phone or computer opens to add a theme file, or to make a theme: pick its colours and corners, and the TV shows it. */
internal object ThemeWebPage {

    /** What can be picked: its name in the page's script, and its label. */
    private val COLORS = listOf(
        "background" to R.string.my_themes_web_page, "panel" to R.string.my_themes_web_panel, "card" to R.string.my_themes_web_card,
        "accent" to R.string.my_themes_web_accent, "ring" to R.string.my_themes_web_ring, "menu" to R.string.my_themes_web_menu,
        "text2" to R.string.my_themes_web_quiet
    )
    private val CORNERS = listOf("buttons" to R.string.my_themes_web_buttons, "rows" to R.string.my_themes_web_rows, "dialogs" to R.string.my_themes_web_windows)

    /** The built-in themes to start from: the file, and its colours as [base] makes them, for the pickers and the preview. */
    private fun starts(base: ThemeColorPalette) = JSONObject().apply {
        AppSkin.entries.forEach { id ->
            val skin = NuvioSkins.of(id, base)
            val p = skin.palette
            val colors = mapOf(
                "background" to p.background, "panel" to p.panel, "card" to p.backgroundCard, "accent" to p.secondary, "ring" to p.focusRing,
                "menu" to (skin.navFocus?.fill ?: Color.White), "text2" to skin.textSecondary // theme-check: ok: Classic's highlighted menu row
            )
            put(id.title(), JSONObject()
                .put("file", JSONObject(ThemeFile.write(UserTheme("-", "", NuvioSkins.spec(id)))))
                .put("colors", JSONObject(colors.mapValues { (_, c) -> hex(c.compositeOver(p.background)) })))
        }
    }

    private fun hex(color: Color) = "#%06X".format(Locale.ROOT, color.toArgb() and 0xFFFFFF)

    fun html(base: Context, palette: ThemeColorPalette): String {
        val context = base.withAppLocale()
        fun text(id: Int) = context.getString(id).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        fun script(id: Int) = JSONObject.quote(context.getString(id)).replace("<", "\\u003c")
        val appName = text(R.string.app_name)
        val starts = AppSkin.entries.joinToString("") { """<option>${it.title()}</option>""" }
        val colors = COLORS.joinToString("") { (key, label) -> """<label class="line">${text(label)}<input type="color" id="c-$key"></label>""" }
        val corners = CORNERS.joinToString("") { (key, label) -> """<label class="line">${text(label)}<input type="range" min="0" max="40" id="r-$key"></label>""" }

        return """
<!DOCTYPE html>
<html ${WebPageDirection.htmlAttributes(base)}>
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0">
<title>$appName - ${text(R.string.my_themes_add)}</title>
<style>
  * { margin: 0; padding: 0; box-sizing: border-box; -webkit-tap-highlight-color: transparent; }
  body { font-family: Inter, -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif; background: #0d0d0f; color: #fff; min-height: 100vh; line-height: 1.5; }
  .page { max-width: 600px; margin: 0 auto; padding: 2rem 1.25rem 7rem; }
  .logo { display: block; height: 40px; margin: 0 auto 1.5rem; }
  h2 { font-size: 1.2rem; margin-top: 2rem; }
  h3 { font-size: 1rem; margin: 1.5rem 0 0.25rem; }
  p { color: #b3b3b8; font-size: 0.95rem; margin-top: 0.25rem; }
  .btn { flex: 1; display: block; text-align: center; background: #1c2126; border: 0; border-radius: 100px; padding: 0.9rem 1.2rem; color: #fff; font: 600 0.95rem inherit; font-family: inherit; cursor: pointer; }
  .main { background: #fff; color: #111; }
  .line { display: flex; align-items: center; justify-content: space-between; gap: 1rem; min-height: 3rem; border-bottom: 1px solid #1c2126; }
  .line input[type=text], .line select { flex: 0 1 60%; min-width: 0; background: #1c2126; color: #fff; border: 0; border-radius: 12px; padding: 0.6rem 0.8rem; font-size: 1rem; }
  .line input[type=color] { width: 3.5rem; height: 2.2rem; background: none; border: 0; }
  .line input[type=range] { flex: 0 1 55%; min-width: 0; accent-color: #42a5f5; height: 2.2rem; }
  .line input[type=checkbox] { width: 1.5rem; height: 1.5rem; accent-color: #42a5f5; }
  .file { position: absolute; opacity: 0; width: 1px; height: 1px; }
  :focus-visible, .file:focus-visible + .btn { outline: 3px solid #42a5f5; outline-offset: 2px; }
  #look { margin-top: 1rem; padding: 1rem; border-radius: 16px; border: 1px solid #333; background: var(--background); }
  #look > div { background: var(--panel); border-radius: var(--dialogs); padding: 1rem; display: grid; gap: 0.6rem; }
  #look span { display: block; padding: 0.6rem 1rem; border-radius: var(--rows); background: var(--card); overflow: hidden; }
  #look small { color: var(--text2); display: block; }
  #look .on { background: var(--menu); color: var(--menu-text); }
  #look .act { background: var(--accent); color: var(--accent-text); border-radius: var(--buttons); outline: 2px solid var(--ring); outline-offset: 2px; text-align: center; font-weight: 600; }
  #look .glow { box-shadow: 0 0 18px var(--ring); }
  .bar { position: fixed; inset: auto 0 0 0; background: #0d0d0f; border-top: 1px solid #1c2126; padding: 0.75rem 1.25rem; }
  .bar div { max-width: 600px; margin: 0 auto; display: flex; gap: 0.75rem; }
  #status { min-height: 1.5rem; justify-content: center; color: #87efac; font-size: 0.95rem; overflow-wrap: anywhere; }
  #status.bad { color: #ff8a94; }
</style>
</head>
<body>
<div class="page">
  <img src="/logo.png" alt="$appName" class="logo">
  <h2>${text(R.string.my_themes_web_file)}</h2>
  <input id="file" class="file" type="file" accept=".json,application/json">
  <label class="btn" for="file" style="margin-top:.75rem">${text(R.string.my_themes_web_choose)}</label>
  <h2>${text(R.string.my_themes_web_make)}</h2>
  <p id="about">${text(R.string.my_themes_web_make_about)}</p>
  <div id="look"><div>
    <span class="on">${text(R.string.my_themes_web_menu)}</span>
    <span>${text(R.string.my_themes_web_card)}<small>${text(R.string.my_themes_web_quiet)}</small></span>
    <span class="act">${text(R.string.my_themes_web_ring)}</span>
  </div></div>
  <label class="line">${text(R.string.my_themes_web_start)}<select id="start">$starts</select></label>
  <label class="line">${text(R.string.my_themes_web_name)}<input type="text" id="name" maxlength="${ThemeFile.MAX_NAME}"></label>
  <label class="line">${text(R.string.my_themes_web_maker)}<input type="text" id="author" maxlength="${ThemeFile.MAX_NAME}"></label>
  <h3>${text(R.string.my_themes_web_colors)}</h3>
  $colors
  <h3>${text(R.string.my_themes_web_corners)}</h3>
  $corners
  <label class="line">${text(R.string.my_themes_web_glow)}<input type="checkbox" id="glow"></label>
</div>
<div class="bar">
  <div id="status" role="status"></div>
  <div><button class="btn" id="save">${text(R.string.my_themes_web_save)}</button><button class="btn main" id="add">${text(R.string.my_themes_web_add)}</button></div>
</div>
<script>
const starts = ${starts(palette).toString().replace("<", "\\u003c")};
const el = id => document.getElementById(id);
const COLORS = ${COLORS.joinToString(",", "[", "]") { "'${it.first}'" }}, CORNERS = ${CORNERS.joinToString(",", "[", "]") { "'${it.first}'" }};
let picked = {}; // Only what was changed: the rest stays as the theme it starts from, so it still follows the accent
const status = el('status');
function show(text, bad) { status.textContent = text; status.className = bad ? 'bad' : ''; }
const ink = c => { const v = i => { const x = parseInt(c.substr(i, 2), 16) / 255; return x <= .04 ? x / 12.92 : ((x + .055) / 1.055) ** 2.4; };
  return .2126 * v(1) + .7152 * v(3) + .0722 * v(5) > .18 ? '#000' : '#fff'; };
function look() {
  const s = el('look').style;
  COLORS.forEach(k => s.setProperty('--' + k, el('c-' + k).value));
  CORNERS.forEach(k => s.setProperty('--' + k, el('r-' + k).value + 'px'));
  s.setProperty('--menu-text', ink(el('c-menu').value));
  s.setProperty('--accent-text', ink(el('c-accent').value));
  document.querySelector('.act').classList.toggle('glow', el('glow').checked);
}
function start() {
  const from = starts[el('start').value], shapes = from.file.shapes;
  picked = {};
  COLORS.forEach(k => { el('c-' + k).value = from.colors[k]; });
  CORNERS.forEach(k => { el('r-' + k).value = shapes[k] === 'round' ? 40 : shapes[k]; });
  el('glow').checked = from.file.effects.glow;
  look();
}
COLORS.forEach(k => el('c-' + k).addEventListener('input', () => { picked[k] = true; look(); }));
CORNERS.forEach(k => el('r-' + k).addEventListener('input', () => { picked[k] = true; look(); }));
el('glow').addEventListener('change', look);
el('start').addEventListener('change', start);
function made() {
  const t = JSON.parse(JSON.stringify(starts[el('start').value].file));
  t.name = el('name').value.trim() || ${script(R.string.my_themes_yours)};
  t.author = el('author').value.trim();
  COLORS.filter(k => picked[k]).forEach(k => {
    const c = el('c-' + k).value;
    if (k === 'menu') { t.menus.highlighted = { fill: c, text: ink(c) === '#000' ? '#000000' : '#FFFFFF' }; return; }
    t.colors[k] = c;
    if (k === 'accent') t.colors.onAccent = ink(c) === '#000' ? '#000000' : '#FFFFFF';
    if (k === 'ring') delete t.controls.ring;
    if (k === 'panel') delete t.panels;
    if (k === 'background') { delete t.pageLight; t.effects.litPages = false; }
    if (k === 'card') { delete t.colors.inset; delete t.pages; }
  });
  if (picked.accent || picked.card) t.colors.highlight = 'mix(' + el('c-card').value + ', ' + (picked.accent ? el('c-accent').value : 'accent') + ', 20)'; // A highlighted row; the word accent is the profile's
  CORNERS.filter(k => picked[k]).forEach(k => { const v = +el('r-' + k).value; t.shapes[k] = v === 40 && k !== 'dialogs' ? 'round' : v; });
  t.effects.glow = el('glow').checked;
  return JSON.stringify(t, null, 2);
}
async function send(body) {
  show(${script(R.string.web_subtitle_font_uploading)}, false);
  try {
    const answer = await fetch('/api/theme', { method: 'POST', headers: { 'X-Nuvio-Theme': '1' }, body });
    const got = await answer.json();
    if (answer.ok) show(${script(R.string.my_themes_added)}.replace('%1${'$'}s', () => got.name), false);
    else show(got.error === 'full' ? ${script(R.string.my_themes_full)} : ${script(R.string.my_themes_web_wrong)}, true);
  } catch (e) { show(${script(R.string.web_subtitle_font_connection_error)}, true); }
}
el('file').addEventListener('change', async () => { const f = el('file').files[0]; if (f && f.size > ${ThemeFile.MAX_BYTES}) show(${script(R.string.my_themes_web_wrong)}, true); else if (f) await send(f); el('file').value = ''; });
el('add').addEventListener('click', () => send(made()));
el('save').addEventListener('click', () => {
  const a = document.createElement('a'), t = made(), name = JSON.parse(t).name.replace(/[\\/:*?"<>|.]/g, ' ').trim() + '.json';
  if (window.NuvioApp) return NuvioApp.save(name, t); // Opened inside the app (MobileThemeMaker)
  a.href = URL.createObjectURL(new Blob([t], { type: 'application/json' }));
  a.download = name;
  a.click();
  setTimeout(() => URL.revokeObjectURL(a.href), 10000);
});
// The keyboard took half the page: the box typed in goes back in view, above the bar.
addEventListener('resize', () => { const at = document.activeElement; if (at && at.type === 'text') at.scrollIntoView({ block: 'center' }); });
start();
if (window.NuvioApp) el('about').hidden = true; // It speaks of the TV
</script>
${WebPageDirection.AUTO_DIRECTION_SCRIPT}
</body>
</html>
""".trimIndent()
    }
}
