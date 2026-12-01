import sys, pypdf, math, json
from pypdf.generic import ContentStream
r = pypdf.PdfReader(sys.argv[1]); out = {}
def mul(a, b):
    return [a[0]*b[0]+a[1]*b[2], a[0]*b[1]+a[1]*b[3], a[2]*b[0]+a[3]*b[2], a[2]*b[1]+a[3]*b[3], a[4]*b[0]+a[5]*b[2]+b[4], a[4]*b[1]+a[5]*b[3]+b[5]]
def col(args):
    f=[float(a) for a in args]
    if len(f)==1: return [f[0]]*3
    if len(f)==3: return f
    if len(f)==4:
        c,m,y,k=f; return [(1-c)*(1-k),(1-m)*(1-k),(1-y)*(1-k)]
    return None
for n in range(2,7):
    pg=r.pages[n-1]; H=float(pg.mediabox.height)
    cs=ContentStream(pg.get_contents(), r)
    ctm=[1,0,0,1,0,0]; st=[]; d=[]; fill=[0,0,0]; strk=[0,0,0]; lw=1; res=[]
    def pt(x,y):
        return [round(ctm[0]*x+ctm[2]*y+ctm[4],2), round(H-(ctm[1]*x+ctm[3]*y+ctm[5]),2)]
    for ops, op in cs.operations:
        op = op.decode() if isinstance(op, bytes) else op
        try: f=[float(x) for x in ops]
        except Exception: f=[]
        if op=='q': st.append((ctm[:],fill,strk,lw))
        elif op=='Q' and st: ctm,fill,strk,lw=st.pop()
        elif op=='cm': ctm=mul(f,ctm)
        elif op=='m': d.append(['M']+pt(*f[:2]))
        elif op=='l': d.append(['L']+pt(*f[:2]))
        elif op=='c': d.append(['C']+pt(*f[0:2])+pt(*f[2:4])+pt(*f[4:6]))
        elif op=='v':
            cur=d[-1][-2:] if d else [0,0]; d.append(['C']+cur+pt(*f[0:2])+pt(*f[2:4]))
        elif op=='y': d.append(['C']+pt(*f[0:2])+pt(*f[2:4])+pt(*f[2:4]))
        elif op=='h': d.append(['Z'])
        elif op=='re':
            x,y,w,h=f; d+= [['M']+pt(x,y),['L']+pt(x+w,y),['L']+pt(x+w,y+h),['L']+pt(x,y+h),['Z']]
        elif op in ('rg','g','k','sc','scn'):
            c=col(ops) if f else None; fill=c or fill
        elif op in ('RG','G','K','SC','SCN'):
            c=col(ops) if f else None; strk=c or strk
        elif op=='w': lw=f[0]*math.sqrt(abs(ctm[0]*ctm[3]-ctm[1]*ctm[2]))
        elif op in ('f','F','f*','B','B*','b','b*','S','s','n'):
            if d and op!='n':
                xs=[v for s in d for v in s[1::2]]; ys=[v for s in d for v in s[2::2]]
                res.append({'d':d,'fill':fill if op not in('S','s') else None,'stroke':strk if op in('S','s','B','B*','b','b*') else None,'lw':round(lw,2),
                            'bb':[min(xs),min(ys),max(xs),max(ys)] if xs else [0,0,0,0]})
            d=[]
    out[n]=res
json.dump(out,open(sys.argv[2],'w'))
for n,res in out.items(): print(n,len(res))
