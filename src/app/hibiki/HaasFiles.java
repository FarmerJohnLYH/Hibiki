package app.hibiki;

import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;

/** Materialize one APK model at a time as an atomic, private, offline model directory. */
final class HaasFiles {

    interface Source { InputStream open(String name) throws IOException; }
    private final String name,language,noSpace;
    private final String[] files;
    private HaasFiles(String name,String language,int mb,String[] files){
        this.name=name;this.language=language;this.files=files;
        noSpace="准备"+language+"模型需要约 "+mb+" MB 可用空间，请清理后重试。";
    }
    private static final HaasFiles JA=new HaasFiles("haas-ja-v15-int8","日语",690,new String[]{
        "vocab.json 23661 156c91933e9297a962ace483cf6a82af744e973c68ed6087b9b283ea0ed5c0d0",
        "decoder_step.onnx 25046229 37b3ee9e7b6b122ec78921d335aac36974c71e1d189db7bc16bc3fc5013581ea",
        "decoder_joint.onnx 7893705 4b3e45d2570df3050f403e4394738910d6ee91c252701e2c87ff82712adfa871",
        "encoder_weights.bin 655100928 5bdc29727071800d5164282b04024703d8bda5e4eeae5b8d5db9a57f3fc9072d",
        "mel_window.f32 1600 6a66c2c694505b41b8987c4885a618e1a32612b43a4935a208a3c9c956b22d02",
        "encoder.onnx 1046376 b273cdd8d185dfcac1814fde5bf7065af3f0f98fd699ddc6eb796c31fbbd80a1",
        "config.json 829 e3ccbbed7eb0e69088bfe80bf33a5daa1784875af8fda99095614c22bcd5c7b9",
        "mel_filterbank.f32 131584 eb5cf9eb93b8038062ebc849b14ec85098abe1c915bc22262be8ad336bcf563a",
    });
    private static final HaasFiles EN=new HaasFiles("zipformer-en-20230626","英语",71,new String[]{
        "decoder-epoch-99-avg-1.int8.onnx 1307236 783cd6b23b8db8e14a43804ecf972ae96e71499cce799e334ab95c961800d797",
        "encoder-epoch-99-avg-1.int8.onnx 68778564 52a48f46c17b19a36fe3927c4d59479bb16eeb2493313ed82c4bf775c2cb8bc8",
        "joiner-epoch-99-avg-1.int8.onnx 259335 48de5d6467a2ab1e72cb5c4d828330be06524d877bc458118b6a4198ca031357",
        "tokens.txt 5048 49e3c2646595fd907228b3c6787069658f67b17377c60aeb8619c4551b2316fb",
    });
    static File english(android.content.Context context)throws IOException,InterruptedException{
        File dir=context.getNoBackupFilesDir();
        if(dir==null||!dir.isDirectory())throw new IOException("无法使用应用存储空间，请清理存储后重试。");
        return installEnglish(dir,n->context.getAssets().open("english/"+n,android.content.res.AssetManager.ACCESS_STREAMING));
    }
    static File installEnglish(File dir,Source source)throws IOException,InterruptedException{return EN.prepare(dir,source);}
    static File install(File dir,Source source)throws IOException,InterruptedException{return JA.prepare(dir,source);}
    static File verify(File dir)throws IOException,InterruptedException{return JA.validate(dir);}
    private static final HaasFiles MT=new HaasFiles("hy3-18b","翻译",1350,new String[]{
        "model.gguf 1348432160 bae6e591103654ff43ef0de7d1492f6e6df1f955505f6bb2cc52e86fc399a942"
    });
    static HaasFiles pack(int index){return index==0?JA:index==1?EN:MT;}
    boolean ready(android.content.Context c){
        try{inspect(new File(c.getNoBackupFilesDir(),name));return true;}
        catch(Exception e){return false;}
    }
    static void installTranslation(File root,File part)throws Exception{
        try(InputStream in=new FileInputStream(part)){
            checkFile(in,null,MT.files[0].split(" "),new byte[262144]);
        }
        HaasAsr.check();
        File dir=new File(root,MT.name);
        Files.createDirectories(dir.toPath());
        Files.move(part.toPath(),new File(dir,"model.gguf").toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
    }
    static File translation(android.content.Context c)throws IOException{
        try{
            return new File(MT.prepare(c.getNoBackupFilesDir(),n->{throw new IOException(DAMAGED);}),"model.gguf");
        }catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException(e);}
    }
    void ingest(File root,InputStream stream)throws Exception{
        if(this==MT){prepare(root,n->stream);return;}
        try(java.util.zip.ZipInputStream zip=new java.util.zip.ZipInputStream(new BufferedInputStream(stream,262144))){
            prepare(root,n->{
                java.util.zip.ZipEntry e=zip.getNextEntry();
                if(e==null||!n.equals(e.getName()))throw new IOException(DAMAGED);
                return new FilterInputStream(zip){public void close(){}};
            });
        }
    }
    private static final String DAMAGED = "模型校验失败，请确认模型类型和文件完整性。";
    private File verified;
    private String[] stamps;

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

