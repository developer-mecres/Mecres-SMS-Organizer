#!/usr/bin/env python3
"""Converts a plain-geometry Mecres logo SVG (circle, path, polygon, rect, g with translate/scale)
into an Android vector drawable. Usage: svg2vd.py IN.svg OUT.xml WIDTH_DP [NOTE]"""
import re, sys, xml.etree.ElementTree as ET
NS = '{http://www.w3.org/2000/svg}'

def tr(t):
    a = {}
    m = re.search(r'translate\(([-\d.]+)[ ,]+([-\d.]+)\)', t or '')
    if m: a['translateX'], a['translateY'] = m.group(1), m.group(2)
    m = re.search(r'scale\(([-\d.]+)\)', t or '')
    if m: a['scaleX'] = a['scaleY'] = m.group(1)
    return a

def group(attrs, body, p):
    a = ''.join(f' android:{k}="{v}"' for k, v in attrs.items())
    return f'{p}<group{a}>\n{body}{p}</group>\n'

def el(e, ind):
    tag, p = e.tag[len(NS):], ' ' * ind
    if tag == 'g':
        return group(tr(e.get('transform')), ''.join(el(c, ind + 4) for c in e), p)
    if tag == 'circle':
        cx, cy, r = (float(e.get(k)) for k in ('cx', 'cy', 'r'))
        d = f'M{cx-r:g},{cy:g} A{r:g},{r:g} 0 1,0 {cx+r:g},{cy:g} A{r:g},{r:g} 0 1,0 {cx-r:g},{cy:g} Z'
    elif tag == 'polygon':
        d = 'M' + ' L'.join(e.get('points').split()) + ' Z'
    elif tag == 'path':
        d = e.get('d')
    else:
        raise SystemExit(f'unsupported element <{tag}>')
    a = []
    if e.get('fill', 'none') != 'none': a.append(f'android:fillColor="{e.get("fill").upper()}"')
    if e.get('stroke'):
        a += [f'android:strokeColor="{e.get("stroke").upper()}"', f'android:strokeWidth="{e.get("stroke-width", "1")}"']
        if e.get('stroke-linejoin'): a.append(f'android:strokeLineJoin="{e.get("stroke-linejoin")}"')
    body = f'{p}<path ' + ' '.join(a) + f' android:pathData="{d}" />\n'
    t = tr(e.get('transform'))
    return group(t, '    ' + body, p) if t else body

src, out, wdp = sys.argv[1], sys.argv[2], float(sys.argv[3])
note = sys.argv[4] if len(sys.argv) > 4 else ''
root = ET.parse(src).getroot()
x, y, w, h = (float(v) for v in root.get('viewBox').split())
inner = ''.join(el(c, 8) for c in root)
name = src.split('/')[-1]
xml = ('<?xml version="1.0" encoding="utf-8"?>\n'
       f'<!-- {note}Converted from branding/signature-rings/svg/{name} by branding/svg2vd.py; edit the SVG, not this. -->\n'
       '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
       f'    android:width="{wdp:g}dp" android:height="{wdp * h / w:.1f}dp" android:viewportWidth="{w:g}" android:viewportHeight="{h:g}">\n'
       + group({'translateX': f'{-x:g}', 'translateY': f'{-y:g}'}, inner, '    ') + '</vector>\n')
open(out, 'w').write(xml)
