# Making a theme

The easy way needs no file: Settings › Appearance › Your Themes › Add or Make a Theme shows a code. Scan it, or type its address on a
computer, and pick the colours and corners on that page. The TV changes when you press Add; pressing it again under the same name
changes the theme some more. Save to Share gives you the file described here, which anyone can add on the same page.

A theme is one small text file (JSON). It changes how the app looks: colours, corners, panels and the highlight. It never moves
anything on a page, and it holds settings only, so a theme from someone else can't do anything but look different.

Everything is optional except the first two lines. What you leave out is as in Classic. The colour you pick in Settings is
`accent`, so a theme built on it follows whatever colour is picked.

```json
{
  "nuvioTheme": 1,
  "name": "Midnight",
  "author": "You",
  "colors": {
    "background": "#05070D",
    "panel": "hue(30, 11)",
    "card": "hue(25, 15)",
    "highlight": "clear(accent, 30)"
  },
  "shapes": { "buttons": 8, "rows": 6, "dialogs": 12 }
}
```

## Colours

| Write | It is |
|---|---|
| `#1A2B3C` | that colour; `#801A2B3C` is the same, half see-through |
| `accent`, `ring` | the colour picked in Settings, and its brighter ring |
| `hue(40, 20)` | the accent's hue: 40% strong, 20% light. A third number turns it round the colour wheel, in degrees |
| `mix(#000000, accent, 60)` | 60% of the way from the first to the second |
| `clear(accent, 30)` | a colour at 30% |

A panel's fill can also run from one colour into others: `{"from": "top", "stops": [[0, "#202024"], [100, "#0E0F11"]]}`, or
`"from": "corner"`.

## What there is to set

| Group | Settings |
|---|---|
| `colors` | `accent`, `accent2`, `onAccent` (text on it), `ring`, `highlight`, `background`, `panel`, `card`, `raised` (a card on a card), `textBox`, `playerOverlay`, `border`, `text2` and `text3` (quieter text), `inset` (rows set into a card) |
| `panels` | `fill`, `fillOverFrost`, `fillResting`, `fillInPage`, `edge`, `sheen`, `frost` (true: the page shows through, blurred) |
| `quickPanel` | `dim` (how dark the page behind it gets, 0 to 90), `corner` |
| `menus` | `highlighted` and `current`, each `{"fill": …, "text": …}`; `icon`; `floating` (the side menu as a floating pill) |
| `overArtwork` | `button`, `ink`, `edge`, `raised`: the buttons over Home's pictures |
| `controls` | `edge`, `ring`: the line round buttons, and round the highlighted one |
| `pages` | `card`, `raised`, `highlight`, `line`, `track`: Live TV, Sports and the like. All five or none |
| `effects` | `glow`, `outlinedTabs`, `litPages`, `softRows`: true or false |
| `pageLight` | `color` and `stops`: light in the page's background |
| `headingFont` | `roboto_flex` |
| `shapes` | corners: `buttons`, `rows`, `textBoxes`, `overArtwork`, `badges` (0 to 40, or `"round"`), `dialogs`; `ring` (1 to 6); `tileGrowth`, `buttonGrowth` (percent); `panelRoom`, `menuGap` |

## What the app does with it

- A setting it doesn't know is passed over. One that is wrong is left out, and one out of range is pulled in.
- Text stays readable: a surface too light for white text is darkened, and quiet text, the accent and the highlight are lightened
  until they stand out.

A profile can have 12 added themes. They are saved with its other appearance settings (`my_themes` in `ThemeDataStore`), so they sync
with it. The same name and maker again is an update.

For developers: `ThemeFile` reads and writes the file, `MyThemes` keeps them, `ThemeUploadServer` and `ThemeWebPage` are the page, `SkinReadable.kt` puts the colours right, and `ThemeFileTest` checks that the
three built-in themes come back from a file unchanged.
