import json, math
raw=json.load(open('raw.json'))
PIECES=[('2','CARROCERIA',(95,165,340,335)),('3','TRASEIRA',(110,214,340,350)),('4','PAINEL',(80,185,360,315)),
        ('5','INSTRUMENTOS',(112,190,322,312)),('6','MOTOR',(88,190,460,335))]
def leader(p):
    d=p['d']; x0,y0,x1,y1=p['bb']; w=x1-x0; h=y1-y0
    if p['fill'] is None and all(s[0] in 'MLZ' for s in d) and p['lw'] in (0.99,0.51,0.63): return True
    if all(s[0] in 'MLZ' for s in d) and len(d)<=4 and min(w,h)<1.2 and max(w,h)>6: return True
    return False
def keep(p,r):
    x0,y0,x1,y1=p['bb']; w=x1-x0; h=y1-y0
    if w>60 and h>150: return False
    f=p['fill']
    if f and abs(f[0]-f[1])<.05 and .3<f[0]<.7 and w<12 and h<12: return False
    if leader(p): return False
    if w<0.4 and h<0.4: return False
    if len(d:=p['d'])==2 and d[1][0]=='L' and math.hypot(w,h)>12 and p['fill'] is None: return False
    if r==(110,214,340,350) and x1<150 and y1<232: return False
    return x0>=r[0]-1 and y0>=r[1]-1 and x1<=r[2]+1 and y1<=r[3]+1
lines=[]; svg=[]; oy=0
for n,name,r in PIECES:
    ps=[p for p in raw[n] if keep(p,r)]
    xs=[p['bb'][0] for p in ps]+[p['bb'][2] for p in ps]; ys=[p['bb'][1] for p in ps]+[p['bb'][3] for p in ps]
    bx0,bx1,by0,by1=min(xs),max(xs),min(ys),max(ys); sc=1000/max(bx1-bx0,by1-by0)
    # ordem: contornos grandes primeiro, depois detalhes, varrendo da esquerda para a direita
    ps.sort(key=lambda p:(-(p['bb'][2]-p['bb'][0])*(p['bb'][3]-p['bb'][1])>-400, p['bb'][0]))
    lines.append(f'#{name} {round((bx1-bx0)*sc)} {round((by1-by0)*sc)}')
    g=[]
    for p in ps:
        out=[]
        for s in p['d']:
            if s[0]=='Z': out.append('Z'); continue
            v=s[1:]; c=[str(round((v[i]-bx0)*sc)) if i%2==0 else str(round((v[i]-by0)*sc)) for i in range(len(v))]
            out.append(s[0]+' '+' '.join(c))
        l=' '.join(out); lines.append(l); g.append(f'<path d="{l}"/>')
    svg.append(f'<g transform="translate(20,{oy+20}) scale(0.4)" fill="none" stroke="#9fd0ff" stroke-width="1.5">'+''.join(g)+'</g>'); oy+=round((by1-by0)*sc*0.4)+40
    print(name,len(ps))
open('abertura.fiesta','w').write('\n'.join(lines)+'\n')
open('pieces.svg','w').write(f'<svg xmlns="http://www.w3.org/2000/svg" width="440" height="{oy+20}" style="background:#0c1b33">'+''.join(svg)+'</svg>')
print(oy)
