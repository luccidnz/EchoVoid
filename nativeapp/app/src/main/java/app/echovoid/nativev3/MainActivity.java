package app.echovoid.nativev3;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.os.SystemClock;
import android.widget.Switch;
import android.widget.CheckBox;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Space;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Ech0Void V4 physical-phone proof: the manual wordless noise gate is the instrument. */
public final class MainActivity extends Activity implements WordlessGateEngine.Listener {
    private static final int MIC_REQUEST = 604;

    private static final int BG = Color.rgb(3, 4, 8);
    private static final int PANEL = Color.rgb(10, 14, 21);
    private static final int BORDER = Color.rgb(30, 43, 58);
    private static final int TEXT = Color.rgb(244, 247, 251);
    private static final int MUTED = Color.rgb(174, 184, 199);
    private static final int CYAN = Color.rgb(71, 233, 255);
    private static final int VIOLET = Color.rgb(154, 124, 255);
    private static final int AMBER = Color.rgb(255, 184, 77);
    private static final int GREEN = Color.rgb(91, 240, 180);
    private static final int DANGER = Color.rgb(255, 89, 120);

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ArrayDeque<String> ledgerLines = new ArrayDeque<>();

    private SessionStore store;
    private WordlessGateEngine gateEngine;
    private MediaRecorder recorder;
    private MediaPlayer player;
    private volatile SessionStore.Session currentSession;

    private String selectedGateBank = "middle_female_a";
    private float output = 0.65f;
    private float gateReverb = 0.28f;
    private float fineTuneSemitones = 0f;
    private boolean reverbEnabled = false;
    private String reverbProfile = "Hall";

    private TextView elapsedValue;
    private TextView bankPositionValue;
    private TextView gateExposureValue;
    private TextView statusValue;
    private TextView ledgerText;
    private TextView gatePercentValue;
    private GateScopeView gateScope;
    private SeekBar gateBar;
    private boolean roomEnabled=true, controlMode=false, requestingMic=false;
    private String engineError;
    private long lastDraftAt;
    private TextView captureValue;
    private String playingPath;
    private long lastRoomStart;
    private final java.util.concurrent.ExecutorService io=java.util.concurrent.Executors.newSingleThreadExecutor();
    private boolean launching;
    private Runnable stopFieldMonitor;
    private long launchToken;

