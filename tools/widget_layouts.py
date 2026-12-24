# SPDX-License-Identifier: GPL-3.0-only
"""Regenerate the eight RemoteViews XML resources from shared sizing rules."""
from pathlib import Path
from xml.etree import ElementTree as ET
ROOT = Path(__file__).resolve().parents[1] / 'app/src/main/res'
NS='http://schemas.android.com/apk/res/android'
ET.register_namespace("android", NS)
HEADER = '<!-- SPDX-License-Identifier: GPL-3.0-only -->\n'
FULL='match_parent'
ZERO='0dp'

def element(parent,tag,w=FULL,h=FULL,**options):
    options=dict(layout_width=w,layout_height=h,**options)
    elem=ET.Element(tag,{'{'+NS+'}'+k:str(v) for k,v in options.items()})
    if parent is not None:
        parent.append(elem)
    return elem

def group(parent,vertical,w=FULL,h=FULL,**options):
    return element(parent,'LinearLayout',w,h,orientation='vertical' if vertical else 'horizontal',
                   gravity='center',baselineAligned='false',**options)

def text(parent,part,axis,weight,limit,compact=False):
    value=part==key
    label=part.endswith('Name')
    txt=('—' if value else '@string/'+name+('_short' if compact else '') if label else '')
    if txt=='@string/case_part_short':
        txt='@string/case_short'
    return element(parent,'TextView',FULL if axis else ZERO, ZERO if axis else FULL, layout_weight=weight,
                   id='@+id/'+part,text=txt,maxLines=1,gravity='center',includeFontPadding='false',
                   autoSizeTextType='uniform',autoSizeMinTextSize='6dp',autoSizeMaxTextSize=str(limit)+'sp',
                   autoSizeStepGranularity='1sp',textSize=str(limit)+'sp',textColor='#112345',
                   textStyle='bold' if value else 'normal')

def art(parent,w,h,weight=None,rail=False):
    return element(parent,'ImageView',w,h,id='@+id/'+key+'Art',scaleType='fitXY' if rail else 'fitCenter',
        importantForAccessibility='no',**({'layout_weight':weight} if weight else {}),
        **({} if rail else {'src':'@drawable/widget_'+key}))

def write(kind,name,root):
    ET.indent(root)
    (ROOT/kind/(name+'.xml')).write_text(HEADER+ET.tostring(root,encoding='unicode')+'\n')

for layout,padding in [('micro',2),('short',4),('bar',5),('stack',4),('rows',6),('tall',7),('wide',7),('large',11)]:
    compact=layout in ['micro','short','bar','stack']
    small='_compact' if compact else ''
    root=element(None,'FrameLayout',id='@+id/widget',background='@drawable/widget'+small+'_bg')
    element(root,'ImageView',id='@+id/finish',scaleType='fitXY',src='@drawable/glaze'+small,
            importantForAccessibility='no')
    box=group(root,layout not in ['wide','bar'],padding=str(padding)+'dp')
    if layout=='large':
        element(box,'TextView',FULL,'23dp',id='@+id/widgetTitle',text='AirPods Pro 3',gravity='center',
            maxLines=1,ellipsize='end',textStyle='bold',textSize='16sp',textColor='#112345',
            autoSizeTextType='uniform',autoSizeMinTextSize='10dp',autoSizeMaxTextSize='17sp')
        box=group(box,False,FULL,ZERO,layout_weight=1,paddingTop='6dp')
    for key,name in [('left','left'),('right','right'),('box','case_part')]:
        if layout in ('large','wide','bar'):
            col=group(box,True,ZERO,FULL,layout_weight=1,paddingHorizontal='3dp' if layout=='bar' else '2dp')
            if layout=='bar':
                text(col,key+'Name',True,1,11,True)
                text(col,key,True,1.5,19)
                art(col,FULL,'3dp',rail=True)
            else:
                art(col,FULL,ZERO,3.45 if layout=='large' else 3.05)
                text(col,key,True,1.7,27 if layout=='large' else 22)
                text(col,key+'Name',True,1.18,14)
                text(col,key+'Time',True,1,12)
        elif layout in ('rows','micro'):
            row=group(box,False,FULL,ZERO,layout_weight=1)
            if layout=='rows': art(row,ZERO,FULL,.95)
            text(row,key+'Name',False,.65 if layout=='rows' else .55,11 if layout=='rows' else 10,True)
            text(row,key,False,1.55 if layout=='rows' else 1.3,18 if layout=='rows' else 12)
            if layout=='rows': text(row,key+'Time',False,1.18,10)
        elif layout=='tall':
            row=group(box,False,FULL,ZERO,layout_weight=1)
            art(row,ZERO,FULL,1.1)
            sub=group(row,True,ZERO,FULL,layout_weight=1.45)
            text(sub,key+'Name',True,1,13)
            text(sub,key,True,1.48,23)
            text(sub,key+'Time',True,1,11)
        else:
            col=group(box,True,FULL,ZERO,layout_weight=1,paddingVertical='1dp')
            if layout=='stack':
                art(col,FULL,ZERO,1.7)
                row=group(col,False,FULL,ZERO,layout_weight=1.20)
                text(row,key+'Name',False,.58,11,True)
                text(row,key,False,1.6,16)
                text(col,key+'Time',True,.85,10)
            else:
                text(col,key+'Name',True,1,10,True)
                text(col,key,True,1.32,15)
                art(col,FULL,'2dp',rail=True)
    write('layout','widget_'+layout,root)
