package app.echovoid.nativev3;

import android.content.Context;
import java.io.*;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.zip.*;
import org.json.JSONObject;

/** Investigation archive containing only selected session files and source documentation. */
final class EvidenceExport {
    static File create(Context context,SessionStore store,SessionStore.Session session)throws Exception{
        File dir=new File(context.getCacheDir(),"evidence");
        if(!dir.exists()&&!dir.mkdirs())throw new IOException("Unable to create evidence folder");
        File out=new File(dir,session.id+"-"+System.currentTimeMillis()+".zip");
        JSONObject hashes=new JSONObject();
        try(ZipOutputStream zip=new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(out)))){
            JSONObject metadata=session.toJson();
            metadata.put("roomAudioPath",has(session.roomAudioPath)?"room.m4a":JSONObject.NULL);
            metadata.put("internalAudioPath",has(session.internalAudioPath)?"internal_gate.wav":JSONObject.NULL);
            put(zip,"session.json",new ByteArrayInputStream(metadata.toString(2).getBytes(java.nio.charset.StandardCharsets.UTF_8)),hashes);
            addFile(zip,"room.m4a",session.roomAudioPath,hashes);
            addFile(zip,"internal_gate.wav",session.internalAudioPath,hashes);
            try(InputStream in=context.getResources().openRawResource(R.raw.bank_manifest)){put(zip,"source_bank_manifest.json",in,hashes);}
            JSONObject manifest=new JSONObject();manifest.put("format","ech0void.evidence.v1");manifest.put("sha256",hashes);
            manifest.put("disclosure","App-sourced audio is not evidence of paranormal origin. Room audio may contain speaker bleed. Room start alignment is approximate.");
            zip.putNextEntry(new ZipEntry("manifest.json"));zip.write(manifest.toString(2).getBytes(java.nio.charset.StandardCharsets.UTF_8));zip.closeEntry();
        }catch(Exception e){out.delete();throw e;}
        return out;
    }
    private static boolean has(String path){return path!=null&&new File(path).isFile()&&new File(path).length()>44;}
    private static void addFile(ZipOutputStream z,String name,String path,JSONObject h)throws Exception{
        if(path!=null){File f=new File(path);if(f.isFile()&&f.length()>44)try(InputStream in=new FileInputStream(f)){put(z,name,in,h);}}
    }
    private static void put(ZipOutputStream z,String name,InputStream in,JSONObject h)throws Exception{
        MessageDigest md=MessageDigest.getInstance("SHA-256");byte[] b=new byte[32768];int n;
        z.putNextEntry(new ZipEntry(name));while((n=in.read(b))!=-1){z.write(b,0,n);md.update(b,0,n);}z.closeEntry();
        StringBuilder s=new StringBuilder();for(byte x:md.digest())s.append(String.format(Locale.ROOT,"%02x",x&255));h.put(name,s.toString());
    }
}
