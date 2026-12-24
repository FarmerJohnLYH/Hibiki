package app.hibiki;

import net.sourceforge.jaad.aac.Decoder;
import net.sourceforge.jaad.aac.SampleBuffer;
import android.media.MediaFormat;
import java.io.IOException;
import java.nio.ByteBuffer;

/** Fallback for ordinary mono/stereo AAC-LC raw access units. No container parsing. */
final class AacLc {
    private final Decoder engine;
    private final SampleBuffer output = new SampleBuffer();

    static boolean supports(byte[] asc) {
        if (asc == null || asc.length < 2 || asc.length > 64) return false;
        int profile = (asc[0] & 255) >>> 3;
        int freq = ((asc[0] & 7) << 1) | ((asc[1] & 255) >>> 7);
        int channels = (asc[1] >>> 3) & 15;
        return profile == 2 && freq <= 11 && (channels == 1 || channels == 2) && (asc[1]&7)==0;
    }

    static byte[] configuration(MediaFormat format) {
        if (!"audio/mp4a-latm".equals(format.getString(MediaFormat.KEY_MIME))
                || !format.containsKey("csd-0")) return null;
        ByteBuffer csd = format.getByteBuffer("csd-0");
        if (csd == null || csd.remaining() < 2 || csd.remaining() > 64) return null;
        byte[] copy = new byte[csd.remaining()];
        csd.duplicate().get(copy);
        return supports(copy) ? copy : null;
    }

    AacLc(byte[] asc) throws IOException {
        if (!supports(asc)) throw new IOException("备用解码器仅支持普通单声道或双声道 AAC-LC。");
        try {
            engine = new Decoder(asc);
            output.setBigEndian(false);
        } catch (RuntimeException | IOException e) {
            throw new IOException("无法解析 AAC 音轨配置。",e);
        }
    }

    void feed(byte[] frame, long ptsUs, AudioDecoder.Timeline timeline) throws Exception {
        if (frame == null || frame.length == 0 || frame.length > 65536)
            throw new IOException("AAC 音频帧长度异常。");
        try {
            engine.decodeFrame(frame, output);
        } catch (RuntimeException | IOException e) {
            throw new IOException("无法读取 AAC 帧，请确认视频完整。",e);
        }
        if (output.getBitsPerSample() != 16 || output.getChannels()<1 || output.getChannels()>2
                || output.getData().length == 0) throw new IOException("AAC 音频帧不完整。");
        timeline.configure(output.getSampleRate(), output.getChannels(), 2, 0);
        timeline.accept(ByteBuffer.wrap(output.getData()), ptsUs);
    }
}
