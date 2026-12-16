"""
Checks the contrast of ExplorerPro's real colour resources (WCAG 2.x).

It reads app/src/main/res directly, so the check always tests what ships.
Run from anywhere:  python3 docs/tools/contrast_check.py
Exit code 1 when a pair is too low, so it can run in CI.

Minimums:
  text on background or card              4.5 : 1   (WCAG 1.4.3)
  accent as icon, switch or progress bar  3.0 : 1   (WCAG 1.4.11)
  file-type icon on background            3.0 : 1   (WCAG 1.4.11)
  white text on the accent button         4.5 : 1
"""
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

RES = Path(__file__).resolve().parents[2] / 'app/src/main/res'

def load(path: Path) -> dict:
    if not path.exists():
        return {}
    return {c.get('name'): c.text.strip() for c in ET.parse(path).getroot().iter('color')}

def hex6(value: str) -> str:
    """#AARRGGBB or #RRGGBB, returned as #RRGGBB."""
    v = value.lstrip('#')
    return '#' + (v[2:] if len(v) == 8 else v)

def lum(value: str) -> float:
    h = hex6(value).lstrip('#')
    r, g, b = (int(h[i:i + 2], 16) / 255 for i in (0, 2, 4))
    def ch(c):
        return c / 12.92 if c <= 0.03928 else ((c + 0.055) / 1.055) ** 2.4
    return 0.2126 * ch(r) + 0.7152 * ch(g) + 0.0722 * ch(b)

def ratio(a: str, b: str) -> float:
    la, lb = sorted((lum(a), lum(b)), reverse=True)
    return (la + 0.05) / (lb + 0.05)

light = load(RES / 'values/colors.xml')
dark = {**light, **load(RES / 'values-night/colors.xml'), **load(RES / 'values-night/colors_accent.xml')}
modes = {'light': light, 'dark': dark}

PALETTES = {'sapphire': ('brand_primary', 'brand_on_primary', 'brand_primary_container', 'brand_on_primary_container')}
for a in ['monsoon', 'saffron', 'lotus', 'peepal', 'graphite',
          'ruby', 'ember', 'gold', 'lime', 'ocean', 'indigo', 'orchid', 'cocoa']:
    PALETTES[a] = (f'accent_{a}_primary', f'accent_{a}_on_primary', f'accent_{a}_container', f'accent_{a}_on_container')

KINDS = ['kind_folder', 'kind_image', 'kind_video', 'kind_audio', 'kind_archive',
         'kind_apk', 'kind_pdf', 'kind_doc', 'kind_text', 'kind_other']

failures = []

def check(label, a, b, minimum, mode):
    r = ratio(a, b)
    ok = r >= minimum
    if not ok:
        failures.append(f'{mode}: {label} ({r:.2f}:1, need {minimum})')
    print(f"  {'ok  ' if ok else 'FAIL'} {r:5.2f}:1  {label}")

for mode, colors in modes.items():
    bg, card = colors['md_background'], colors['card_bg']
    print(f"== {mode} mode  (background {bg}, card {card})")
    for name, (primary, on_primary, container, on_container) in PALETTES.items():
        p, op = colors[primary], colors[on_primary]
        c, oc = colors[container], colors[on_container]
        print(f" {name}:")
        check('white on the accent button', op, p, 4.5, mode)
        check('accent text on background', p, bg, 4.5, mode)
        check('accent text on card', p, card, 4.5, mode)
        check('text on the accent container', oc, c, 4.5, mode)
        check('accent icon or switch on background', p, bg, 3.0, mode)
    print(' file-type colours:')
    for kind in KINDS:
        check(f'{kind} on background', colors[kind], bg, 3.0, mode)

print()
print("RESULT:", "every palette and file-type colour passes" if not failures else f"{len(failures)} failure(s)")
for f in failures:
    print("  -", f)
sys.exit(1 if failures else 0)
