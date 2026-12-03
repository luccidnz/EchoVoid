package app.echovoid.nativev3;
import java.io.File;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;

/** Disk writer never blocks the audio render loop. Capture fails visibly if storage falls behind. */
final class AsyncWavCapture {
    private final ArrayBlockingQueue<short[]> queue=new ArrayBlockingQueue<>(96);
    private final ArrayBlockingQueue<short[]> pool=new ArrayBlockingQueue<>(96);
    private final PcmWavWriter writer;
    private final Thread worker;
    private volatile boolean closing, failed;
    AsyncWavCapture(File path,int rate,int block) throws Exception {
        writer=new PcmWavWriter(path,rate);
        for(int i=0;i<96;i++)pool.add(new short[block]);
        worker=new Thread(()->{
            try {
                while(!closing||!queue.isEmpty()){
                    short[] x=queue.poll(100,TimeUnit.MILLISECONDS);
                    if(x!=null){writer.write(x,x.length);pool.offer(x);}
                }
            }catch(Exception e){failed=true;}
            finally{try{writer.close();}catch(Exception e){failed=true;}}
        },"Ech0VoidCapture");
        worker.start();
    }
    boolean offer(short[] pcm){
        if(failed||closing)return false;
        short[] copy=pool.poll();
        if(copy==null){failed=true;return false;}
        System.arraycopy(pcm,0,copy,0,pcm.length);
        if(!queue.offer(copy)){pool.offer(copy);failed=true;return false;}
        return true;
    }
    boolean finish(){closing=true;try{worker.join(5000);}catch(InterruptedException e){Thread.currentThread().interrupt();failed=true;}return !failed&&!worker.isAlive();}
}
