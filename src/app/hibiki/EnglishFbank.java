package app.hibiki;
import java.util.Arrays;

/** Kaldi-style 80-bin log Mel filterbank for normalized 16 kHz English PCM. */
final class EnglishFbank {
    static final int MELS=80;
    private final RealSpectrum fft=new RealSpectrum();
    private final float[] window=new float[400];
    private final float[][] bank=new float[MELS][256];
    private final int[] first=new int[MELS],last=new int[MELS];
    private static double mel(double hz){return 1127*Math.log1p(hz/700);}
    EnglishFbank(){
        for(int i=0;i<400;i++)window[i]=(float)Math.pow(.5-.5*Math.cos(2*Math.PI*i/399),.85);
        double start=mel(20),step=(mel(7600)-start)/(MELS+1);
        Arrays.fill(first,256);
        for(int i=0;i<MELS;i++)for(int j=1;j<256;j++){
            double v=1-Math.abs((mel(j*31.25)-start)/step-(i+1));
            if(v>0){bank[i][j]=(float)v;first[i]=Math.min(first[i],j);last[i]=j+1;}
        }
    }
    float[] features(float[] x,int from,int end)throws InterruptedException{
        int n=end-from,frames=(n+80)/160;
        if(n<400)throw new IllegalArgumentException("Short PCM");
        float[] out=new float[frames*MELS],row=new float[400],power=new float[257];
        double[] real=new double[512],imag=new double[512];
        for(int t=0;t<frames;t++){
            if((t&31)==0&&Thread.currentThread().isInterrupted())throw new InterruptedException();
            int begin=t*160-120;float sum=0;
            for(int i=0;i<400;i++){
                int j=i+begin;j=j<0?-1-j:j>=n?2*n-1-j:j;
                row[i]=x[from+j];sum+=row[i];
            }
            float mean=sum/400;
            Arrays.fill(real,0);Arrays.fill(imag,0);
            float prev=row[0]-mean;
            for(int i=0;i<400;i++){
                float v=row[i]-mean;
                real[Integer.reverse(i)>>>23]=(v-.97f*prev)*window[i];prev=v;
            }
            fft.spectrum(real,imag,power);
            for(int i=0;i<MELS;i++){
                float energy=0;
                for(int j=first[i];j<last[i];j++)energy+=power[j]*bank[i][j];
                out[t*MELS+i]=(float)Math.log(Math.max(energy,0x1p-23f));
            }
        }
        return out;
    }
}
