package es.genesis.developer;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import org.json.*;

public class MainActivity extends Activity {
 private static final String MODEL_URL="https://huggingface.co/unsloth/Qwen3.5-9B-GGUF/resolve/main/Qwen3.5-9B-Q4_K_M.gguf";
 private static final int CYAN=0xff62d9ec,DARK=0xff101923,PANEL=0xff20313e;
 private final Handler timer=new Handler(Looper.getMainLooper());
 private LinearLayout root;
 private TextView info,state,keyText,answer,modelState;
 private Spinner contexts,threads;
 private EditText prompt;
 private Button start,download,importBtn,send,stop,cancelDownload;
 private File modelDir;
 private volatile boolean busy=false,chatBusy=false,healthBusy=false,ready=false;
 private long dlId=-1;
 private String downloadText="Descarga en preparación…";
 private int dp(int d){return (int)(getResources().getDisplayMetrics().density*d+.5f);}
 private TextView text(String s,int size,int color){TextView t=new TextView(this);t.setText(s);t.setTextColor(color);t.setTextSize(size);t.setPadding(0,dp(6),0,dp(6));return t;}
 private Button button(String s,Runnable r){Button b=new Button(this);b.setText(s);b.setAllCaps(false);b.setTextColor(Color.WHITE);b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(PANEL));b.setOnClickListener(v->r.run());return b;}
 private void label(String s){root.addView(text(s,18,CYAN));}
 private Spinner choice(String[] items,int selected){Spinner s=new Spinner(this);ArrayAdapter<String>a=new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,items);s.setAdapter(a);s.setSelection(selected);root.addView(s);return s;}
 private File model(){return new File(modelDir,"modelo.gguf");}
 private File pending(){return new File(modelDir,"qwen-download.part");}
 private boolean gguf(File f){try(FileInputStream in=new FileInputStream(f)){return f.length()>32&&in.read()=='G'&&in.read()=='G'&&in.read()=='U'&&in.read()=='F';}catch(Exception e){return false;}}
 private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
 @Override public void onCreate(Bundle b){
  super.onCreate(b);
  modelDir=getExternalFilesDir("models");if(modelDir==null)modelDir=new File(getFilesDir(),"models");modelDir.mkdirs();
  dlId=getPreferences(MODE_PRIVATE).getLong("download",-1);
  ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);
  if(Build.VERSION.SDK_INT>=35)scroll.setOnApplyWindowInsetsListener((v,insets)->{android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars());v.setPadding(bars.left,bars.top,bars.right,bars.bottom);return insets;});
  root=new LinearLayout(this);root.setOrientation(1);root.setPadding(dp(18),dp(16),dp(18),dp(28));root.setBackgroundColor(DARK);scroll.addView(root);setContentView(scroll);
  root.addView(text("AppIAPoco",32,Color.WHITE));root.addView(text("AI DEVELOPER  /  USB · ARM64 · 1.0 α",14,CYAN));
  info=text("",14,Color.LTGRAY);root.addView(info);
  label("01 · Modelo de programación");modelState=text("",15,Color.WHITE);root.addView(modelState);
  download=button("Descargar Qwen3.5 9B (~5,7 GB)",this::downloadModel);root.addView(download);
  cancelDownload=button("Cancelar descarga",()->{if(dlId>=0){getSystemService(DownloadManager.class).remove(dlId);clearDownload();pending().delete();}});root.addView(cancelDownload);
  importBtn=button("Importar otro modelo GGUF",this::pick);root.addView(importBtn);
  label("02 · Rendimiento");root.addView(text("Ventana de contexto (tokens)",14,Color.LTGRAY));contexts=choice(new String[]{"2048","4096","8192"},1);
  root.addView(text("Hilos de CPU",14,Color.LTGRAY));threads=choice(new String[]{"2","4","6"},1);
  start=button("Iniciar IA local",this::startEngine);root.addView(start);
  stop=button("Detener IA",()->{stopService(new Intent(this,EngineService.class));ready=false;});root.addView(stop);
  state=text("",15,CYAN);root.addView(state);
  label("03 · Conexión con Kali");root.addView(text("USB de datos + depuración USB autorizada. En Kali abre el agente incluido. API local: 127.0.0.1:18080/v1",14,Color.LTGRAY));
  keyText=text("Clave API oculta",14,Color.WHITE);root.addView(keyText);
  root.addView(button("Mostrar / ocultar clave USB",()->keyText.setText(keyText.getText().toString().startsWith("Clave API")?EngineService.key(this):"Clave API oculta")));
  root.addView(button("Copiar clave USB",()->{((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Clave local",EngineService.key(this)));toast("Clave copiada");}));
  label("04 · Consola de programación local");prompt=new EditText(this);prompt.setTextColor(Color.WHITE);prompt.setHintTextColor(Color.GRAY);prompt.setHint("Escribe una consulta de código…");prompt.setMinLines(3);root.addView(prompt);
  send=button("Consultar a la IA",this::ask);root.addView(send);answer=text("",14,Color.WHITE);answer.setTextIsSelectable(true);root.addView(answer);
  if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},9);
  timer.post(tick);
 }
 private final Runnable tick=new Runnable(){public void run(){refresh();timer.postDelayed(this,1500);}};
 @Override protected void onDestroy(){timer.removeCallbacks(tick);super.onDestroy();}
 private void refresh(){
  ActivityManager.MemoryInfo m=new ActivityManager.MemoryInfo();getSystemService(ActivityManager.class).getMemoryInfo(m);
  info.setText(String.format(java.util.Locale.US,"RAM disponible %.1f / %.1f GiB · Disco %.1f GiB",m.availMem/1073741824.0,m.totalMem/1073741824.0,modelDir.getUsableSpace()/1073741824.0));
  if(dlId>=0)checkDownload();
  boolean running=EngineService.process!=null&&EngineService.process.isAlive();
  if(!running)ready=false;
  if(running&&!healthBusy){healthBusy=true;new Thread(()->{try{JSONObject h=request("GET","/v1/models",null,3000);ready=h.optJSONArray("data")!=null&&h.optJSONArray("data").length()>0;}catch(Exception e){ready=false;}finally{healthBusy=false;}}).start();}
  boolean loading=EngineService.status.equals("Cargando modelo…");
  modelState.setText(busy?"Importando…":dlId>=0?downloadText:gguf(model())?String.format(java.util.Locale.US,"GGUF disponible · %.2f GiB",model().length()/1073741824.0):"No hay modelo instalado");
  state.setText(ready?"● IA disponible · comprueba USB en Kali":EngineService.status);
  start.setEnabled(!busy&&dlId<0&&!running&&!loading&&gguf(model()));download.setEnabled(!busy&&dlId<0&&!running&&!loading);importBtn.setEnabled(download.isEnabled());cancelDownload.setEnabled(dlId>=0);stop.setEnabled(running||loading);send.setEnabled(ready&&!chatBusy);
 }
 private void downloadModel(){
  if(modelDir.getUsableSpace()<6500000000L){toast("Se necesitan al menos 6,5 GB libres");return;}
  new AlertDialog.Builder(this).setTitle("Descargar modelo").setMessage("Requiere Internet inicialmente y red no medida. El modelo actual no se reemplaza hasta terminar.").setNegativeButton("Cancelar",null).setPositiveButton("Descargar",(d,w)->{
   try{pending().delete();DownloadManager.Request r=new DownloadManager.Request(Uri.parse(MODEL_URL));r.setTitle("Qwen3.5 9B");r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);r.setDestinationUri(Uri.fromFile(pending()));r.setAllowedOverMetered(false);r.setAllowedOverRoaming(false);dlId=getSystemService(DownloadManager.class).enqueue(r);getPreferences(MODE_PRIVATE).edit().putLong("download",dlId).apply();downloadText="Descarga iniciada";}
   catch(Exception e){toast(e.toString());}
  }).show();
 }
 private void checkDownload(){
  try(Cursor c=getSystemService(DownloadManager.class).query(new DownloadManager.Query().setFilterById(dlId))){
   if(c==null||!c.moveToFirst()){clearDownload();return;}
   int st=c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));long n=c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)),total=c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
   downloadText=String.format(java.util.Locale.US,"Descarga · %.2f / %.2f GB",n/1e9,Math.max(total,0)/1e9);
   if(st==DownloadManager.STATUS_SUCCESSFUL){if(gguf(pending())&&pending().renameTo(model()))toast("Modelo descargado");else toast("GGUF inválido o error al mover");clearDownload();}
   if(st==DownloadManager.STATUS_FAILED){toast("Descarga fallida: "+c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)));clearDownload();}
   if(st==DownloadManager.STATUS_PAUSED)downloadText+=" · en espera de red";
  }catch(Exception e){clearDownload();toast(e.toString());}
 }
 private void clearDownload(){dlId=-1;getPreferences(MODE_PRIVATE).edit().remove("download").apply();}
 private void pick(){Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("*/*");i.addCategory(Intent.CATEGORY_OPENABLE);startActivityForResult(i,42);}
 @Override protected void onActivityResult(int code,int result,Intent data){
  super.onActivityResult(code,result,data);if(code!=42||result!=RESULT_OK||data==null)return;Uri uri=data.getData();busy=true;
  new Thread(()->{File tmp=new File(modelDir,"import.part");
   try(InputStream in=getContentResolver().openInputStream(uri);OutputStream out=new FileOutputStream(tmp)){if(in==null)throw new IOException("Sin acceso al archivo");byte[] b=new byte[1048576];int n;while((n=in.read(b))!=-1)out.write(b,0,n);}
   catch(Exception e){tmp.delete();runOnUiThread(()->toast(e.toString()));busy=false;return;}
   if(!gguf(tmp)||!tmp.renameTo(model())){tmp.delete();runOnUiThread(()->toast("GGUF inválido o error al guardar"));}else runOnUiThread(()->toast("Modelo importado"));busy=false;
  }).start();
 }
 private void startEngine(){
  if(!gguf(model())){toast("Instala un modelo primero");return;}ready=false;
  Intent i=new Intent(this,EngineService.class).putExtra("path",model().getAbsolutePath()).putExtra("context",Integer.parseInt(contexts.getSelectedItem().toString())).putExtra("threads",Integer.parseInt(threads.getSelectedItem().toString()));startForegroundService(i);
 }
 private JSONObject request(String method,String path,JSONObject body,int timeout)throws Exception{
  HttpURLConnection c=(HttpURLConnection)new URL("http://127.0.0.1:18080"+path).openConnection();
  try{c.setRequestMethod(method);c.setConnectTimeout(3000);c.setReadTimeout(timeout);c.setRequestProperty("Authorization","Bearer "+EngineService.key(this));
   if(body!=null){c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");try(OutputStream o=c.getOutputStream()){o.write(body.toString().getBytes(StandardCharsets.UTF_8));}}
   int code=c.getResponseCode();if(code!=200)throw new IOException("HTTP "+code);
   try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(out.size()+n>4000000)throw new IOException("Respuesta demasiado grande");out.write(b,0,n);}return new JSONObject(out.toString("UTF-8"));}
  }finally{c.disconnect();}
 }
 private void ask(){
  String p=prompt.getText().toString().trim();if(p.isEmpty()||!ready||chatBusy)return;chatBusy=true;answer.setText("Generando respuesta local…");
  new Thread(()->{HttpURLConnection c=null;StringBuilder sb=new StringBuilder();try{
   JSONArray a=new JSONArray().put(new JSONObject().put("role","system").put("content","Eres un asistente de programación. Responde en español y no inventes resultados de pruebas.")).put(new JSONObject().put("role","user").put("content",p));
   JSONObject body=new JSONObject().put("model","qwen-local").put("messages",a).put("stream",true).put("max_tokens",768).put("temperature",0.2);
   c=(HttpURLConnection)new URL("http://127.0.0.1:18080/v1/chat/completions").openConnection();
   c.setRequestMethod("POST");c.setConnectTimeout(3000);c.setReadTimeout(600000);c.setDoOutput(true);
   c.setRequestProperty("Authorization","Bearer "+EngineService.key(this));c.setRequestProperty("Content-Type","application/json");c.setRequestProperty("Accept","text/event-stream");
   try(OutputStream o=c.getOutputStream()){o.write(body.toString().getBytes(StandardCharsets.UTF_8));}
   int code=c.getResponseCode();if(code!=200)throw new IOException("HTTP "+code);
   try(BufferedReader r=new BufferedReader(new InputStreamReader(c.getInputStream(),StandardCharsets.UTF_8))){
    String line;long last=0;
    while((line=r.readLine())!=null){
     if(!line.startsWith("data:"))continue;String d=line.substring(5).trim();if(d.equals("[DONE]"))break;
     JSONArray ch=new JSONObject(d).optJSONArray("choices");if(ch==null||ch.length()==0)continue;
     JSONObject delta=ch.getJSONObject(0).optJSONObject("delta");if(delta==null||delta.isNull("content"))continue;
     sb.append(delta.getString("content"));if(sb.length()>200000)break;
     long now=SystemClock.uptimeMillis();if(now-last>150){last=now;String s=sb.toString();runOnUiThread(()->answer.setText(s));}
    }
   }
   String s=sb.length()>0?sb.toString():"Sin respuesta de texto";runOnUiThread(()->answer.setText(s));
  }catch(Exception e){String part=sb.toString();runOnUiThread(()->answer.setText((part.isEmpty()?"":part+"\n\n")+"Error: "+e.getMessage()));}
  finally{if(c!=null)c.disconnect();chatBusy=false;}}).start();
 }
}
