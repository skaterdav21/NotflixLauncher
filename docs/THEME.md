# Theme and UI rules

Every screen, dialog and menu follows these rules, whoever writes it (a person or an AI). If something you need
isn't covered, extend the shared piece named here instead of drawing your own.

## 1. Nuvio's stock theme, for everything

Owner, Dec 15: the app uses Nuvio's stock theme for everything, with no exceptions. Our screens, menus, dialogs and
panels are drawn the way Nuvio draws its own. When in doubt, find the nearest upstream screen and match it. Upstream's
screens keep their layout, but every colour, button, tab, tile, corner and highlight on them follows the theme too
(owner, Dec 23). The only exceptions: team colours, brand logos, nuTube's black comments panel, and the layout of the
phone's own Live TV page.

- Colours, spacing, corner radii, shapes, text styles, sizes and the focus ring come from `NuvioTheme`
  (`ui/theme`): `NuvioTheme.colors`, `.spacing`, `.radii`, `.shapes`, `.textStyles`, `.sizes`, `.focusRing`.
- No colour, size or font literals in a screen. A value the theme doesn't have goes into `ui/theme` with a name,
  or, for a single feature's palette, into that feature's named set (`SportsLook`, `LiveLook`, `GuideColors`, `NuTubeColors`).
- Dialogs, panels, menus and highlights are drawn by the shared pieces, so that they follow the theme the user picked
  (Classic or Glass): `docs/THEMES.md`, checked by `scripts/gen_theme_surfaces.py`.
- A page's background goes up behind a phone's status bar: paint it with `Modifier.pageBackground(NuvioTheme.colors.Page)`
  (not `.background`), and put `.behindStatusBar()` after the size of a picture or glow drawn behind a page
  (`mobile/MobileStatusBarRoom.kt`). Neither changes anything on a TV.
- Upright on a phone the top of a page is one line, `MobileTopLine`: tabs at the start, the page's buttons at the end, no
  page name (owner, Dec 23). Every page has the bottom bar, and a page inside a page says so with `MobileInnerPage()`,
  which gives it the Back button.
- Layout follows Nuvio's: its Home layouts, its settings rows on settings pages, its cards and rows elsewhere.

## 2. Menus are Nuvio's menus

Every menu of actions is drawn the way Nuvio draws its own (upstream's Profile Options is the model). The owner
tried the app tile's launcher style for menus on Dec 15 and chose stock Nuvio: don't bring it back.

- A `NuvioDialog`: the item's name as its title, an optional line under it.
- One full-width Nuvio button per action (card colour; white with dark text when focused), stacked with a gap.
  Text only, no icons. An optional short value at the end, an optional short line under the label.
- The first row has focus when the menu opens. The list scrolls when there are more rows than fit, and focus
  carries the scroll.

**Use it, don't redraw it:** `NuvioMenuDialog` with one `NuvioMenuRow` per action, and `NuvioMenuHeading` over a
group, in `ui/components/NuvioMenu.kt`. `InstalledAppActionsDialog.kt` is the model to copy.

```kotlin
NuvioMenuDialog(title = item.name, onDismiss = onDismiss) {
    NuvioMenuRow(stringResource(R.string.action_play), onClick = { onDismiss(); onPlay() },
        modifier = Modifier.focusRequester(first))
    NuvioMenuRow(stringResource(R.string.action_more), onClick = { showMore = true })
}
```

What counts as a menu: long-press (hold OK) menus, options and "⋯" menus, context menus on a channel, poster,
episode, app or row. Episode options is upstream's own full-screen overlay and stays as upstream draws it.

What isn't: settings pages (Nuvio's settings rows), confirmations, text entry and forms (`NuvioDialog`), and
full-screen pickers. The launcher's own panels (Change icon, the phone setup) are `NuvioDialog`s with
`NuvioMenuRow` buttons; the old launcher panel look (`LauncherPanel.kt`) is gone.

On an upright phone, a menu made for the phone (the bar's More, a title's More) slides up from the bottom instead:
`MobileSheet` with `MobileSheetRow`, in `mobile/MobileSheet.kt`.

Menu rules:

- Every menu and pick list is `NuvioMenuWidth` wide, so the window never jumps between one and the next. Don't give
  a menu a width of its own.
- Labels are short, in Title Case (`CLAUDE.md`), one line.
- A row that opens another menu opens another `NuvioMenuDialog`. Back returns to the menu it came from with that
  row focused. The parent stays drawn in place; it doesn't reload or jump to the top.
