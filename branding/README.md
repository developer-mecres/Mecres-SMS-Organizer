# Mecres final logo set

Chosen 2026-11-26: **201 Signature rings**, purple. Ring of beads, track of slots, thin ring, hexagon core.
Wordmark: **MECRES** in Michroma Regular (SIL OFL 1.1), tracking 0.095 em, outlined to paths.
Picked from the 8 finalists in `../finalists/` (225 designs explored).

| Use | Colour |
|---|---|
| Symbol on light | purple `#7C3AED`, accent lilac `#C4B5FD` |
| Symbol on dark (`#0F1117`) | purple `#A78BFA`, accent `#DDD6FE` |
| Wordmark | ink `#151822` on light, white on dark |
| App icon | white symbol, accent `#DDD6FE`, on purple `#7C3AED` |

At 32 px and below the symbol switches to a simplified version (thick ring, 12 slots, solid hexagon);
the full one's 40 beads blur at favicon size. Both are in `svg/`.

The previous "Bold gate" set was retired the same day; it stays in git history (commit 492d4a92 and earlier).

## Product name lockups (decided 2026-11-26)
Mecres is a multi-product company brand, so the company name always comes first:
- **Never** "<Product> by Mecres" in apps, stores or websites.
- **MECRES above the product name**, smaller, set in the app's own font as spaced capitals
  (not the Michroma logo lettering). The product name is the large line.
- **Stacked** (splash, sign-in, store artwork): symbol, then MECRES, then the product name, centred.
- **Side by side** (app headers, web dashboard, product web page navigation): symbol on the left, then two
  lines: MECRES over the product name.
- **On purple**: the white symbol with no tile. **On white**: the purple symbol.
- The MECRES logo lockup (symbol + Michroma wordmark, `svg/*-lockup-*`) is for company material: the
  company site, decks, letterheads.

## Product icons (decided 2026-12-01)
Every product uses the **same Mecres symbol on the same purple tile** (`#7C3AED`). Only the **slot track**
(the middle band of 18 slots; 12 in the small symbol) takes the product's colour. Everything else stays as
on the company icon: white outer ring, beads and hexagon outline, lilac inner ring and centre dot.

| Product | Slot track colour |
|---|---|
| Family Den | white, unchanged (its icon is the company icon) |
| Battery Doctor | `#4ADE80` (Green 400) |
| Digital Detox | `#67E8F9` |
| UEM | `#7DD3FC` |
| Education Endpoint Management | `#FDBA74` (orange) |
| Phone Doctor | `#FDE047` |
| Desktop Doctor | `#F9A8D4` |

These are the "Electric" set: light, saturated colours that stand out on purple. Do not use darker colours.
Anything darker than about Green 500 has nearly the same brightness as the purple and turns muddy at icon
size. A product's in-app theme colour may be deeper than its icon colour.

The colours live in `PRODUCT_SLOTS` in `generate_final.py`. It writes `products/<product>/`:
- `svg/`: `icon`, `icon-small` and `icon-square` (store) SVGs.
- `png/icon-rounded/`: rounded icons from 16 to 1024 px.
- `png/icon-square-store/`: 512 and 1024 px. The 512 px one is the Google Play hi-res icon.
- `<product>-favicon.ico`.
- `android/ic_launcher_foreground.xml`.

Each `products/<product>/svg/` also has `symbol-white`: the white symbol with no tile, for purple backgrounds.

`products/preview.png` shows them all. `apply_app_icons.py` puts each app's own icon in place:
- the Android app modules listed in `ANDROID_PRODUCTS` (Battery Doctor today);
- mecres.com, for the products in `SITE_PRODUCTS` (`site` step):
  - `<product>-icon.svg` on the home-page product cards and the Battery Doctor download button;
  - `<product>-symbol-white.svg` at the top of each product page (MECRES / product name lockup).

Everything else gets the company icon.

## Layout
```
signature-rings/
  signature-rings-favicon.ico     16/24/32/48/64/128/256 px (rounded purple icon)
  svg/                            lockup-light|dark|mono-black|mono-white,
                                  symbol-light|dark|mono-black|mono-white, symbol-small-light|dark,
                                  icon, icon-small, icon-square, icon-macos, android-foreground
  png/lockup/                     FULL LOGO, 256-4096 px wide:
    transparent-dark-ink/  transparent-white-ink/  on-white/  on-dark/  mono-black/  mono-white/
  png/symbol/                     MARK ONLY, 16-2048 px square:
    transparent-light-bg/  transparent-dark-bg/  on-white/  on-dark/
  png/icon-rounded/               app icon, purple rounded square, 16-1024 (incl. 180 iOS, 192 Android)
  png/icon-square-store/          full-bleed square for App Store / Play: 512, 1024
preview.png                       lockups, mono, icons, small-size check
wordmark-michroma.json            wordmark glyph outlines (no font file is kept in the repo)
```
All SVGs are plain geometry: no `<text>`, no fonts, no CSS variables, no dash patterns.

## Regenerate
- `python generate_final.py` rebuilds `signature-rings/` and `preview.png` (needs PyMuPDF + Pillow).
- `python apply_app_icons.py` copies the icons into every app (extensions, Windows, Android, iOS, macOS, web,
  mecres.com); `--only android,site` limits it to some steps. Rebuild the site afterwards
  (`web/mecres-site-src/build.py`).
- `python extract_wordmark.py` re-extracts the wordmark outlines (needs Edge and network; rarely needed).

## Not decided yet
- Digital Detox, UEM and Education icons appear only on mecres.com so far: those apps don't exist yet. Phone
  and Desktop Doctor icons are generated but not used anywhere.
- Minimum size and clear-space rules.
