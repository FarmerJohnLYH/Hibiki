package app.hibiki;

import android.content.Context;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.SystemClock;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Locale;

/** Worker-thread decoder. Memory usage does not grow with the duration of the movie. */
public final class AudioDecoder {
    private AudioDecoder() {}
    private static final int RATE = 16000;
    private static final long WAIT_US = 10000;

    /** Mono, 16000 Hz. The array belongs to the decoder and is reused after the call. */
    public interface Sink {
        void write(float[] data, int length) throws Exception;
    }

    private static void checkCancelled() throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException("已取消解码");
    }

    public static void decode(Context ctx, Uri uri, Sink sink) throws Exception {
        decode(ctx,uri,sink,false);
    }
    public static void decode(Context ctx, Uri uri, Sink sink, boolean english) throws Exception {
        decode(ctx,uri,sink,english,0);
    }
    static void decode(Context ctx,Uri uri,Sink sink,boolean english,long offset)throws Exception{
        // Leave decoder pre-roll for seek granularity and resampler history.
        long base=Math.max(0,offset/RATE-3);
        // Only count PCM actually accepted by the caller. The resampler may
        // still hold a partial block when the platform codec service fails.
        final class Delivery implements Sink {
            long delivered, discard; boolean inSink;
            public void write(float[] buffer, int count) throws Exception {
                int skip = (int)Math.min(discard, count);
                discard -= skip;
                if (skip == count) return;
                if (skip > 0) System.arraycopy(buffer, skip, buffer, 0, count-skip);
                inSink=true;
                sink.write(buffer, count-skip);
                inSink=false;
                delivered += count-skip;
            }
        }
        Delivery delivery = new Delivery();
        delivery.discard=offset-base*RATE;
        try {
            try {
                decodeOnce(ctx, uri, delivery, true, english,base);
                if(delivery.discard!=0)throw new IOException("源音轨短于已保存进度");
            } catch (RetryableCodecFailure first) {
                checkCancelled();
                Thread.sleep(350);
                delivery.discard = offset-base*RATE+delivery.delivered;
                decodeOnce(ctx, uri, delivery, false, english,base);
                if (delivery.discard != 0) throw new IOException("备用音轨长度异常，请检查文件。");
            }
        } catch(IOException | IllegalArgumentException | IllegalStateException primary){
            if(primary.getCause() instanceof SecurityException || delivery.inSink || delivery.delivered!=0)throw primary;
            checkCancelled();
            delivery.discard=offset;
            android.content.res.AssetFileDescriptor source;
            try{
                Software.load();
                source=ctx.getContentResolver().openAssetFileDescriptor(uri,"r");
            }catch(IOException | RuntimeException | LinkageError unavailable){throw primary;}
            try(android.content.res.AssetFileDescriptor file=source){
                if(file==null)throw primary;
                Timeline timeline=new Timeline(delivery);
                Software.decode(file.getParcelFileDescriptor().getFd(),file.getStartOffset(),file.getLength(),english,timeline);
                timeline.finish();
                if(delivery.discard!=0)throw new IOException("源音轨短于已保存进度");
            }catch(LinkageError e){throw primary;}
        }
    }

    static final class Software {
        static {System.loadLibrary("hibikimedia");}
        static void load(){}
        static native void decode(int fd,long start,long length,boolean english,Timeline timeline)throws Exception;

    }

    private static final class RetryableCodecFailure extends IOException {
        RetryableCodecFailure(Exception cause) { super(cause); }
    }

    static void decodeOnce(Context ctx, Uri uri, Sink sink, boolean retry, boolean english) throws Exception {
        decodeOnce(ctx,uri,sink,retry,english,0);
    }
    private static void decodeOnce(Context ctx,Uri uri,Sink sink,boolean retry,boolean english,long base)throws Exception{
        checkCancelled();
        MediaExtractor ex = new MediaExtractor();
        try {
            try {
                ex.setDataSource(ctx, uri, null);
            } catch (SecurityException e) {
                throw new IOException("无法读取视频，请重新选择文件并授权。", e);
            } catch (IOException | IllegalArgumentException e) {
                throw new IOException("无法打开视频，请确认文件已下载，且系统支持该封装格式。", e);
            }
            int audio = -1, video = -1, best = -1;
            for (int i = 0; i < ex.getTrackCount(); i++) {
                MediaFormat format = ex.getTrackFormat(i);
                String type = format.getString(MediaFormat.KEY_MIME);
                if (type == null) continue;
                if (type.startsWith("video/") && video < 0) video = i;
                if (!type.startsWith("audio/")) continue;
                int rank = rank(format.getString(MediaFormat.KEY_LANGUAGE),
                        number(format, MediaFormat.KEY_IS_DEFAULT, 0) != 0, english);
                if (rank > best) {
                    best = rank;
                    audio = i;
                }
            }
            if (audio < 0) throw new IOException("未找到可读取的音轨，可能是无声视频或系统不支持该格式。");
            ex.selectTrack(audio);
            // Containers can have a common nonzero origin. Keep the first audio/video offset.
            if (video >= 0) ex.selectTrack(video);
            long originUs = Math.max(0, ex.getSampleTime());
            if (video >= 0) ex.unselectTrack(video);
            if(base>0){
                originUs+=base*1000000L;
                ex.seekTo(originUs,MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
            }
            MediaFormat input = ex.getTrackFormat(audio);
            String mime = input.getString(MediaFormat.KEY_MIME);
            Timeline timeline = new Timeline(sink);
            byte[] asc=retry ? null : AacLc.configuration(input);
            if ("audio/raw".equals(mime)) {
                readRaw(ex, input, timeline, originUs);
            } else if (asc != null) {
                readAac(ex,asc,timeline,originUs);
            } else {
                try {
                    readCompressed(ex, input, mime, timeline, originUs);
                } catch (IllegalStateException e) {
                    checkCancelled();
                    if (retry && (timeline.decodedFrames == 0 || AacLc.configuration(input) != null))
                        throw new RetryableCodecFailure(e);
                    throw new IOException("系统音频解码器暂不可用，请关闭其他播放器后重试。", e);
                }
            }
            timeline.finish();
        } finally {
            ex.release();
        }
    }

    static int rank(String language, boolean preferred) {
        return rank(language,preferred,false);
    }
    static int rank(String language, boolean preferred, boolean english) {
        String lang = language == null ? "" : language.trim().toLowerCase(Locale.ROOT).replace('_', '-');
        boolean ja = lang.equals("ja") || lang.equals("jpn") || lang.startsWith("ja-")
                || lang.startsWith("jpn-") || lang.equals("japanese") || lang.equals("日本語");
        boolean en = lang.equals("en") || lang.equals("eng") || lang.startsWith("en-")
                || lang.startsWith("eng-") || lang.equals("english") || lang.equals("英语");
        return ((english ? en : ja) ? 2 : 0) + (preferred ? 1 : 0);
    }

    private static int number(MediaFormat f, String key, int fallback) {
        return f.containsKey(key) ? f.getInteger(key) : fallback;
    }

    private static void checkSample(MediaExtractor ex) throws IOException {
        if ((ex.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_ENCRYPTED) != 0)
            throw new IOException("该音轨受保护，无法提取字幕。");
    }

    private static void readRaw(MediaExtractor ex, MediaFormat format, Timeline out, long origin)
            throws Exception {
        int capacity = Math.max(65536, Math.min(4 << 20,
                number(format, MediaFormat.KEY_MAX_INPUT_SIZE, 1 << 20)));
        ByteBuffer buffer = ByteBuffer.allocateDirect(capacity);
        out.configure(format);
        while (ex.getSampleTrackIndex() >= 0) {
            checkCancelled();
            checkSample(ex);
            buffer.clear();
            int length = ex.readSampleData(buffer, 0);
            if (length < 0) break;
            buffer.position(0);
            buffer.limit(length);
            out.accept(buffer, ex.getSampleTime() - origin);
            ex.advance();
        }
    }

    private static void readAac(MediaExtractor ex, byte[] asc, Timeline timeline, long origin) throws Exception {
        AacLc decoder = new AacLc(asc);
        ByteBuffer packet = ByteBuffer.allocateDirect(65536);
        while (ex.getSampleTrackIndex() >= 0) {
            checkCancelled();
            checkSample(ex);
            packet.clear();
            int n = ex.readSampleData(packet, 0);
            if (n < 0) break;
            if (n == 0 || n > packet.capacity()) throw new IOException("无法读取完整 AAC 帧。");
            byte[] data = new byte[n];
            packet.position(0);
            packet.limit(n);
            packet.get(data);
            decoder.feed(data,ex.getSampleTime()-origin,timeline);
            if (!ex.advance()) break;
        }
    }

    private static void readCompressed(MediaExtractor ex, MediaFormat input, String mime,
                                       Timeline out, long origin) throws Exception {
        MediaCodec codec;
        try {
            codec = MediaCodec.createDecoderByType(mime);
        } catch (IOException | IllegalArgumentException e) {
            if(AacLc.configuration(input)!=null)throw new IllegalStateException(e);
            throw new IOException("设备缺少 " + mime + " 解码器，请尝试 AAC 音轨。", e);
        }
        try {
            try {
                codec.configure(input, null, null, 0);
                codec.start();
            } catch (IllegalArgumentException e) {
                if(AacLc.configuration(input)!=null)throw new IllegalStateException(e);
                throw new IOException("无法启动 " + mime + " 音频解码器，请检查音轨格式。", e);
            }
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inputDone = false;
            long lastWork = SystemClock.elapsedRealtime();
            while (true) {
                checkCancelled();
                boolean fed = false;
                if (!inputDone) {
                    int index = codec.dequeueInputBuffer(WAIT_US);
                    if (index >= 0) {
                        ByteBuffer buf = codec.getInputBuffer(index);
                        if (buf == null) throw new IOException("无法获取音频输入缓冲区。");
                        buf.clear();
                        boolean available = ex.getSampleTrackIndex() >= 0;
                        if (available) checkSample(ex);
                        int size = available ? ex.readSampleData(buf, 0) : -1;
                        if (size < 0) {
                            codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            int flags = (ex.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) != 0
                                    ? MediaCodec.BUFFER_FLAG_PARTIAL_FRAME : 0;
                            codec.queueInputBuffer(index, 0, size, ex.getSampleTime(), flags);
                            ex.advance();
                        }
                        fed = true;
                    }
                }
                int index = codec.dequeueOutputBuffer(info, fed ? 0 : WAIT_US);
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    out.configure(codec.getOutputFormat());
                } else if (index >= 0) {
                    try {
                        if (info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                            if (!out.configured()) out.configure(codec.getOutputFormat());
                            ByteBuffer buf = codec.getOutputBuffer(index);
                            if (buf == null) throw new IOException("无法读取解码后的音频。");
                            buf.limit(info.offset + info.size);
                            buf.position(info.offset);
                            try {
                            out.accept(buf, info.presentationTimeUs - origin);
                        } catch (IllegalStateException sinkFailure) {
                            throw new IOException("无法处理音频数据，请重试。", sinkFailure);
                        }
                        }
                    } finally {
                        codec.releaseOutputBuffer(index, false);
                    }
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
                }
                long now = SystemClock.elapsedRealtime();
                if (fed || index != MediaCodec.INFO_TRY_AGAIN_LATER) lastWork = now;
                else if (now - lastWork > 30000) throw new IllegalStateException("音频解码超时");
            }
        } finally {
            codec.release();
        }
    }

    /** Place PCM on the media clock before filtering. Ignore sub-millisecond timestamp rounding. */
    static final class Timeline {
        private final Sink sink;
        private Resampler filter;
        private int rate, channels, encoding, bytes, center, lfe;
        private long sourceFrames, previousUs = Long.MIN_VALUE, baseUs, decodedFrames;

        Timeline(Sink sink) { this.sink = sink; }
        boolean configured() { return filter != null; }

        void configure(MediaFormat f) throws Exception {
            configure(number(f, MediaFormat.KEY_SAMPLE_RATE, 0), number(f, MediaFormat.KEY_CHANNEL_COUNT, 0),
                    number(f, MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT),
                    number(f, MediaFormat.KEY_CHANNEL_MASK, 0));
        }

        void configure(int hz, int count, int pcm, int mask) throws Exception {
            if (hz < 4000 || hz > 384000 || count < 1 || count > 32)
                throw new IOException("无法处理音频格式：" + hz + " Hz，" + count + " 声道。");
            switch (pcm) {
                case AudioFormat.ENCODING_PCM_8BIT: bytes = 1; break;
                case AudioFormat.ENCODING_PCM_16BIT: bytes = 2; break;
                case AudioFormat.ENCODING_PCM_24BIT_PACKED: bytes = 3; break;
                case AudioFormat.ENCODING_PCM_32BIT:
                case AudioFormat.ENCODING_PCM_FLOAT: bytes = 4; break;
                default: throw new IOException("解码器返回了不支持的 PCM 编码 " + pcm + "。");
            }
            if (rate != hz) {
                if (filter != null) {
                    filter.finish();
                    baseUs += Math.round(sourceFrames * 1000000.0 / rate);
                }
                filter = new Resampler(hz, sink);
                rate = hz;
                sourceFrames = 0;
            }
            channels = count;
            encoding = pcm;
            // Standard 5.1/7.1 speaker order puts dialogue on the center channel.
            if (Integer.bitCount(mask) != count)
                mask = count == 6 ? AudioFormat.CHANNEL_OUT_5POINT1
                        : count == 8 ? AudioFormat.CHANNEL_OUT_7POINT1_SURROUND : 0;
            center = channel(mask, AudioFormat.CHANNEL_OUT_FRONT_CENTER);
            lfe = channel(mask, AudioFormat.CHANNEL_OUT_LOW_FREQUENCY);
        }

        private static int channel(int mask, int bit) {
            return (mask & bit) == 0 ? -1 : Integer.bitCount(mask & (bit - 1));
        }

        void accept(ByteBuffer data, long timeUs) throws Exception {
            checkCancelled();
            data.order(ByteOrder.LITTLE_ENDIAN);
            int stride = channels * bytes;
            if (data.remaining() % stride != 0) throw new IOException("音轨中存在不完整的 PCM 采样帧。");
            int frames = data.remaining() / stride;
            if (frames == 0) return;
            long wanted = Math.round((timeUs - baseUs) * (double) rate / 1000000);
            long delta = wanted - sourceFrames;
            // Multiple decoder buffers can share the first PTS of one compressed packet.
            if (timeUs != previousUs && (sourceFrames == 0 || Math.abs(delta) > rate / 500)) {
                if (delta > 0) {
                    if (delta > 86400L * rate) throw new IOException("音轨时间戳跳变过大，请检查视频文件。");
                    filter.pad(delta);
                    sourceFrames += delta;
                } else if (delta < 0) {
                    int skip = (int) Math.min(-delta, frames);
                    data.position(data.position() + skip * stride);
                    frames -= skip;
                }
            }
            previousUs = timeUs;
            for (int i = 0; i < frames; i++) {
                float mono;
                if (channels == 1) mono = read(data);
                else if (channels == 2) mono = (read(data) + read(data)) * .5f;
                else {
                    float sum = 0;
                    int weights = 0;
                    for (int c = 0; c < channels; c++) {
                        float s = read(data);
                        int weight = c == lfe ? 0 : c == center ? 2 : 1;
                        sum += weight * s;
                        weights += weight;
                    }
                    mono = sum / weights;
                }
                filter.push(mono);
            }
            sourceFrames += frames;
            decodedFrames += frames;
        }

        private float read(ByteBuffer data) {
            switch (encoding) {
                case AudioFormat.ENCODING_PCM_8BIT: return ((data.get() & 255) - 128) / 128f;
                case AudioFormat.ENCODING_PCM_16BIT: return data.getShort() / 32768f;
                case AudioFormat.ENCODING_PCM_24BIT_PACKED:
                    return ((data.get() & 255) | ((data.get() & 255) << 8) | (data.get() << 16)) / 8388608f;
                case AudioFormat.ENCODING_PCM_32BIT: return data.getInt() / 2147483648f;
                default:
                    float v = data.getFloat();
                    return Float.isFinite(v) ? Math.max(-1f, Math.min(1f, v)) : 0;
            }
        }

        void finish() throws Exception {
            checkCancelled();
            if (decodedFrames == 0) throw new IOException("音轨为空，未能解码出声音。");
            filter.finish();
        }
    }

    /** Windowed-sinc polyphase FIR. Integer sample positions avoid accumulated drift. */
    static final class Resampler {
        private final Sink sink;
        private final int hz, half, mask;
        private final float[][] taps;
        private final float[] ring, block = new float[4096];
        private int fill, fraction;
        private long received, next;
        private static final int PHASES = 256;

        Resampler(int sampleRate, Sink target) {
            sink = target;
            hz = sampleRate;
            half = hz == RATE ? 0 : Math.max(22, (int) Math.ceil(22.0 * hz / RATE));
            int length = 2 * half + 1;
            mask = Integer.highestOneBit(length) * 2 - 1;
            ring = new float[mask + 1];
            if (half == 0) { taps = null; return; }
            // Keep speech through ~6 kHz while suppressing frequencies that would alias.
            double cutoff = Math.min(.44, 7000.0 / hz);
            taps = new float[PHASES + 1][length];
            for (int phase = 0; phase <= PHASES; phase++) {
                float[] row = taps[phase];
                double sum = 0;
                for (int i = 0; i < length; i++) {
                    double x = i - half - (double) phase / PHASES;
                    double a = Math.PI * x / half;
                    double window = Math.abs(x) >= half ? 0 : .42 + .5 * Math.cos(a) + .08 * Math.cos(2 * a);
                    double h = x == 0 ? 2 * cutoff : Math.sin(2 * Math.PI * cutoff * x) / (Math.PI * x);
                    row[i] = (float) (h * window);
                    sum += row[i];
                }
                for (int i = 0; i < length; i++) row[i] /= sum;
            }
        }

        void push(float x) throws Exception {
            if (half == 0) { emit(x); return; }
            ring[(int) received & mask] = x;
            received++;
            while (next + half < received) {
                int phase = (fraction * PHASES + RATE / 2) / RATE;
                float[] row = taps[phase];
                float y = 0;
                int start = (int) (next - half);
                for (int k = 0; k < row.length; k++) y += row[k] * ring[(start + k) & mask];
                emit(y);
                fraction += hz;
                next += fraction / RATE;
                fraction %= RATE;
            }
        }

        void pad(long count) throws Exception {
            for (long i = 0; i < count; i++) push(0);
        }

        private void emit(float x) throws Exception {
            block[fill++] = Math.max(-1f, Math.min(1f, x));
            if (fill == block.length) flush();
        }

        private void flush() throws Exception {
            checkCancelled();
            if (fill > 0) sink.write(block, fill);
            fill = 0;
        }

        void finish() throws Exception {
            pad(half);
            flush();
        }
    }
}
