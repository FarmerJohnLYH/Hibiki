package app.hibiki;
public class ReturningUser extends android.app.Application {
    @Override public void onCreate(){
        super.onCreate();
        Privacy.prefs(this).edit().putString("version",Privacy.VERSION).apply();
    }
}