- An action that leaves the menu calls `onDismiss()` first, then does its work.
- Pass `onHome` so the Home key closes the menu.
- A page's settings button always opens a small panel over the page: the few choices people change most, then
  **All Settings** (`AllSettingsRow`), which opens Settings at that page's section. New pages use `settingsPanel`
  (`ui/screens/settings/PageSettingsPanels.kt`); never send the button straight to Settings.
  It drops down from the button (`rememberSettingsButton` on the button, `NuvioSettingsDropDown` for the panel; nuTube's
  profile picture: `NuvioMenuDropDown`), with five or six short rows and no descriptions, so it fits without scrolling.
- A menu that opens from a button on the page is a drop-down (below). One that opens by holding OK stays in the middle.
- More under the menu's name (a time, badges) goes in `NuvioMenuDialog(details = { ... })`.
- Missing something? Add a parameter to `NuvioMenuRow` (it has `value`, `description`, `enabled`, `onLongClick`).
  Don't copy it into a new row. `NuvioMenuRow` takes phone taps itself (`mobileTap`).

### Drop-downs

A menu that opens from a button looks like nuTube's settings menu (John, Dec 24): one shape that closes round the
button and extends from it, with the title beside the button. This is the default for sort orders, filters, choosers
and "⋯" menus.

Wrap the button in `MenuButton`; the menu it opens drops down from it by itself:

```kotlin
MenuButton({ sorting = true }) { place, open -> NuvioActionButton(label, open, place, icon = Icons.Filled.SwapVert) }
if (sorting) NuvioChoiceMenu(title, choices, selected, onPick = { ... }, onDismiss = { sorting = false })
```

- To pick one thing: `NuvioChoiceMenu` (`ui/components/NuvioDropDown.kt`); it puts the tick and the highlight on the one
  in use. For actions: `NuvioMenuDialog`, or `MuiMenu` on the redesigned pages. All three drop down the same way.
