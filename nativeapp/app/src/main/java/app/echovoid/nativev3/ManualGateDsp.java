package app.echovoid.nativev3;

/** Sample-clocked manual gate. No Android APIs, randomness, automatic exposure or sensor input. */
public final class ManualGateDsp {
    private final int sampleRate;
    private final SparseImpulseReverb reverb;
    private short[] bank;
    private double cursor;
    private long frames;
    private double gain, master;
    private boolean wasOpen;
    private String profile = "Hall";
    private boolean wetEnabled;
    private float wetAmount;
    public ManualGateDsp(int sampleRate, short[] source) {
        if (sampleRate <= 0 || source.length < 2) throw new IllegalArgumentException("Invalid bank");
        this.sampleRate = sampleRate; bank = source; reverb = new SparseImpulseReverb(sampleRate);
    }
    public void bank(short[] source) {
        if (source.length < 2) throw new IllegalArgumentException("Empty bank");
        bank = source; cursor=0; gain=0; wasOpen=false; reverb.clear();
    }
    public void configureReverb(boolean enabled, String profile, float amount) {
        if (!this.profile.equals(profile)) { this.profile=profile; reverb.setProfile(profile); }
        if (wetEnabled != enabled) { wetEnabled=enabled; reverb.clear(); }
        wetAmount = unit(amount); reverb.setAmount(wetAmount); reverb.setEnabled(enabled);
    }
    public long frames(){return frames;}
    public double positionSeconds(){return cursor/sampleRate;}
    public double durationSeconds(){return bank.length/(double)sampleRate;}
    public void render(short[] destination, float gate, float output, float semitones) {
        float target=unit(gate), volume=unit(output);
        double rate=Math.pow(2,Math.max(-6,Math.min(6,semitones))/12.0);
        double ramp=1-Math.exp(-1.0/(sampleRate*.0025));
        for(int i=0;i<destination.length;i++){
            int a=(int)cursor, b=(a+1)%bank.length;
            double raw=(bank[a]+(bank[b]-bank[a])*(cursor-a))/32768.0;
            cursor+=rate; while(cursor>=bank.length)cursor-=bank.length;
            gain+=(target-gain)*ramp; master+=(volume-master)*ramp;
            if(target==0 && gain<.00008) {
                gain=0; if(wasOpen){reverb.clear();wasOpen=false;}
                destination[i]=0;
            }else{
                wasOpen=true;
                double dry=raw*gain;
                double wet=wetEnabled?reverb.process(dry)*wetAmount*.62:0;
                // Wet signal cannot bypass a closed gate. Gentle deterministic peak protection.
                double value=(dry+wet*gain)*master;
                double abs=Math.abs(value);
                if(abs>.88)value=Math.copySign(.88+.12*Math.tanh((abs-.88)/.12),value);
                destination[i]=(short)Math.round(Math.max(-1,Math.min(1,value))*32767);
            }
            frames++;
        }
    }
    private static float unit(float v){return Float.isFinite(v)?Math.max(0,Math.min(1,v)):0;}
}
