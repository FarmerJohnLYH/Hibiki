package app.hibiki;

import java.io.*;
import java.nio.file.*;
import java.util.Arrays;

/** Pass the app's assets/asr directory. Requires 700 MB scratch space in java.io.tmpdir. */
public final class StorageTest {
    private static int opens;
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }
    private static void fail(File parent, HaasFiles.Source source, String contains) throws Exception {
        try {
            HaasFiles.install(parent, source);
            throw new AssertionError("Unexpected installation");
        } catch (IOException expected) {
            check(expected.getMessage().contains(contains));
        }
        check(parent.list().length == 0);
    }
    private static void erase(Path file) throws Exception {
        if (Files.isDirectory(file, LinkOption.NOFOLLOW_LINKS)) {
            try (DirectoryStream<Path> children=Files.newDirectoryStream(file)) {
                for (Path path:children) erase(path);
            }
        }
        Files.deleteIfExists(file);
    }
    public static void main(String[] args) throws Exception {
        File sourceDir = new File(args[0]);
        File parent = Files.createTempDirectory("hibiki-store").toFile();
        File partial = new File(parent, "haas-ja-v15-int8.partial");
        HaasFiles.Source source = name -> {
            opens++;
            return new FileInputStream(new File(sourceDir,name));
        };
        try {
            fail(new File(parent.getPath()) {
                @Override public long getUsableSpace() {return 128L;}
            },source,"可用空间");
            check(opens == 0);
            fail(parent, name -> new ByteArrayInputStream(new byte[0]), "校验失败");
            fail(parent, name -> new ByteArrayInputStream(new byte[23661]), "校验失败");
            fail(parent, name -> new ByteArrayInputStream(new byte[23662]), "校验失败");
            fail(parent, name -> {throw new IOException("test I/O error");}, "存储空间");
            check(partial.mkdir());
            Files.write(new File(partial,"vocab.json").toPath(),new byte[32]);
            try {
                HaasFiles.install(parent,name -> {
                    Thread.currentThread().interrupt();
                    return new ByteArrayInputStream(new byte[8]);
                });
                throw new AssertionError("Expected cancellation");
            } catch (InterruptedException expected) {
                Thread.interrupted();
            }
            check(parent.list().length == 0);
            System.out.println("PASS low space, corrupted APK assets, read error, interruption, stale cleanup");
            long t=System.nanoTime();
            File model = HaasFiles.install(parent, source);
            check(opens == 8 && model.list().length == 8 && !partial.exists());
            System.out.println("PASS first install, ms " + (System.nanoTime()-t)/1000000);
            t=System.nanoTime();
            check(model.equals(HaasFiles.install(parent, source)) && opens == 8);
            System.out.println("PASS cached re-open, ms "+(System.nanoTime()-t)/1000000);
            File vocab = new File(model,"vocab.json");
            byte[] good = Files.readAllBytes(vocab.toPath());
            Files.write(vocab.toPath(),new byte[good.length]);
            check(vocab.setLastModified(123456000L));
            check(model.equals(HaasFiles.install(parent, source)) && opens == 16);
            check(Arrays.equals(good, Files.readAllBytes(vocab.toPath())));
            check(parent.list().length == 1 && model.list().length == 8);
            System.out.println("PASS same-length tamper detection and repair");
            Path link = new File(model,"config.json").toPath();
            Files.delete(link);
            Path target = new File(sourceDir, "config.json").toPath().toAbsolutePath();
            Files.createSymbolicLink(link,target);
            try {
                HaasFiles.verify(model);
                throw new AssertionError("Unexpected symlink accepted");
            } catch(IOException expected) {
                check(Files.isRegularFile(target));
            }
            System.out.println("PASS sibling symlink rejected");
        } finally {
            erase(parent.toPath());
        }
    }
}
