package app.hibiki;

interface Mt extends AutoCloseable {
    String translate(String text) throws Exception;
    void cancel();
    @Override void close();
}