- `place` goes on the whole button, its name under it included, or the panel cuts the name in half.
- `field = true` for a wide box that already shows its own name and value (Library's filters).
- The panel finds its own room: to the side with the most of it, and up from a button low on the screen. A tap on the
  button or beside the panel closes it.
- Not drop-downs: confirmations, text entry, forms, full-page lists and hold-OK menus.

## 3. Other dialogs use `NuvioDialog`

Confirmations, text entry, forms and messages use upstream's `NuvioDialog` (`ui/components/NuvioDialog.kt`).
`LiveDialog` (Live TV) and `SportsDialog` (Sports) draw the same frame: don't add new uses.

## 4. Focus (TV remote)

- Everything that can take focus shows it: artwork with the theme's focus ring (`NuvioTheme.focusRing`), buttons and
  rows with `skinControlRing` and `skinFocusFill` (the same ring in Classic, a lighter fill in Glass).
- Request focus with `tryRequestFocus()` (`ui/util`), never `runCatching { requestFocus() }.isSuccess`.
- No dead ends: every screen can be left with the D-pad and Back. Back returns focus to where it came from.

### Buttons

- Every button is `NuvioActionButton` (a name, an optional icon), `NuvioRoundButton` (only an icon) or, for an inside of
  its own, `NuvioButtonSurface` (`ui/components/NuvioButtons.kt`). They take their size, colours, edge and highlight
  from the theme, and handle the remote, a tap and a long press. Don't draw one, and don't add `mobileTap` to one.
- On a page drawn in a colour of its own (Now Playing), buttons and tabs are glass like the Home hero's, so they take it on:
  wrap them in `LocalGlassButtons provides true`; don't give them a colour.
- `selected`: it is on, or the choice in use (a tab's look). `primary`: the main action of a pop-up, in the accent.
- `SettingsDialogActionButton`, `NuvioDialogButton`, `MusicButton`, `MusicRoundButton`, `PillButton` (Recordings) and
  `SportsAction` are names ported code uses; inside they only call these. New code uses the shared ones.
- `NuvioButtonLook` is the button drawn only, for a bar that moves the highlight itself (the players' bars, a panel that
  reads the keys). It takes no focus and no press.

### Shared parts

One of each, in `ui/components`; pages and ported code call them and draw none of their own:

- `NuvioSwitch`: the on/off switch at the end of a row (never Material's `Switch`). The row takes the press.
- `NuvioGroupHeading`: the small heading over a group of rows in a panel, a dialog or Settings.
- `NuvioMessage`: what a page says when it has nothing or couldn't load, with its one button. `EmptyScreenState`,
  `MuiCalEmpty` and `MusicEmptyState` call it.
- `LoadingIndicator`: the spinner, `size` smaller beside a line of text (`LoadingSpinner`).
- `Modifier.nuvioFieldLook(focused)`: a text box's fill, corner, edge and highlight.
- `Modifier.textBoxKeys()`: last on every text box, so the arrows leave it and OK opens the keyboard again with any remote.
- `Modifier.nuvioRowLook(focused, shape, rest)`: a list row's highlight and ring. `LiveFocusRow`, `GearRow`, `liveCellLook` and
  `musicHighlight` call it.
- `NuvioSectionHeading`: the heading over a row or a section of a page, in two sizes (`small` for pages with many short
  rows). It keeps Nuvio's size on the pages that are laid out at another scale (`LocalNuvioDensity`).
- `NuvioTile`: a poster, a picture or a card that takes OK, hold OK, tap and long press itself. A tile that handles its own
  keys uses `Modifier.nuvioTileLook(focused, shape, fill, edge)` on the part that is highlighted, and the redesigned pages
  `MuiFocusBox(card = true)`. All three draw the theme's ring and lift (`SkinParts`; Nuvio's posters': 1.02, at most 8 dp across) and Glass glow; none
  on a phone. Never type a tile's ring or growth in a page. Its size and corners come from `PageCards.kt`.
- Nuvio's own poster cards draw themselves (`ContentCard`, `GridContentCard`, Continue Watching, Modern Home's): their ring and
  growth are `nuvioPosterRing(style, shape)` / `nuvioPosterLift(style)`, or `nuvioTileRing(shape)`, never `focusRing.border` in the page.
- `NuvioOverlayButton`: a button that floats over artwork (Home's top bar). A card beside them takes `overlayShape()`, `overlayEdge()`
  and the theme's `overlayButton`, `overlayInk` and `overlayRaised`, and is `NUVIO_OVERLAY_HEIGHT` tall.
- `GearTile` (`ui/screens/home/GearApps.kt`): everything the gear panel is built of.
- `MuiFocusBox(row = true)`: a list row on the redesigned pages, with the look of `nuvioRowLook`. Keep the row's own fill
  clear while it has the highlight. `nuvioRowLook(edge)` draws a line round a row that looks like a card.
- `NuvioMenuRow`: a line of a menu or a choosing list: its name, what it is set to, a tick when it is the one picked.
- `NuvioRowButton` and `NuvioSwitchButton` (`NuvioRowParts.kt`): the small buttons at the end of a row (move, edit, delete, a choice of a few)
  and a switch that is highlighted on its own, in the lists of add-ons, catalogs, collections and folders. The row itself is a `NuvioRowCard`.
- `NuvioPlayerCard` (`NuvioPlayerParts.kt`): a row, card or button over a film, in the player's panels and pop-ups. `selected` is the one in
  use, in the accent. `NuvioStepButton` is a plus or minus beside a value, `NuvioColorDot` a colour to pick. `ring` only says what Classic
  draws round a highlighted one; every other theme draws its own.
- `NuvioPageTop`: the top of a page that has a name instead of tabs: Back or an icon, the name, a line under it, what
  belongs beside the name, and the page's buttons at the end (on an upright phone, under the name). `MusicPageHeader` and
  `DiscoverPageTitle` call it. A page with tabs uses `MuiTopLine`.

### Tabs

- Every strip of tabs or filter chips uses Nuvio's tab, the look of Library's Saved / Cloud / Servers:
  `NuvioTab` (`ui/components/NuvioTabs.kt`). Selected: `FocusBackground`; the rest: `BackgroundCard`; text
  `TextPrimary`; the TV button's own focus (it lifts and turns white). No accent fills, rings or underlines.
- An icon, logo or count goes in `leading` / `trailing`; an icon-only filter uses `NuvioTabSurface`. A strip whose
  focus the page moves itself (drawn, not focusable) uses `NuvioTabLook`.
- A scrolling strip keeps `NUVIO_TAB_LIFT_ROOM` in its content padding and is at least the tab's lifted height, so a
  focused tab isn't cut off. Space tabs with `NuvioTheme.spacing.md`, never less than `sm`. nuTube's search
  suggestions and its Pinned line pass `lift = false`: their tabs keep their size.
- **Second rows of tabs** (Calendar's Upcoming / Recently aired and All / Shows / Movies, Sports' days, Music search's
  All / Songs / Videos, nuTube's Pinned line and search filters, a player's Lyrics / Up next) look the same everywhere: the tab's own look, a size smaller.
  `NuvioSubTab`, or `MuiSubTab` on the redesigned pages. No underlines.
- **One size for every page:** main tabs are `NUVIO_TAB_ROUND` tall and second rows `NUVIO_SUB_TAB_HEIGHT`
  (`NuvioTabs.kt`); the redesigned pages' `MuiTab`, `MuiTopRound` and `MuiSubTab` work theirs out from those. Never type a tab's
  height or text size in a page, or pad the bar's row above and below (it squashes them).
  `scripts/gen_theme_surfaces.py --check` fails on a page that draws a tab by hand; Nuvio's own strips are named there.
- **Main tabs are words only, as Library's**: `NuvioTab`, or `MuiTab` on the redesigned pages. No icon beside the name.
  A button among them that opens a list has an arrow (Sports' day). Too many to fit go on a second row, as Sports' sports do. Round buttons that aren't tabs (search, settings, tools) stay icons.
- **Up lands on the tab you are on**: put a page's line of tabs, with the buttons beside them, in `TabLine { … }`
  (`ui/components/SelectedTabFocus.kt`). The shared tabs do the rest; without it Up picks whichever button is nearest.
- **Closing the side menu goes back to where you were**: `Modifier.menuReturn()` on the page's full-size
  container (`ui/components/MenuReturn.kt`). The shared tabs, buttons, tiles and cards are known to it; a home-made one
  needs `Modifier.knownToMenu()`.
- **A banner or panel that follows the highlight** changes in one go, once the next one's pictures are in, and keeps its
  size (Sports' `SportsHighlight(ready = …)`). No fading one into the other: the page dims on every step.
- **A page with tabs stays still** as you go along them: `MuiStillScroll { … }` round its list (Sports' game page).
- A gear and a magnifying glass at the top of a page stay plain icons when highlighted (`MuiTopRound(iconOnly = true)`,
  `NuvioRoundButton`). An icon that needs explaining shows its name while highlighted.
- Tabs that share one bubble (Calendar's Agenda / Week / Month) are `NuvioTab`s with `restColor = Color.Transparent`
  on a `BackgroundCard` pill drawn behind them (not clipped, so the focused tab can lift). An icon-only button
  beside tabs (Refresh) is a `NuvioTabSurface` at `NUVIO_TAB_ROUND`.
- Upstream's own tab strips (Settings top bar, season tabs, profile editor) keep their layout; their colours, corners and
  highlight are the theme's.
- Music's pages are laid out a little smaller than the app; its tabs, buttons and cards come from `MusicControls.kt`
  (`music-tv/`), which draws Nuvio's pieces at Nuvio's own size.

### Nothing cut off or covered (checked)

A highlighted button grows. Whatever scrolls cuts off what passes its edges, and what grows too far covers its neighbour. This is the bug that keeps coming back; both checks below must pass for every UI change.

- **Leave the room inside what scrolls, at both ends:** `Modifier.horizontalScroll(state).padding(horizontal = NUVIO_TAB_LIFT_ROOM)`,
  or a `LazyRow`'s `contentPadding`. Padding before the scroll, or only at the start, doesn't help. The same goes for
  the top and bottom of a list whose rows grow. To keep the first button in line with the page, take the room off the page's own margin.
- **A row longer than the screen** also scrolls its buttons well inside its edges, not just up to them:
  `CompositionLocalProvider(LocalBringIntoViewSpec provides NuvioScrollDefaults.smoothScrollSpec)`.
- **Buttons side by side:** the lift is `nuvioLift(width)`: the theme's, 10% in ours, but at most 5 dp a side, so a long name can't reach the
  button beside it. `NuvioTab`, `NuvioActionButton` and `MuiPill` do this themselves; a hand-made one uses it too, never a plain 1.1. Leave at
  least `NuvioTheme.spacing.sm` between them (`Arrangement.spacedBy`), also when the ones at rest have no background.
- **`python scripts/check_clipping.py`** (CI runs it) finds rows that scroll sideways without that room. If nothing in the row grows,
  say so: `// clip-check: ok: <why>`.
- **`compose.assertNothingCutOff { settle() }`** (`app/src/test/.../ui/testing/NothingCutOff.kt`) draws the page, highlights every button in turn and
  fails if one is cut off on any side, covers another or lies over text. Every new or changed page, menu, dialog and settings
  section gets a test that calls it; `DiscoverPagesTest` is the one to copy. Give it the longest names and enough items to fill the rows.
  A phone highlights nothing: its test calls `compose.assertTapsFit { … }` instead, which checks what takes a tap.

## 5. Text and phones

- All visible text is in string resources (`docs/INDEX.md`, "Strings"). No hard-coded English in Kotlin.
- Phone-only changes are gated with `MobileMode.scaffoldShown`; taps use `Modifier.mobileTap`. The TV must not
  change (`mobile/README.md`).
- **No highlight by touch:** on a phone nothing takes the focus except a text box, or a page as a whole; a keyboard or
  controller brings the highlight back (`mobile/MobileNoHighlight.kt`, at the root of every window). So a phone feature
  must never wait for something to be focused, and what is picked needs its own colour.

## 6. Menus moved

Every menu of actions is a `NuvioMenuDialog`: apps (Home, Apps page, side menu), posters, Home posters,
Continue Watching, seasons, Play manual override, profile options, the Live TV guide's channel menu and action
menus (`MenuItem` and `MenuHeader` are `NuvioMenuRow` and `NuvioMenuHeading`), Live TV search's channel menu,
the backup channel menu, the Recordings menu (`RecordingActionDialog`), the Calendar's menu, the Live TV
overlay's record and future-show menus, On Demand's download menu, the Sports network menu, server options, a
network recording place, and Usenet source options.

Home row options is a settings sheet (values and switches), so it stays a `NuvioDialog` with settings rows.
Choice lists (audio track, screen size, sleep timer) and Sports' pop-ups use `LiveDialog` and `SportsDialog`,
which draw `NuvioDialog`'s frame (Sports keeps the game's team-colour band on top).

### The redesigned pages (NuvioPlusIPTV 1.2.0)

Live TV, Sports, On Demand, Recordings, Downloads, Calendar and Discover keep NuvioPlusIPTV's page layouts (`Mui*.kt`,
`ui/screens/discover`), drawn with Nuvio's theme:

- **Colours:** `Mui.*` reads `NuvioTheme.colors` (set in `MuiTheme`), and so does `ModernLook` for code outside
  composition. No second set of greys.
- **Buttons and tabs** (`MuiPill`, `MuiRoundButton`, `MuiMiniPill`, or `Modifier.muiButton` for a hand-made one): white
  with dark text when focused, `FocusBackground` when selected, slightly bigger when focused, no ring. Discover uses `NuvioTab`.
- **Cards and rows** (`MuiFocusBox`): one 2 dp ring in the theme's `FocusRing`, no glow. The accent colour is for badges,
  progress and switches, not for filling a button.

Everything that opens over those pages is Nuvio's too. `MuiMenu`, `MuiDialogFrame`, `MuiSidePanel`,
`MuiConfirmDialog` and the rest in `livetv/mui/MuiNuvioMenus.kt` keep upstream's names, so its code ports easily, but
draw `NuvioMenuDialog`, `NuvioDialog` and Nuvio's rows: text only, no icons. When taking a later release, keep this file
and leave out upstream's versions of those functions. `AppColors` (`ui/theme/Theme.kt`) gives a pop-up the app's colours
when the page under it has its own. A logo or picture in a menu row goes in `NuvioMenuRow`'s `leading`.

nuTube's comments panel (`NuTubeComments`) is laid out like YouTube's phone app, on black (owner, Dec 22).

## 7. No new hard-coding (checked)

`scripts/check_hardcoded.py` runs in the CI test build and fails when a Kotlin file gains any of:

- **text**: English written into the UI (`Text("…")`, `label = "…"`, `contentDescription = "…"`, a toast). Use a
  string resource.
- **sizes**: a text size written out (`14.sp`). Use `MaterialTheme.typography`.
- **colours**: a colour written out (`Color(0xFF…)`, `Color.White`). Use `NuvioTheme.colors`.

What's already there (and what a NuvioPlusIPTV release brought in, taken in when it was ported) is the baseline (`scripts/hardcoded_baseline.txt`, counts per file); the theme pass removes
it screen by screen, then `python scripts/check_hardcoded.py --update` lowers the baseline. Never raise it to
let new hard-coding in. Meant on purpose (a QR code's white, a brand's colour): mark the line
`// theme-check: ok: <why>`. A file that is a table of colours (team colours) has `theme-check: off` at the top.
Run it before committing a UI change: `python scripts/check_hardcoded.py`.

**Home-made parts** are checked the same way by `python scripts/check_shared_parts.py`, over the whole app with Music and
Nuvio's own screens: a highlight drawn by hand, a TV `Button`, `Card` or `Surface` used as it comes, a corner typed in, a font
picked in a page, a shared tab or button given a height or size of its own, a tile or card with a width or
height typed in (section 8), and anything the remote can stand on
(`.focusable()`) that a finger can't use. The counts of today are `scripts/shared_parts_baseline.txt` and only go down; a new file gets none. It
names the file and the shared part to use. After moving a page to the shared parts, lower it with `--update`. `scripts/` is
ignored by git: add a new script with `git add -f`.

**Dates** with a day and a month use `datePattern("EEEdMMM")` (`ui/util/RegionalDate.kt`), never a typed-in "d MMM": it
puts them in the order of the user's region.

Translations do not follow the English by themselves. After adding or rewording a text, and after a merge, run
`python scripts/check_translations.py`: it names every text a language was left behind on.

## 8. Cards and tiles: one size across the app

A card of the same kind is the same size on every page, and follows the user's poster size (Settings > Layout,
`posterCardWidthDp`, 126 by default). Never write a card's width or height into a screen.

- **Posters:** the poster size setting, through `PosterCardStyle` (`ui/components/PosterCardDefaults.kt`).
- **Wide cards** (Sports, Calendar, Live TV and the like): `rememberHomeWideCardSize()` (`livetv/ui/HomeCardSize.kt`), the
  size of Home's: poster width x 1.24 x 1.34, 16:9.
- **Video cards:** `rememberNuTubeCardWidth()` (`youtube/NuTubeCardSize.kt`): Continue Watching's thumbnail size, or
  nuTube's own Card Size setting.
- **Music:** square covers are as wide as Home's posters, `rememberMusicCoverSize()`; videos are the wide card,
  `rememberMusicVideoWidth()` (`music-tv/`, `MusicControls.kt`).
- **App tiles:** the launcher's tile size and shape settings (`core/apps`).
- **A page's own size and corners** (Settings > Layout > Poster Card): each page is drawn inside `WithPageCards`
  (`ui/components/PageCards.kt`), and the sizes above follow it by themselves. A poster page takes its width from
  `pageCardWidth()`, a grid its columns from `pageColumns()`, and every card its corners from `pageCorner()` or
  `pageCardShape()`. Home keeps the main setting. A new page gets a line in `CardPage`.
- The gap between cards, the focus ring and how far a focused card grows are the theme's, the same on every row.
- On a phone, sizes come from `mobile/` (`mobileDp`), never a second set in the screen.

## 9. Bringing in someone else's code

For a merge from another branch, a port from another app, or a pasted screen. What it does is kept; how it looks is
ours. This includes a whole redesign (Music): keep its pages, order and features, drawn with our pieces.

1. **List before merging:** what each change adds, changes or removes. The owner picks. A merge never removes a feature,
   a setting, the phone layout or a translation without the owner saying so.
2. **Restyle before it lands on our branch:**
   - its theme, colours and fonts go: `NuvioTheme` only, with no second theme file or "new look" switch;
   - hold-OK and options menus become `NuvioMenuDialog` and `NuvioMenuRow`, other pop-ups `NuvioDialog`;
   - tabs and filter chips become `NuvioTab` and `NuvioSubTab`; settings use Nuvio's settings rows;
   - cards take their size from section 8;
   - it uses our helper where we have one (`docs/HELPERS.md`), and its copy is deleted;
   - it brings no second way to do what a page already does (nuTube had Channels beside Subscriptions): the owner picks one.
3. **Text** goes into string resources, in all the app's languages, with no duplicate names.
4. **It works everywhere:** remote (section 4), phone by touch upright and sideways, and for Home rows all three layouts. The
   phone's part comes in the same piece of work, not later.
5. **People keep what they set.** A new default is for new users only: someone's top bar, page order, hidden pages and
   theme stay. When a page or a choice goes, whoever used it lands on what replaced it, with a test
   (`NuTubeChannelsTabTest`).
6. **The what's-new list** (`docs/CHANGELOG.md`) gets one plain line for each thing people will notice. Lines the other branch
   wrote about phones or tablets are left out while that version is unannounced.
7. **Checks:** every script in the "Code map" and "Theme check" steps of `livetv-build.yml`, with no baseline raised (a new
   file gets no allowance), `scripts/check_translations.py`, both flavors build, all unit tests pass, and each changed page is
   looked at beside one of ours.

Something that can't follow a rule is the owner's decision: ask, and write the exception down here.
