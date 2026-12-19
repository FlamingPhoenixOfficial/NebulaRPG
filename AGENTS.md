# NebulaRPG project notes

## UI style: ornate painted fantasy

All game menus (main menu, pause, options, sound options, settings, controls,
server list, admin panel and every new menu) must follow the same ornate
painted-scene style. Do not add flat default buttons, panels or raw Swing/AWT
controls inside the game UI.

### Scene and frame
- Main-rooted menus use the painted backdrop at
  `src/main/resources/backgrounds/main_menu.png` through
  `UiRenderer.drawMenuBackdrop(...)` (slow drift, mouse parallax, animated
  rays, leaves, fireflies and vignette). Keep a fallback when the texture is
  missing.
- Menus over gameplay dim the world and then draw the same ornate double gold
  frame (`GameUi.screenFrame()`): outer gold line, inset inner line, corner
  brackets, rosettes, scroll leaves, filigree and edge ornaments.

### Palette
- Dark teal glass: `#0c1b1f` base, panel gradient around `#122b31` to `#071418`.
- Antique gold: `#c9a86a`, light gold `#f0d79a`, dim gold `#8a744a`.
- Cream text: `#efe6cf`; white highlight text: `#ffffff`; muted text: `#95a8a5`.
- Emerald accent: `#1fc79a`, deep emerald `#1d9b74`; teal UI accent `#49c9b0`.

### Panels
- Use `GameUi.panel(x, y, w, h)` for every framed panel: soft shadow, outer
  dark edge, gold border, vertical dark-teal glass gradient, top glass sheen,
  inset gilded lines, corner diamonds and a bottom-center diamond.
- Use `GameUi.insetBox(x, y, w, h)` for lists, inputs and log boxes inside a
  panel. Do not use flat single-color fills for large surfaces.

### Headings
- Use `GameUi.headingOrnament(text, cx, y)`: dark drop shadow, warm offset
  shadow, cream heading, gold diamonds on both sides, tapered gold lines and
  small leaf accents. Never leave a panel title as plain text.

### Buttons
- Use `GameUi.button(x, y, w, h, label, style, enabled)`; primary buttons use
  the emerald vertical gradient with gold border, glass top highlight, dark
  bottom edge and gold end diamonds. Secondary buttons use the dark teal
  gradient with gold end marks. Hover lifts by 1.5 px, brightens the border
  and adds a soft outline glow. Disabled buttons stay dark and flat with muted
  text.
- Main menu buttons use `menuButton(...)`: tall (58 px) gradient buttons with
  a gold ring icon medallion, hover lift, pulse glow for Play and decorative
  end diamonds. Keep icons in the same simple line style (`drawMenuIcon`).
- Keep click handling on the original button rectangle so hover lift does not
  break hit tests.

### Sliders, toggles and bindings
- Sliders (`sliderRow`): gold-bordered dark track, teal gradient progress with
  a top highlight, gold ring knob with teal center and glow on hover/drag, and
  a right-hand glass value chip.
- Toggles (`toggle`): 86x28 pill in the button style; ON uses emerald gradient
  and gold border, OFF uses dark teal gradient; small gold end diamonds and an
  ON/OFF label.
- Key bindings (`drawKeybindRow`): row highlight on hover, gold diamond bullet
  before the action name, and a dark gradient key button with gold border;
  waiting for a key uses emerald glass with an accent border and
  "Press a key..." text.

### Cards and lists
- Server cards use a shadow, hover/selected glow, gold or emerald border,
  dark-to-emerald vertical glass gradient, top sheen, gold underline and end
  diamonds when selected, and a small corner diamond otherwise.
- Admin panel list rows use a gradient selected row with a gold left bar,
  translucent hover row, inset glass boxes for the player list, command input
  and log. Input focus adds a top gold highlight line.

### Typography and motion
- Fonts: `F_TITLE` (66 px display) for the main title, `F_HEADING` (27 px
  display) for button labels and headings, `F_BODY` (18 px) for most controls,
  `F_SMALL` (14 px) for status, help and values. Use cream or white text with a
  dark offset shadow on strong surfaces; never use plain black on dark glass.
- Motion is slow and subtle: drifting backdrop, gentle button lift, soft glow
  pulse, hover highlights. Avoid harsh or fast animation.
- Use `UiRenderer.roundedRectGradient(x, y, w, h, radius, topRGBA, bottomRGBA)`
  for vertical gradients; the `GameUi.fill(...)` overloads accept radius and
  RGBA colors.

### Verification
- Keep the click/keyboard logic of existing menus unchanged when restyling.
- Run `./gradlew --no-daemon gameJar` and
  `java -jar build/libs/NebulaRPG-0.0.3A.jar --selftest`; expect
  `SELFTEST glError=0`, `SELFTEST_UI glErrors=0` and a non-zero pixel count for
  every screen (`MAIN_MENU`, `PAUSE`, `OPTIONS`, `SOUNDS`, `SETTINGS`,
  `CONTROLS`, `SERVERS`).
- Visually check menus after UI changes for overlap, clipping and contrast.