    private String[] inspect(File root) throws IOException {
        if (!Files.isDirectory(root.toPath(), LinkOption.NOFOLLOW_LINKS)) throw new IOException(DAMAGED);
        String[] result = new String[files.length];
        for (int i = 0; i < files.length; i++) {
            String[] spec = files[i].split(" ");
            BasicFileAttributes a = Files.readAttributes(new File(root, spec[0]).toPath(),
                    BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (!a.isRegularFile() || a.size() != Long.parseLong(spec[1])) throw new IOException(DAMAGED);
            result[i] = a.fileKey() + ":" + a.lastModifiedTime();
        }
        return result;
    }

    private File validate(File root) throws IOException, InterruptedException {
        inspect(root);
        byte[] buffer = new byte[256 * 1024];
        for (String item : files) {
            String[] spec = item.split(" ");
            try (InputStream in = new FileInputStream(new File(root, spec[0]))) {
                checkFile(in, null, spec, buffer);
            }
        }
        return root;
    }

    // Only remove known private files. Never descend into a link or arbitrary nested directory.
    private void clear(File root) throws IOException {
        if (Files.isDirectory(root.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            for (String item : files) Files.deleteIfExists(new File(root, item.split(" ")[0]).toPath());
        }
        Files.deleteIfExists(root.toPath());
    }

    private synchronized File prepare(File privateDir, Source source) throws IOException, InterruptedException {
        HaasAsr.check();
        try {
            return loadOrCopy(privateDir, source);
        } catch (IOException | SecurityException e) {
            HaasAsr.check();
            if (e instanceof IOException && (DAMAGED.equals(e.getMessage()) || noSpace.equals(e.getMessage())))
                throw (IOException)e;
            throw new IOException("无法准备"+language+"模型，请检查剩余存储空间。", e);
        }
    }


    private void verifyOnce(File dir)throws IOException, InterruptedException {
        String[] now=inspect(dir);
        if(dir.equals(verified)&&Arrays.equals(stamps,now))return;
        validate(dir);
        if(!Arrays.equals(now,inspect(dir)))throw new IOException(DAMAGED);
        verified=dir;
        stamps=now;
    }

    // Read only. Normal prepare still handles missing or invalid packs.
    static void preverifyTranslation(File root){
        synchronized(MT){
            try{MT.verifyOnce(new File(root,MT.name));}
            catch(InterruptedException e){Thread.currentThread().interrupt();}
            catch(IOException|SecurityException ignored){}
        }
    }

    private File loadOrCopy(File privateDir, Source source) throws IOException, InterruptedException {
        File dir = new File(privateDir, name);
        File tmp = new File(privateDir, name + ".partial");
        if (Files.exists(dir.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            try {
                // Only trust the unchanged app-private copy within the lifetime of this process.
                verifyOnce(dir);
                return dir;
            } catch (IOException invalid) {
                HaasAsr.check();
                verified = null;
                clear(dir);
            }
        }
        clear(tmp);
        long total = 0;
        for (String item : files) total += Long.parseLong(item.split(" ")[1]);
        if (privateDir.getUsableSpace() < total) throw new IOException(noSpace);
        Files.createDirectory(tmp.toPath());
        boolean installed = false;
        try {
            byte[] buffer = new byte[256 * 1024];
            for (String item : files) {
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
