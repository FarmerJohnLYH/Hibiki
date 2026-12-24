package app.hibiki;

import java.util.*;
/** Verify invariants for multi-cue Japanese speech before and after translation. */
public final class DialogueTest {
    static void check(boolean b){if(!b)throw new AssertionError();}
    static void join(String a,String b,long gap,int count) {
        List<Cue> x=Phrases.join(Arrays.asList(new Cue(100,800,a),new Cue(800+gap,2700,b)));
        check(x.size()==count && x.get(0).startMs==100 && x.get(count-1).endMs==2700);
        StringBuilder s=new StringBuilder();for(Cue item:x)s.append(item.text);
        check(s.toString().equals(a+b));
    }
    public static void main(String[] args){
        join("本当に必要です","か？",50,1);
        join("本当に必要です","か？",700,2);
        join("絶対に行か","ないで。",100,1);
        join("誰も来なかった","のに。",30,1);
        join("まだ間に合う","いや。",120,2);
        join("無理","明日行こう。",20,2);
        join("嫌だ！","来ないで！",0,2);
        join("大丈夫？","ううん。",0,2);
        join("今だけは","やめて！",0,2);
        check(Phrases.forTranslation("うん、うん、うん。").equals("うん、うん。"));
        check(Phrases.forTranslation("はいはいはい").equals("はい、はい"));
        for(String text:new String[]{"ううん","うん？","待って待って待って","はいはいはい、それで？","いや、いや、いや","3時じゃない。","うんうんうん？"})
            check(Phrases.forTranslation(text).equals(text));
        String s=Subtitles.srt(Arrays.asList(new Cue(0,1300,"你同意吗？"),new Cue(1330,1700,"不。")));
        check(s.contains("2\r\n") && s.contains("不。"));
        System.out.println("Dialogue boundaries and acknowledgments OK");
    }
}
