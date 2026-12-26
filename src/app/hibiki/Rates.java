package app.hibiki;
import java.util.Locale;

final class Rates {
    static String speed(long media,long elapsed){
        return media<=0||elapsed<=0?"":String.format(Locale.ROOT," · %.2f×",media/(double)elapsed);
    }
    static String download(long bytes,long elapsed){
        return elapsed<=0?"":String.format(Locale.ROOT," · %.2f MB/s",bytes/(1000.0*elapsed));
    }
}
