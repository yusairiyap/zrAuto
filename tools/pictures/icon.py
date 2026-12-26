#!/usr/bin/env python3
"""The app's icon, from one description: letters over a frosted play sign. Writes the vector drawables (launcher, themed icon,
status bar) and docs/logo.svg, which the README's banner and the TV banner are drawn from.   tools/pictures/icon.py"""
import math, os
os.chdir(os.path.join(os.path.dirname(os.path.abspath(__file__)), '../..'))
RES = 'fermata/src/main/res/drawable/'
COLOURS = ('#0A5BF0', '#0A9BE0', '#05CDC4')
# In the 108 x 108 of an adaptive icon, of which a launcher shows the middle 72.
# With their strokes the letters go from 29.87 to 78.13: their middle is the icon's.
Z = 'M33.770,42.790H51.020L34.630,65.210H51.880'
R = 'M63.090,65.210V42.790M63.090,52.300C63.090,45.800 67.330,42.300 74.230,42.790'
STROKE = 7.8


def rounded(points, r):
    """The outline of a polygon (clockwise) grown by r, its corners round."""
    out, n = [], len(points)
    for i in range(n):
        (x, y), (px, py), (nx, ny) = points[i], points[i - 1], points[(i + 1) % n]
        a, b = math.hypot(x - px, y - py), math.hypot(nx - x, ny - y)
        p = (x + (y - py) / a * r, y - (x - px) / a * r)
        q = (x + (ny - y) / b * r, y - (nx - x) / b * r)
        out.append(f"{'L' if i else 'M'}{p[0]:.2f},{p[1]:.2f}A{r:g},{r:g} 0 0 1 {q[0]:.2f},{q[1]:.2f}")
    return ''.join(out) + 'Z'


PLAY = rounded([(41.7, 32), (78.6, 54), (41.7, 76)], 6.2)
EDGE = rounded([(41.7, 32), (78.6, 54), (41.7, 76)], 5.8)


def vector(comment, size, viewport, shift, play):
    return f'''<?xml version="1.0" encoding="utf-8"?>
<!-- {comment} Written by tools/pictures/icon.py. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:aapt="http://schemas.android.com/aapt"
    android:width="{size}dp"
    android:height="{size}dp"
    android:viewportWidth="{viewport}"
    android:viewportHeight="{viewport}">
    <group
        android:translateX="{shift[0]}"
        android:translateY="{shift[1]}">
{play}
        <path
            android:pathData="{Z}{R}"
            android:strokeWidth="{STROKE}"
            android:strokeColor="#FFFFFFFF"
            android:strokeLineCap="round"
            android:strokeLineJoin="round" />
    </group>
</vector>
'''


def gradient(attr, a, b):
    return f'''            <aapt:attr name="android:{attr}">
                <gradient
                    android:endColor="{b}"
                    android:endX="66"
                    android:endY="76"
                    android:startColor="{a}"
                    android:startX="36"
                    android:startY="28"
                    android:type="linear" />
            </aapt:attr>'''


glass = f'''        <path android:pathData="{PLAY}">
{gradient('fillColor', '#73FFFFFF', '#2EFFFFFF')}
        </path>
        <path
            android:pathData="{EDGE}"
            android:strokeWidth="0.8">
{gradient('strokeColor', '#B3FFFFFF', '#1FFFFFFF')}
        </path>'''
flat = f'''        <path
            android:fillAlpha="0.45"
            android:fillColor="#FFFFFFFF"
            android:pathData="{PLAY}" />'''


def write(path, text):
    # (Only what uses it may declare it.)
    if '<aapt:attr' not in text: text = text.replace('    xmlns:aapt="http://schemas.android.com/aapt"\n', '')
    with open(path, 'w') as f: f.write(text)


write(RES + 'launcher_fg.xml', vector('The mark on the launcher icon: the letters over a play sign of frosted glass.', 108, 108, (0, 0), glass))
write(RES + 'launcher_mono.xml', vector("The mark for the launcher's themed icons, in the middle where every mask leaves it.", 108, 108, (0, 0), flat))
write(RES + 'zr_mark.xml', vector("The app's mark as a shape on nothing: the status bar and Android Auto colour an icon by its shape, so the launcher icon "
                                  "came out as a plain square.", 24, 64, (-22, -22), flat))
write(RES + 'fermata_bg.xml', f'''<!-- The app's colours, behind its other pictures and for its notifications. Written by tools/pictures/icon.py. -->
<shape xmlns:android="http://schemas.android.com/apk/res/android">
    <gradient
        android:angle="315"
        android:centerColor="{COLOURS[1]}"
        android:endColor="{COLOURS[2]}"
        android:startColor="{COLOURS[0]}"
        android:type="linear" />
</shape>
''')
write(RES + 'launcher_bg.xml', f'''<?xml version="1.0" encoding="utf-8"?>
<!-- The launcher icon's background, all its colours in the middle 72 that a launcher shows. Written by tools/pictures/icon.py. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:aapt="http://schemas.android.com/aapt"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <path android:pathData="M0,0H108V108H0Z">
        <aapt:attr name="android:fillColor">
            <gradient
                android:centerColor="{COLOURS[1]}"
                android:endColor="{COLOURS[2]}"
                android:endX="90"
                android:endY="90"
                android:startColor="{COLOURS[0]}"
                android:startX="18"
                android:startY="18"
                android:type="linear" />
        </aapt:attr>
    </path>
</vector>
''')
stops = lambda c: ''.join(f'<stop offset="{i / (len(c) - 1):g}" stop-color="{x[0]}" stop-opacity="{x[1]}"/>' for i, x in enumerate(c))
write('docs/logo.svg', f'''<svg xmlns="http://www.w3.org/2000/svg" viewBox="18 18 72 72" width="512" height="512"><defs>
<linearGradient id="b" x1="18" y1="18" x2="90" y2="90" gradientUnits="userSpaceOnUse">{stops([(c, 1) for c in COLOURS])}</linearGradient>
<linearGradient id="g" x1="36" y1="28" x2="66" y2="76" gradientUnits="userSpaceOnUse">{stops([('#fff', .45), ('#fff', .18)])}</linearGradient>
<linearGradient id="e" x1="36" y1="28" x2="66" y2="76" gradientUnits="userSpaceOnUse">{stops([('#fff', .7), ('#fff', .12)])}</linearGradient></defs>
<rect x="18" y="18" width="72" height="72" rx="20" fill="url(#b)"/><path d="{PLAY}" fill="url(#g)"/><path d="{EDGE}" fill="none" stroke="url(#e)" stroke-width=".8"/>
<path d="{Z}{R}" fill="none" stroke="#fff" stroke-width="{STROKE}" stroke-linecap="round" stroke-linejoin="round"/></svg>
''')
