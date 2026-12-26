package app.hibiki;
import java.io.*;
import java.util.*;
import java.util.regex.*;

final class SrtInput {
    private static final String TIME="(\\d{1,3}):([0-5]\\d):([0-5]\\d)[,.](\\d{3})";
    private static final Pattern RANGE=Pattern.compile(TIME+"\\s*-->\\s*"+TIME);
    private static long ms(Matcher m,int i){
        return Long.parseLong(m.group(i))*3600000+Long.parseLong(m.group(i+1))*60000+
            Long.parseLong(m.group(i+2))*1000+Long.parseLong(m.group(i+3));
    }
    static List<Cue> read(InputStream in)throws IOException{
        if(in==null)throw new IOException("无法读取字幕");
        try(BufferedReader r=new BufferedReader(new InputStreamReader(in,java.nio.charset.StandardCharsets.UTF_8.newDecoder()))){
            List<Cue> items=new ArrayList<>();
            int left=4000000;
            StringBuilder block=new StringBuilder();
            for(int c;(c=r.read())!=-1;){
                if(--left<0)throw new IOException("字幕文件过大");
                if(c!='\r'&&c!=0xfeff)block.append((char)c);
            }
            if(block.toString().trim().isEmpty())throw new IOException("字幕为空");
            for(String part:block.toString().trim().split("\\n[ \\t]*\\n+")){
                String[] lines=part.trim().split("\\n",3);
                if(lines.length!=3||!lines[0].trim().matches("[0-9]+"))throw new IOException("请选择标准 UTF-8 SRT 字幕");
                Matcher m=RANGE.matcher(lines[1].trim());
                if(!m.matches()||ms(m,5)<=ms(m,1)||lines[2].length()>2048||items.size()>=30000)
                    throw new IOException("字幕时间或长度异常");
                items.add(new Cue(ms(m,1),ms(m,5),lines[2].replace('\n',' ')));
            }
            return items;
        }
    }
    static String output(String srt){return srt.substring(0,srt.length()-4)+".zh.srt";}
    static String write(List<Cue> items){
        StringBuilder out=new StringBuilder();
        int i=0;
        for(Cue c:items)out.append(++i).append("\r\n").append(time(c.startMs)).append(" --> ").append(time(c.endMs)).append("\r\n").append(c.text).append("\r\n\r\n");
        return out.toString();
    }
    private static String time(long t){
        return String.format(Locale.ROOT,"%02d:%02d:%02d,%03d",t/3600000,t/60000%60,t/1000%60,t%1000);
    }
}
