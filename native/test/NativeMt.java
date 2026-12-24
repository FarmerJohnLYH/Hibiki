package app.hibiki;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicReference;

final class NativeMt {
    static { System.loadLibrary("hibikimt"); }
    static native long open(String path, long offset, int threads, int nctx);
    static native long openExternal(String path, int threads, int nctx);
    static native byte[] generate(long handle, byte[] prompt, int maxTokens);
    static native void cancel(long handle);
    static native void close(long handle);

    static byte[] format(String text) {
        String input = "<｜hy_begin▁of▁sentence｜><｜hy_User｜>将以下文本翻译为简体中文，注意只需要输出翻译后的结果，不要额外解释：\n\n"
                     + text + "<｜hy_Assistant｜>";
        return input.getBytes(StandardCharsets.UTF_8);
    }
    static String run(long id, String text, int limit) {
        String result = new String(generate(id, format(text), limit), StandardCharsets.UTF_8);
        if (result.isEmpty() || result.contains("\ufffd")) throw new AssertionError(result);
        System.out.println(text + " -> " + result);
        return result;
    }
    static void reject(Class<?> expected, Runnable task) {
        try { task.run(); }
        catch (RuntimeException e) {
            if (!expected.isInstance(e)) throw e;
            System.out.println("Expected failure: " + e.getMessage());
            return;
        }
        throw new AssertionError("expected failure");
    }
    public static void main(String[] args) throws Exception {
        final String path = args[0];
        final long offset = args.length > 1 ? Long.parseLong(args[1]) : 0;
        int threads = args.length > 2 ? Integer.parseInt(args[2]) : 1;
        reject(IllegalStateException.class, () -> open(path, 5L, 1, 1024));
        reject(IllegalStateException.class, () -> open(path, -32L, 1, 1024));
        reject(IllegalStateException.class, () -> open("", 0, 1, 1024));
        long id = open(path, offset, threads, 1024);
        try {
            String first = run(id, "冷蔵庫にプリンがあるよ", 50);
            if (!first.contains("布丁")) throw new AssertionError(first);
            String second = run(id, "猫が好きです。", 50);
            if (!second.contains("猫")) throw new AssertionError(second);
            if (!first.equals(run(id, "冷蔵庫にプリンがあるよ", 50))) throw new AssertionError("prefix");
            if (!first.equals(run(id, "冷蔵庫にプリンがあるよ", 50))) throw new AssertionError("repeat");
            reject(IllegalStateException.class, () -> generate(id, new byte[0], 50));
            reject(IllegalStateException.class, () -> generate(id, format("猫"), 1024));
            reject(IllegalStateException.class, () -> generate(id, format("猫が好きです。"), 1));
            if (!second.equals(run(id, "猫が好きです。", 50))) throw new AssertionError("recovery");
            final AtomicReference<Throwable> failure = new AtomicReference<>();
            Thread worker = new Thread(() -> {
                try {
                    generate(id, format("明日の夜は一緒にレストランへ食事に行きませんか？"), 100);
                    failure.set(new AssertionError("expected cancellation"));
                } catch (CancellationException e) { System.out.println("Cancelled in-flight request"); }
                  catch (Throwable e) { failure.set(e); }
            });
            worker.start();
            Thread.sleep(30);
            cancel(id);
            worker.join();
            if (failure.get() != null) throw new AssertionError(failure.get());
            reject(CancellationException.class, () -> generate(id, format("猫"), 50));
        } finally { close(id); }
        close(id);
        cancel(id);
        reject(IllegalStateException.class, () -> generate(id, format("猫"), 50));
        System.out.println("PASS");
    }
}
