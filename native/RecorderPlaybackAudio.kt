package com.qtools.originos

import android.media.*
import android.media.projection.MediaProjection
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Playback capture is only allowed for apps that opt in to Android audio capture. */
internal class RecorderPlaybackAudio(private val projection:MediaProjection,private val mode:String,private val file:File):AutoCloseable{
    @Volatile private var stopped=false
    @Volatile var paused=false
    @Volatile private var error:Throwable?=null
    private val ready=CountDownLatch(1)
    private val done=CountDownLatch(1)
    private val worker=Thread({run()},"qtools-record-audio")
    fun start(){
        worker.start()
        check(ready.await(4,TimeUnit.SECONDS)){"Audio initialization timed out"}
        error?.let{throw IllegalStateException("Audio capture unavailable",it)}
    }
    private fun run(){
        var playback:AudioRecord?=null
        var mic:AudioRecord?=null
        var codec:MediaCodec?=null
        var muxer:MediaMuxer?=null
        var muxStarted=false
        try{
            val rate=48000
            val format=AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build()
            val buffer=AudioRecord.getMinBufferSize(rate,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT)
            check(buffer>0){"Audio format unsupported"}
            val capture=AudioPlaybackCaptureConfiguration.Builder(projection)
                .addMatchingUsage(AudioAttributes.USAGE_GAME).addMatchingUsage(AudioAttributes.USAGE_MEDIA).addMatchingUsage(AudioAttributes.USAGE_UNKNOWN).build()
            val p=AudioRecord.Builder().setAudioFormat(format).setBufferSizeInBytes(maxOf(buffer*2,8192)).setAudioPlaybackCaptureConfig(capture).build()
            playback=p
            if(mode=="both")mic=AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.MIC).setAudioFormat(format).setBufferSizeInBytes(maxOf(buffer*2,8192)).build()
            val c=MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);codec=c
            val aac=MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC,rate,1)
            aac.setInteger(MediaFormat.KEY_AAC_PROFILE,MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            aac.setInteger(MediaFormat.KEY_BIT_RATE,128000)
            c.configure(aac,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);c.start()
            val m=MediaMuxer(file.absolutePath,MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);muxer=m
            var track=-1
            val info=MediaCodec.BufferInfo()
            fun drain(wait:Long):Boolean{
                while(true){
                    val out=c.dequeueOutputBuffer(info,wait)
                    if(out==MediaCodec.INFO_TRY_AGAIN_LATER)return false
                    if(out==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){track=m.addTrack(c.outputFormat);m.start();muxStarted=true}
                    if(out>=0){
                        val eos=info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM!=0
                        if(info.size>0&&info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG==0){
                            check(muxStarted);val data=checkNotNull(c.getOutputBuffer(out));data.position(info.offset);data.limit(info.offset+info.size);m.writeSampleData(track,data,info)
                        }
                        c.releaseOutputBuffer(out,false)
                        if(eos)return true
                    }
                }
            }
            p.startRecording();mic?.startRecording()
            check(p.recordingState==AudioRecord.RECORDSTATE_RECORDING&& (mic==null||mic.recordingState==AudioRecord.RECORDSTATE_RECORDING)){"Audio source unavailable"}
            ready.countDown()
            val samples=ShortArray(960);val voice=ShortArray(960)
            var count=0L
            while(!stopped){
                val n=p.read(samples,0,samples.size,AudioRecord.READ_BLOCKING)
                check(n>=0){"Playback capture ended"}
                val v=mic?.read(voice,0,n,AudioRecord.READ_BLOCKING)?:0
                check(v>=0){"Microphone capture ended"}
                if(paused||stopped||n==0)continue
                if(mic!=null)for(i in 0 until minOf(n,v))samples[i]=((samples[i].toInt()+voice[i].toInt()).coerceIn(-32768,32767)).toShort()
                var offset=0
                while(offset<n&&!stopped){
                    drain(0)
                    val input=c.dequeueInputBuffer(10_000)
                    if(input<0)continue
                    val data=checkNotNull(c.getInputBuffer(input));data.clear();data.order(java.nio.ByteOrder.LITTLE_ENDIAN)
                    val len=minOf(n-offset,data.remaining()/2)
                    check(len>0)
                    for(i in 0 until len)data.putShort(samples[offset+i])
                    c.queueInputBuffer(input,0,len*2,count*1_000_000/rate,0);count+=len;offset+=len
                }
            }
            val deadline=System.nanoTime()+3_000_000_000L
            var sent=false
            while(!sent&&System.nanoTime()<deadline){
                drain(0);val input=c.dequeueInputBuffer(10_000)
                if(input>=0){c.queueInputBuffer(input,0,0,count*1_000_000/rate,MediaCodec.BUFFER_FLAG_END_OF_STREAM);sent=true}
            }
            check(sent){"Audio encoder did not finish"}
            var ended=false
            while(!ended&&System.nanoTime()<deadline)ended=drain(10_000)
            check(ended&&muxStarted){"Audio encoding incomplete"}
        }catch(t:Throwable){error=t}
        finally{
            ready.countDown()
            runCatching{playback?.stop()};runCatching{mic?.stop()};runCatching{playback?.release()};runCatching{mic?.release()}
            runCatching{codec?.stop()};runCatching{codec?.release()}
            if(muxStarted)runCatching{muxer?.stop()};runCatching{muxer?.release()}
            done.countDown()
        }
    }
    fun finish(){stopped=true;check(done.await(5,TimeUnit.SECONDS)){"Audio capture did not finish"};error?.let{throw IllegalStateException("Audio recording failed",it)}}
    override fun close(){stopped=true}
}
