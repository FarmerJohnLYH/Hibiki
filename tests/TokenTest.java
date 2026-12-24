package app.hibiki;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public class TokenTest {
    static void roundtrip(List<HaasAsr.Token> tokens,String expected)throws Exception{
        String text=HaasAsr.text(tokens,0,tokens.size());
        if(!expected.equals(text))throw new AssertionError("unexpected decoder text");
        HaasAsr.Result r=new HaasAsr.Result(text,tokens);
        java.lang.reflect.Method split=Asr.class.getDeclaredMethod("split",HaasAsr.Result.class,int.class,long.class);split.setAccessible(true);List<Cue> cs=(List<Cue>)split.invoke(null,r,320000,1200L);
        StringBuilder s=new StringBuilder();
        long last=1200;
        for(Cue c:cs){
            if(c.startMs<last||c.endMs<=c.startMs||c.endMs>21200)throw new AssertionError();
            last=c.endMs;
            s.append(c.text);
        }
        if(!text.equals(s.toString()))throw new AssertionError("text changed");
    }
    public static void main(String[] args)throws Exception{
        List<HaasAsr.Token> ts=new ArrayList<>();
        roundtrip(ts,"");
        ts.add(new HaasAsr.Token(500,100,0,"▁春"));
        for(byte b:"空𠮷".getBytes(StandardCharsets.UTF_8))
            ts.add(new HaasAsr.Token((b&255)+1,1200,0,""));
        ts.add(new HaasAsr.Token(501,3200,1,"▁、"));
        ts.add(new HaasAsr.Token(502,3200,1,"▁Tokyo"));
        ts.add(new HaasAsr.Token(503,132000,1,"▁Station"));
        roundtrip(ts,"春空𠮷、 Tokyo Station");
        ts.add(new HaasAsr.Token(0,170000,0,"<unk>"));
        ts.add(new HaasAsr.Token(0xff+1,171200,0,""));
        roundtrip(ts,"春空𠮷、 Tokyo Station ⁇ �");
        System.out.println("empty, UTF-8, invalid byte, equal timestamp, spaces, punctuation and offset OK");
    }
}
