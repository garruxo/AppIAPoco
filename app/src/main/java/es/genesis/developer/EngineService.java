package es.genesis.developer;

import android.app.*;
import android.content.*;
import android.os.IBinder;
import java.lang.Process;
import java.io.*;
import java.util.UUID;

public class EngineService extends Service {
 static volatile Process process;
 static volatile String status = "Motor detenido";
 static volatile boolean vision;
 static volatile String engine="";
 static java.util.Set<String> cpuFeatures(){
  java.util.Set<String> out=new java.util.HashSet<>();
  try(BufferedReader r=new BufferedReader(new FileReader("/proc/cpuinfo"))){String l;while((l=r.readLine())!=null)if(l.startsWith("Features"))for(String w:l.substring(l.indexOf(':')+1).trim().split("\\s+"))out.add(w);}catch(Exception ignored){}
  return out;
 }
 static final String STOP = "es.genesis.developer.STOP";
 static final String CHANNEL = "motor-local";
 private volatile long generation;
 static String key(Context c) {
  synchronized (EngineService.class) {
   SharedPreferences p=c.getSharedPreferences("engine",MODE_PRIVATE);
   String key=p.getString("key",null);
   if(key==null){key=UUID.randomUUID().toString().replace("-","");p.edit().putString("key",key).commit();}
   return key;
  }
 }
 @Override public IBinder onBind(Intent intent){return null;}
 @Override public void onCreate(){
  super.onCreate();
  getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel(CHANNEL,"Motor local",NotificationManager.IMPORTANCE_LOW));
 }
 @Override public int onStartCommand(Intent intent,int flags,int id){
  if(intent==null||STOP.equals(intent.getAction())){stopSelf();return START_NOT_STICKY;}
  PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
  PendingIntent stop=PendingIntent.getService(this,1,new Intent(this,EngineService.class).setAction(STOP),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
  startForeground(1,new Notification.Builder(this,CHANNEL).setContentTitle("AppIAPoco · IA local").setContentText("Servidor local activo o cargando").setSmallIcon(android.R.drawable.ic_menu_manage).setContentIntent(open).setOngoing(true).addAction(new Notification.Action.Builder(null,"Detener",stop).build()).build());
  if(process!=null&&process.isAlive()||"Cargando modelo…".equals(status))return START_NOT_STICKY;
  final long g=++generation;
  final String path=intent.getStringExtra("path"),mmproj=intent.getStringExtra("mmproj");
  final int ctx=intent.getIntExtra("context",4096),threads=intent.getIntExtra("threads",4),gpu=intent.getIntExtra("gpu",0);
  status="Cargando modelo…";
  new Thread(()->{
   Process p=null;
   try{
    // Motor optimizado para la CPU del móvil (i8mm > dotprod > básico); si una variante falla por instrucción ilegal, prueba la siguiente.
    String dir=getApplicationInfo().nativeLibraryDir;java.util.List<String> variants=new java.util.ArrayList<>();
    java.util.Set<String> f=cpuFeatures();
    if(gpu>0)variants.add("-opencl");   // GPU Adreno (OpenCL) con las capas pedidas; el resto, en CPU
    if(f.contains("asimddp")&&f.contains("i8mm"))variants.add("-i8mm");
    if(f.contains("asimddp"))variants.add("-dotprod");
    variants.add("");
    int exit=-1;
    for(String v:variants){
     File exe=new File(dir,"libllama-server"+v+".so");
     if(!exe.canExecute()){if(v.isEmpty())throw new IOException("Motor ARM64 no incluido o no ejecutable");continue;}
     java.util.List<String> cmd=new java.util.ArrayList<>(java.util.Arrays.asList(exe.getAbsolutePath(),"-m",path,"--alias","qwen-local","--host","127.0.0.1","--port","18080","--api-key",key(this),"-c",String.valueOf(ctx),"-t",String.valueOf(threads),"--parallel","1","-ngl",v.equals("-opencl")?String.valueOf(gpu):"0","--reasoning-format","none","--cache-reuse","256"));
     if(mmproj!=null){cmd.add("--mmproj");cmd.add(mmproj);}
     ProcessBuilder pb=new ProcessBuilder(cmd).redirectErrorStream(true);
     if(v.equals("-opencl"))pb.environment().put("LD_LIBRARY_PATH","/vendor/lib64:/system/vendor/lib64:/system/lib64");  // driver OpenCL del fabricante
     p=pb.start();
     String label=v.isEmpty()?"básico":v.equals("-opencl")?"GPU "+(gpu>=99?"completa":gpu+" capas")+" + CPU":v.substring(1);
     synchronized(this){if(g!=generation){p.destroyForcibly();return;}process=p;vision=mmproj!=null;engine=label;status="Motor "+label+" iniciado · cargando";}
     try(BufferedReader r=new BufferedReader(new InputStreamReader(p.getInputStream()))){
      String line;while((line=r.readLine())!=null){if(g!=generation)break;if(line.toLowerCase(java.util.Locale.ROOT).contains("error"))status="Motor: "+line.substring(0,Math.min(180,line.length()));}
     }
     exit=p.waitFor();
     if(g!=generation)break;
     if(v.equals("-opencl")){status="GPU no disponible ("+exit+"), sigo con CPU";continue;}   // si la GPU falla, CPU
     if(exit!=132&&exit!=4)break;   // 132 = SIGILL: la CPU no admite esta variante
    }
    if(g==generation)status="Motor finalizado ("+exit+")";
   }catch(Exception e){if(g==generation)status="Error: "+e.getMessage();}
   finally{if(p!=null&&p.isAlive())p.destroyForcibly();if(g==generation){process=null;stopSelf();}}
  },"llama-engine").start();
  return START_NOT_STICKY;
 }
 @Override public synchronized void onDestroy(){
  generation++;Process p=process;process=null;vision=false;if(p!=null)p.destroyForcibly();
  if(!status.startsWith("Error")&&!status.startsWith("Motor finalizado"))status="Motor detenido";
  stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy();
 }
}
