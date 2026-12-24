package app.hibiki;

import android.media.AudioFormat;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Locale;

/** JVM checks for the DSP and timeline only; system codecs require an Android device. */
public class AudioDecoderTest {
    private static class Samples implements AudioDecoder.Sink {
        float[] samples = new float[16384];
        int size;
        public void write(float[] data, int length) {
            if (size + length > samples.length) samples = Arrays.copyOf(samples, (size + length) * 2);
            System.arraycopy(data, 0, samples, size, length);
            size += length;
        }
    }
    private static void verify(boolean ok, String name) {
        if (!ok) throw new AssertionError(name);
    }
    private static ByteBuffer pcm(int length) {
        return ByteBuffer.allocate(length).order(ByteOrder.LITTLE_ENDIAN);
    }
    private static ByteBuffer fixed16(int frames, int value) {
        ByteBuffer buffer = pcm(frames * 2);
        for (int i=0; i<frames; i++) buffer.putShort((short) value);
        buffer.flip();
        return buffer;
    }
    private static Samples sine(int hz, int freq, int chunk) throws Exception {
        Samples sink = new Samples();
        AudioDecoder.Timeline timeline = new AudioDecoder.Timeline(sink);
        timeline.configure(hz, 2, AudioFormat.ENCODING_PCM_16BIT, 0);
        for (int start=0; start<hz; start+=chunk) {
            int n = Math.min(chunk, hz-start);
            ByteBuffer b=pcm(n*4);
            for(int i=0;i<n;i++) {
                short x=(short)Math.round(16384*Math.sin(2*Math.PI*freq*(start+i)/hz));
                b.putShort(x).putShort(x);
            }
            b.flip();
            timeline.accept(b, Math.round(start*1e6/hz));
        }
        timeline.finish();
        verify(sink.size==16000, "sample count at "+hz);
        return sink;
    }
    private static double db(Samples s) {
        double acc=0;
        for (int i=100; i<s.size-100; i++) acc+=s.samples[i]*s.samples[i];
        return 10*Math.log10(acc/(s.size-200)/.125);
    }
    private static void dsp() throws Exception {
        for (int hz:new int[]{8000,11025,16000,22050,24000,32000,44100,48000,96000,192000}) {
            Samples s=sine(hz,1000,1024);
            Samples t=sine(hz,1000,129);
            verify(Arrays.equals(Arrays.copyOf(s.samples,s.size),Arrays.copyOf(t.samples,t.size)),"chunk invariant "+hz);
            verify(Math.abs(db(s))<.02, "gain "+hz);
            if(hz>=24000) {
                double pass=db(sine(hz,6000,1024)), stop=db(sine(hz,9500,1024));
                System.out.printf(Locale.ROOT,"%d Hz: 6k %.4f dB, 9.5k %.1f dB%n",hz,pass,stop);
                verify(Math.abs(pass)<.1 && stop< -55, "anti-alias response "+hz);
            }
        }
        for(int hz : new int[]{44100,48000}) {
            Samples sink=new Samples();
            AudioDecoder.Resampler r=new AudioDecoder.Resampler(hz,sink);
            for(int i=0;i<hz;i++) r.push(i==hz/2 ? 1f : 0f);
            r.finish();
            int max=0;
            for(int i=0;i<sink.size;i++) if(Math.abs(sink.samples[i])>Math.abs(sink.samples[max])) max=i;
            verify(max==8000, "impulse offset");
        }
    }
    private static void pts() throws Exception {
        Samples s=new Samples();
        AudioDecoder.Timeline line=new AudioDecoder.Timeline(s);
        line.configure(16000,1,2,0);
        line.accept(fixed16(1600,16384),100000);
        line.accept(fixed16(1600,8192),300000);
        line.accept(fixed16(1600,4096),350000);
        line.finish();
        verify(s.size==7200,"trim timestamp overlap");
        verify(s.samples[1599]==0&&s.samples[1600]==.5&&s.samples[3200]==0&&s.samples[4799]==0&&s.samples[4800]==.25&&s.samples[6400]==.125,"timestamp gap");
        s=new Samples();
        line=new AudioDecoder.Timeline(s);
        line.configure(16000,1,2,0);
        line.accept(fixed16(3200,2048),-100000);
        line.configure(48000,1,2,0);
        line.accept(fixed16(4800,0),100000);
        line.finish();
        verify(s.size==3200,"negative start and sample rate change");
    }
    private static float one(int count, int enc, ByteBuffer b) throws Exception {
        Samples s=new Samples();
        AudioDecoder.Timeline line=new AudioDecoder.Timeline(s);
        line.configure(16000,count,enc,0);
        b.flip();
        line.accept(b,0);
        line.finish();
        return s.samples[0];
    }
    private static void formats() throws Exception {
        verify(one(1,AudioFormat.ENCODING_PCM_8BIT,pcm(1).put((byte)192))==.5,"8-bit");
        verify(one(2,AudioFormat.ENCODING_PCM_16BIT,pcm(4).putShort((short)-16384).putShort((short)0))==-.25,"stereo");
        verify(one(1,AudioFormat.ENCODING_PCM_24BIT_PACKED,pcm(3).put(new byte[]{0,0,(byte)192}))==-.5,"24-bit");
        verify(one(1,AudioFormat.ENCODING_PCM_32BIT,pcm(4).putInt(1<<30))==.5,"32-bit");
        verify(one(1,AudioFormat.ENCODING_PCM_FLOAT,pcm(4).putFloat(Float.NaN))==0,"NaN");
        verify(one(1,AudioFormat.ENCODING_PCM_FLOAT,pcm(4).putFloat(1.5f))==1,"clip");
        ByteBuffer b=pcm(12).putInt(0).putShort((short)24576).putShort((short)32767).putInt(0);
        verify(one(6,AudioFormat.ENCODING_PCM_16BIT,b)==.25,"5.1 dialogue and LFE");
        try {
            one(2,2,pcm(2).putShort((short)1));
            throw new AssertionError("bad PCM frame");
        } catch(IOException ok) {}
        verify(AudioDecoder.rank("en-US",false,true)>AudioDecoder.rank("ja",true,true)
                && AudioDecoder.rank("eng",true,true)>AudioDecoder.rank("en",false,true)
                && AudioDecoder.rank("english",false,true)>AudioDecoder.rank("und",true,true),"English preference");
        verify(AudioDecoder.rank("ja-JP",false)>AudioDecoder.rank("en",true)
                && AudioDecoder.rank("jpn",true)>AudioDecoder.rank("ja",false),"track rank");
        Thread.currentThread().interrupt();
        try {
            one(1,2,pcm(2).putShort((short)1));
            throw new AssertionError("interrupt ignored");
        } catch(InterruptedException ok) { verify(Thread.interrupted(),"interrupt preserved"); }
    }
    private static void longStream() throws Exception {
        final long[] samples = {0};
        AudioDecoder.Timeline line=new AudioDecoder.Timeline((x,n)->samples[0]+=n);
        line.configure(16000,1,2,0);
        ByteBuffer oneSecond=fixed16(16000,1234);
        for (int i=0; i<7200; i++) {
            oneSecond.rewind();
            line.accept(oneSecond, i*1000000L);
        }
        line.finish();
        verify(samples[0]==115200000L,"two-hour stream");
    }
    public static void main(String[] args) throws Exception {
        formats();
        pts();
        dsp();
        longStream();
        System.out.println("AudioDecoder DSP and timeline checks passed");
    }
}
