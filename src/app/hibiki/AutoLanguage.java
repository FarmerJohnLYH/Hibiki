package app.hibiki;

import android.content.Context;
import android.media.*;
import android.net.Uri;

final class AutoLanguage {
    static boolean english(Context c,Uri u,boolean fallback)throws java.io.IOException{
        boolean ja=HaasFiles.pack(0).ready(c),en=HaasFiles.pack(1).ready(c);
        Boolean tagged=null;
        MediaExtractor ex=new MediaExtractor();
        try{
            ex.setDataSource(c,u,null);
            for(int i=0;i<ex.getTrackCount();i++){
                MediaFormat f=ex.getTrackFormat(i);
                String type=f.getString(MediaFormat.KEY_MIME);
                if(type==null||!type.startsWith("audio/"))continue;
                String lang=f.getString(MediaFormat.KEY_LANGUAGE);
                if(AudioDecoder.rank(lang,false,true)<2&&AudioDecoder.rank(lang,false,false)<2)continue;
                boolean value=AudioDecoder.rank(lang,false,true)>=2;
                if(f.containsKey(MediaFormat.KEY_IS_DEFAULT)&&f.getInteger(MediaFormat.KEY_IS_DEFAULT)!=0){
                    tagged=value;break;
                }
                if(tagged==null)tagged=value;
            }
        }catch(Exception ignored){}finally{ex.release();}
        if(tagged!=null){
            if(tagged&&!en||!tagged&&!ja)throw new java.io.IOException(tagged?"请下载英语识别模型":"请下载日语识别模型");
            return tagged;
        }
        if(ja!=en)return en;
        return Language.infer(FilesIO.displayName(c,u),fallback);
    }
}