    private final Runnable gateUiTick = new Runnable() {
        @Override public void run() {
            if (currentSession == null || gateEngine == null) return;

            long elapsed = gateEngine.getRenderedDurationMs();
            long gateMs = gateEngine.getGateOpenDurationMs();
            double bankPos = gateEngine.getBankPositionSeconds();
            double bankDur = gateEngine.getBankDurationSeconds();
            float gate = gateEngine.getGate();

            if (elapsedValue != null) elapsedValue.setText(formatDuration(elapsed));
            if (bankPositionValue != null) {
                bankPositionValue.setText(String.format(Locale.US, "%.1f / %.0f s", bankPos, bankDur));
            }
            if (gateExposureValue != null) {
                gateExposureValue.setText(gateMs <= 0 ? "—" : String.format(Locale.US, "%.1f s", gateMs / 1000f));
            }
            if (gateScope != null) {
                gateScope.update(gate, gateEngine.getSignal());
            }

            if (statusValue != null) {
                if (engineError != null || !gateEngine.isRunning()) {
                    statusValue.setText(engineError==null?"ENGINE STOPPED — save investigation":engineError);statusValue.setTextColor(DANGER);
                } else if (gate < .01f) {
                    statusValue.setText(controlMode?"NULL CONTROL • NO GENERATED AUDIO":gateEngine.getBankLabel()+"  •  GATE CLOSED");
                    statusValue.setTextColor(GREEN);
                } else if (gateMs > 3000) {
                    statusValue.setText("LONG EXPOSURE — RAW BANK BECOMING AUDIBLE");
                    statusValue.setTextColor(AMBER);
                } else {
                    statusValue.setText(String.format(Locale.US, "GATE OPEN • %.1f seconds", gateMs / 1000f));
                    statusValue.setTextColor(CYAN);
                }
            }

            if(captureValue!=null)captureValue.setText((recorder!=null?"ROOM MIC ● "+roomLevel():"ROOM MIC —")+"   /   "+(gateEngine.isCaptureValid()?"INTERNAL WAV ●":"WAV UNAVAILABLE")+"   /   "+gateEngine.getUnderruns()+" UNDERRUNS");
            if(SystemClock.elapsedRealtime()-lastDraftAt>10000){
                lastDraftAt=SystemClock.elapsedRealtime();currentSession.durationMs=elapsed;currentSession.incomplete=true;currentSession.audioRoute=gateEngine.getAudioRoute();
                SessionStore.Session draft=currentSession;
                // Snapshot performed on main: ledger mutation is synchronized by SessionStore.
                try{store.save(draft);}catch(Exception ignored){}
            }
            mainHandler.postDelayed(this, 80);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        store = new SessionStore(this);

        SharedPreferences prefs = getSharedPreferences("ech0void.native", MODE_PRIVATE);
        selectedGateBank=prefs.getString("bank",selectedGateBank);
        fineTuneSemitones=prefs.getFloat("fine",fineTuneSemitones);
        gateReverb=prefs.getFloat("wet",gateReverb);
        reverbEnabled=prefs.getBoolean("reverb",false);
        reverbProfile=prefs.getString("profile",reverbProfile);
        roomEnabled=prefs.getBoolean("room",true);
        output=Math.min(.65f,prefs.getFloat("output",output));
        if (prefs.getBoolean("hsb.core.v4.intro", false)) showHome();
        else showWelcome();
    }

    private void showWelcome() {
        stopPlayback();
        ScrollView scroll = shell();
        LinearLayout page = page(scroll);

        addKicker(page, "ECH0VOID // MANUAL SIGNAL INSTRUMENT");
        addTitle(page, "The gate is the instrument.");
        page.addView(body(
            "Ech0Gate runs a pre-rendered wordless human-speech bank continuously beneath a closed noise gate. Nothing is selected when you open it: you simply expose whatever part of the moving bank is already underneath."
        ));

        page.addView(card(
            "TWO RECORDING PATHS",
            "INTERNAL GATE OUTPUT — the exact app audio exposed by your manual gate is saved as a clean WAV.\n\nROOM CAPTURE — the microphone separately records the physical room. Speaker audio can bleed into that recording."
        ));

        page.addView(card(
            "CLAIMS BOUNDARY",
            "This is an experimental ITC / ghost-box-inspired instrument. Hearing a meaningful word or phrase is an interpretation, not scientific proof of a paranormal source. The app keeps source provenance so sessions can be reviewed honestly."
        ), marginTop(10));

        Button enter = primaryButton("ENTER ECH0GATE");
        enter.setOnClickListener(v -> {
            getSharedPreferences("ech0void.native", MODE_PRIVATE)
                .edit().putBoolean("hsb.core.v4.intro", true).apply();
            showHome();
        });
        page.addView(enter, marginTop(18));
        setContentView(scroll);
    }

    private void showHome() {
        if(stopFieldMonitor!=null){stopFieldMonitor.run();stopFieldMonitor=null;}
        stopPlayback();
        ScrollView scroll = shell();
        LinearLayout page = page(scroll);

        addKicker(page, "TOHUNGA-TECH  /  ECHØVOID  /  GEN V");
        addTitle(page, "Beyond the noise.");
        TextView sub = body("Continuous hidden bank • fully manual noise gate • native Android • offline");
        sub.setTextColor(VIOLET);
        page.addView(sub);

        page.addView(modeCard(
            "ECH0GATE",
            "A long wordless human bank moves continuously while silent. Slide the noise gate open briefly, then manually slide it closed.",
            GREEN,
            () -> startGateSession(false)
        ), marginTop(18));

        page.addView(modeCard("NULL / CONTROL", "Record an environmental baseline without exposing the app's voice bank.", VIOLET, () -> startGateSession(true)),marginTop(12));
        Switch mic=new Switch(this);mic.setText("Record room microphone");mic.setTextColor(TEXT);mic.setChecked(roomEnabled);
        mic.setOnCheckedChangeListener((b,checked)->roomEnabled=checked);page.addView(mic,marginTop(14));
        page.addView(body("Local investigations only. Use headphones to reduce acoustic bleed; the room and internal WAV remain separate."));


        LinearLayout row = horizontal();
        Button vault = secondaryButton("SESSION VAULT");
        Button info = secondaryButton("INFO");
        row.addView(vault, weight());
        row.addView(space(dp(10)));
        row.addView(info, weight());
        page.addView(row, marginTop(18));
        Button banks=secondaryButton("SOURCE BANK LABORATORY");banks.setOnClickListener(v->showBankLab());page.addView(banks,marginTop(10));
        Button sensors=secondaryButton("ENVIRONMENTAL FIELD MONITOR");sensors.setOnClickListener(v->showFieldMonitor());page.addView(sensors,marginTop(8));
        vault.setOnClickListener(v -> showVault());
        info.setOnClickListener(v -> showInfo());

        TextView tag = small("NATIVE SIGNAL LAB  •  PRIVATE BY DESIGN", GREEN);
        tag.setGravity(Gravity.CENTER);
        page.addView(tag, marginTop(24));
        setContentView(scroll);
    }

    private void startGateSession(boolean control) {
        if(launching||currentSession!=null)return;
        stopPlayback();controlMode=control;if(control&&!roomEnabled){Toast.makeText(this,"Enable room microphone for a control recording",Toast.LENGTH_LONG).show();return;}engineError=null;launching=true;
        final long token=++launchToken;
        final String selected=selectedGateBank;
        ScrollView loading=shell();LinearLayout p=page(loading);addKicker(p,"ECHØVOID / SIGNAL INITIALISATION");addTitle(p,"Opening the void…");p.addView(body("Loading the verified human-source bank locally."));
        setContentView(loading);
        io.execute(()->{
            try{
                WordlessGateEngine engine=new WordlessGateEngine(this,this);
                if(!"middle_female_a".equals(selected))engine.setBank(selected);
                runOnUiThread(()->{
                    if(token!=launchToken||isFinishing()||isDestroyed())return;
                    launching=false;
                    currentSession=new SessionStore.Session();
                    currentSession.id="gate-v5-"+System.currentTimeMillis();
                    currentSession.mode=control?"Null / Control":"Ech0Gate";
                    currentSession.startedAt=System.currentTimeMillis();
                    currentSession.incomplete=true;
                    ledgerLines.clear();lastDraftAt=0;lastRoomStart=-1;
                    gateEngine=engine;
                    engine.setOutput(control?0:output);engine.setFineTuneSemitones(fineTuneSemitones);
                    engine.setReverbEnabled(!control&&reverbEnabled);engine.setReverbProfile(reverbProfile);engine.setReverbAmount(gateReverb);
                    File internal=store.internalAudioFile(currentSession.id);currentSession.internalAudioPath=internal.getAbsolutePath();
                    engine.setCaptureFile(internal);engine.start();currentSession.startedAt=System.currentTimeMillis();
                    showGateTransmission();
                    if(!engine.isRunning()){engineError="Failed to start audio. Save or return home.";setStatus(engineError,DANGER);return;}
                    try{store.save(currentSession);}catch(Exception ignored){}
                    if(roomEnabled){
                        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)startRoomRecorder();
                        else{requestingMic=true;requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},MIC_REQUEST);}
                    }
                    mainHandler.removeCallbacks(gateUiTick);mainHandler.post(gateUiTick);
                });
            }catch(Exception e){runOnUiThread(()->{if(token!=launchToken)return;launching=false;showHome();Toast.makeText(this,"Bank unavailable: "+e.getMessage(),Toast.LENGTH_LONG).show();});}
        });
    }

    private void showGateTransmission() {
        ScrollView scroll = shell();
        LinearLayout page = page(scroll);

        TextView back = small("← STOP / HOME", MUTED);
        back.setPadding(0, dp(4), 0, dp(14));
        back.setOnClickListener(v -> stopAndSaveSession());
        page.addView(back);

        addKicker(page, "ECH0GATE // MANUAL NOISE GATE");
        addTitle(page, controlMode?"Null / Control":"Ech0Gate");

        LinearLayout metrics = horizontal();
        elapsedValue = metric(metrics, "ELAPSED", "00:00");
        bankPositionValue = metric(metrics, "BANK POS", "0.0 s");
        gateExposureValue = metric(metrics, "EXPOSURE", "—");
        page.addView(metrics, marginTop(14));

        statusValue = text("BANK RUNNING SILENTLY • move the noise gate when ready", 12, GREEN, true);
        statusValue.setPadding(0, dp(14), 0, dp(10));
        page.addView(statusValue);
        captureValue=small("INITIALISING CAPTURE",MUTED);page.addView(captureValue,marginTop(3));
        gateScope=new GateScopeView(this);

        LinearLayout gateCard = vertical();
        gateCard.setPadding(dp(16), dp(16), dp(16), dp(18));
        gateCard.setBackground(panelDrawable());

        LinearLayout gateHeader = horizontal();
        TextView gateTitle = text("NOISE GATE", 15, GREEN, true);
        gatePercentValue = text("CLOSED", 12, MUTED, true);
        gatePercentValue.setGravity(Gravity.END);
        gateHeader.addView(gateTitle, weight());
        gateHeader.addView(gatePercentValue, wrap());
        gateCard.addView(gateHeader);

        TextView help = text(
            "Ask your question, then manually slide the gate right for roughly 1–3 seconds. Slide it back left yourself to close it. Releasing your finger does NOT reset the gate.",
            12, MUTED, false
        );
        help.setPadding(0, dp(8), 0, dp(8));
        gateCard.addView(help);

        gateBar = new SeekBar(this);
        gateBar.setMax(100);
        gateBar.setProgress(0);
        gateBar.setProgressTintList(android.content.res.ColorStateList.valueOf(GREEN));
        gateBar.setThumbTintList(android.content.res.ColorStateList.valueOf(GREEN));
        gateBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                float value = progress / 100f;
                if (gateEngine != null) gateEngine.setGate(value);
                if (gatePercentValue != null) {
                    gatePercentValue.setText(progress <= 0 ? "CLOSED" : progress + "% OPEN");
                    gatePercentValue.setTextColor(progress <= 0 ? MUTED : GREEN);
                }
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {
                // Intentionally empty: the manual gate stays exactly where the user leaves it.
            }
        });
        gateCard.addView(gateBar);
        gateBar.setEnabled(!controlMode);
        gateBar.setContentDescription("Manual noise gate percentage");

        Button closeGate = secondaryButton("MANUALLY CLOSE GATE");
        closeGate.setOnClickListener(v -> gateBar.setProgress(0));
        gateCard.addView(closeGate, marginTop(8));
        page.addView(gateCard, marginTop(10));
        LinearLayout actions=horizontal();
        Button markNow=secondaryButton("MARK MOMENT"),endNow=dangerButton("END + SAVE");
        actions.addView(markNow,weight());actions.addView(space(dp(8)));actions.addView(endNow,weight());page.addView(actions,marginTop(10));
        markNow.setOnClickListener(v->markMoment());endNow.setOnClickListener(v->stopAndSaveSession());
        if(controlMode)gateCard.setVisibility(View.GONE);
        page.addView(gateScope,marginTop(10));

        Button advanced=secondaryButton("VOICE BANK + SIGNAL SETTINGS  ▾");
        page.addView(advanced,marginTop(12));
        LinearLayout settingsPanel=vertical();
        settingsPanel.setVisibility(View.GONE);
        page.addView(settingsPanel);
        advanced.setOnClickListener(v->{boolean open=settingsPanel.getVisibility()!=View.VISIBLE;settingsPanel.setVisibility(open?View.VISIBLE:View.GONE);advanced.setText(open?"VOICE BANK + SIGNAL SETTINGS  ▴":"VOICE BANK + SIGNAL SETTINGS  ▾");});
        if(controlMode){advanced.setVisibility(View.GONE);}
        TextView bankHead = sectionLabel("VOICE BANK");
        settingsPanel.addView(bankHead, marginTop(16));
        Spinner bankSpinner = new Spinner(this);
        String[] bankLabels = new String[]{
            "Middle Female A",
            "Female Voice B",
            "Female Voice C",
            "Male Voice A",
            "Male Voice B",
            "Older Male A",
            "Voice A",
            "Mixed Human"
        };
        String[] bankIds = new String[]{
            "middle_female_a",
            "female_b",
            "female_c",
            "male_a",
            "male_b",
            "older_male_a",
            "voice_a",
            "mixed"
        };
        ArrayAdapter<String> bankAdapter = new ArrayAdapter<>(
            this, android.R.layout.simple_spinner_dropdown_item, bankLabels
        );
        bankSpinner.setAdapter(bankAdapter);
        bankSpinner.setSelection(indexOf(bankIds, selectedGateBank));
        bankSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            private boolean first = true;
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                String wanted = bankIds[position];
                if (first) {
                    first = false;
                    selectedGateBank = wanted;
                    return;
                }
                if(wanted.equals(selectedGateBank))return;
                if (gateEngine != null && gateEngine.isGateOpen()) {
                    Toast.makeText(MainActivity.this, "Close the noise gate before changing banks", Toast.LENGTH_SHORT).show();
                    bankSpinner.setSelection(indexOf(bankIds, selectedGateBank));
                    return;
                }
                WordlessGateEngine engine=gateEngine;
                if(engine==null)return;
                bankSpinner.setEnabled(false);
                gateBar.setEnabled(false);
                gatePercentValue.setText("LOADING BANK…");
                io.execute(()->{
                    String failure=null;
                    try{engine.setBank(wanted);}catch(Exception e){failure=e.getMessage()==null?"Bank unavailable":e.getMessage();}
                    final String error=failure;
                    runOnUiThread(()->{
                        if(gateEngine!=engine||gateBar==null)return;
                        selectedGateBank=engine.getBankId();
                        bankSpinner.setSelection(indexOf(bankIds,selectedGateBank));
                        bankSpinner.setEnabled(true);
                        gateBar.setEnabled(!controlMode);
                        gatePercentValue.setText("CLOSED");
                        if(error!=null)Toast.makeText(MainActivity.this,error,Toast.LENGTH_LONG).show();
                    });
                });
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
        settingsPanel.addView(bankSpinner);

        addFineTuneSlider(settingsPanel);

        LinearLayout reverbRow = horizontal();
        Button reverbToggle = secondaryButton(reverbEnabled ? "REVERB: ON" : "REVERB: OFF");
        reverbToggle.setOnClickListener(v -> {
            reverbEnabled = !reverbEnabled;
            reverbToggle.setText(reverbEnabled ? "REVERB: ON" : "REVERB: OFF");
            if (gateEngine != null) gateEngine.setReverbEnabled(reverbEnabled);
        });
        reverbRow.addView(reverbToggle, weight());
        settingsPanel.addView(reverbRow, marginTop(12));

        TextView impulseHead = sectionLabel("REVERB IMPULSE");
        settingsPanel.addView(impulseHead, marginTop(10));
        Spinner impulseSpinner = new Spinner(this);
        ArrayAdapter<String> impulseAdapter = new ArrayAdapter<>(
            this, android.R.layout.simple_spinner_dropdown_item, SparseImpulseReverb.PROFILES
        );
        impulseSpinner.setAdapter(impulseAdapter);
        impulseSpinner.setSelection(indexOf(SparseImpulseReverb.PROFILES, reverbProfile));
        impulseSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                reverbProfile = SparseImpulseReverb.PROFILES[position];
                if (gateEngine != null) gateEngine.setReverbProfile(reverbProfile);
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
        settingsPanel.addView(impulseSpinner);

        addPercentSlider(settingsPanel, "REVERB AMOUNT", gateReverb, value -> {
            gateReverb = value;
            if (gateEngine != null) gateEngine.setReverbAmount(value);
        });
        addPercentSlider(settingsPanel, "OUTPUT", output, value -> {
            output = value;
            if (gateEngine != null) gateEngine.setOutput(value);
        });

        TextView ledgerHead = sectionLabel("GATE EXPOSURE LEDGER");
        page.addView(ledgerHead, marginTop(18));
        ledgerText = text("No exposures yet. Move the gate above zero, then manually return it to zero.", 11, MUTED, false);
        ledgerText.setTypeface(Typeface.MONOSPACE);
        ledgerText.setPadding(dp(14), dp(14), dp(14), dp(14));
        ledgerText.setBackground(panelDrawable());
        page.addView(ledgerText);

        setContentView(scroll);
    }

    private void addFineTuneSlider(LinearLayout page) {
        LinearLayout wrapBox = vertical();
        wrapBox.setPadding(0, dp(12), 0, 0);
        LinearLayout head = horizontal();
        TextView label = text("FINE TUNE", 11, TEXT, true);
        TextView value = text(String.format(Locale.US, "%+.1f st", fineTuneSemitones), 11, CYAN, true);
        value.setGravity(Gravity.END);
        head.addView(label, weight());
        head.addView(value, wrap());
        SeekBar bar = new SeekBar(this);
        bar.setMax(120);
        bar.setProgress(Math.round((fineTuneSemitones + 6f) * 10f));
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(VIOLET));
        bar.setThumbTintList(android.content.res.ColorStateList.valueOf(VIOLET));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                fineTuneSemitones = progress / 10f - 6f;
                value.setText(String.format(Locale.US, "%+.1f st", fineTuneSemitones));
                if (gateEngine != null) gateEngine.setFineTuneSemitones(fineTuneSemitones);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        wrapBox.addView(head);
        wrapBox.addView(bar);
        page.addView(wrapBox);
    }

    private interface FloatSetter { void set(float value); }

    private void addPercentSlider(LinearLayout page, String labelText, float initial, FloatSetter setter) {
        LinearLayout wrapBox = vertical();
        wrapBox.setPadding(0, dp(10), 0, 0);
        LinearLayout head = horizontal();
        TextView label = text(labelText, 11, TEXT, true);
        TextView value = text(Math.round(initial * 100) + "%", 11, CYAN, true);
        value.setGravity(Gravity.END);
        head.addView(label, weight());
        head.addView(value, wrap());
        SeekBar bar = new SeekBar(this);
        bar.setMax(100);
        bar.setProgress(Math.round(initial * 100));
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(CYAN));
        bar.setThumbTintList(android.content.res.ColorStateList.valueOf(CYAN));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                float v = progress / 100f;
                value.setText(progress + "%");
                setter.set(v);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        wrapBox.addView(head);
        wrapBox.addView(bar);
        page.addView(wrapBox);
    }

    private String roomLevel(){
        try{int amplitude=recorder.getMaxAmplitude();return amplitude==0?"":String.format(Locale.US,"%.0f dBFS peak",20*Math.log10(amplitude/32768.0));}catch(Exception e){return "";}
    }

    private void startRoomRecorder() {
        if (currentSession == null || recorder != null) return;
        File out = store.roomAudioFile(currentSession.id);
        try {
            recorder = new MediaRecorder();
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setAudioSamplingRate(44100);
            recorder.setAudioEncodingBitRate(128000);
            recorder.setOutputFile(out.getAbsolutePath());
            recorder.prepare();
            recorder.start();
            currentSession.roomAudioPath = out.getAbsolutePath();
            lastRoomStart=SystemClock.elapsedRealtime();
            currentSession.roomOffsetMs=gateEngine==null?-1:Math.max(0,lastRoomStart-gateEngine.getStartElapsed());
        } catch (Exception e) {
            try { if (recorder != null) recorder.release(); } catch (Exception ignored) {}
            recorder = null;
            currentSession.roomAudioPath = null;
            out.delete();
            Toast.makeText(this, "Room microphone unavailable: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void stopRoomRecorder() {
        if (recorder == null) return;
        try { recorder.stop(); }
        catch (Exception e) {
            if (currentSession != null && currentSession.roomAudioPath != null) {
                new File(currentSession.roomAudioPath).delete();
                currentSession.roomAudioPath = null;
            }
        }
        try { recorder.release(); } catch (Exception ignored) {}
        recorder = null;
    }

    private void markMoment() {
        if (currentSession == null) return;
        SessionStore.Marker marker = new SessionStore.Marker();
        marker.offsetMs = gateEngine==null?0:gateEngine.getRenderedDurationMs();
        marker.label = "Marked what I heard " + (currentSession.markers.size() + 1);
        currentSession.markers.add(marker);
        Toast.makeText(this, "Marked at " + formatDuration(marker.offsetMs), Toast.LENGTH_SHORT).show();
    }

    private void stopAndSaveSession() {
        if (currentSession == null) {
            showHome();
            return;
        }
        if (gateBar != null && gateBar.getProgress() > 0) gateBar.setProgress(0);

        SessionStore.Session finished = currentSession;
        getSharedPreferences("ech0void.native",MODE_PRIVATE).edit()
            .putString("bank",selectedGateBank).putFloat("fine",fineTuneSemitones)
            .putFloat("wet",gateReverb).putBoolean("reverb",reverbEnabled)
            .putString("profile",reverbProfile).putBoolean("room",roomEnabled)
            .putFloat("output",output).apply();
        stopActiveSession(true);

        if (finished.internalAudioPath != null && !hasFile(finished.internalAudioPath)) {
            finished.internalAudioPath = null;
        }
        if (finished.roomAudioPath != null && !hasFile(finished.roomAudioPath)) {
            finished.roomAudioPath = null;
        }

        try {
            store.save(finished);
            Toast.makeText(this, "Session saved locally", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "Session save failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
        showSessionDetail(finished);
    }

    private void stopActiveSession(boolean finalize) {
        mainHandler.removeCallbacks(gateUiTick);
        if (gateEngine != null) {
            if(currentSession!=null)currentSession.audioRoute=gateEngine.getAudioRoute();
            gateEngine.stop();
            if(currentSession!=null){
                currentSession.durationMs=gateEngine.getRenderedDurationMs();
                currentSession.incomplete=engineError!=null||!gateEngine.isCaptureValid();
                if(!gateEngine.isCaptureValid())currentSession.internalAudioPath=null;
            }
            gateEngine = null;
        }
        stopRoomRecorder();

        currentSession = null;
        gateBar = null;
        gateScope = null;
    }

    @Override
    public void onGateEvent(SessionStore.SourceEvent event) {
        SessionStore.Session session = currentSession;
        if (session != null) {
            synchronized (session.events) { session.events.add(event); }
        }
        runOnUiThread(() -> {
            String line = String.format(
                Locale.US,
                "%s  %s\n     %s",
                formatDuration(event.offsetMs),
                event.label,
                event.effect
            );
            ledgerLines.addFirst(line);
            while (ledgerLines.size() > 8) ledgerLines.removeLast();
            if (ledgerText != null) ledgerText.setText(String.join("\n\n", ledgerLines));
        });
    }

    @Override
    public void onEngineError(String message) {
        runOnUiThread(() -> {
            engineError=message;setStatus(message, DANGER);
            Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        });
    }

    private void showVault() {
        stopPlayback();
        ScrollView scroll = shell();
        LinearLayout page = page(scroll);
        TextView back = small("← HOME", MUTED);
        back.setOnClickListener(v -> showHome());
        page.addView(back);

        addKicker(page, "LOCAL SESSION VAULT");
        addTitle(page, "Review the exposure.");
        List<SessionStore.Session> sessions = store.list();
        EditText search=new EditText(this);search.setSingleLine(true);search.setHint("Search date, title or notes");search.setTextColor(TEXT);search.setHintTextColor(MUTED);search.setBackground(panelDrawable());search.setPadding(dp(12),dp(8),dp(12),dp(8));page.addView(search,marginTop(8));
        LinearLayout results=vertical();page.addView(results,marginTop(8));
        java.util.function.Consumer<String> render=query->{
        results.removeAllViews();
        if (sessions.isEmpty()) {
            results.addView(card("NO SESSIONS YET", "Run Ech0Gate, manually expose the bank a few times, then stop + save."));
        } else {
            for (SessionStore.Session session : sessions) {
                String needle=query.toLowerCase(Locale.ROOT);
                String hay=(session.title+" "+session.mode+" "+session.notes+" "+formatDate(session.startedAt)).toLowerCase(Locale.ROOT);
                if(!hay.contains(needle))continue;
                LinearLayout box = vertical();
                box.setPadding(dp(16), dp(15), dp(16), dp(15));
                box.setBackground(panelDrawable());
                box.addView(text((session.favourite?"★  ":"")+(session.title.isEmpty()?session.mode:session.title), 17, TEXT, true));
                TextView meta = text(
                    formatDate(session.startedAt) + "  •  " + formatDuration(session.durationMs)+(session.incomplete?"  •  incomplete":"")
                        + "\n" + session.events.size() + " gate exposures  •  " + session.markers.size() + " marks"
                        + "\n" + (hasFile(session.internalAudioPath) ? "internal WAV ✓" : "internal WAV —")
                        + "  •  " + (hasFile(session.roomAudioPath) ? "room mic ✓" : "room mic —"),
                    12, MUTED, false
                );
                meta.setPadding(0, dp(6), 0, 0);
                box.addView(meta);
                box.setOnClickListener(v -> showSessionDetail(session));
                results.addView(box, marginTop(10));
            }
        }
        };
        render.accept("");
        search.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int st,int count,int after){}
            public void onTextChanged(CharSequence s,int st,int before,int count){render.accept(s.toString());}
            public void afterTextChanged(android.text.Editable e){}
        });
        setContentView(scroll);
    }

    private void showSessionDetail(SessionStore.Session session) {
        stopPlayback();
        ScrollView scroll = shell();
        LinearLayout page = page(scroll);
        TextView back = small("← SESSION VAULT", MUTED);
        back.setOnClickListener(v -> showVault());
        page.addView(back);

        addKicker(page, "SESSION REVIEW // MANUAL GATE");
        addTitle(page,session.title.isEmpty()?formatDate(session.startedAt):session.title);
        if(session.incomplete)page.addView(card("RECOVERED / INCOMPLETE","Some audio or ledger data may be missing. Verify the saved tracks before reviewing."),marginTop(8));
        LinearLayout titleRow=horizontal();EditText titleEdit=new EditText(this);titleEdit.setSingleLine(true);titleEdit.setHint("Session name");titleEdit.setText(session.title);titleEdit.setTextColor(TEXT);titleEdit.setHintTextColor(MUTED);titleRow.addView(titleEdit,weight());
        CheckBox fav=new CheckBox(this);fav.setText("Favourite");fav.setTextColor(AMBER);fav.setChecked(session.favourite);titleRow.addView(fav,wrap());page.addView(titleRow,marginTop(8));
        page.addView(card(
            "SESSION SUMMARY",
            "Duration: " + formatDuration(session.durationMs)
                + "\nGate exposures: " + session.events.size()
                + "\nMarked moments: " + session.markers.size()
                + "\nClean internal output: " + (hasFile(session.internalAudioPath) ? "saved" : "not available")
                + "\nRoom microphone: " + (hasFile(session.roomAudioPath) ? "saved" : "not available")
        ));

        page.addView(card(
            "PROVENANCE",
            "The internal WAV is the direct Ech0Gate output. The room recording is a separate microphone path and may contain speaker bleed. The ledger records which bank/playhead window was exposed and how the manual gate/reverb were set."
        ), marginTop(10));

        if(!"Null / Control".equals(session.mode))addReviewTrack(page,session.internalAudioPath,"DIRECT GATE OUTPUT",0,session);
        addReviewTrack(page,session.roomAudioPath,"ROOM MICROPHONE",session.roomOffsetMs,session);
        if(session.roomOffsetMs>=0)page.addView(body("Estimated room start offset: "+session.roomOffsetMs+" ms. Audio clocks are not sample-synchronised."));
        if(!session.markers.isEmpty()){
            page.addView(sectionLabel("MARKED MOMENTS"),marginTop(14));
            page.addView(body("Listen from 3 seconds before each mark. Room timing is approximate."));
            for(SessionStore.Marker marker:session.markers){
                page.addView(text(formatDuration(marker.offsetMs)+"   /   "+marker.label,13,AMBER,true),marginTop(10));
                LinearLayout row=horizontal();
                if(hasFile(session.roomAudioPath)){
                    long roomTime=marker.offsetMs-Math.max(0,session.roomOffsetMs);
                    Button room=secondaryButton(roomTime<0?"BEFORE MIC":"▶ ROOM");
                    room.setEnabled(roomTime>=0);
                    room.setOnClickListener(v->playAt(session.roomAudioPath,Math.max(0,roomTime-3000),1f));
                    row.addView(room,weight());
                }
                if(hasFile(session.internalAudioPath)&&!"Null / Control".equals(session.mode)){
                    Button direct=secondaryButton("▶ GATE");
                    direct.setOnClickListener(v->playAt(session.internalAudioPath,Math.max(0,marker.offsetMs-3000),1f));
                    row.addView(direct,weight());
                }
                if(row.getChildCount()==0)row.addView(body("No playable recording for this mark."));
                page.addView(row,marginTop(5));
            }
        }
        Button reveal=secondaryButton("REVEAL SOURCE LEDGER");page.addView(reveal,marginTop(10));
        StringBuilder events = new StringBuilder();
        int max = Math.min(100, session.events.size());
        for (int i = 0; i < max; i++) {
            SessionStore.SourceEvent event = session.events.get(i);
            events.append(formatDuration(event.offsetMs)).append("  ")
                .append(event.label).append("\n  ")
                .append(event.sourceId).append(event.bankHash==null?"":" / SHA "+event.bankHash.substring(0,Math.min(12,event.bankHash.length()))).append("\n  ")
                .append(event.effect).append("\n\n");
        }
        if (session.events.size() > max) {
            events.append("… +").append(session.events.size() - max).append(" more events in JSON export");
        }
        View evidenceCard=card("GATE EXPOSURE LEDGER",events.length()==0?"No completed exposures.":events.toString().trim());
        evidenceCard.setVisibility(View.GONE);page.addView(evidenceCard,marginTop(10));reveal.setOnClickListener(v->{boolean visible=evidenceCard.getVisibility()==View.VISIBLE;evidenceCard.setVisibility(visible?View.GONE:View.VISIBLE);reveal.setText(visible?"REVEAL SOURCE LEDGER":"HIDE SOURCE LEDGER");});

        page.addView(sectionLabel("SESSION NOTES"), marginTop(16));
        EditText notes = new EditText(this);
        notes.setText(session.notes);
        notes.setTextColor(TEXT);
        notes.setHintTextColor(MUTED);
        notes.setHint("What did you think you heard? What should be reviewed again?");
        notes.setMinLines(3);
        notes.setGravity(Gravity.TOP);
        notes.setPadding(dp(14), dp(12), dp(14), dp(12));
        notes.setBackground(panelDrawable());
        page.addView(notes);

        Button saveNotes = secondaryButton("SAVE NOTES");
        saveNotes.setOnClickListener(v -> {
            session.notes = notes.getText().toString();session.title=titleEdit.getText().toString().trim();session.favourite=fav.isChecked();
            try {
                store.save(session);
                Toast.makeText(this, "Notes saved", Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                Toast.makeText(this, "Could not save notes", Toast.LENGTH_SHORT).show();
            }
        });
        page.addView(saveNotes, marginTop(10));

        Button share = primaryButton("EXPORT COMPLETE EVIDENCE ZIP");
        share.setOnClickListener(v -> {
            session.notes=notes.getText().toString();session.title=titleEdit.getText().toString().trim();session.favourite=fav.isChecked();
            try{store.save(session);}catch(Exception e){Toast.makeText(this,"Could not save notes",Toast.LENGTH_SHORT).show();return;}
            share.setEnabled(false);share.setText("PACKAGING EVIDENCE…");
            io.execute(()->{try{
                File file=EvidenceExport.create(this,store,session);
                runOnUiThread(()->{share.setText("EXPORT COMPLETE EVIDENCE ZIP");share.setEnabled(true);if(isDestroyed()||isFinishing())return;
                    android.net.Uri uri=android.net.Uri.parse("content://"+getPackageName()+".evidence/"+file.getName());
                    Intent intent=new Intent(Intent.ACTION_SEND);intent.setType("application/zip");intent.putExtra(Intent.EXTRA_STREAM,uri);intent.setClipData(android.content.ClipData.newRawUri("Evidence",uri));intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);startActivity(Intent.createChooser(intent,"Export investigation"));});
            }catch(Exception e){runOnUiThread(()->{share.setEnabled(true);share.setText("EXPORT COMPLETE EVIDENCE ZIP");Toast.makeText(this,"Export failed: "+e.getMessage(),Toast.LENGTH_LONG).show();});}});
        });
        page.addView(share, marginTop(10));

        Button delete = dangerButton("DELETE LOCAL SESSION");
        delete.setOnClickListener(v -> {
            new AlertDialog.Builder(this).setTitle("Delete this investigation?").setMessage("Both original recordings and all notes will be deleted. Export first if you want to keep them.").setNegativeButton("Cancel",null).setPositiveButton("Delete",(d,w)->{stopPlayback();store.delete(session.id);showVault();}).show();
        });
        page.addView(delete, marginTop(10));
        setContentView(scroll);
    }

    private void showBankLab(){
        stopPlayback();ScrollView scroll=shell();LinearLayout page=page(scroll);
        TextView back=small("← HOME",MUTED);back.setOnClickListener(v->showHome());page.addView(back);
        addKicker(page,"SOURCE LAB / RAW MATERIAL");addTitle(page,"Know the source.");
        page.addView(body("This is direct audition of the finished speech banks, not an investigation or a detected response. Each individual profile has separate human source material."));
        String[] ids=new AudioBank(this).realBankIds();
        String manifest="";
        try(java.io.InputStream in=getResources().openRawResource(R.raw.bank_manifest)){java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream();byte[] buffer=new byte[8192];int n;while((n=in.read(buffer))!=-1)bytes.write(buffer,0,n);manifest=bytes.toString("UTF-8");}catch(Exception ignored){}
        org.json.JSONArray entries=null;try{entries=new org.json.JSONArray(manifest);}catch(Exception ignored){}
        for(String id:ids){
            String label=new AudioBank(this).realBankLabel(id),detail="Finished wordless source stream";
            if(entries!=null)for(int i=0;i<entries.length();i++){
                org.json.JSONObject e=entries.optJSONObject(i);
                if(e!=null&&("bank_"+id).equals(e.optString("resource")))detail=e.optString("reader","Mixed independent readers")+"  /  "+e.optInt("duration_sec",180)+" seconds  /  "+e.optInt("unique_chunk_count")+" unique chunks";
            }
            final String bankId=id;LinearLayout b=vertical();b.setBackground(panelDrawable());b.setPadding(dp(14),dp(12),dp(14),dp(12));
            b.addView(text(label,16,TEXT,true));b.addView(body(detail));
            Button audition=secondaryButton("AUDITION RAW BANK");audition.setOnClickListener(v->{
                stopPlayback();int resource=getResources().getIdentifier("bank_"+bankId,"raw",getPackageName());
                try{player=MediaPlayer.create(this,resource);if(player==null)throw new IllegalStateException("Source unavailable");player.setVolume(.65f,.65f);player.setOnCompletionListener(mp->stopPlayback());player.start();}catch(Exception ex){stopPlayback();Toast.makeText(this,ex.getMessage(),Toast.LENGTH_SHORT).show();}
            });b.addView(audition);page.addView(b,marginTop(8));
        }
        Button stop=secondaryButton("STOP AUDITION");stop.setOnClickListener(v->stopPlayback());page.addView(stop,marginTop(10));setContentView(scroll);
    }

    private void showFieldMonitor(){
        stopPlayback();ScrollView scroll=shell();LinearLayout page=page(scroll);
        TextView back=small("← HOME",MUTED);back.setOnClickListener(v->showHome());page.addView(back);
        addKicker(page,"SEPARATE MEASUREMENT TOOL");addTitle(page,"Field monitor");
        page.addView(body("Actual physical sensor measurements only. These never change Ech0Gate's source, playhead or exposure."));
        android.hardware.SensorManager sm=(android.hardware.SensorManager)getSystemService(SENSOR_SERVICE);
        TextView mag=text("Magnetometer: unavailable",18,CYAN,true),acc=text("Accelerometer: unavailable",18,VIOLET,true),gyro=text("Gyroscope: unavailable",18,AMBER,true);
        page.addView(mag,marginTop(18));page.addView(acc,marginTop(16));page.addView(gyro,marginTop(16));
        android.hardware.SensorEventListener listener=new android.hardware.SensorEventListener(){
            public void onAccuracyChanged(android.hardware.Sensor sensor,int accuracy){}
            public void onSensorChanged(android.hardware.SensorEvent e){
                double v=Math.sqrt(e.values[0]*e.values[0]+e.values[1]*e.values[1]+e.values[2]*e.values[2]);
                if(e.sensor.getType()==android.hardware.Sensor.TYPE_MAGNETIC_FIELD)mag.setText(String.format(Locale.US,"Magnetic field  %.2f µT",v));
                else if(e.sensor.getType()==android.hardware.Sensor.TYPE_ACCELEROMETER)acc.setText(String.format(Locale.US,"Acceleration  %.2f m/s²",v));
                else if(e.sensor.getType()==android.hardware.Sensor.TYPE_GYROSCOPE)gyro.setText(String.format(Locale.US,"Angular speed  %.3f rad/s",v));
            }
        };
        if(sm!=null)stopFieldMonitor=()->sm.unregisterListener(listener);
        if(sm!=null)page.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
            public void onViewAttachedToWindow(View v){for(int type:new int[]{android.hardware.Sensor.TYPE_MAGNETIC_FIELD,android.hardware.Sensor.TYPE_ACCELEROMETER,android.hardware.Sensor.TYPE_GYROSCOPE}){android.hardware.Sensor sensor=sm.getDefaultSensor(type);if(sensor!=null)sm.registerListener(listener,sensor,android.hardware.SensorManager.SENSOR_DELAY_UI);}}
            public void onViewDetachedFromWindow(View v){sm.unregisterListener(listener);}
        });
        page.addView(body("A phone magnetometer measures magnetic flux density, not the entire electromagnetic spectrum. Motion, magnets and electronics can affect readings."));
        setContentView(scroll);
    }

    private void showInfo() {
        stopPlayback();
        ScrollView scroll = shell();
        LinearLayout page = page(scroll);
        TextView back = small("← HOME", MUTED);
        back.setOnClickListener(v -> showHome());
        page.addView(back);

        addKicker(page, "ECH0VOID // CORE TRUTH");
        addTitle(page, "The signal methodology");
        page.addView(card(
            "MANUAL CORE",
            "The bank playhead always moves. The noise gate is the only exposure control. Releasing the slider does not close it. Opening the gate does not trigger a fragment, reset the playhead or consult a sensor."
        ));
        page.addView(card(
            "VOICE BANKS",
            "Each profile is rendered from a real long-form reader source before the APK is built. Pitch/fine-tune is a separate optional control and is not used to manufacture bank identity."
        ), marginTop(10));
        page.addView(card(
            "REVERB",
            "Eight finite sparse impulse profiles provide different room/plate/hall-style tails. Reverb can be switched fully off to audit the raw gate output."
        ), marginTop(10));
        page.addView(card(
            "NO PARANORMAL AUTOMATION",
            "No AI spirit messages, random dictionary words, TTS entities, sensor-selected chunks or autonomous gate openings occur in this core mode."
        ), marginTop(10));

        Button replay = secondaryButton("REPLAY INTRO + DISCLOSURE");
        replay.setOnClickListener(v -> {
            getSharedPreferences("ech0void.native", MODE_PRIVATE).edit().remove("hsb.core.v4.intro").apply();
            showWelcome();
        });
        page.addView(replay, marginTop(14));
        setContentView(scroll);
    }

    private void shareSessionJson(SessionStore.Session session) {
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("application/json");
        intent.putExtra(Intent.EXTRA_SUBJECT, "Ech0Void session " + session.id);
        intent.putExtra(Intent.EXTRA_TEXT, store.exportJson(session));
        startActivity(Intent.createChooser(intent, "Share Ech0Void session log"));
    }

    private void addReviewTrack(LinearLayout page,String path,String label,long offset,SessionStore.Session session){
        if(!hasFile(path)){page.addView(card(label,"Recording unavailable"),marginTop(8));return;}
        LinearLayout box=vertical();box.setPadding(dp(14),dp(12),dp(14),dp(12));box.setBackground(panelDrawable());
        box.addView(sectionLabel(label));
        ReviewWaveView overview=path.endsWith(".wav")?new ReviewWaveView(this):null;
        if(overview!=null){box.addView(overview);io.execute(()->{try{float[] envelope=ReviewWaveView.read(new File(path));runOnUiThread(()->overview.setEnvelope(envelope));}catch(Exception ignored){}});}
        SeekBar seek=new SeekBar(this);int duration=0;
        try{android.media.MediaMetadataRetriever meta=new android.media.MediaMetadataRetriever();try{meta.setDataSource(path);duration=Integer.parseInt(meta.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION));}finally{meta.release();}}catch(Exception ignored){}
        seek.setMax(Math.max(1,duration));seek.setContentDescription("Seek "+label);
        TextView position=small("00:00 / "+formatDuration(duration),MUTED);box.addView(position);
        box.addView(seek);
        LinearLayout buttons=horizontal();Button play=primaryButton("PLAY"),stop=secondaryButton("STOP"),slow=secondaryButton("0.75×");
        buttons.addView(play,weight());buttons.addView(space(dp(5)));buttons.addView(stop,weight());buttons.addView(space(dp(5)));buttons.addView(slow,weight());box.addView(buttons);
        final int total=duration;
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar bar,int value,boolean user){position.setText(formatDuration(value)+" / "+formatDuration(total));if(overview!=null)overview.setPosition(value/(float)Math.max(1,total));if(user&&player!=null&&path.equals(playingPath))try{player.seekTo(value);}catch(Exception ignored){}}
            public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}
        });
        play.setOnClickListener(v->playAt(path,seek.getProgress(),1f));
        slow.setOnClickListener(v->playAt(path,seek.getProgress(),.75f));
        stop.setOnClickListener(v->stopPlayback());
        Runnable updater=new Runnable(){public void run(){if(!box.isAttachedToWindow())return;if(player!=null&&path.equals(playingPath))try{seek.setProgress(player.getCurrentPosition());}catch(Exception ignored){}mainHandler.postDelayed(this,200);}};
        box.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){public void onViewAttachedToWindow(View v){mainHandler.post(updater);}public void onViewDetachedFromWindow(View v){mainHandler.removeCallbacks(updater);}});
        page.addView(box,marginTop(10));
    }
    private void playAt(String path,long ms,float speed){
        stopPlayback();
        try{
            MediaPlayer next=new MediaPlayer();player=next;playingPath=path;next.setDataSource(path);next.prepare();long at=Math.min(Math.max(0,ms),next.getDuration());
            if(android.os.Build.VERSION.SDK_INT>=26)next.seekTo(at,MediaPlayer.SEEK_CLOSEST);
            else next.seekTo((int)at);
            next.setOnCompletionListener(mp->{if(player==mp)stopPlayback();});next.setPlaybackParams(next.getPlaybackParams().setSpeed(speed));next.start();
        }catch(Exception e){stopPlayback();Toast.makeText(this,"Playback failed: "+e.getMessage(),Toast.LENGTH_LONG).show();}
    }

    private void toggleAudio(String path, String label) {
        if (player != null) {
            stopPlayback();
            Toast.makeText(this, "Playback stopped", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            player = new MediaPlayer();
            player.setDataSource(path);
            player.prepare();
            player.setOnCompletionListener(mp -> stopPlayback());
            player.start();
            Toast.makeText(this, "Playing " + label, Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            stopPlayback();
            Toast.makeText(this, "Playback failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void stopPlayback() {
        if (player == null) return;
        try { player.stop(); } catch (Exception ignored) {}
        try { player.release(); } catch (Exception ignored) {}
        player = null;playingPath=null;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if(requestCode==MIC_REQUEST)requestingMic=false;
        if (requestCode == MIC_REQUEST && currentSession != null && roomEnabled) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startRoomRecorder();
            } else {
                Toast.makeText(this, "Room mic denied — Ech0Gate still runs and records its clean internal output", Toast.LENGTH_LONG).show();
            }
        }
    }

    @Override protected void onStop(){
        super.onStop();
        if(stopFieldMonitor!=null){stopFieldMonitor.run();stopFieldMonitor=null;showHome();}
        if(launching){launchToken++;launching=false;showHome();}
        if(!requestingMic && currentSession!=null)stopAndSaveSession();
        stopPlayback();
    }
    @Override public void onBackPressed(){
        if(launching){launchToken++;launching=false;showHome();return;}
        if(currentSession!=null){new AlertDialog.Builder(this).setTitle("End investigation?").setMessage("Save the current recording and exposure ledger.").setPositiveButton("Save",(d,w)->stopAndSaveSession()).setNegativeButton("Keep investigating",null).show();return;}
        stopPlayback();showHome();
    }

    @Override
    protected void onDestroy() {
        stopPlayback();
        mainHandler.removeCallbacksAndMessages(null);
        if(currentSession!=null)stopAndSaveSession();
        launchToken++;io.shutdownNow();
        super.onDestroy();
    }

    private View modeCard(String title, String description, int accent, Runnable onPress) {
        LinearLayout box = vertical();
        box.setPadding(dp(18), dp(17), dp(18), dp(17));
        box.setBackground(panelDrawable());
        box.addView(text(title, 18, TEXT, true));
        TextView d = text(description, 13, MUTED, false);
        d.setPadding(0, dp(7), 0, dp(11));
        box.addView(d);
        box.addView(text("OPEN INSTRUMENT  →", 11, accent, true));
        box.setOnClickListener(v -> onPress.run());
        return box;
    }

    private ScrollView shell() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(BG);
        scroll.setOnApplyWindowInsetsListener((v,insets)->{v.setPadding(0,insets.getSystemWindowInsetTop(),0,insets.getSystemWindowInsetBottom());return insets;});
        return scroll;
    }

    private LinearLayout page(ScrollView scroll) {
        LinearLayout page = vertical();
        page.setPadding(dp(20), dp(28), dp(20), dp(48));
        scroll.addView(page, match());
        return page;
    }

    private LinearLayout vertical() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout horizontal() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.HORIZONTAL);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    private void addKicker(LinearLayout page, String value) {
        TextView v = text(value, 10, CYAN, true);
        v.setLetterSpacing(.16f);
        page.addView(v);
    }

    private void addTitle(LinearLayout page, String value) {
        TextView v = text(value, 32, TEXT, true);
        v.setPadding(0, dp(6), 0, dp(10));
        page.addView(v);
    }

    private TextView sectionLabel(String value) {
        TextView v = text(value, 11, CYAN, true);
        v.setLetterSpacing(.08f);
        return v;
    }

    private TextView metric(LinearLayout parent, String label, String value) {
        LinearLayout box = vertical();
        box.addView(text(label, 9, MUTED, true));
        TextView v = text(value, 14, TEXT, true);
        v.setPadding(0, dp(4), 0, 0);
        box.addView(v);
        parent.addView(box, weight());
        return v;
    }

    private LinearLayout card(String title, String content) {
        LinearLayout box = vertical();
        box.setPadding(dp(16), dp(15), dp(16), dp(15));
        box.setBackground(panelDrawable());
        TextView h = text(title, 11, TEXT, true);
        h.setLetterSpacing(.08f);
        TextView b = text(content, 12, MUTED, false);
        b.setPadding(0, dp(7), 0, 0);
        box.addView(h);
        box.addView(b);
        return box;
    }

    private TextView body(String value) {
        TextView v = text(value, 14, MUTED, false);
        v.setPadding(0, dp(4), 0, dp(8));
        return v;
    }

    private TextView small(String value, int color) {
        TextView v = text(value, 11, color, true);
        v.setLetterSpacing(.08f);
        return v;
    }

    private TextView text(String value, int sp, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextSize(sp);
        v.setTextColor(color);
        v.setLineSpacing(0, 1.18f);
        if (bold) v.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return v;
    }

    private Button primaryButton(String label) { return button(label, CYAN, Color.rgb(2, 16, 20)); }
    private Button dangerButton(String label) { return button(label, DANGER, Color.WHITE); }

    private Button secondaryButton(String label) {
        Button button = button(label, PANEL, TEXT);
        button.setBackground(panelDrawable());
        return button;
    }

    private Button button(String label, int background, int foreground) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(11);
        b.setTextColor(foreground);
        b.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        b.setAllCaps(false);
        b.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(background);
        bg.setCornerRadius(dp(14));
        b.setBackground(bg);
        return b;
    }

    private GradientDrawable panelDrawable() {
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xff101924,0xff090d16});
        bg.setStroke(dp(1), BORDER);
        bg.setCornerRadius(dp(16));
        return bg;
    }

    private void setStatus(String value, int color) {
        if (statusValue != null) {
            statusValue.setText(value);
            statusValue.setTextColor(color);
        }
    }

    private static int indexOf(String[] values, String wanted) {
        for (int i = 0; i < values.length; i++) if (values[i].equals(wanted)) return i;
        return 0;
    }

    private static String formatDuration(long ms) {
        long total = Math.max(0, ms) / 1000;
        return String.format(Locale.US, "%02d:%02d", total / 60, total % 60);
    }

    private static String formatDate(long millis) {
        return new SimpleDateFormat("d MMM yyyy • h:mm a", Locale.getDefault()).format(new Date(millis));
    }

    private static boolean hasFile(String path) {
        return path != null && new File(path).exists() && new File(path).length() > 44;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private LinearLayout.LayoutParams marginTop(int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        params.topMargin = dp(top);
        return params;
    }

    private LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    }

    private LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private ViewGroup.LayoutParams match() {
        return new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private Space space(int width) {
        Space space = new Space(this);
        space.setLayoutParams(new LinearLayout.LayoutParams(width, 1));
        return space;
    }
}
