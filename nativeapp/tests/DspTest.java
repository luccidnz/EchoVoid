package app.echovoid.nativev3;
import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
public final class DspTest {
    private static int checks=0;
    static void ok(boolean value,String message){if(!value)throw new AssertionError(message);checks++;System.out.println("PASS "+message);}
    static short[] tone(int rate,int length,double hz){short[] s=new short[length];for(int i=0;i<length;i++)s[i]=(short)(20000*Math.sin(2*Math.PI*i*hz/rate));return s;}
    static boolean zero(short[] s){for(short x:s)if(x!=0)return false;return true;}
    static long sum(short[] s){long n=0;for(short x:s)n+=Math.abs((int)x);return n;}
    public static void main(String[] args)throws Exception{
        int rate=16000;
        short[] bank=tone(rate,rate*3,730), buf=new short[512];
        ManualGateDsp dsp=new ManualGateDsp(rate,bank);
        dsp.render(buf,0,.8f,0);
        ok(zero(buf),"closed gate emits exact zero PCM");
        ok(Math.abs(dsp.positionSeconds()-512.0/rate)<1e-9,"bank advances while closed");
        double before=dsp.positionSeconds();
        dsp.render(buf,1,.8f,0);
        ok(sum(buf)>0,"opening exposes real bank PCM");
        ok(Math.abs(dsp.positionSeconds()-before-512.0/rate)<1e-9,"opening does not reset playhead");
        dsp.render(buf,1,.8f,0);ok(sum(buf)>0,"held gate remains open across blocks");
        dsp.configureReverb(true,"Void",1);
        for(int i=0;i<80;i++)dsp.render(buf,1,1,0);
        dsp.render(buf,0,1,0);dsp.render(buf,0,1,0);
        ok(zero(buf),"closed gate suppresses reverb leakage after ramp");
        dsp.render(buf,1,0,0);dsp.render(buf,1,0,0);
        ok(zero(buf),"zero output mutes");
        ManualGateDsp a=new ManualGateDsp(rate,bank),b=new ManualGateDsp(rate,bank);
        short[] x=new short[512],y=new short[512];
        a.render(x,1,1,0);b.render(y,1,1,0);
        ok(Arrays.equals(x,y),"same bank/configuration deterministic");
        double pos=a.positionSeconds();a.render(x,0,1,6);
        ok(a.positionSeconds()-pos>512.0/rate,"fine tune affects transport rate");
        a.bank(tone(rate,rate*3,1300));ok(a.positionSeconds()==0,"bank switch resets only selected transport");
        a.render(x,1,1,0);ok(!Arrays.equals(x,y),"independent bank differs audibly");
        SignalAnalysis silence=SignalAnalysis.of(new short[512],rate);
        ok(silence.rms==0&&silence.peak==0&&silence.spectrum[0]==0,"silent telemetry has no fake activity");
        SignalAnalysis signal=SignalAnalysis.of(tone(rate,512,1000),rate);
        int max=0;for(int i=1;i<signal.spectrum.length;i++)if(signal.spectrum[i]>signal.spectrum[max])max=i;
        double centre=70*Math.pow(7200.0/70,max/(double)(SignalAnalysis.BANDS-1));
        ok(centre>800&&centre<1300,"frequency telemetry locates known 1 kHz tone");
        File tmp=File.createTempFile("ech0void-",".wav");
        try(PcmWavWriter w=new PcmWavWriter(tmp,rate)){w.write(y,y.length);w.write(x,100);}
        byte[] bytes=Files.readAllBytes(tmp.toPath());
        ok(bytes.length==44+2*(y.length+100),"WAV length matches PCM samples");
        ok(new String(bytes,0,4).equals("RIFF")&&new String(bytes,8,4).equals("WAVE"),"WAV header correct");
        tmp.delete();
        File async=File.createTempFile("ech0void-async-",".wav");
        AsyncWavCapture writer=new AsyncWavCapture(async,rate,512);
        for(int i=0;i<12;i++)if(!writer.offer(y))throw new AssertionError("queue rejected valid test block");
        ok(writer.finish(),"async capture drains and finalises");
        ok(async.length()==44+12*512*2,"async capture retains every block");
        async.delete();
        System.out.println(checks+" checks passed");
    }
}
