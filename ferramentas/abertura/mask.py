import cv2, numpy as np
im=cv2.imread('tr.png',0)[:1285,:2000]
ln=(im<140).astype(np.uint8)*255
ln[0:80,80:260]=0                      # resto do chaveiro
cv2.imwrite('lines.png',255-ln)
k=cv2.getStructuringElement(cv2.MORPH_ELLIPSE,(31,31))
P=60; lp=cv2.copyMakeBorder(ln,P,P,P,P,cv2.BORDER_CONSTANT,value=0)
cl=cv2.morphologyEx(lp,cv2.MORPH_CLOSE,k)
h,w=cl.shape; ff=cl.copy(); m=np.zeros((h+2,w+2),np.uint8)
cv2.floodFill(ff,m,(0,0),128)
car=(ff!=128).astype(np.uint8)[P:-P,P:-P]*255
cv2.imwrite('car_mask.png',car)
v=cv2.cvtColor(255-ln,cv2.COLOR_GRAY2BGR); v[car>0]=(v[car>0]*0.5+np.array([0,0,200])*0.5).astype(np.uint8)
cv2.imwrite('mask_view.png',cv2.resize(v,(1000,643)))
