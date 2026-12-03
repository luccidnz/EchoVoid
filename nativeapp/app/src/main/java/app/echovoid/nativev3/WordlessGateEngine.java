package app.echovoid.nativev3;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Process;
import java.io.File;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/** Continuous finished human-bank transport. Only the operator controls exposure. */
public final class WordlessGateEngine {
    public interface Listener {
        void onGateEvent(SessionStore.SourceEvent event);
        void onEngineError(String message);
    }
    private static final int BLOCK=256;
    private final Context context;
    private final AudioBank bank;
    private final Listener listener;
    private final AtomicBoolean running=new AtomicBoolean();
    private final Object lock=new Object();
    private AudioBank.LongBank activeBank;
    private ManualGateDsp dsp;
    private AudioTrack track;
    private Thread worker;
    private AsyncWavCapture capture;
    private File captureFile;
    private volatile boolean captureValid;
    private volatile float gate, output=.65f, fineTune, wetAmount=.25f;
    private volatile boolean wetEnabled=false;
    private volatile String profile="Hall";
    private volatile SignalAnalysis signal;
    private volatile int underruns;
    private volatile long openFrame=-1, physicalOpenFrame=-1, renderedFrames;
    private volatile long startElapsed;
    private double startCursor, totalGate;
    private float maxGate;
    private long gateSamples;
    private String segmentBank, segmentLabel, segmentHash, segmentProfile;
    private float segmentFine, segmentWet, segmentOutput;
    private boolean segmentWetEnabled;
    public WordlessGateEngine(Context c,Listener l)throws Exception{
        context=c.getApplicationContext();bank=new AudioBank(context);listener=l;activeBank=bank.loadRealBank(context,"middle_female_a");
    }
    public String[] bankIds(){return bank.realBankIds();}
    public String bankLabel(String id){return bank.realBankLabel(id);}
    public String getBankId(){synchronized(lock){return activeBank.id;}}
    public String getBankLabel(){synchronized(lock){return activeBank.label;}}
    public boolean isRunning(){return running.get();}
    public boolean isGateOpen(){return gate>0;}
    public float getGate(){return gate;}
    public float getOutputRms(){SignalAnalysis s=signal;return s==null?0:s.rms;}
    public SignalAnalysis getSignal(){return signal;}
    public int getUnderruns(){return underruns;}
    public String getAudioRoute(){
        AudioTrack t=track;if(t==null)return "unavailable";
        try{android.media.AudioDeviceInfo d=t.getRoutedDevice();return d==null?"unknown":d.getProductName()+" (type "+d.getType()+")";}catch(Exception e){return "unknown";}
    }
    public long getGateOpenDurationMs(){long start=physicalOpenFrame;return start<0?0:Math.max(0,(renderedFrames-start)*1000/activeBank.sampleRate);}
    public double getBankPositionSeconds(){synchronized(lock){return dsp==null?0:dsp.positionSeconds();}}
    public double getBankDurationSeconds(){synchronized(lock){return activeBank.durationSeconds();}}
    public long getRenderedDurationMs(){return renderedFrames*1000/activeBank.sampleRate;}
    public long getStartElapsed(){return startElapsed;}
    public boolean isCaptureValid(){return captureValid;}
    public void setBank(String id)throws Exception{
        if(id==null||id.equals(getBankId()))return;
        if(isGateOpen())throw new IllegalStateException("Close the noise gate before changing voice bank.");
        AudioBank.LongBank next=bank.loadRealBank(context,id);
        synchronized(lock){
            if(gate>0)throw new IllegalStateException("Close the noise gate before changing voice bank.");
            endWindow();
            if(next.sampleRate!=activeBank.sampleRate)throw new IllegalStateException("Bank sample rate mismatch");
            activeBank=next;if(dsp!=null)dsp.bank(next.pcm);
        }
    }
    public void setCaptureFile(File file){captureFile=file;}
    public void setGate(float value){gate=unit(value);}
    public void setOutput(float value){output=unit(value);}
    public void setFineTuneSemitones(float value){fineTune=Math.max(-6,Math.min(6,value));}
    public float getFineTuneSemitones(){return fineTune;}
    public void setReverbEnabled(boolean value){wetEnabled=value;}
    public boolean isReverbEnabled(){return wetEnabled;}
    public void setReverbAmount(float value){wetAmount=unit(value);}
    public float getReverbAmount(){return wetAmount;}
    public void setReverbProfile(String value){profile=value==null?"Hall":value;}
    public String getReverbProfile(){return profile;}
    public void start(){
        if(!running.compareAndSet(false,true))return;
        try{
            int rate=activeBank.sampleRate;
            dsp=new ManualGateDsp(rate,activeBank.pcm);gate=0;openFrame=-1;physicalOpenFrame=-1;renderedFrames=0;signal=null;captureValid=false;
            if(captureFile!=null){capture=new AsyncWavCapture(captureFile,rate,BLOCK);captureValid=true;}
            int min=AudioTrack.getMinBufferSize(rate,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT);
            if(min<=0)throw new IllegalStateException("Unsupported audio format");
            track=new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(Math.max(min,BLOCK*6)).build();
            if(track.getState()!=AudioTrack.STATE_INITIALIZED)throw new IllegalStateException("AudioTrack not initialised");
            track.play(); startElapsed=android.os.SystemClock.elapsedRealtime();
            worker=new Thread(this::renderLoop,"Ech0VoidAudio");worker.start();
        }catch(Exception e){stop();error("Could not start audio: "+e.getMessage());}
    }
    public void stop(){
        gate=0;running.set(false);
        if(track!=null)try{track.pause();}catch(Exception ignored){}
        if(worker!=null&&worker!=Thread.currentThread()){
            try{worker.join(2000);}catch(InterruptedException e){Thread.currentThread().interrupt();}
            if(worker.isAlive()){captureValid=false;error("Audio stop timeout");return;}
        }
        worker=null;
        synchronized(lock){endWindow();}
        if(track!=null){try{track.flush();track.release();}catch(Exception ignored){}track=null;}
        if(capture!=null){captureValid=capture.finish()&&captureValid;capture=null;}
    }
    private void renderLoop(){
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);
        short[] pcm=new short[BLOCK]; int blocks=0;
        try{
            while(running.get()){
                synchronized(lock){
                    float g=gate, f=fineTune, o=output,w=wetAmount;boolean wet=wetEnabled;String p=profile;
                    if(g==0)physicalOpenFrame=-1;else if(physicalOpenFrame<0)physicalOpenFrame=dsp.frames();
                    if(openFrame>=0&&(g==0||f!=segmentFine||o!=segmentOutput||w!=segmentWet||wet!=segmentWetEnabled||!p.equals(segmentProfile)))endWindow();
                    if(g>0&&openFrame<0)beginWindow(f,o,w,wet,p);
                    dsp.configureReverb(wet,p,w);dsp.render(pcm,g,o,f);
                    if(openFrame>=0){totalGate+=g*BLOCK;gateSamples+=BLOCK;maxGate=Math.max(maxGate,g);}
                    renderedFrames=dsp.frames();
                }
                int offset=0;
                while(offset<pcm.length&&running.get()){
                    int n=track.write(pcm,offset,pcm.length-offset,AudioTrack.WRITE_BLOCKING);
                    if(n<0)throw new IllegalStateException("Audio write "+n);
                    if(n==0){Thread.yield();continue;}offset+=n;
                }
                if(offset==pcm.length&&capture!=null&&captureValid&&!capture.offer(pcm)){
                    captureValid=false;error("Internal WAV capture could not keep up; recording flagged incomplete");
                }
                if(++blocks%4==0){signal=SignalAnalysis.of(pcm,activeBank.sampleRate);underruns=track.getUnderrunCount();}
            }
        }catch(Throwable t){running.set(false);captureValid=false;error("Audio stopped: "+t.getMessage());}
        finally{synchronized(lock){endWindow();}}
    }
    private void beginWindow(float f,float o,float w,boolean wet,String p){
        openFrame=dsp.frames();startCursor=dsp.positionSeconds();totalGate=0;gateSamples=0;maxGate=0;
        segmentBank=activeBank.id;segmentLabel=activeBank.label;segmentHash=activeBank.hash;
        segmentFine=f;segmentOutput=o;segmentWet=w;segmentWetEnabled=wet;segmentProfile=p;
    }
    private void endWindow(){
        if(openFrame<0||dsp==null)return;
        long start=openFrame,end=dsp.frames();openFrame=-1;
        if(end<=start||listener==null)return;
        SessionStore.SourceEvent e=new SessionStore.SourceEvent();
        e.offsetMs=start*1000/activeBank.sampleRate;e.endMs=end*1000/activeBank.sampleRate;
        e.startFrame=start;e.endFrame=end;e.bankHash=segmentHash;e.bankId=segmentBank;
        e.bankStartSeconds=startCursor;e.bankEndSeconds=dsp.positionSeconds();
        e.sourceId=String.format(Locale.US,"bank:%s@%.3fs->%.3fs",segmentBank,startCursor,e.bankEndSeconds);
        e.family="wordless-human-bank";e.label=segmentLabel+" manual exposure";
        float avg=gateSamples==0?0:(float)(totalGate/gateSamples);
        e.effect=String.format(Locale.US,"%.2fs / avg %.0f%% / peak %.0f%% / fine %+.1f st / reverb %s %s %.0f%%", (e.endMs-e.offsetMs)/1000.0,avg*100,maxGate*100,segmentFine,segmentWetEnabled?"ON":"OFF",segmentProfile,segmentWet*100);
        e.rate=(float)Math.pow(2,segmentFine/12.0);e.volume=avg*segmentOutput;e.sensorInfluence=0;
        listener.onGateEvent(e);
    }
    private void error(String message){if(listener!=null)listener.onEngineError(message);}
    private static float unit(float v){return Float.isFinite(v)?Math.max(0,Math.min(1,v)):0;}
}
