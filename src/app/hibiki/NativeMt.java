package app.hibiki;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.CancellationException;
import java.util.regex.Pattern;

/** One local Hy-MT3 session per job. Only a common token prefix is cached. */
public final class NativeMt implements Mt {
    static { System.loadLibrary("hibikimt"); }
    private static native long open(String path,long offset,int threads,int nCtx);
    private static native byte[] generate(long handle,byte[] formattedPrompt,int maxTokens);
    private static native void close(long handle);
    private static native void cancel(long handle);
    private static native long openExternal(String path,int threads,int nCtx);
    private final Gguf.Family family;
    private final boolean builtin;
    private volatile long handle;
    NativeMt(String path,Gguf.Family family,int threads){
        this.family=family;builtin=false;
        handle=openExternal(path,threads,1024);
        if(handle==0)throw new IllegalStateException("MT initialization");
    }
    public NativeMt(String file,long offset,int threads){
        family=Gguf.Family.HY;builtin=true;
        handle=open(file,offset,threads,1024);
        if (handle==0) throw new IllegalStateException("MT initialization");
    }
    @Override public synchronized void close(){
        long id=handle;handle=0;
        if(id!=0)close(id);
    }
    public void cancel(){long id=handle;if(id!=0)cancel(id);}
    private static final String DIRECT="将以下文本翻译为简体中文，注意只需要输出翻译后的结果，不要额外解释：\n\n";
    private static final String RETRY="请将以下日语对白翻译为自然的简体中文，用于影视字幕，注意只输出译文，不要额外解释：\n\n";
    private static final Pattern REPEAT=Pattern.compile("(.{3,35}?)\\1{3,}");
    private static final Pattern KANA=Pattern.compile("[ぁ-ゖァ-ヺ]{3,}");
    private static final Pattern INVALID=Pattern.compile("(?i)(<｜hy_|^(译文|翻译结果|中文翻译|简体中文)[:：]|�|-->[^ ]*|[\\p{Cc}&&[^\\r\\n\\t]])");
    private static String safe(String s){
        return s.replace("<","＜").replaceAll("[\\p{Cc}\\p{Z}]+"," ").trim();
    }
    /** Quality checks are independent of JNI, so a cached direct translation can be audited offline. */
    static final class Review {
        private static final String ACCURATE="将以下日语对白准确翻译为简体中文，忠实保留原文的否定、人物关系、专名和数字。只输出流畅的字幕译文：\n\n";
        private static final String NEGATIVE="请将下列日语翻译为简体中文，保留否定的原意，只输出字幕译文：\n\n";
        private static final String NUMERIC="将以下日语对白准确翻译为简体中文，保留所有阿拉伯数字和单位，只输出译文：\n\n";
        private static final Pattern NUM=Pattern.compile("[0-9]+(?:[.][0-9]+)?");
        private static final Pattern DENIAL=Pattern.compile("^(?:ううん|いいえ|違う(?:よ|んだ)|ちがう(?:よ|んだ))[。！!.]*$");
        private static final Pattern NEG_JA=Pattern.compile(
            "(?:じゃ(?:ない|なかった)|では(?:ない|ありません)|(?:し|せ|め|け|げ|れ|べ|か|わ|ら|た|ま|さ|い|てい|でい)な(?:い|かった)|ません(?:でした)?)(?:で(?:ください|下さい)?|ぞ|よ|ね|んだ|です)?[！!。.]*$");
        // Japanese uses negative morphology for probability, obligation and "only".
        private static final Pattern INDIRECT=Pattern.compile(
            "かも(?:し|知)れ|(?:なきゃ|なくちゃ|なければ|ないと)(?:いけ|なら)|しか|わけ(?:で|じゃ)|(?:て|で)もらえませんか|はずがな");
        private static final Pattern QUOTED=Pattern.compile("な(?:い|かった)(?:と(?:は|も)?|って)(?:言|い)(?:って|わ)(?:い)?な(?:い|かった)");
        private static final Pattern NEG_ZH=Pattern.compile("[不没别無无勿甭莫未非]|禁止|免了|算了");
        private static final Pattern POLITE=Pattern.compile("(?:伺っ|お聞きし|拝見し|お借りし|させ)ても(?:いい|よろしい|宜しい)ですか");
        private static final Pattern IMPERATIVE=Pattern.compile("请您|请你|麻烦您|麻烦你");
        private static final Pattern BREAK=Pattern.compile("^(?:(?:ちょっと)?(?:待って|聞いて|見て|やめて|止めて|助けて)(?:よ|ください|下さい)?(?=まだ|もう|今から|これ|この|あれ|そっち|危な)|先に[^、。！？!? ]{1,8}てて(?=[一-龯]))");
        private static final Pattern SHORT_COMMAND=Pattern.compile("^(?:请|先|等|停|慢|住|听|看|别|救|帮|不要)");
        private static String digits(String text){
            return java.text.Normalizer.normalize(text,java.text.Normalizer.Form.NFKC)
                .replaceAll("(?<=[0-9]),(?=[0-9]{3}(?![0-9]))","");
        }
        // Only request a second pass. Written numbers can be correct even if this check flags them.
        private static boolean missingNumber(String jp,String zh){
            java.util.regex.Matcher src=NUM.matcher(digits(jp));
            if(!src.find())return false;
            java.util.List<String> present=new java.util.ArrayList<>();
            java.util.regex.Matcher dst=NUM.matcher(digits(zh));
            while(dst.find())present.add(dst.group());
            do{if(!present.remove(src.group()))return true;}while(src.find());
            return false;
        }
        private static int negatives(String zh){
            int n=0;java.util.regex.Matcher m=NEG_ZH.matcher(zh);
            while(m.find())n++;
            return n;
        }
        private static final int NUMBER=1, NEG=2, ROLE=4, QUOTE=8, PAUSE=16;
        private static int issues(String jp,String zh){
            int mask=0;
            if(missingNumber(jp,zh))mask|=NUMBER;
            if((DENIAL.matcher(jp).matches()||NEG_JA.matcher(jp).find()&&!INDIRECT.matcher(jp).find()) && negatives(zh)==0)mask|=NEG;
            if(QUOTED.matcher(jp).find())mask|=QUOTE;
            if(POLITE.matcher(jp).find()&&IMPERATIVE.matcher(zh).find())mask|=ROLE;
            if(BREAK.matcher(jp).find())mask|=PAUSE;
            return mask;
        }
        static boolean needsRetry(String jp,String zh){
            return !zh.isEmpty()&&jp.length()<=135&&issues(jp,zh)!=0;
        }
        static boolean accept(String jp,String first,String other){
            if(other.isEmpty()||other.equals(first)||other.startsWith("[日]")||other.length()>first.length()*2+6)
                return false;
            int old=issues(jp,first),now=issues(jp,other);
            if(old==0||(now&~old)!=0||other.length()*2+3<first.length())return false;
            // Do not fix a secondary issue by losing an amount, a question or an explicit negation.
            if((now&(NUMBER|NEG|ROLE))!=0)return false;
            if((jp.endsWith("？")||jp.endsWith("?")) &&
                    first.matches(".*[?？]$")&&!other.matches(".*[?？]$"))return false;
            if((old&QUOTE)!=0)return negatives(other)>=2 && other.contains("说");
            if((old&PAUSE)!=0)return SHORT_COMMAND.matcher(other).find();
            return true;
        }
        static String prompt(String jp,String first){
            int mask=issues(jp,first);
            if((mask&(NEG|QUOTE))!=0)return NEGATIVE;
            if((mask&NUMBER)!=0)return NUMERIC;
            if((mask&PAUSE)!=0)return DIRECT;
            return ACCURATE;
        }
        static String input(String jp){
            java.util.regex.Matcher m=BREAK.matcher(jp);
            return m.find()?jp.substring(0,m.end())+"、"+jp.substring(m.end()):jp;
        }
    }
    private String infer(String s,String prompt)throws InterruptedException{
        if(Thread.currentThread().isInterrupted())throw new InterruptedException();
        long id=handle;
        if(id==0)throw new CancellationException();
        byte[] text=family.prompt(prompt+s).getBytes(StandardCharsets.UTF_8);
        int cap=Math.max(44,Math.min(320,s.length()*3+22));
        try{
            String z=new String(generate(id,text,cap),StandardCharsets.UTF_8)
                .replaceAll("[\\s\\p{Z}]+"," ").trim();
            if(z.isEmpty() || z.contains("<") || INVALID.matcher(z).find() || REPEAT.matcher(z).find() ||
               z.length()>s.length()*3+12 || KANA.matcher(z).find())return "";
            return z;
        }catch(IllegalStateException e){
            if("MT token limit".equals(e.getMessage())||"MT context limit".equals(e.getMessage()))return "";
            throw e;
        }
    }
    public String translate(String text)throws InterruptedException{
        return translate(safe(text),0);
    }
    private String translate(String s,int depth)throws InterruptedException{
        if(s.isEmpty())return "";
        if(s.length()<=135){
            String out=infer(s,DIRECT);
            if(!out.isEmpty()){
                if(builtin&&Review.needsRetry(s,out)){
                    String other=infer(Review.input(s),Review.prompt(s,out));
                    if(Review.accept(s,out,other))return other;
                }
                return out;
            }
            out=infer(s,RETRY);
            if(!out.isEmpty())return out;
        }
        if(s.length()>=12&&depth<4){
            int k=s.length()/2;
            for(int i=0;i<Math.min(k-1,16);i++){
                if("、。？！?!「」 ".indexOf(s.charAt(k-i-1))>=0){ k-=i; break; }
                if("、。？！?!「」 ".indexOf(s.charAt(k+i-1))>=0){ k+=i; break; }
            }
            if(Character.isLowSurrogate(s.charAt(k)))k++;
            return translate(s.substring(0,k),depth+1)+" "+translate(s.substring(k),depth+1);
        }
        return "[日] "+s;
    }
}
