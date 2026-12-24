package app.hibiki;

import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;

/** Materialize the APK's eight signed assets as an atomic, private, offline model directory. */
final class HaasFiles {
    private HaasFiles() {}
    interface Source { InputStream open(String name) throws IOException; }
    private static final String NAME = "haas-ja-v15-int8";
    private static final String[] FILES = {
        "vocab.json 23661 156c91933e9297a962ace483cf6a82af744e973c68ed6087b9b283ea0ed5c0d0",
        "decoder_step.onnx 25046229 37b3ee9e7b6b122ec78921d335aac36974c71e1d189db7bc16bc3fc5013581ea",
        "decoder_joint.onnx 7893705 4b3e45d2570df3050f403e4394738910d6ee91c252701e2c87ff82712adfa871",
        "encoder_weights.bin 655100928 5bdc29727071800d5164282b04024703d8bda5e4eeae5b8d5db9a57f3fc9072d",
        "mel_window.f32 1600 6a66c2c694505b41b8987c4885a618e1a32612b43a4935a208a3c9c956b22d02",
        "encoder.onnx 1046376 b273cdd8d185dfcac1814fde5bf7065af3f0f98fd699ddc6eb796c31fbbd80a1",
        "config.json 829 e3ccbbed7eb0e69088bfe80bf33a5daa1784875af8fda99095614c22bcd5c7b9",
        "mel_filterbank.f32 131584 eb5cf9eb93b8038062ebc849b14ec85098abe1c915bc22262be8ad336bcf563a",
    };

    private static final String DAMAGED = "内置日语模型校验失败，请重新安装映译。";
    private static File verified;
    private static String[] stamps;

    private static void checkFile(InputStream source, FileOutputStream copy, String[] spec, byte[] buffer)
            throws IOException, InterruptedException {
        MessageDigest sha;
        try { sha = MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException e) { throw new IOException(e); }
        long left = Long.parseLong(spec[1]);
        for (int n; (n = source.read(buffer)) != -1;) {
            HaasAsr.check();
            if ((left -= n) < 0) throw new IOException(DAMAGED);
            sha.update(buffer, 0, n);
            if (copy != null) copy.write(buffer, 0, n);
        }
        StringBuilder hex = new StringBuilder(64);
        for (byte b : sha.digest()) hex.append(Integer.toHexString((b & 255) + 256).substring(1));
        if (left != 0 || !spec[2].contentEquals(hex)) throw new IOException(DAMAGED);
        if (copy != null) copy.getFD().sync();
    }

    private static String[] inspect(File root) throws IOException {
        if (!Files.isDirectory(root.toPath(), LinkOption.NOFOLLOW_LINKS)) throw new IOException(DAMAGED);
        String[] result = new String[FILES.length];
        for (int i = 0; i < FILES.length; i++) {
            String[] spec = FILES[i].split(" ");
            BasicFileAttributes a = Files.readAttributes(new File(root, spec[0]).toPath(),
                    BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (!a.isRegularFile() || a.size() != Long.parseLong(spec[1])) throw new IOException(DAMAGED);
            result[i] = a.fileKey() + ":" + a.lastModifiedTime();
        }
        return result;
    }

    static File verify(File root) throws IOException, InterruptedException {
        inspect(root);
        byte[] buffer = new byte[256 * 1024];
        for (String item : FILES) {
            String[] spec = item.split(" ");
            try (InputStream in = new FileInputStream(new File(root, spec[0]))) {
                checkFile(in, null, spec, buffer);
            }
        }
        return root;
    }

    // Only remove known private files. Never descend into a link or arbitrary nested directory.
    private static void clear(File root) throws IOException {
        if (Files.isDirectory(root.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            for (String item : FILES) Files.deleteIfExists(new File(root, item.split(" ")[0]).toPath());
        }
        Files.deleteIfExists(root.toPath());
    }

    static synchronized File install(File privateDir, Source source) throws IOException, InterruptedException {
        HaasAsr.check();
        try {
            return loadOrCopy(privateDir, source);
        } catch (IOException | SecurityException e) {
            HaasAsr.check();
            if (e instanceof IOException && (DAMAGED.equals(e.getMessage()) || NO_SPACE.equals(e.getMessage())))
                throw (IOException)e;
            throw new IOException("无法准备内置日语模型，请检查剩余存储空间。", e);
        }
    }

    private static final String NO_SPACE = "准备日语模型需要约 690 MB 可用空间，请清理后重试。";

    private static File loadOrCopy(File privateDir, Source source) throws IOException, InterruptedException {
        File dir = new File(privateDir, NAME);
        File tmp = new File(privateDir, NAME + ".partial");
        if (Files.exists(dir.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            try {
                // Only trust the unchanged app-private copy within the lifetime of this process.
                String[] now = inspect(dir);
                if (!dir.equals(verified) || !Arrays.equals(stamps, now)) verify(dir);
                verified = dir;
                stamps = now;
                return dir;
            } catch (IOException invalid) {
                HaasAsr.check();
                verified = null;
                clear(dir);
            }
        }
        clear(tmp);
        long total = 0;
        for (String item : FILES) total += Long.parseLong(item.split(" ")[1]);
        if (privateDir.getUsableSpace() < total) throw new IOException(NO_SPACE);
        Files.createDirectory(tmp.toPath());
        boolean installed = false;
        try {
            byte[] buffer = new byte[256 * 1024];
            for (String item : FILES) {
                HaasAsr.check();
                String[] spec = item.split(" ");
                try (InputStream in = source.open(spec[0]);
                     FileOutputStream out = new FileOutputStream(new File(tmp, spec[0]))) {
                    checkFile(in, out, spec, buffer);
                }
            }
            String[] now = inspect(tmp);
            HaasAsr.check();
            Files.move(tmp.toPath(), dir.toPath(), StandardCopyOption.ATOMIC_MOVE);
            installed = true;
            verified = dir;
            stamps = now;
            return dir;
        } finally {
            if (!installed) {
                try { clear(tmp); } catch (IOException | SecurityException ignored) { /* Next invocation cleans stale files. */ }
            }
        }
    }
}
