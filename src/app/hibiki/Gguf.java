package app.hibiki;

import java.io.*;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** A bounded header reader. Never execute chat templates or load libraries from the file. */
final class Gguf {
    static final long MAX=8L<<30;
    private static final int[] WIDTH={1,1,2,2,4,4,4,1,0,0,8,8,8};
    enum Family {
        HY("Hy-MT","<｜hy_begin▁of▁sentence｜>","<｜hy_User｜>","<｜hy_Assistant｜>"),
        QWEN("Qwen 2 / 2.5","<|im_start|>","<|im_end|>"),
        QWEN3("Qwen 3","<|im_start|>","<|im_end|>"),
        GEMMA("Gemma","<bos>","<start_of_turn>","<end_of_turn>"),
        LLAMA("Llama 3","<|begin_of_text|>","<|start_header_id|>","<|end_header_id|>","<|eot_id|>");
        final String label;
        final String[] tokens;
        Family(String name,String... controls){label=name;tokens=controls;}
        String prompt(String request){
            switch(this){
                case HY:return tokens[0]+tokens[1]+request+tokens[2];
                case GEMMA:return "<bos><start_of_turn>user\n"+request+"<end_of_turn>\n<start_of_turn>model\n";
                case LLAMA:return "<|begin_of_text|><|start_header_id|>user<|end_header_id|>\n\n"+request
                    +"<|eot_id|><|start_header_id|>assistant<|end_header_id|>\n\n";
                default:return "<|im_start|>user\n"+request+"<|im_end|>\n<|im_start|>assistant\n"
                    +(this==QWEN3?"<think>\n\n</think>\n\n":"");
            }
        }
    }
    private static final Set<String> CONTROL=new HashSet<>();
    static {for(Family family:Family.values())Collections.addAll(CONTROL,family.tokens);}
    private final ByteBuffer b;
    private final Set<String> markers=new HashSet<>();
    private Gguf(ByteBuffer in){b=in.order(ByteOrder.LITTLE_ENDIAN);}
    static Family inspect(File file)throws IOException {
        try(FileInputStream in=new FileInputStream(file)){
            FileChannel channel=in.getChannel();
            long size=channel.size();
            if(size<4096||size>MAX)throw new IOException("请选择完整的单文件 GGUF，最大 8 GiB。");
            return new Gguf(channel.map(FileChannel.MapMode.READ_ONLY,0,Math.min(size,128L<<20))).read(size);
        }catch(IllegalArgumentException|BufferUnderflowException e){throw invalid();}
    }
    private static IOException invalid(){return new IOException("GGUF 不完整，或模型格式不兼容。");}
    private static int bounded(long v,int max)throws IOException{
        if(v<0||v>max)throw invalid();
        return (int)v;
    }
    private void skip(int n)throws IOException{
        if(n<0||n>b.remaining())throw invalid();
        b.position(b.position()+n);
    }
    private String string(int limit)throws IOException{
        int n=bounded(b.getLong(),limit);
        byte[] bytes=new byte[n];b.get(bytes);
        return new String(bytes,StandardCharsets.UTF_8);
    }
    private void skipValue(int type,boolean vocab)throws IOException{
        if(type==8){skip(bounded(b.getLong(),16<<20));return;}
        if(type!=9){skip(WIDTH[bounded(type,12)]);return;}
        int sub=bounded(b.getInt(),12);
        int n=bounded(b.getLong(),vocab?524288:2000000);
        if(sub==9||vocab&&sub!=8)throw invalid();
        if(sub!=8){skip(n*WIDTH[sub]);return;}
        for(int j=0;j<n;j++){
            int len=bounded(b.getLong(),1<<20);
            if(vocab&&len>=4&&len<80&&b.remaining()>=len&&b.get(b.position())=='<'){
                byte[] t=new byte[len];b.get(t);
                String token=new String(t,StandardCharsets.UTF_8);
                if(CONTROL.contains(token))markers.add(token);
            }else skip(len);
        }
    }
    private Family read(long size)throws IOException{
        if(b.getInt()!=0x46554747||bounded(b.getInt(),3)<2)throw invalid();
        int tensors=bounded(b.getLong(),8192),fields=bounded(b.getLong(),4096);
        if(tensors<1||fields<1)throw invalid();
        String arch="";
        Set<String> seen=new HashSet<>();
        for(int i=0;i<fields;i++){
            String key=string(512);
            if(!seen.add(key)||key.indexOf(0)>=0)throw invalid();
            int type=b.getInt();
            if(key.equals("general.architecture")&&type==8)arch=string(64);
            else if(key.equals("general.type")&&type==8){
                if(!string(64).equals("model"))throw invalid();
            }else if(key.equals("split.count")){
                if(type!=2||b.getShort()!=1)throw new IOException("暂不支持分片模型，请选择合并后的 GGUF。");
            }else skipValue(type,key.equals("tokenizer.ggml.tokens"));
        }
        Family f;
        switch(arch){
            case "hunyuan-dense":f=Family.HY;break;
            case "qwen2":f=Family.QWEN;break;
            case "qwen3":f=Family.QWEN3;break;
            case "gemma":case "gemma2":case "gemma3":f=Family.GEMMA;break;
            case "llama":f=Family.LLAMA;break;
            default:throw new IOException("暂不支持这个模型架构。");
        }
        if(!markers.containsAll(Arrays.asList(f.tokens)))throw new IOException("缺少对话标记，请选择指令微调版模型。");
        long last=0;
        for(int i=0;i<tensors;i++){
            skip(bounded(b.getLong(),255));
            int dims=bounded(b.getInt(),4);
            if(dims==0)throw invalid();
            for(int j=0;j<dims;j++)if(bounded(b.getLong(),1<<26)==0)throw invalid();
            bounded(b.getInt(),255);
            long offset=b.getLong();
            if(offset<0||offset>=size)throw invalid();
            last=Math.max(last,offset);
        }
        if(last>=size-((b.position()+31)&~31))throw invalid();
        return f;
    }
}
