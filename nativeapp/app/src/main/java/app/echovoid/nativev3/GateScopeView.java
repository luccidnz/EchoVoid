package app.echovoid.nativev3;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** Radial gate control status, measured waveform and actual spectral waterfall. */
public final class GateScopeView extends View {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path line=new Path();
    private final float[][] waterfall=new float[34][SignalAnalysis.BANDS];
    private int row=0;
    private float gate=0;
    private SignalAnalysis signal;
    public GateScopeView(Context context){super(context);setMinimumHeight(Math.round(dp(280)));setContentDescription("Manual gate, measured output waveform and spectrum");}
    public void update(float gate,SignalAnalysis signal){
        this.gate=gate;this.signal=signal;
        if(signal!=null){System.arraycopy(signal.spectrum,0,waterfall[row],0,SignalAnalysis.BANDS);row=(row+1)%waterfall.length;}
        postInvalidateOnAnimation();
    }
    private float dp(float x){return x*getResources().getDisplayMetrics().density;}
    protected void onDraw(Canvas c){
        super.onDraw(c);float w=getWidth(),h=getHeight(),cx=w/2,cy=h*.36f,r=Math.min(w,h)*.245f;
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(new RadialGradient(cx,cy,r*1.8f,new int[]{0xff132539,0xff080e17,0xff04070c},null,Shader.TileMode.CLAMP));
        c.drawRoundRect(0,0,w,h,dp(16),dp(16),paint);paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(1));paint.setColor(0xff243747);
        for(int i=0;i<4;i++)c.drawCircle(cx,cy,r*(.43f+i*.19f),paint);
        for(int i=0;i<60;i++){
            double a=i*Math.PI/30;float l=i%5==0?dp(9):dp(4);
            paint.setColor(i%5==0?0xff7695ab:0xff304252);
            c.drawLine(cx+(float)Math.cos(a)*(r-l),cy+(float)Math.sin(a)*(r-l),cx+(float)Math.cos(a)*r,cy+(float)Math.sin(a)*r,paint);
        }
        paint.setColor(0xff2d3b50);paint.setStrokeWidth(dp(3));
        c.drawArc(cx-r*.92f,cy-r*.92f,cx+r*.92f,cy+r*.92f,-225,270,false,paint);
        paint.setColor(gate>0?0xff42e8df:0xff717d98);paint.setStrokeWidth(dp(3));
        c.drawArc(cx-r*.92f,cy-r*.92f,cx+r*.92f,cy+r*.92f,-225,270*gate,false,paint);
        if(signal!=null){
            line.reset();for(int i=0;i<signal.spectrum.length;i++){
                double a=-Math.PI/2+Math.PI*2*i/signal.spectrum.length;
                float rr=r*(.49f+.32f*signal.spectrum[i]);
                float x=cx+(float)Math.cos(a)*rr,y=cy+(float)Math.sin(a)*rr;if(i==0)line.moveTo(x,y);else line.lineTo(x,y);
            }line.close();paint.setColor(0xff9769e8);paint.setStrokeWidth(dp(1.5f));c.drawPath(line,paint);
        }
        paint.setStyle(Paint.Style.FILL);paint.setTextAlign(Paint.Align.CENTER);paint.setTypeface(Typeface.create("sans-serif-condensed",Typeface.BOLD));
        paint.setTextSize(dp(21));paint.setColor(0xffe6edf4);c.drawText(Math.round(gate*100)+"%",cx,cy+dp(2),paint);
        paint.setTextSize(dp(9));paint.setColor(gate>0?0xff42e8df:0xff9aaac1);c.drawText(gate>0?"MANUAL EXPOSURE":"GATE CLOSED",cx,cy+dp(19),paint);
        paint.setTextAlign(Paint.Align.LEFT);paint.setTextSize(dp(9));paint.setColor(0xff9aaac1);c.drawText("DIRECT PCM   /   WAVEFORM",dp(12),h*.69f,paint);
        float y=h*.76f;paint.setStrokeWidth(dp(1));paint.setColor(0xff253747);c.drawLine(dp(12),y,w-dp(12),y,paint);
        if(signal!=null){line.reset();for(int i=0;i<signal.waveform.length;i++){
            float x=dp(12)+(w-dp(24))*i/(signal.waveform.length-1), yy=y-signal.waveform[i]*dp(27);
            if(i==0)line.moveTo(x,yy);else line.lineTo(x,yy);
        }paint.setStyle(Paint.Style.STROKE);paint.setColor(0xff42e8df);c.drawPath(line,paint);paint.setStyle(Paint.Style.FILL);}
        float top=h*.83f,bottom=h-dp(11),cellW=(w-dp(24))/SignalAnalysis.BANDS,cellH=(bottom-top)/waterfall.length;
        for(int j=0;j<waterfall.length;j++)for(int b=0;b<SignalAnalysis.BANDS;b++){
            float v=waterfall[(row+j)%waterfall.length][b];paint.setColor(Color.rgb((int)(9+v*84),(int)(15+v*v*189),(int)(28+v*190)));
            c.drawRect(dp(12)+b*cellW,top+j*cellH,dp(12)+(b+1)*cellW,top+(j+1)*cellH,paint);
        }
    }
}
