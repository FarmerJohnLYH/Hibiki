package app.hibiki;
import java.nio.charset.StandardCharsets;

public final class ExternalSmoke {
    static void reject(String path) {
        NativeMt.reject(IllegalStateException.class, () -> NativeMt.openExternal(path,1,1024));
    }
    public static void main(String[] args) {
        reject("/proc/self/fd/-1");
        reject("/proc/self/fd/999999999");
        reject("/proc/self/fd/01x");
        reject("/dev/null");
        long t = System.nanoTime();
        long id = NativeMt.openExternal(args[0],1,1024);
        try {
            System.out.println("checked model loaded, ms="+(System.nanoTime()-t)/1e6);
            String result;
            if (args.length > 1 && args[1].equals("chatml")) {
                String request = "<|im_start|>user\n将下句日语翻译成简体中文，只给译文。\n猫が好きです。<|im_end|>\n<|im_start|>assistant\n";
                result = new String(NativeMt.generate(id,request.getBytes(StandardCharsets.UTF_8),32),StandardCharsets.UTF_8);
                System.out.println("ChatML: " + result);
            } else {
                result=NativeMt.run(id,"猫が好きです。",32);
            }
            if(!result.contains("猫"))throw new AssertionError(result);
            NativeMt.cancel(id);
            NativeMt.reject(java.util.concurrent.CancellationException.class, () -> NativeMt.generate(id,NativeMt.format("猫"),20));
        } finally {
            NativeMt.close(id);
            NativeMt.close(id);
        }
        System.out.println("PASS");
    }
}
