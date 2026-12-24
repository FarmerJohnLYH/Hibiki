package app.hibiki;
import java.util.*;
import java.util.regex.Pattern;
/** Reassemble Japanese grammar across short ASR cuts before translating. */
public final class Phrases {
    static boolean standAlone(String s) {
        String k=s.replaceAll("[。！？!?、\\s]+$","");
        if (k.matches("(ごめん|ごめんね|すみません|ごめんなさい)[、,]?(お待たせしました|待たせちゃった|お待たせ)")) return true;
        if (k.matches("(午前|午後|朝|夜)?[一二三四五六七八九十零0-9０-９]+時(半|[一二三四五六七八九十零0-9０-９]+分)?までに(戻って|帰って)(きて|来て)(ね|ください|下さい)?")) {
            return true;
        }
        switch(k){
            case "お待たせしました":case "お待たせ":case "待たせたね":return true;
            case "お邪魔します":return true;
            case "いらっしゃいませ":return true;
            case "お久しぶりです":case "久しぶり":case "久しぶりだね":return true;
            case "どういたしまして":return true;
            case "お先に失礼します":return true;
            case "行かないで":case "いかないで":return true;
            case "また明日":return true;
            case "気をつけて":case "気を付けて":return true;
            case "お疲れ様":case "お疲れさま":case "お疲れ様です":case "お疲れさまです":case "お疲れ様でした":case "お疲れさまでした":return true;
            case "いただきます":return true;
            case "ごちそうさま":case "ごちそうさまでした":case "ご馳走様でした":return true;
            case "ただいま":return true;
            case "おかえり":case "おかえりなさい":return true;
            case "いってきます":case "行ってきます":return true;
            case "いってらっしゃい":case "行ってらっしゃい":return true;
            case "おやすみ":case "おやすみなさい":return true;
            case "ありがとう":case "ありがとうございます":case "ありがとうございました":case "どうもありがとうございます":return true;
            case "はじめまして":case "初めまして":return true;
            case "よろしくお願いします":case "よろしくお願いいたします":return true;
            default:return false;
        }
    }
    // Closed syntactic patterns. Never convert an unmatched predicate in a longer sentence.
    static boolean complete(String s) {
        return s.matches(".*(ました|ましたか|ます|ますか|ません|ませんか|でした|でしたか|です|ですか|でしょう|ください|下さい|ましょう|だろう|だった|だよ|だね|だよね|ない|よね|だな|んだ|だって|かな|[。！？?!])$");
    }
    // Never fold a standalone answer into the question or into the following speaker's sentence.
    private static final Pattern REPLY = Pattern.compile(
        "(?:(?:うん|はい|ええ|いいえ|ううん|いや|うーん|そう|そうだね|そうです|そうですね|わかった|わかりました|だめ|ダメ|無理|違う|待って|やめて|やめろ|やだ|嫌だ)[、，, ]*)+[。！？!?]*");
    private static final Pattern FILLER = Pattern.compile("^(うん|はい)(?:[、，, ]*\\1){2,}([。]*)$");
    private static final Pattern CONTINUATION = Pattern.compile(
        "(?:か|ね|よ|のに|けど|けれども|ません|でした|なかった|ない|なくて|なくちゃ)[。！？!?]*");
    private static final Pattern LINK = Pattern.compile(
        ".*(?:て|で|た|だ|じゃ|では|し|く|てい|なく|かも|とは|って|なければ|なきゃ|から|ばかり|はず|つもり|もの|こと|です|ます|でした|ました)$");

    static String forTranslation(String original) {
        // Keep the acknowledgment and its emphasis. Do not remove replies, negations or repeated commands.
        return FILLER.matcher(original).replaceFirst("$1、$1$2");
    }

    private static boolean related(Cue a, Cue b) {
        long gap=b.startMs-a.endMs;
        if(gap>490 || b.endMs-a.startMs>15600 || a.text.length()+b.text.length()>82)return false;
        if(REPLY.matcher(a.text).matches() || REPLY.matcher(b.text).matches())return false;
        if(standAlone(a.text) || standAlone(b.text))return false;
        if(!complete(a.text))return true;
        return gap<=180 && CONTINUATION.matcher(b.text).matches() && LINK.matcher(a.text).matches();
    }
    public static List<Cue> join(List<Cue> cues) {
        List<Cue> out=new ArrayList<>();
        for(Cue b:cues){
            if(b.text.isEmpty())continue;
            int k=out.size()-1;
            if(k>=0 && related(out.get(k),b)){
                Cue a=out.get(k);
                out.set(k,new Cue(a.startMs,Math.max(a.endMs,b.endMs),a.text+b.text));
            }else out.add(b);
        }
        return out;
    }
}
