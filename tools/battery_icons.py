# SPDX-License-Identifier: GPL-3.0-only
"""Regenerate the monochrome notification resources. No runtime rasterization or icon lookup by name."""
from pathlib import Path
res=Path(__file__).resolve().parents[1]/'app/src/main/res'
digits=[
 'M4,0 C1.5,0 0,2 0,5 V9 C0,12 1.5,14 4,14 S8,12 8,9 V5 C8,2 6.5,0 4,0 Z',
 'M1,3 L5,0 V14 M1.5,14 H8',
 'M0,3.5 Q0,0 4,0 C8,0 9.5,4.1 6.1,7.5 L0,14 H8',
 'M0,2 Q1.5,-0.2 4,0 C9.1,0 9.1,6.8 4,6.8 H3 M4,6.8 C9.7,6.8 9.6,14 4,14 Q1.3,14 0,12',
 'M6.5,14 V0 L0,9.6 H8.5',
 'M7.5,0 H1 L0.5,6.5 C3.2,4.6 8,5.5 8,9.6 C8,14.6 2.4,15.4 0,12.2',
 'M7,1 C2,-2 0,3 0,8 V10 C0,15.5 8,15.5 8,10 C8,4.5 1,4.7 0,9',
 'M0,0 H8 L2,14',
 'M4,0 C-1,0 -1,6.7 4,6.7 S9,0 4,0 Z M4,6.7 C-1.4,6.7 -1.4,14 4,14 S9.4,6.7 4,6.7 Z',
 'M1,13 C6,16 8,11 8,6 V4 C8,-1.5 0,-1.5 0,4 C0,9.5 7,9.3 8,5'
]
header='<!-- SPDX-License-Identifier: GPL-3.0-only -->\n'
entries=[]
for pct in range(101):
    key=f'status_pct_{pct}'
    entries.append(f'    <item>@drawable/{key}</item>')
    icon=header+'<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">\n'
    for index, digit in enumerate(str(pct)):
        if pct==100:
            x,scale=[.3,9,17][index],.69
            line='M1.5,3 L6,0 V14' if index==0 else digits[0]
        else:
            x,scale=(8 if pct<10 else (2 if index==0 else 14)),1
            line=digits[int(digit)]
        icon+=f'  <group android:translateX="{x}" android:translateY="5" android:scaleX="{scale}"><path android:pathData="{line}" android:fillColor="#00000000" android:strokeColor="#FFFFFFFF" android:strokeWidth="2.65" android:strokeLineCap="round" android:strokeLineJoin="round"/></group>\n'
    (res/'drawable'/f'{key}.xml').write_text(icon+'</vector>\n')
(res/'values/status_icons.xml').write_text(header+'<resources>\n  <array name="battery_icons">\n'+'\n'.join(entries)+'\n  </array>\n</resources>\n')
