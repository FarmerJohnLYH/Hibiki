package app.hibiki;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;

import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

/**
 * Offline Haas-ja-v1.5 int8. Instantiate and close on a worker thread. No enrollment,
 * speaker selection or boosting. The converted directory must be immutable and app-private.
 * Adapted from Third Intelligence Haas-ASR (Apache-2.0). One result is indexed in original PCM samples.
 */
final class HaasAsr implements AutoCloseable {
    static final int BLANK=3072, MAX_SYMBOLS=10, STATE=48640, DIM=640, STRIDE=8*160;
    private static final String PUNCT="!\"#%&,./:?‐’“”、。";
    private final OrtEnvironment env;
    private final HaasMel mel;
    private final String[] pieces;
    private OrtSession encoder,step,joint;

    /** Nominal TDT label time and advance. Zero-duration and same-time labels are valid. */
    public static final class Token {
        public final int id, sample, advanceFrames;
        public final String piece;
        Token(int id,int pos,int n,String word){
            this.id=id;sample=pos;advanceFrames=n;piece=word;
        }
        public long timeMs(){return sample/16L;}
    }
    public static final class Result {
        public final String text;
        public final List<Token> tokens;
        Result(String s,List<Token> ts){text=s;tokens=Collections.unmodifiableList(ts);}
    }

    // Caller provides only the verified directory returned by HaasFiles.
    HaasAsr(File root)throws IOException,OrtException,InterruptedException{
        mel=new HaasMel(root);
        // Exact hash-checked UTF-8 array. Its only escaped JSON element is the literal quotation mark.
        String v=new String(Files.readAllBytes(new File(root,"vocab.json").toPath()),StandardCharsets.UTF_8);
        pieces=v.substring(2,v.length()-2).split("\", \"",-1);
        if(pieces.length!=BLANK||!pieces[0].equals("<unk>"))throw new IOException("Invalid Haas vocabulary");
        for(int i=0;i<pieces.length;i++)if(pieces[i].equals("\\\""))pieces[i]="\"";
        env=OrtEnvironment.getEnvironment();
        try(OrtSession.SessionOptions o=new OrtSession.SessionOptions()){
            o.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT);
            o.setIntraOpNumThreads(1);o.setInterOpNumThreads(1);
            o.setMemoryPatternOptimization(false);o.setCPUArenaAllocator(false);
            check();step=env.createSession(new File(root,"decoder_step.onnx").getPath(),o);
            check();joint=env.createSession(new File(root,"decoder_joint.onnx").getPath(),o);
            check();encoder=env.createSession(new File(root,"encoder.onnx").getPath(),o);
            check();
        }catch(OrtException|RuntimeException|Error|InterruptedException e){
            try{close();}catch(OrtException suppressed){e.addSuppressed(suppressed);}
            throw e;
        }
    }

    static void check()throws InterruptedException{
        if(Thread.currentThread().isInterrupted())throw new InterruptedException();
    }

    @Override public synchronized void close()throws OrtException{
        OrtSession a=encoder,b=step,c=joint;encoder=step=joint=null;
        try{if(a!=null)a.close();}
        finally{try{if(b!=null)b.close();}finally{if(c!=null)c.close();}}
    }

    static OnnxTensor tensor(OrtSession.Result r,String key){
        return (OnnxTensor)r.get(key).get();
    }
    static int scalar(OrtSession.Result r,String key)throws OrtException{
        return ((int[])tensor(r,key).getValue())[0];
    }
    static FloatBuffer floats(int n){
        return ByteBuffer.allocateDirect(n*4).order(ByteOrder.nativeOrder()).asFloatBuffer();
    }
    private FloatBuffer encode(float[] features)throws OrtException,IOException{
        int frames=features.length/HaasMel.MELS;
        try(OnnxTensor spectra=OnnxTensor.createTensor(env,FloatBuffer.wrap(features),new long[]{1,HaasMel.MELS,frames});
            OnnxTensor speaker=OnnxTensor.createTensor(env,floats(192),new long[]{1,192});
            OnnxTensor weight=OnnxTensor.createTensor(env,floats(1),new long[]{1})){
            Map<String,OnnxTensor> in=new HashMap<>();
            in.put("mel",spectra);in.put("speaker_embedding",speaker);in.put("speaker_weight",weight);
            try(OrtSession.Result out=encoder.run(in)){
                int n=scalar(out,"encoded_length");
                FloatBuffer projection=tensor(out,"encoded_projected").getFloatBuffer();
                if(n<0||n>(frames+7)/8+1||projection.remaining()<n*DIM)
                    throw new IOException("Invalid Haas encoder output");
                projection.limit(n*DIM);
                return projection;
            }
        }
    }

    /** Unknown runs emit one replacement character per invalid byte, matching SentencePiece. */
    private static void appendBytes(List<Token> tokens,int i,int end,StringBuilder out){
        while(i<end){
            int b=tokens.get(i).id-1;
            int n=b<128?1:b<194?0:b<224?2:b<240?3:b<245?4:0;
            int v=n==1?b:b&(127>>n);
            boolean valid=n!=0&&i+n<=end;
            for(int k=1;k<n&&valid;k++){
                int u=tokens.get(i+k).id-1;
                if((u&192)!=128)valid=false;
                v=(v<<6)|(u&63);
            }
            if(!valid||(n==3&&v<2048)||(n==4&&v<65536)||v>0x10ffff||(v>=0xd800&&v<=0xdfff)){
                out.append('\uFFFD');i++;
            }else{out.appendCodePoint(v);i+=n;}
        }
    }
    private static boolean bytePiece(Token t){return t.id>0&&t.id<257;}
    static String text(List<Token> tokens,int from,int end){
        StringBuilder raw=new StringBuilder(),s=new StringBuilder();
        for(int i=from;i<end;){
            Token token=tokens.get(i++);
            if(bytePiece(token)){
                int first=i-1;
                while(i<end&&bytePiece(tokens.get(i)))i++;
                appendBytes(tokens,first,i,raw);
            }else raw.append(token.id==0?" ⁇ ":token.piece.replace('▁',' '));
        }
        int stop=0;
        for(int i=0;i<raw.length();i++){
            char c=raw.charAt(i);
            boolean space=Character.isWhitespace(c)||Character.isSpaceChar(c)||c==0x85;
            if(space&&(s.length()==0||i+1<raw.length()&&PUNCT.indexOf(raw.charAt(i+1))>=0))continue;
            s.append(c);
            if(!space)stop=s.length();
        }
        return s.substring(0,stop);
    }

    interface Progress {void window(int samples)throws InterruptedException;}
    public synchronized Result transcribe(float[] pcm)throws OrtException,IOException,InterruptedException{
        return transcribe(pcm,null);
    }
    synchronized Result transcribe(float[] pcm,Progress progress)throws OrtException,IOException,InterruptedException{
        check();
        if(encoder==null)throw new IllegalStateException("Haas recognizer closed");
        List<Token> tokens=new ArrayList<>();
        StringBuilder text=new StringBuilder();
        for(int a=0;a<pcm.length;){
            int b=HaasMel.cut(pcm,a);
            if(b-a>=2*HaasMel.HOP){
                int first=tokens.size();
                float[] feat=mel.features(pcm,a,b);
                check();
                FloatBuffer projected=encode(feat);
                new HaasBeam().decode(env,step,joint,pieces,projected,a,b,tokens);
                text.append(text(tokens,first,tokens.size()));
            }
            a=b;
            if(progress!=null)progress.window(a);
        }
        check();
        return new Result(text.toString(),tokens);
    }
}
