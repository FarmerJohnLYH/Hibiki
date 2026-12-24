import numpy as np
from scipy.signal import correlate,correlation_lags
import sys
x=np.fromfile('ffmpeg-output.pcm',dtype=np.int16).astype(float)
y=np.fromfile(sys.argv[1],dtype=np.int16).astype(float)
r=correlate(y,x,mode='full',method='fft')
l=correlation_lags(len(y),len(x))[np.argmax(r)]
print('length',len(y),'seconds',len(y)/16000,'lag',l,'ms',l/16)
n=min(len(y)-max(0,l),len(x)-max(0,-l)); x=x[max(0,-l):][:n];y=y[max(0,l):][:n]
print('pearson',np.corrcoef(x,y)[0,1],'SNR',10*np.log10(np.mean(x*x)/np.mean((x-y)**2)))
