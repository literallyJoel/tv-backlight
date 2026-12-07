# Controls panel design (approved 2026-12-05)

The approved mockup is `panel-mockup.png` next to this file (three states, drawn at the TV's 960×540 dp, shown at 74%).
Colours and fonts come only from the generated Bandstand theme (`app/src/main/java/bandstand/Bandstand.kt`,
Dark). They are mapped to roles in `ui/Ui.kt`. Don't hand-pick colours.

## Compact revision (2026-12-05)

The sheet is now 380 dp wide: two thirds of its original 568 dp, rounded.
It has 24 dp side padding, a 100×220 dp brightness pill beside the readout and
three stacked 48 dp tiles, and full-width whites and colours below.
The title is 22 sp and subtitle 12 sp. The swatches retain six columns and fit to the width.
RIGHT from brightness enters the tiles; tiles move UP/DOWN and LEFT returns to brightness.
DOWN from brightness at minimum or from the last tile enters the whites.
UP from the whites returns to brightness (left half) or the last tile (right half).
The grid stays put at its left, right and bottom edges. Smaller screens can scroll.
Theme roles and light actions are unchanged. The original mockup and specification below
record the earlier layout, rather than the compact geometry.

## Original layout: right-hand side sheet, full height, 568 dp wide

- **Sheet:** `withAlpha(BACKGROUND, 0.96)`, with a 1.5 dp OUTLINE line on its left edge.
- **Band stripe:** the four band colours (`Bandstand.bands()`), 6 dp tall, across the top of the sheet.
- **Header:**
  - Title "TV Backlight" (from the hub's `name`), Space Grotesk 600, 26 sp, FOREGROUND.
  - Subtitle in MUTED_FOREGROUND, 14 sp: "On · Warm white", "On · Red", "Off", or "Can't reach the hub · retrying".
  - On the right, a hub chip: a pill with a CARD fill and a 1.5 dp INK_OUTLINE border. It holds a dot (POSITIVE when connected, SUN while connecting or not found) and the host name ("zigpi") in Space Mono 12 sp.
- **Body, two columns:**
  - **Left, 170 dp:**
    - **Brightness pill:** vertical, 140×250 dp, fully rounded. Track MUTED, 1.5 dp OUTLINE border, and a hard 3 dp offset SHADOW (down and right, no blur).
    - **Fill:** rises from the bottom to the brightness percentage. Its colour is the light's own colour (for a white, a kelvin approximation), with a 1.5 dp INK_OUTLINE line on its top edge. A sun glyph in INK sits 22 dp from the bottom.
    - **When off:** no fill, a small MUTED_FOREGROUND dot instead of the sun, and the readout says "OFF" with the caption "OK TO TURN ON".
    - **Readout below:** a READOUT box with a 1.5 dp INK_OUTLINE border, radius 10 dp, Space Mono Bold 26 sp in READOUT_INK, showing "26%". Under it the caption "BRIGHTNESS" in Space Mono 11 sp, MUTED_FOREGROUND, with letter spacing.
  - **Right:**
    - The label "WHITES" (Space Mono 11 sp, MUTED_FOREGROUND), then one row of 6 white swatches (`Colours.WHITES`).
    - The label "COLOURS", then two rows of 6 hue swatches (`Colours.HUES`).
    - **Swatches:** 46 dp circles with a 1.5 dp INK_OUTLINE border, 12 dp apart.
    - **Selected swatch:** the one matching the current state gets a 3 dp BACKGROUND gap, a 3 dp FOREGROUND ring outside it, and an INK check mark.
    - No Colour/White tabs and no captions under the swatches.
    - The colours row dims to 45% while the light is off.
- **Tiles row, three equal tiles:**
  - **Card style:** 74 dp tall, radius RADIUS_DP+4, CARD fill, 1.5 dp OUTLINE border and the hard 3 dp SHADOW. Each has an icon (24 dp, drawn in code), a title (Space Grotesk 500, 15 sp) and a value (Space Mono 11.5 sp, upper case, MUTED_FOREGROUND).
  - **Backlight:** shows "ON · 26%" or "OFF". When on, it fills with the light's colour, with INK text and icon and an INK_OUTLINE border. OK toggles power.
  - **With TV:** shows "ON" or "OFF". When on, it fills with TEAL and uses INK text. OK toggles power sync.
  - **Sleep timer:** shows "OFF" or "30 MIN LEFT". While running, it fills with PINK and uses INK text. OK cycles Off, 15, 30, 60 and 90.
- **Hub unreachable:**
  - The body dims to 38% and isn't focusable.
  - The readout shows "—".
  - A single tile reads "Controls are paused" / "BACK WHEN THE PI ANSWERS".
- **Focus:** a 3 dp RING outline 4 dp outside the item, plus a 1.04 scale over 120 ms. Focus is never shown by colour alone.

## Remote

- **Brightness pill:**
  - UP/DOWN changes brightness by 5. Holding repeats and speeds up a little.
  - OK toggles power.
  - RIGHT moves to the swatches, and DOWN at the bottom moves to the tiles.
- **Swatches:** a grid moved with the D-pad. LEFT from the first column returns to the pill, and OK applies the colour.
- **Tiles:** LEFT/RIGHT between tiles, UP back to the swatches.
- **Initial focus:** the pill.
- **Back** closes the panel, and it auto-hides after inactivity, as before.
