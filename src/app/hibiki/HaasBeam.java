package app.hibiki;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;

import java.io.IOException;
import java.nio.*;
import java.util.*;

import static app.hibiki.HaasAsr.*;

/**
 * Frame-synchronous TDT search. Keep at most two hypotheses and two successors
 * within 3 nats of their respective leaders. Reward labels by 0.5, never penalize blanks.
 * Prediction states live only while reachable from the current/next four frames.
 */
final class HaasBeam {
    private static final double CUT=3.0, REWARD=.5;
    private static final int ADVANCES=5; // 0..4
    private static final Set<String> PREDICT=new LinkedHashSet<>(Arrays.asList(
        "decoder_projected","next_decoder_state"));


    // A prefix pending evaluation references a materialized parent, never a chain of states.
    private static final class Node {
        final int id;
        Node parent;
        OrtSession.Result state;
        int mark;
        Node(Node prefix,int token){parent=prefix;id=token;}
    }
    private static final class Trace {
        final Trace before;
        final Token token;
        Trace(Trace before,Token token){this.before=before;this.token=token;}
    }
    private static final class Path {
        final String key; // One BMP code unit per label ID, excluding the initial blank.
        final Node node;
        double mass,viterbi;
        Trace trace;
        Path(String key,Node node,double mass,double viterbi,Trace trace){
            this.key=key;this.node=node;this.mass=mass;this.viterbi=viterbi;this.trace=trace;
        }
    }
    private static final Comparator<Path> RANK=(a,b)->Double.compare(b.mass,a.mass);
    private final List<Map<String,Path>> ring=new ArrayList<>(ADVANCES);
    private final List<Node> live=new ArrayList<>();
    private int epoch;
    private void mark(Map<String,Path> paths){
        for(Path p:paths.values()){
            Node n=p.node.state==null?p.node.parent:p.node;
            if(n!=null)n.mark=epoch;
        }
    }
    private void sweep(Map<String,Path> stay){
        epoch++;
        mark(stay);
        for(Map<String,Path> m:ring)mark(m);
        for(int i=live.size()-1;i>=0;i--){
            Node n=live.get(i);
            if(n.mark!=epoch){n.state.close();n.state=null;live.remove(i);}
        }
    }
    private static void merge(Map<String,Path> paths,Path src,Token token,double score){
        String key=token==null?src.key:src.key+(char)token.id;
        Path prior=paths.get(key);
        double mass=src.mass+score,viterbi=src.viterbi+score;
        if(prior!=null){
            prior.mass=Math.max(prior.mass,mass)+Math.log1p(Math.exp(-Math.abs(prior.mass-mass)));
            if(prior.viterbi>=viterbi)return;
        }
        // Sum probabilities for text ranking. Keep the strongest actual alignment for timing.
        Trace trace=token==null?src.trace:new Trace(src.trace,token);
        if(prior==null){
            Node next=token==null?src.node:new Node(src.node,token.id);
            paths.put(key,new Path(key,next,mass,viterbi,trace));
        }else{prior.trace=trace;prior.viterbi=viterbi;}
    }
    private final int[] ids=new int[3];
    private final double[] probs=new double[3];
    private void rank(FloatBuffer logits)throws IOException{
        if(logits.remaining()!=BLANK+1)throw new IOException("Invalid Haas logits");
        int k=0,j=1;
        if(logits.get(j)>logits.get(k)){k=1;j=0;}
        for(int i=2;i<BLANK;i++){
            float v=logits.get(i);
            if(v>logits.get(k)){j=k;k=i;}
            else if(v>logits.get(j))j=i;
        }
        float best=Math.max(logits.get(k),logits.get(BLANK));
        double sum=0;
        for(int i=0;i<=BLANK;i++)sum+=Math.exp(logits.get(i)-best);
        if(!(sum>=1.0))throw new IOException("Invalid Haas score");
        float logSum=(float)Math.log(sum);
        ids[0]=k;ids[1]=j;ids[2]=BLANK;
        for(int i=0;i<3;i++)probs[i]=(logits.get(ids[i])-best-logSum)+(i==2?0:REWARD);
        // Stable ordering for ties. Only the blank can move past either nonblank.
        for(int i=2;i>0&&probs[i]>probs[i-1];i--){
            int a=ids[i];ids[i]=ids[i-1];ids[i-1]=a;
            double b=probs[i];probs[i]=probs[i-1];probs[i-1]=b;
        }
    }
    void decode(OrtEnvironment env,OrtSession step,OrtSession joint,String[] pieces,
                FloatBuffer projected,int start,int end,List<Token> out)
            throws OrtException,IOException,InterruptedException{
        int frames=projected.remaining()/DIM;
        if(frames==0)return;
        for(int i=0;i<ADVANCES;i++)ring.add(new LinkedHashMap<String,Path>());
        ring.get(0).put("",new Path("",new Node(null,BLANK),0,0,null));
        IntBuffer label=ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder()).asIntBuffer();
        FloatBuffer frame=floats(DIM);
        FloatBuffer logits=floats(BLANK+1);
        IntBuffer duration=ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder()).asIntBuffer();
        FloatBuffer initial=projected.duplicate();
        initial.limit(DIM);
        try(OnnxTensor enc=OnnxTensor.createTensor(env,frame,new long[]{1,DIM});
            OnnxTensor logitOut=OnnxTensor.createTensor(env,logits,new long[]{1,BLANK+1});
            OnnxTensor durationOut=OnnxTensor.createTensor(env,duration,new long[]{1});
            OnnxTensor first=OnnxTensor.createTensor(env,initial,new long[]{1,DIM});
            OnnxTensor prev=OnnxTensor.createTensor(env,label,new long[]{1});
            OnnxTensor mode=OnnxTensor.createTensor(env,IntBuffer.wrap(new int[]{0}),new long[]{1});
            OnnxTensor empty=OnnxTensor.createTensor(env,floats(STATE),new long[]{1,STATE})){
            Map<String,OnnxTensor> pred=new HashMap<>(),score=new HashMap<>();
            pred.put("label",prev);pred.put("mode",mode);pred.put("encoded_projected",first);
            score.put("encoded_projected",enc);
            Map<String,OnnxTensor> outputs=new LinkedHashMap<>();
            outputs.put("label_logits",logitOut);outputs.put("duration",durationOut);
            for(int t=0;t<frames;t++){
                Map<String,Path> layer=ring.set(t%ADVANCES,new LinkedHashMap<String,Path>());
                if(layer.isEmpty())continue;
                projected.limit((t+1)*DIM).position(t*DIM);
                frame.clear();frame.put(projected);
                for(int r=0;r<MAX_SYMBOLS&&!layer.isEmpty();r++){
                    check();
                    Map<String,Path> stay=new LinkedHashMap<>();
                    List<Path> best=new ArrayList<>(layer.values());
                    Collections.sort(best,RANK);
                    for(int p=0;p<Math.min(2,best.size());p++){
                        Path h=best.get(p);
                        if(h.mass<best.get(0).mass-CUT)break;
                        Node n=h.node;
                        if(n.state==null){
                            label.put(0,n.id);
                            pred.put("decoder_state",n.parent==null?empty:tensor(n.parent.state,"next_decoder_state"));
                            n.state=step.run(pred,PREDICT);n.parent=null;live.add(n);
                        }
                        score.put("decoder_projected",tensor(n.state,"decoder_projected"));
                        joint.run(score,outputs).close();
                        int delta=duration.get(0);
                        if(delta<0||delta>=ADVANCES)throw new IOException("Invalid Haas duration");
                        rank(logits);
                        for(int j=0;j<2&&probs[j]>=probs[0]-CUT;j++){
                            int id=ids[j];
                            int to=Math.min(frames,t+Math.max(id==BLANK||r==MAX_SYMBOLS-1?1:0,delta));
                            int pos=(int)Math.min(end-1L,start+(long)t*STRIDE);
                            Token emit=id==BLANK?null:new Token(id,pos,delta,pieces[id]);
                            merge(to==t?stay:ring.get(to%ADVANCES),h,emit,probs[j]);
                        }
                    }
                    sweep(stay);
                    layer=stay;
                }
            }
            Path winner=null;
            for(Path h:ring.get(frames%ADVANCES).values())
                if(winner==null||h.mass>winner.mass)winner=h;
            if(winner==null)throw new IOException("No complete Haas hypothesis");
            int firstToken=out.size();
            for(Trace tr=winner.trace;tr!=null;tr=tr.before)out.add(tr.token);
            Collections.reverse(out.subList(firstToken,out.size()));
        }finally{
            for(Node n:live)n.state.close();
            live.clear();ring.clear();
        }
    }
}
