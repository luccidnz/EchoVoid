package app.echovoid.nativev3;
import android.content.Context;
import android.graphics.*;
import android.view.*;
import java.io.*;
/** Overview envelope derived from the original direct PCM WAV, without altering audio. */
final class ReviewWaveView extends View {
    static final int BINS=320;
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private volatile float[] env;
    private float position;
    ReviewWaveView(Context c){super(c);setMinimumHeight(Math.round(90*getResources().getDisplayMetrics().density));setContentDescription("Direct PCM recording amplitude overview");}
    void setEnvelope(float[] e){env=e;invalidate();}
    void setPosition(float v){position=v;invalidate();}
    static float[] read(File file)throws Exception{
        try(RandomAccessFile r=new RandomAccessFile(file,"r")){
            if(r.length()<44)throw new IOException("Incomplete WAV");
            long samples=(r.length()-44)/2;
            float[] result=new float[BINS];
            for(int bin=0;bin<BINS;bin++){
                long start=samples*bin/BINS,end=samples*(bin+1)/BINS;
                int max=0;long stride=Math.max(1,(end-start)/180);
                for(long at=start;at<end;at+=stride){r.seek(44+at*2);int lo=r.read(),hi=r.read();if(lo<0||hi<0)break;max=Math.max(max,Math.abs((short)(lo|(hi<<8))));}
                result[bin]=max/32768f;
            }return result;
        }
    }
    @Override protected void onDraw(Canvas c){
        float mid=getHeight()/2f,w=getWidth();p.setColor(0xff243747);c.drawLine(0,mid,w,mid,p);
        float[] data=env;if(data!=null){p.setColor(0xff42e8df);for(int i=0;i<data.length;i++){float x=w*i/data.length,h=Math.max(.5f,data[i]*(mid-4));c.drawLine(x,mid-h,x,mid+h,p);}}
        p.setColor(0xffe5aa63);p.setStrokeWidth(2);c.drawLine(w*position,0,w*position,getHeight(),p);p.setStrokeWidth(1);
    }
}
