package app.hibiki;

import android.content.Context;
import android.media.*;
import android.net.Uri;
import android.view.Surface;
import java.io.IOException;
import java.nio.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;
import static org.junit.Assert.*;

/** Drive the real extractor/codec loop through deterministic first-frame failures. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk={26,35}, shadows={CodecRetryTest.Source.class,CodecRetryTest.Decoder.class})
public class CodecRetryTest {
    enum Failure { START, EARLY, CODEC, PERSISTENT, CANCEL, LATE, SHORT, SINK }
    private static final int N = 4096;
    private static Failure failure;
    private static int opens, releases, codecs, freed, inputs, outputReleases, samples;
    private static Uri URI;
    private static CountDownLatch released;

    @Before public void clear(){
        opens=releases=codecs=freed=inputs=outputReleases=samples=0;
        released=new CountDownLatch(1);failure=null; URI=Uri.parse("content://test.hibiki/aac");
    }

    @Implements(MediaExtractor.class)
    public static class Source {
        boolean eof;
        @Implementation protected void setDataSource(Context c,Uri u,Map<String,String> headers){
            assertEquals(URI,u);
            assertEquals("old extractor still open",opens,releases);
            assertEquals("old decoder still open",codecs,freed);
            assertTrue("must not attempt a third time",++opens<=2);
        }
        @Implementation protected int getTrackCount(){return 1;}
        @Implementation protected MediaFormat getTrackFormat(int i){
            return MediaFormat.createAudioFormat("audio/mp4a-latm",16000,1);
        }
        @Implementation protected int getSampleFlags(){return 0;}
        @Implementation protected int getSampleTrackIndex(){return eof?-1:0;}
        @Implementation protected void selectTrack(int i){assertEquals(0,i);}
        @Implementation protected long getSampleTime(){return 0;}
        @Implementation protected int readSampleData(ByteBuffer dst,int off){
            assertFalse(eof);dst.put(off,(byte)0x2a);return 1;
        }
        @Implementation protected boolean advance(){eof=true;return false;}
        @Implementation protected void release(){++releases; released.countDown();}
    }

    @Implements(MediaCodec.class)
    public static class Decoder {
        final ByteBuffer in=ByteBuffer.allocateDirect(16);
        int packets;
        @Implementation protected void __constructor__(String name,boolean byType,boolean encoder){
            assertFalse(encoder);++codecs;
        }
        @Implementation protected void configure(MediaFormat format, Surface surface, MediaCrypto crypto,int flags){}
        @Implementation protected void start(){
            if(failure==Failure.START&&codecs==1)throw new IllegalStateException("starting");
        }
        @Implementation protected int dequeueInputBuffer(long timeout){return 0;}
        @Implementation protected ByteBuffer getInputBuffer(int i){return in;}
        @Implementation protected void queueInputBuffer(int i,int off,int n,long pts,int flags){
            if(n>0){assertEquals((byte)0x2a,in.get(off));inputs++;}
        }
        @Implementation protected int dequeueOutputBuffer(MediaCodec.BufferInfo info,long timeout){
            if(failure==Failure.CANCEL){
                Thread.currentThread().interrupt();
                throw new IllegalStateException("cancelled before first output");
            }
            if(failure==Failure.CODEC&&codecs==1){
                throw ReflectionHelpers.callConstructor(MediaCodec.CodecException.class,
                        ClassParameter.from(int.class,-110),ClassParameter.from(int.class,1),
                        ClassParameter.from(String.class,"injected MediaCodec error"));
            }
            if((failure==Failure.EARLY&&codecs==1)||failure==Failure.PERSISTENT||
                    ((failure==Failure.LATE||failure==Failure.SHORT)&&packets>0))throw new IllegalStateException("dequeue");
            if(packets++==0) info.set(0,failure==Failure.SHORT ? 512 : 2*N,0,0);
            else info.set(0,0,256000,MediaCodec.BUFFER_FLAG_END_OF_STREAM);
            return 0;
        }
        @Implementation protected MediaFormat getOutputFormat(){
            return MediaFormat.createAudioFormat("audio/raw",16000,1);
        }
        @Implementation protected ByteBuffer getOutputBuffer(int index){
            ByteBuffer b=ByteBuffer.allocateDirect(2*N).order(ByteOrder.LITTLE_ENDIAN);
            for(int i=0;i<N;i++)b.putShort((short)(i-2048));
            b.flip();return b;
        }
        @Implementation protected void releaseOutputBuffer(int i,boolean render){outputReleases++;}
        @Implementation protected void stop(){}
        @Implementation protected void release(){freed++;}
    }
    private static void decode(Failure f)throws Exception{
        failure=f;
        AudioDecoder.decode(RuntimeEnvironment.getApplication(),URI,(data,n)->{
            for(int i=0;i<n;i++)assertEquals((samples+i-2048)/32768f,data[i],0f);
            samples+=n;
            if(failure==Failure.SINK)throw new IllegalStateException("sink failed after delivery");
        });
    }
    private void verify(int attempts,int expectedSamples){
        assertEquals("extractor attempts",attempts,opens);
        assertEquals("decoder attempts",attempts,codecs);
        assertEquals("extractor release",opens,releases);
        assertEquals("codec release",codecs,freed);
        assertEquals("PCM must be submitted once",expectedSamples,samples);
    }
    @Test public void retriesEarlyDequeueErrorOnce()throws Exception{
        decode(Failure.EARLY);verify(2,N);assertEquals(2,inputs);
    }
    @Test public void retriesCodecExceptionOnce()throws Exception{
        decode(Failure.CODEC);verify(2,N);assertEquals(2,inputs);
    }
    @Test public void retriesStartErrorOnce()throws Exception{
        decode(Failure.START);verify(2,N);assertEquals(1,inputs);
    }
    @Test public void persistentErrorStopsAfterTwoAttempts()throws Exception{
        try{decode(Failure.PERSISTENT);fail("persistent decoder error was swallowed");}
        catch(IOException|IllegalStateException expected){}
        verify(2,0);
    }
    @Test public void cancellationDoesNotRestart()throws Exception{
        try{decode(Failure.CANCEL);fail("interrupt was ignored");}
        catch(InterruptedException expected){}
        finally{Thread.interrupted();}
        verify(1,0);
    }
    @Test public void interruptDuringRetryDelay()throws Exception{
        AtomicReference<Throwable> outcome=new AtomicReference<>();
        Thread worker=new Thread(()->{
            try{decode(Failure.EARLY);}
            catch(Throwable failure){outcome.set(failure);}
        });
        worker.start();
        try{
            assertTrue("not released", released.await(15,TimeUnit.SECONDS));
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);
            while(worker.isAlive()&&worker.getState()!=Thread.State.TIMED_WAITING&&System.nanoTime()<deadline)
                Thread.sleep(1);
            assertEquals(Thread.State.TIMED_WAITING,worker.getState());
        }finally{worker.interrupt();worker.join(5000);}
        assertFalse(worker.isAlive());
        assertTrue(String.valueOf(outcome.get()),outcome.get() instanceof InterruptedException);
        verify(1,0);
    }
    @Test public void shortPcmInsideResamplerNeverReplay()throws Exception{
        try{decode(Failure.SHORT);fail("late error was swallowed");}
        catch(IOException|IllegalStateException expected){}
        verify(1,0); assertEquals(1,outputReleases);
    }
    @Test public void afterFirstPcmNeverReplay()throws Exception{
        try{decode(Failure.LATE);fail("late error was swallowed");}
        catch(IOException|IllegalStateException expected){}
        verify(1,N);assertEquals(1,outputReleases);
    }
    @Test public void failedSinkNeverReplay()throws Exception{
        try{decode(Failure.SINK);fail("sink error was swallowed");}
        catch(IOException|IllegalStateException expected){}
        verify(1,N);assertEquals(1,outputReleases);
    }
}
