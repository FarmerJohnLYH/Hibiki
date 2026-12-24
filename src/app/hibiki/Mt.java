package app.hibiki;

interface Mt extends AutoCloseable {
    String translate(String text) throws Exception;
    default String translateEnglish(String text) throws Exception {return translate(text);}
    void cancel();
    @Override void close();
}
