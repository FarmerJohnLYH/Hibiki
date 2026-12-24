package app.hibiki;

public final class Cue {
    public final long startMs, endMs;
    public final String text;
    public Cue(long startMs, long endMs, String text) {
        this.startMs = startMs;
        this.endMs = endMs;
        this.text = text == null ? "" : text.trim();
    }
}
