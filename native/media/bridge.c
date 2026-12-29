// FFmpeg LGPL 2.1+ bridge. Only the caller's descriptor slice is readable.
#include <jni.h>
#include <unistd.h>
#include <sys/stat.h>
#include <libavformat/avformat.h>
#include <libavcodec/avcodec.h>
#include <libswresample/swresample.h>
typedef struct { int fd; int64_t start, size, pos; } Input;
static int read_bytes(void *p,uint8_t *data,int n){
    Input *f=p;
    n=FFMIN(n,f->size-f->pos);
    ssize_t got;
    do got=pread(f->fd,data,n,f->start+f->pos); while(got<0 && errno==EINTR);
    if(got<=0)return got<0?AVERROR(errno):AVERROR_EOF;
    f->pos+=got;
    return got;
}
static int64_t seek_bytes(void *p,int64_t off,int mode){
    Input *f=p;
    mode &= ~AVSEEK_FORCE;
    if(mode==AVSEEK_SIZE)return f->size;
    int64_t base=mode==SEEK_SET?0:mode==SEEK_CUR?f->pos:mode==SEEK_END?f->size:-1;
    if(base<0 || off < -base || off>f->size-base)return AVERROR(EINVAL);
    return f->pos=base+off;
}
static int deny(AVFormatContext *s,AVIOContext **pb,const char *url,int flags,AVDictionary **opts){
    return AVERROR(EACCES);
}
JNIEXPORT void JNICALL Java_app_hibiki_AudioDecoder_00024Software_decode(
    JNIEnv *e,jclass cls,jint fd,jlong start,jlong length,jboolean english,jobject timeline){
    AVFormatContext *fmt=avformat_alloc_context();
    AVCodecContext *dec=NULL;
    AVIOContext *io=NULL;
    AVPacket *pkt=av_packet_alloc();
    AVFrame *frame=av_frame_alloc();
    SwrContext *swr=NULL;
    AVChannelLayout layout={0}, mono=AV_CHANNEL_LAYOUT_MONO;
    uint8_t *pcm=NULL;
    unsigned cap=0;
    int index=-1,best=-1,rate=0,format=-1,ok=0;
    int64_t next=0;
    const char *error="无法解码音轨，请检查文件格式或完整性";
    struct stat st;
    if(length<0 && !fstat(fd,&st) && st.st_size>=start && start>=0)length=st.st_size-start;
    Input in={fd,start,length,0};
    if(!fmt||!frame||!pkt||start<0||length<=0||start>INT64_MAX-length)goto done;
    uint8_t *buf=av_malloc(65536);
    if(!buf)goto done;
    io=avio_alloc_context(buf,65536,0,&in,read_bytes,NULL,seek_bytes);
    if(!io){av_free(buf);goto done;}
    fmt->pb=io;
    fmt->flags|=AVFMT_FLAG_CUSTOM_IO;
    fmt->io_open=deny;
    fmt->max_streams=256;
    if(avformat_open_input(&fmt,NULL,NULL,NULL)<0 || avformat_find_stream_info(fmt,NULL)<0)goto done;
    jclass parent=(*e)->FindClass(e,"app/hibiki/AudioDecoder");
    jclass tc=(*e)->GetObjectClass(e,timeline);
    if(!parent||!tc)goto done;
    jmethodID rank=(*e)->GetStaticMethodID(e,parent,"rank","(Ljava/lang/String;ZZ)I");
    jmethodID cfg=(*e)->GetMethodID(e,tc,"configure","(IIII)V");
    jmethodID accept=(*e)->GetMethodID(e,tc,"accept","(Ljava/nio/ByteBuffer;J)V");
    if(!rank||!cfg||!accept)goto done;
    for(unsigned i=0;i<fmt->nb_streams;i++){
        AVStream *s=fmt->streams[i];
        if(s->codecpar->ch_layout.nb_channels<=0 || s->codecpar->codec_type!=AVMEDIA_TYPE_AUDIO || !avcodec_find_decoder(s->codecpar->codec_id))continue;
        AVDictionaryEntry *tag=av_dict_get(s->metadata,"language",NULL,0);
        char lang[24]={0};
        if(tag)for(int k=0;k<23 && tag->value[k]>0 && (unsigned char)tag->value[k]<128;k++)lang[k]=tag->value[k];
        jstring name=(*e)->NewStringUTF(e,lang);
        if(!name)goto done;
        int score=(*e)->CallStaticIntMethod(e,parent,rank,name,!!(s->disposition&AV_DISPOSITION_DEFAULT),english);
        (*e)->DeleteLocalRef(e,name);
        if((*e)->ExceptionCheck(e))goto done;
        if(score>best){best=score;index=i;}
    }
    if(index<0){error="未找到可解码的音轨";goto done;}
    AVStream *stream=fmt->streams[index];
    const AVCodec *codec=avcodec_find_decoder(stream->codecpar->codec_id);
    dec=avcodec_alloc_context3(codec);
    if(!dec || avcodec_parameters_to_context(dec,stream->codecpar)<0)goto done;
    dec->pkt_timebase=stream->time_base;
    if(avcodec_open2(dec,codec,NULL)<0)goto done;
    int64_t origin=fmt->start_time==AV_NOPTS_VALUE?0:fmt->start_time;
    for(;;){
        int r=av_read_frame(fmt,pkt);
        int eof=r==AVERROR_EOF;
        if(r<0 && !eof)goto done;
        if(!eof && pkt->stream_index!=index){av_packet_unref(pkt);continue;}
        r=avcodec_send_packet(dec,eof?NULL:pkt);
        av_packet_unref(pkt);
        if(r<0)goto done;
        while((r=avcodec_receive_frame(dec,frame))>=0){
            int count=frame->nb_samples;
            if(count<=0||count>4194304||frame->ch_layout.nb_channels>32)goto done;
            if(!swr || format!=frame->format || rate!=frame->sample_rate || av_channel_layout_compare(&layout,&frame->ch_layout)){
                swr_free(&swr);
                av_channel_layout_uninit(&layout);
                if(av_channel_layout_copy(&layout,&frame->ch_layout)<0)goto done;
                rate=frame->sample_rate;format=frame->format;
                (*e)->CallVoidMethod(e,timeline,cfg,rate,1,4,0); // Android PCM_FLOAT
                if((*e)->ExceptionCheck(e))goto done;
                if(swr_alloc_set_opts2(&swr,&mono,AV_SAMPLE_FMT_FLT,rate,&layout,format,rate,0,NULL)<0||swr_init(swr)<0)goto done;
            }
            av_fast_malloc(&pcm,&cap,count*sizeof(float));
            if(!pcm || swr_convert(swr,&pcm,count,(const uint8_t **)frame->extended_data,count)!=count)goto done;
            int64_t ts=frame->best_effort_timestamp;
            int64_t us=ts==AV_NOPTS_VALUE?next:av_sat_sub64(av_rescale_q(ts,stream->time_base,AV_TIME_BASE_Q),origin);
            if(us < -86400000000LL || us>31536000000000LL)goto done;
            next=us+av_rescale(count,1000000,rate);
            jobject block=(*e)->NewDirectByteBuffer(e,pcm,count*sizeof(float));
            if(!block)goto done;
            (*e)->CallVoidMethod(e,timeline,accept,block,(jlong)us);
            (*e)->DeleteLocalRef(e,block);
            if((*e)->ExceptionCheck(e))goto done;
            av_frame_unref(frame);
        }
        if(r!=AVERROR(EAGAIN)&&r!=AVERROR_EOF)goto done;
        if(eof){ok=!io->error || io->error==AVERROR_EOF;break;}
    }
done:
    av_channel_layout_uninit(&layout);
    swr_free(&swr);
    av_free(pcm);
    av_frame_free(&frame);
    av_packet_free(&pkt);
    avcodec_free_context(&dec);
    avformat_close_input(&fmt);
    if(io)av_freep(&io->buffer);
    avio_context_free(&io);
    if(!ok&&!(*e)->ExceptionCheck(e))(*e)->ThrowNew(e,(*e)->FindClass(e,"java/io/IOException"),error);
}
