package app.hibiki;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** Anticipate direct prompts only. Keep Java's original per-cue review and commit path. */
final class MtLookahead {
    static void prepare(NativeMt engine, List<Cue> cues, int index,
                        boolean english, Map<String,String> cache) throws InterruptedException {
        if (index+1>=cues.size()) return;
        String[] sources=new String[4];
        int count=0;
        for(int i=index;i<cues.size()&&i<index+8&&count<4;i++){
            String raw=cues.get(i).text;
            String s=english?raw:Phrases.forTranslation(raw);
            if(cache.containsKey(s))continue;
            int j=0;
            while(j<count&&!s.equals(sources[j]))j++;
            if(j==count)sources[count++]=s;
        }
        if(count>1)engine.prefetch(Arrays.copyOf(sources,count),english);
    }
}
