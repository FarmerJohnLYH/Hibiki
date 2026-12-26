package app.hibiki;

final class Language {
    static boolean infer(String title,boolean fallback){
        String s=title.replaceFirst("(?i)\\.(mp4|mkv|avi|mov|webm|wav|mp3|srt)$","");
        if(s.matches("(?is).*(日语|日文|日本語|[ぁ-ヿ]|(?<![a-z])(?:ja|jpn|japanese)(?![a-z])).*"))return false;
        if(s.matches("(?is).*(英语|英文|英語|(?<![a-z])(?:en|eng|english)(?![a-z])).*"))return true;
        if(s.matches("(?s).*\\p{IsHan}.*"))return false;
        if(s.matches("(?s).*[A-Za-z]{2,}[ _-]+[A-Za-z]{2,}.*"))return true;
        return fallback;
    }
}
