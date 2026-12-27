package app.hibiki;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.CancellationException;
import java.util.regex.Pattern;

/** One local Hy-MT3 session per job. Bounded lookahead never bypasses Java review. */
public final class NativeMt implements Mt {
    static { System.loadLibrary("hibikimt"); }
    private static native long open(String path,long offset,int threads,int nCtx);
    private static native byte[] generate(long handle,byte[] formattedPrompt,int maxTokens);
    private static native void generateBatch(long handle,byte[][] prompts,int[] limits);
    private static native void close(long handle);
    private static native void cancel(long handle);
    private static native long openExternal(String path,int threads,int nCtx);
    private final Gguf.Family family;
    private final boolean builtin, batch;
    private volatile long handle;
    NativeMt(String path,Gguf.Family family,int threads){
        this.family=family;builtin=false;batch=false;
        handle=openExternal(path,threads,1024);
        if(handle==0)throw new IllegalStateException("MT initialization");
    }
    public NativeMt(String file,long offset,int threads){
        family=Gguf.Family.HY;builtin=true;batch=threads>=3&&offset==0;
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
        private static final String FORBID="请将这句日语口语译为简体中文。句末是禁止命令，请用“别”或“不要”明确表达，只输出字幕译文：\n\n";
        private static final String ASK="请将这句日语疑问句准确译为简体中文，保留提问意图，直接输出字幕译文：\n\n";
        // Sentence-final な also marks observations, so avoid guessing based on inflection alone.
        private static final Pattern BAN=Pattern.compile(
            "(?:言う|行く|来る|動く|触る|見る|離す|近づく|逃げる|しゃべる|喋る|ふざける|諦める|忘れる|開ける|振り返る|させる|する|入る|出す|押す)な(?:よ|ってば)?[！!。.]*$");
        private static final Pattern OBSERVATION=Pattern.compile(
            "(?:がする|よく(?:見る|行く|来る|言う))な[。.]?$");
        private static final Pattern PROHIBITION=Pattern.compile("(?:(?<![特分区离告性])别|不要|不可|不得|禁止|不许|不能|不准|不可以|勿|休想|莫|甭|千万不)[^。！？!?，,]*[。！？!.]*$");
        private static final Pattern QUESTION=Pattern.compile("[?？][！!。]*$");
        private static final Pattern COMPANION=Pattern.compile(
            "(?:家族|両親|親|母|父|母さん|父さん|友達|友だち|友人|仲間|先生|子供|子ども|彼女|姉|妹|兄|弟|同僚|みんな|皆)と(?=ってこと[?？]$)");
        private static final Pattern HESITATION=Pattern.compile("(?:^|(?<=、))(?:えっ?と+|ええと|えーと|あの[ーぉ]*|うーんと)、(?=.)");
        private static final Pattern INSTRUCTION=Pattern.compile("こう、?(?:し|す|や|い|いう|押|回|引|使|切|動|持|書|描|折|走|見|言|曲|取|変|出)");
        // Preserve a single こう ('like this') and demonstratives that introduce an instruction.
        static String spoken(String jp){
            String clean=HESITATION.matcher(jp).replaceAll("");
            if(!INSTRUCTION.matcher(clean).find() && clean.indexOf("、こう、")>=0 &&
                    (clean.indexOf("こう")!=clean.lastIndexOf("こう")||clean.contains("、こう、なんか、"))){
                clean=clean.replace("、こう、なんか、","、").replace("、こう、","、").replaceAll("、こう[。]$","。");
            }
            java.util.regex.Matcher m=COMPANION.matcher(clean);
            if(m.find())clean=clean.substring(0,m.end())+"一緒"+clean.substring(m.end());
            return clean.length()<3?jp:clean;
        }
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
        private static final int NUMBER=1, NEG=2, ROLE=4, QUOTE=8, PAUSE=16, BAN_END=32, ASK_END=64;
        private static int issues(String jp,String zh){
            int mask=0;
            if(missingNumber(jp,zh))mask|=NUMBER;
            if((DENIAL.matcher(jp).matches()||NEG_JA.matcher(jp).find()&&!INDIRECT.matcher(jp).find()) && negatives(zh)==0)mask|=NEG;
            if(BAN.matcher(jp).find()&&!OBSERVATION.matcher(jp).find()&&!PROHIBITION.matcher(zh).find())mask|=BAN_END;
            if(QUESTION.matcher(jp).find()&&!QUESTION.matcher(zh).find())mask|=ASK_END;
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
            if((now&(NUMBER|NEG|ROLE|BAN_END|ASK_END))!=0)return false;
            if((old&QUOTE)!=0)return negatives(other)>=2 && other.contains("说");
            if((old&PAUSE)!=0)return SHORT_COMMAND.matcher(other).find();
            return true;
        }
        static String prompt(String jp,String first){
            int mask=issues(jp,first);
            if((mask&BAN_END)!=0)return FORBID;
            if((mask&ASK_END)!=0)return ASK;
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
    private static int limit(String s){return Math.max(44,Math.min(320,s.length()*3+22));}
    void prefetch(String[] sources,boolean english)throws InterruptedException{
        if(!batch || sources.length<2 || sources.length>4)return;
        if(Thread.currentThread().isInterrupted())throw new InterruptedException();
        long id=handle;
        if(id==0)throw new CancellationException();
        byte[][] prompts=new byte[sources.length][];
        int[] limits=new int[sources.length];
        int count=0;
        for(String raw:sources){
            String s=safe(raw);
            if(!english)s=Review.spoken(s);
            if(s.isEmpty()||s.length()>(english?260:135))break;
            prompts[count]=family.prompt(DIRECT+s).getBytes(StandardCharsets.UTF_8);
            limits[count++]=limit(s);
            // A review prompt changes the next exact prefix. End the group
            // here instead of decoding more text that might be discarded.
            if(english ? English.NEG.matcher(s).find() :
                    Review.issues(s,"")!=0 || Review.POLITE.matcher(s).find()) break;
        }
        if(count>=2)generateBatch(id,java.util.Arrays.copyOf(prompts,count),java.util.Arrays.copyOf(limits,count));
    }
    private String infer(String s,String prompt)throws InterruptedException{
        if(Thread.currentThread().isInterrupted())throw new InterruptedException();
        long id=handle;
        if(id==0)throw new CancellationException();
        byte[] text=family.prompt(prompt+s).getBytes(StandardCharsets.UTF_8);
        int cap=limit(s);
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
    static final class English{
        private static final String RETRY="请把下面的英语对白译为自然的简体中文，保留否定、问句和数字，只输出译文，不要附上英文或解释：\n\n";
        private static final Pattern HAN=Pattern.compile("[一-龯]");
        private static final Pattern WORDS=Pattern.compile("(?i)[a-z]+(?:[ '\u2019-]+[a-z]+){3,}");
        private static final Pattern NEG=Pattern.compile("(?i)\\b(?:never|nobody|nothing|cannot|not|no[ -]one)\\b|n['’]t\\b");
        private static final Pattern SPECIAL=Pattern.compile("(?i)\\bnot (?:just|only|until|necessarily)|n['’]t (?:forget|mind|have to|you think)|why (?:not|don['’]t)|can['’]t wait");
        static boolean untranslated(String en,String zh){
            return zh.isEmpty()||(!HAN.matcher(zh).find()&&WORDS.matcher(en).find());
        }
        static boolean lostNegative(String en,String zh){
            return NEG.matcher(en).find()&&!SPECIAL.matcher(en).find()&&Review.negatives(zh)==0;
        }
        static int cut(String s){
            int mid=s.length()/2,radius=Math.min(36,mid/2);
            int phrase=-1,word=-1;
            for(int k=mid-radius;k<=mid+radius;k++){
                if(s.charAt(k)!=' ')continue;
                if(word<0||Math.abs(k-mid)<Math.abs(word-mid))word=k;
                if(k>0&&".!?;,".indexOf(s.charAt(k-1))>=0 &&
                        (phrase<0||Math.abs(k-mid)<Math.abs(phrase-mid)))phrase=k;
            }
            return phrase>=0?phrase:word>=0?word+1:mid;
        }
    }
    public String translate(String text)throws InterruptedException{
        String s=safe(text);
        return translate(builtin?Review.spoken(s):s,0,false);
    }
    public String translateEnglish(String text)throws InterruptedException{
        return translate(safe(text),0,true);
    }
    private String translate(String s,int depth,boolean english)throws InterruptedException{
        if(s.isEmpty())return "";
        if(s.length()<=(english ? 260 : 135)){
            String out=infer(s,DIRECT);
            if(english){
                boolean missing=English.untranslated(s,out);
                if(!missing&&(!builtin||!English.lostNegative(s,out)))return out;
                String other=infer(s,English.RETRY);
                if(!English.untranslated(s,other)&&(missing||
                    !English.lostNegative(s,other)&&!Review.missingNumber(s,other)))return other;
                if(!missing)return out;
            }else if(!out.isEmpty()){
                if(builtin&&Review.needsRetry(s,out)){
                    String other=infer(Review.input(s),Review.prompt(s,out));
                    if(Review.accept(s,out,other))return other;
                }
                return out;
            }else{
                out=infer(s,RETRY);
                if(!out.isEmpty())return out;
            }
        }
        if(s.length()>=12&&depth<4){
            int k=english?English.cut(s):s.length()/2;
            if(!english)for(int i=0;i<Math.min(k-1,16);i++){
                if("、。？！?!「」 ".indexOf(s.charAt(k-i-1))>=0){ k-=i; break; }
                if("、。？！?!「」 ".indexOf(s.charAt(k+i-1))>=0){ k+=i; break; }
            }
            if(Character.isLowSurrogate(s.charAt(k)))k++;
            return translate(s.substring(0,k).trim(),depth+1,english)+" "+translate(s.substring(k).trim(),depth+1,english);
        }
        return (english?"[英] ":"[日] ")+s;
    }
}
