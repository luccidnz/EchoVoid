package app.echovoid.nativev3;

/** Measured PCM telemetry: signed waveform and Hann-windowed frequency bands. */
public final class SignalAnalysis {
    public static final int BANDS=24, WAVE=96;
    public final float[] waveform, spectrum;
    public final float rms, peak;
    private SignalAnalysis(float[] w,float[] s,float rms,float peak){waveform=w;spectrum=s;this.rms=rms;this.peak=peak;}
    public static SignalAnalysis of(short[] pcm,int rate){
        float[] wave=new float[WAVE], spectrum=new float[BANDS]; double acc=0,peak=0;
        for(short v:pcm){double a=v/32768.0;acc+=a*a;peak=Math.max(peak,Math.abs(a));}
        for(int i=0;i<WAVE;i++)wave[i]=pcm[Math.min(pcm.length-1,i*pcm.length/WAVE)]/32768f;
        // Actual discrete Fourier magnitudes, logarithmically spaced centres.
        for(int b=0;b<BANDS;b++){
            double hz=70*Math.pow(Math.min(7200,rate*.45)/70.0,b/(double)(BANDS-1));
            double omega=2*Math.PI*hz/rate, coeff=2*Math.cos(omega), q1=0,q2=0;
            for(int i=0;i<pcm.length;i++){
                double win=.5-.5*Math.cos(2*Math.PI*i/(pcm.length-1));
                double q=pcm[i]/32768.0*win+coeff*q1-q2;q2=q1;q1=q;
            }
            double mag=4*Math.sqrt(Math.max(0,q1*q1+q2*q2-coeff*q1*q2))/pcm.length;
            spectrum[b]=(float)Math.max(0,Math.min(1,(20*Math.log10(Math.max(1e-6,mag))+65)/65));
        }
        return new SignalAnalysis(wave,spectrum,(float)Math.sqrt(acc/pcm.length),(float)peak);
    }
}
