package app.hibiki;

import ai.onnxruntime.*;
import java.io.*;
import java.nio.*;
import java.nio.file.Files;
import java.util.*;

/** Offline Zipformer2. Input is 16 kHz mono PCM in [-1,1]. */
final class EnglishAsr implements AutoCloseable {
    private final OrtEnvironment env=OrtEnvironment.getEnvironment();
    private final EnglishFbank fbank=new EnglishFbank();
    private final String[] vocab=new String[500];
    private OrtSession encoder,decoder,joiner;
    EnglishAsr(File dir)throws Exception{
        for(String line:Files.readAllLines(new File(dir,"tokens.txt").toPath())){
            int at=line.lastIndexOf(' ');
            if(at<1)continue;
            int id=Integer.parseInt(line.substring(at+1));
            if(id>=3 && id<vocab.length)vocab[id]=line.substring(0,at).replace('▁',' ');
        }
        try(OrtSession.SessionOptions o=new OrtSession.SessionOptions()){
            o.setIntraOpNumThreads(1);o.setInterOpNumThreads(1);
            o.setMemoryPatternOptimization(false);o.setCPUArenaAllocator(false);
            o.setSessionLogLevel(OrtLoggingLevel.ORT_LOGGING_LEVEL_ERROR);
            check();
            encoder=load(dir,"encoder",o);decoder=load(dir,"decoder",o);joiner=load(dir,"joiner",o);
            check();
        }catch(Exception|Error ex){try{close();}catch(OrtException e){ex.addSuppressed(e);}throw ex;}
    }
    private OrtSession load(File dir,String kind,OrtSession.SessionOptions o)throws Exception{
        check();
        return env.createSession(new File(dir,kind+"-epoch-99-avg-1.int8.onnx").getPath(),o);
    }
    private static void check()throws InterruptedException{
        if(Thread.currentThread().isInterrupted())throw new InterruptedException();
    }
    @Override public synchronized void close()throws OrtException{
        OrtSession a=encoder,b=decoder,c=joiner;encoder=decoder=joiner=null;
        try{if(a!=null)a.close();}
        finally{try{if(b!=null)b.close();}finally{if(c!=null)c.close();}}
    }
    private static final class Word {
        String text;final long start;long end;
        Word(String s,long p){text=s;start=p;end=p+120;}
    }
    private static int best(FloatBuffer scores){
        int best=0;
        for(int j=3;j<scores.capacity();j++)if(scores.get(j)>scores.get(best))best=j;
        return best;
    }
    private void window(float[] samples,int a,int b,long origin,List<Word> words)throws Exception{
        double energy=0;
        for(int i=a;i<b;i++)energy+=samples[i]*samples[i];
        if(b-a<400 || energy<1e-10*(b-a))return;
        float[] feats=fbank.features(samples,a,b);
        int frames=feats.length/80;
        FloatBuffer enc;
        try(OnnxTensor x=OnnxTensor.createTensor(env,FloatBuffer.wrap(feats),new long[]{1,frames,80});
            OnnxTensor n=OnnxTensor.createTensor(env,new long[]{frames})){
            Map<String,OnnxTensor> args=new HashMap<>();args.put("x",x);args.put("x_lens",n);
            try(OrtSession.Result r=encoder.run(args)){
                enc=((OnnxTensor)r.get(0)).getFloatBuffer();
            }
        }
        // Window-local pinned tensors. A blank frame reuses the exact decoder output.
        FloatBuffer frame=HaasAsr.floats(512),scores=HaasAsr.floats(vocab.length);
        LongBuffer labels=ByteBuffer.allocateDirect(16).order(ByteOrder.nativeOrder()).asLongBuffer();
        try(OnnxTensor y=OnnxTensor.createTensor(env,labels,new long[]{1,2});
            OnnxTensor state=OnnxTensor.createTensor(env,HaasAsr.floats(512),new long[]{1,512});
            OnnxTensor row=OnnxTensor.createTensor(env,frame,new long[]{1,512});
            OnnxTensor logits=OnnxTensor.createTensor(env,scores,new long[]{1,vocab.length})){
            Map<String,OnnxTensor> input=Collections.singletonMap("y",y);
            Map<String,OnnxTensor> history=Collections.singletonMap("decoder_out",state);
            Map<String,OnnxTensor> joint=new HashMap<>();
            joint.put("encoder_out",row);joint.put("decoder_out",state);
            Map<String,OnnxTensor> output=Collections.singletonMap("logit",logits);
            labels.put(0,-1).put(1,0);
            Word word=null;
            boolean changed=true;
            for(int t=0;enc.hasRemaining();t++){
                check();
                if(changed)decoder.run(input,history).close();
                frame.clear();
                enc.limit(enc.position()+512);
                frame.put(enc);
                enc.limit(enc.capacity());
                joiner.run(joint,output).close();
                int id=best(scores);
                changed=id>=3;
                if(!changed)continue;
                labels.put(0,labels.get(1)).put(1,id);
                String s=vocab[id];long at=origin+a/16+t*40L;
                if(s.isEmpty())continue;
                if(word==null||s.startsWith(" ")){
                    word=new Word(s.trim(),at);words.add(word);
                }else{word.text+=s;word.end=at+120;}
            }
        }
    }
    // One translation unit may span several SRT lines. Keep dependent words with their clause.
    private static final java.util.regex.Pattern LINK=java.util.regex.Pattern.compile(
        "I|HE|SHE|YOU|WE|THEY|THAT|THIS|THE|A|AN|MY|YOUR|OUR|HIS|HER|THEIR|IS|ARE|WAS|WERE|BE|TO|OF|ON|AT|WITH|WITHOUT|AND|OR|BUT|BY|FOR|NOT|AS|IN|IF|FROM");
    private static final java.util.regex.Pattern QUESTION=java.util.regex.Pattern.compile(
        "(?i)^(?:(?:am|is|are|was|were|can|could|do|does|did|will|would|should|have|has) (?:i|you|they|we|she|he|it|this|that|there|these|those) |(?:why|how|when|who|where|what) (?:are|is|was|were|do|does|did|can|could|would|will) ).*");
    private static List<Cue> group(List<Word> words,long origin,long limit){
        List<Cue> out=new ArrayList<>();long previous=origin;
        for(int i=0;i<words.size();){
            Word first=words.get(i),last=first;
            StringBuilder text=new StringBuilder();
            while(i<words.size()){
                Word next=words.get(i);
                if(text.length()>0){
                    long gap=next.start-last.end,span=next.start-first.start;
                    boolean linked=LINK.matcher(last.text).matches();
                    if(gap>=1200 || (gap>=950 && !linked) || span>12500 ||
                       text.length()+1+next.text.length()>172 ||
                       (!linked && gap>=440 && (span>8500 || text.length()>120)))break;
                    if(!linked && gap>=480 && text.length()>=10 &&
                       !next.text.matches("OF|WITH|WITHOUT|FROM|TO|AT|IN|FOR|ON"))text.append(',');
                    text.append(' ');
                }
                text.append(next.text);last=next;i++;
            }
            long start=Math.max(previous,first.start-160),end=Math.min(limit,last.end+230);
            if(i<words.size())end=Math.min(end,words.get(i).start);
            if(end>start && text.length()>0){
                String s=text.toString().toLowerCase(Locale.US).replaceAll("\\bi\\b","I");
                if(QUESTION.matcher(s).matches())s+="?";
                out.add(new Cue(start,end,Character.toUpperCase(s.charAt(0))+s.substring(1)));
                previous=end;
            }
        }
        return out;
    }
    synchronized List<Cue> recognize(float[] input,long origin)throws Exception{
        return recognize(input,origin,null);
    }
    synchronized List<Cue> recognize(float[] input,long origin,HaasAsr.Progress progress)throws Exception{
        check();
        if(encoder==null)throw new IllegalStateException("英语识别器已关闭。");
        List<Word> words=new ArrayList<>();
        if(input.length<400)return new ArrayList<>();
        int pad=Math.max(0,(16000-input.length)/2);
        float[] data=input;
        if(pad>0){data=new float[input.length+pad*2];System.arraycopy(input,0,data,pad,input.length);}
        for(int a=0;a<data.length;){
            int b=HaasMel.cut(data,a);
            window(data,a,b,origin-pad/16,words);a=b;
            if(progress!=null)progress.window(a);
        }
        return group(words,origin,origin+(input.length+15)/16L);
    }
}
