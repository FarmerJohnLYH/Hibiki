package app.hibiki;

import java.io.*;
import java.nio.*;
import java.nio.file.Files;
import java.util.Arrays;

/** Haas-ja-v1.5 centered STFT and per-channel CMVN. Input is normalized, mono 16 kHz PCM. */
final class HaasMel {
    static final int FFT=512, HOP=160, BINS=257, MELS=128, RATE=16000;
    private final RealSpectrum fft=new RealSpectrum();
    private final float[] window, bank;
    private final int[] first=new int[MELS], last=new int[MELS];

    HaasMel(File directory) throws IOException {
        window=read(new File(directory,"mel_window.f32"),400);
        bank=read(new File(directory,"mel_filterbank.f32"),MELS*BINS);
        for(int m=0;m<MELS;m++){
            int a=0,b=BINS;
            while(a<b&&bank[m*BINS+a]==0)a++;
            while(b>a&&bank[m*BINS+b-1]==0)b--;
            first[m]=a;last[m]=b;
        }
    }

    private static float[] read(File f,int n)throws IOException{
        if(f.length()!=4L*n)throw new IOException("Invalid mel asset");
        float[] vals=new float[n];
        ByteBuffer.wrap(Files.readAllBytes(f.toPath())).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(vals);
        return vals;
    }
    /** Flattened [128, frames], time is the contiguous dimension. */
    float[] features(float[] x,int from,int end)throws InterruptedException{
        int frames=(end-from)/HOP;
        if(frames==0)return new float[0];
        float[] feats=new float[MELS*frames],power=new float[BINS];
        double[] re=new double[FFT],im=new double[FFT];
        for(int f=0;f<frames;f++){
            if((f&31)==0 && Thread.currentThread().isInterrupted())throw new InterruptedException();
            Arrays.fill(re,0.0);Arrays.fill(im,0.0);
            int center=from+f*HOP;
            for(int j=0;j<window.length;j++){
                int pos=center+j-window.length/2;
                if(pos<from||pos>=end)continue;
                float y=pos==from?x[pos]:x[pos]-.97f*x[pos-1];
                re[Integer.reverse(j+56)>>>23]=y*window[j];
            }
            fft.spectrum(re,im,power);
            for(int m=0;m<MELS;m++){
                float sum=0;
                for(int k=first[m];k<last[m];k++)sum+=bank[m*BINS+k]*power[k];
                feats[m*frames+f]=(float)Math.log(sum+0x1.0p-24f);
            }
        }
        for(int base=0;base<feats.length;base+=frames){
            double sum=0;
            for(int i=0;i<frames;i++)sum+=feats[base+i];
            double mean=sum/frames,ss=0;
            for(int i=0;i<frames;i++){
                double d=feats[base+i]-mean;ss+=d*d;
            }
            double scale=1/((frames>1?Math.sqrt(ss/(frames-1)):0)+1e-5);
            for(int i=0;i<frames;i++)feats[base+i]=(float)((feats[base+i]-mean)*scale);
        }
        return feats;
    }
    // 30 s offline windows. Search ±2 s for the quietest 100 ms at 10 ms resolution.
    static int cut(float[] x,int start){
        if(x.length-start<=32*RATE)return x.length;
        int target=start+30*RATE,w=RATE/10,lo=target-2*RATE,hi=Math.min(x.length-3*RATE/2-w,target+2*RATE);
        if(hi<=lo)return target;
        int frames=(hi+w-lo)/HOP,span=w/HOP;
        double[] sums=new double[frames+1];
        for(int f=0;f<frames;f++){
            float e=0;
            for(int k=lo+f*HOP;k<lo+(f+1)*HOP;k++)e+=x[k]*x[k];
            sums[f+1]=sums[f]+e;
        }
        int pos=0;double min=Double.POSITIVE_INFINITY;
        for(int i=0;i+span<=frames;i++){
            double e=sums[i+span]-sums[i];
            if(e<min){pos=i;min=e;}
        }
        return lo+pos*HOP+w/2;
    }
}

/** Both offline recognizers use a 512-point FFT with bit-reversed input. */
final class RealSpectrum {
    private static final int FFT=512,BINS=257;
    private final double[] cos=new double[FFT/2],sin=new double[FFT/2];
    RealSpectrum(){
        for(int k=0;k<FFT/2;k++){
            cos[k]=Math.cos(-2*Math.PI*k/FFT);sin[k]=Math.sin(-2*Math.PI*k/FFT);
        }
    }

    void spectrum(double[] r,double[] im,float[] power) {
        for(int n=2;n<=FFT;n*=2){
            int half=n>>1;
            for(int off=0;off<FFT;off+=n){
                for(int j=0;j<half;j++){
                    int p=off+j,q=p+half,k=j*(FFT/n);
                    double a=r[q]*cos[k]-im[q]*sin[k];
                    double b=r[q]*sin[k]+im[q]*cos[k];
                    r[q]=r[p]-a;r[p]+=a;
                    im[q]=im[p]-b;im[p]+=b;
                }
            }
        }
        for(int k=0;k<BINS;k++){
            float re=(float)r[k],ii=(float)im[k];
            power[k]=re*re+ii*ii;
        }
    }
}
