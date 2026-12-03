import cv2, numpy as np

L=(255-cv2.imread('lines.png',0)).astype(np.float32)/255     # 1 = traÃ§o

carm=cv2.imread('car_mask.png',0)

H,W=L.shape

def poly(pts):

    m=np.zeros((H,W),np.uint8); cv2.fillPoly(m,[np.array(pts,np.int32)],255); return (m>0)&(carm>0)

def tire(c,ax,ang,left):
    # pneu visto de 3/4: a face (elipse) mais a banda de rodagem até a linha mais à esquerda do desenho
    m=np.zeros((H,W),np.uint8)
    cv2.ellipse(m,c,ax,ang,0,360,255,-1); cv2.fillPoly(m,[np.array(left,np.int32)],255)
    cs,_=cv2.findContours(m,cv2.RETR_EXTERNAL,cv2.CHAIN_APPROX_SIMPLE)
    h=cv2.convexHull(np.vstack(cs)); m[:]=0; cv2.fillPoly(m,[h],255)
    return (m>0)&(carm>0)
def cyl(c,ax,ang,dx,dy):
    # pneu visto de 3/4: a face e a banda de rodagem (a face deslocada) unidas pelo contorno
    m=np.zeros((H,W),np.uint8)
    cv2.ellipse(m,c,ax,ang,0,360,255,-1); cv2.ellipse(m,(c[0]+dx,c[1]+dy),ax,ang,0,360,255,-1)
    cs,_=cv2.findContours(m,cv2.RETR_EXTERNAL,cv2.CHAIN_APPROX_SIMPLE)
    h=cv2.convexHull(np.vstack(cs)); m[:]=0; cv2.fillPoly(m,[h],255)
    return (m>0)&(carm>0)
def ell(c,ax,ang):

    m=np.zeros((H,W),np.uint8); cv2.ellipse(m,c,ax,ang,0,360,255,-1); return (m>0)&(carm>0)

R={

 # moldura preta das janelas laterais e coluna do meio (no carro real é tudo preto, não vermelho)
 'trim_side':poly([(1156,200),(1165,192),(1300,172),(1436,152),(1460,150),(1598,152),(1688,200),(1736,254),(1784,338),(1760,350),(1562,418),(1250,492),(1184,512)]),
 'trim_q':poly([(1160,200),(1150,215),(1100,295),(1060,360),(1030,430),(1035,455),(1075,490),(1115,515),(1165,512)]),
 'glass_rear':poly([(250,402),(330,330),(430,250),(530,185),(595,158),(700,152),(800,158),(930,180),(990,255),(930,330),(870,430),(830,500),(700,480),(520,440),(380,420)]),

 'glass_q':poly([(1125,310),(1140,318),(1150,470),(1135,490),(1110,488),(1068,440),(1065,415)]),

 'glass_rd':poly([(1196,232),(1205,222),(1290,198),(1367,180),(1395,178),(1420,230),(1450,320),(1478,428),(1244,482),(1220,360)]),

 'glass_fd':poly([(1475,160),(1540,155),(1600,165),(1655,200),(1712,255),(1745,300),(1765,345),(1640,385),(1560,412),(1510,300)]),

 'tail':poly([(525,615),(600,650),(700,705),(800,770),(860,805),(780,825),(680,850),(590,868),(500,858),(440,845),(470,760)]),

 'recess':poly([(100,545),(360,620),(368,640),(312,795),(290,800),(80,760),(95,560)]),

 'plate':poly([(150,668),(318,714),(304,786),(138,742)]),

 'emblem':ell((205,625),(44,24),12),

 'refl':poly([(470,1135),(560,1160),(585,1175),(575,1185),(500,1170),(465,1150)]),

 'tire_r':tire((1135,1062),(158,207),12,[(1060,880),(1020,950),(990,1030),(978,1093),(930,1140),(925,1200),(950,1255),(1000,1283),(1100,1285)]),'rim_r':ell((1160,1080),(98,143),14),

 'tire_f':tire((1915,625),(80,150),10,[(1870,520),(1830,575),(1790,640),(1765,700),(1780,745),(1830,780),(1890,785)]),'rim_f':ell((1928,641),(42,96),10),

}

yy,xx=np.mgrid[0:H,0:W].astype(np.float32)

car=carm>0

dist=cv2.distanceTransform(carm,cv2.DIST_L2,5)

def blur(m,s): return cv2.GaussianBlur(m.astype(np.float32),(0,0),s)

# ---- carroceria vermelha com volume

red=np.array([200,18,32],np.float32)/255

shade=(1.22-0.62*(yy/H))*(0.5+0.5*np.clip(dist/80,0,1))

top=blur(poly([(40,468),(240,405),(520,440),(830,505),(520,600),(60,520)])|poly([(595,150),(700,120),(1000,95),(1400,100),(1700,140),(1800,200),(1430,160),(1230,205),(930,180),(800,158)]),25)

shade+=0.35*top

img=red[None,None,:]*shade[...,None]

# reflexo do cÃ©u nas portas e no para-lama

sky=blur(poly([(1090,560),(1960,385),(1965,430),(1100,610)]),18)+0.7*blur(poly([(20,700),(400,820),(700,880),(700,905),(380,850),(20,740)]),20)

img=img+np.array([.85,.9,1.0])[None,None,:]*sky[...,None]*0.28

# ---- vidros escuros com reflexo

tm=R['trim_side']|R['trim_q']
img[tm]=(np.array([.05,.05,.06])*(1.3-0.4*(yy/H))[...,None])[tm]
g=np.zeros_like(img); gm=R['glass_rear']|R['glass_q']|R['glass_rd']|R['glass_fd']

base=np.array([.07,.08,.11]); g[:]=base*(1.25-0.5*(yy/H))[...,None]

streak=blur(poly([(500,180),(640,160),(420,420),(300,410)])|poly([(1550,150),(1640,160),(1560,420),(1505,430)]),12)

g+=np.array([.7,.78,.9])[None,None,:]*streak[...,None]*0.22

img[gm]=g[gm]

# ---- lanterna fumÃª com brilho vermelho por dentro

t=R['tail']; tg=blur(poly([(560,700),(760,770),(700,830),(560,840)]),30)

tl=np.array([.22,.04,.05])[None,None,:]+np.array([.75,.08,.08])[None,None,:]*tg[...,None]

img[t]=tl[t]

# ---- recuo da placa, placa, emblema, refletor

img[R['recess']]*=0.78

pl=R['plate']; img[pl]=np.array([.9,.91,.93]); strip=pl&(yy< (668+ (xx-150)*46/168 + 13))

img[strip]=np.array([.1,.25,.65])

em=R['emblem']; img[em]=np.array([.08,.2,.58])*(1.3-0.6*((yy-600)/50))[em][...,None]

img[R['refl']]=np.array([.75,.06,.08])

# ---- pneus e rodas

for tk,rk in (('tire_r','rim_r'),('tire_f','rim_f')):

    tm=R[tk]&~gm; img[tm]=np.array([.08,.08,.09])

    rm=R[rk]; img[rm]=(np.array([.72,.74,.77])*(1.15-0.5*(yy/H)))[rm][...,None] if False else np.array([.70,.72,.76])

# ---- traÃ§os do manual por cima, na cor de cada parte

lc=np.zeros_like(img); lc[:]=np.array([.22,.02,.04])

lc[tm]=np.array([.25,.25,.28]); lc[gm]=np.array([.42,.45,.52]); lc[R['tire_r']|R['tire_f']]=np.array([.3,.3,.32])

lc[R['rim_r']|R['rim_f']]=np.array([.15,.15,.17]); lc[R['plate']]=np.array([.2,.2,.25])

a=np.clip(L*1.1,0,1)[...,None]

img=img*(1-a*0.92)+lc*a*0.92

img=np.clip(img,0,1)

alpha=blur(car,1.2)

PL,PT,PR,PB=60,20,60,90

Hp,Wp=H+PT+PB,W+PL+PR

sh=np.zeros((Hp,Wp),np.float32)

# sombra no chão: faixa entre o para-choque traseiro e a roda dianteira

cv2.fillPoly(sh,[np.array([(PL+40,PT+1150),(PL+700,PT+1290),(PL+1200,PT+1300),(PL+1990,PT+790),(PL+1900,PT+700),(PL+1000,PT+930),(PL+60,PT+1060)],np.int32)],1.0)

sh=cv2.GaussianBlur(sh,(0,0),28)*0.75

cp=np.zeros((Hp,Wp,3),np.float32); cp[PT:PT+H,PL:PL+W]=img

ap=np.zeros((Hp,Wp),np.float32); ap[PT:PT+H,PL:PL+W]=alpha

A=ap+sh*(1-ap)

C=np.where(A[...,None]>0, cp*ap[...,None]/np.maximum(A[...,None],1e-6), 0)

out=np.dstack([C[...,2],C[...,1],C[...,0],A])*255

ow=1000; oh=round(Hp*ow/Wp)

out=cv2.resize(out.astype(np.float32),(ow,oh),interpolation=cv2.INTER_AREA)

cv2.imwrite('fiesta_vermelho.png',np.clip(out,0,255).astype(np.uint8))

bg=np.full((oh,ow,3),(40,25,12),np.float32); a2=out[...,3:]/255

cv2.imwrite('fiesta_view.png',(out[...,:3]*a2+bg*(1-a2)).astype(np.uint8))

print(Wp,Hp,ow,oh)

