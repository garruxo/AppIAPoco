package es.genesis.developer;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.pdf.PdfRenderer;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.util.Base64;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.*;

public class MainActivity extends Activity {
 private static final String HF="https://huggingface.co/unsloth/Qwen3.5-9B-GGUF/resolve/main/";
 private static final String MODEL_URL=HF+"Qwen3.5-9B-Q4_K_M.gguf",VISION_URL=HF+"mmproj-F16.gguf";
 private static final String SYSTEM="Eres un asistente de programación local. Responde en español, con claridad, y no inventes resultados de pruebas ni el contenido de archivos que no puedas ver.";
 // Paleta oscura cálida (estilo Claude)
 private static final int BG=0xff262624,SURFACE=0xff30302e,BUBBLE=0xff3d3d3a,TEXT=0xfff5f4ee,MUTED=0xffa6a39a,ACCENT=0xffd97757,CODE=0xff1a1a19;
 private static final int PICK_MODEL=42,PICK_VISION=43,PICK_FILES=44,PICK_SKILL=45;
 private static final String[] DL_PREF={"download","downloadVision"};
 private static final int TEXT_LIMIT=16384,HISTORY_TURNS=6,HISTORY_CHARS=4000;

 private final Handler timer=new Handler(Looper.getMainLooper());
 private LinearLayout root,chat,chips,chatArea;
 private ScrollView settingsScroll,chatScroll;
 private TextView info,state,keyText,modelState,visionState,status;
 private Spinner contexts,threads,accel;
 private static final int[] GPU_LAYERS={-1,0,16,99};   // -1 = automática (la mejor medida)
 private static final String[] MODES={"CPU","GPU + CPU","GPU"};
 private volatile boolean benching=false;
 private EditText input;
 private Button start,download,importBtn,stop,cancelDownload,downloadVision,importVision,sendBtn,attachBtn;
 private File modelDir;
 private volatile boolean busy=false,chatBusy=false,healthBusy=false,ready=false;
 private volatile int preparing=0;
 private volatile boolean cancelled=false;
 private volatile HttpURLConnection live;
 private final long[] dl={-1,-1};
 private final String[] dlText={"",""};
 private final ConcurrentHashMap<String,Long> ggufOk=new ConcurrentHashMap<>();
 private final List<Att> pendingAtts=new ArrayList<>();
 private final List<JSONObject> history=new ArrayList<>();

 private static class Att{String name,note,text;final List<String> images=new ArrayList<>();}

 // ---------- utilidades de interfaz ----------
 private int dp(int d){return (int)(getResources().getDisplayMetrics().density*d+.5f);}
 private TextView text(String s,int size,int color){TextView t=new TextView(this);t.setText(s);t.setTextColor(color);t.setTextSize(size);t.setPadding(0,dp(6),0,dp(6));return t;}
 private GradientDrawable round(int color,int radius){GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(dp(radius));return g;}
 private Button button(String s,Runnable r){Button b=new Button(this);b.setText(s);b.setAllCaps(false);b.setTextColor(TEXT);b.setBackground(round(SURFACE,12));b.setOnClickListener(v->r.run());LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(0,dp(4),0,dp(4));b.setLayoutParams(lp);return b;}
 private Button flat(String s,int color,Runnable r){Button b=new Button(this);b.setText(s);b.setAllCaps(false);b.setTextColor(color);b.setTextSize(14);b.setBackgroundColor(Color.TRANSPARENT);b.setMinWidth(0);b.setMinimumWidth(0);b.setPadding(dp(10),0,dp(10),0);b.setOnClickListener(v->r.run());return b;}
 private void label(String s){TextView t=text(s,16,ACCENT);t.setTypeface(Typeface.DEFAULT_BOLD);t.setPadding(0,dp(16),0,dp(4));root.addView(t);}
 private Spinner choice(String[] items,int selected){Spinner s=new Spinner(this);ArrayAdapter<String>a=new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,items);s.setAdapter(a);s.setSelection(selected);root.addView(s);return s;}
 private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
 private File model(){return new File(modelDir,"modelo.gguf");}
 private File vision(){return new File(modelDir,"mmproj.gguf");}
 private File target(int k){return k==0?model():vision();}
 private File part(int k){return new File(modelDir,k==0?"qwen-download.part":"mmproj-download.part");}
 private boolean gguf(File f){
  long sig=f.length()*31+f.lastModified();if(f.length()<=32){ggufOk.remove(f.getPath());return false;}
  Long c=ggufOk.get(f.getPath());if(c!=null&&c==sig)return true;
  boolean ok;try(FileInputStream in=new FileInputStream(f)){ok=in.read()=='G'&&in.read()=='G'&&in.read()=='U'&&in.read()=='F';}catch(Exception e){ok=false;}
  if(ok)ggufOk.put(f.getPath(),sig);else ggufOk.remove(f.getPath());return ok;
 }

 @Override public void onCreate(Bundle b){
  super.onCreate(b);
  getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);
  modelDir=getExternalFilesDir("models");if(modelDir==null)modelDir=new File(getFilesDir(),"models");modelDir.mkdirs();
  for(int k=0;k<2;k++)dl[k]=getPreferences(MODE_PRIVATE).getLong(DL_PREF[k],-1);

  LinearLayout screen=new LinearLayout(this);screen.setOrientation(1);screen.setBackgroundColor(BG);
  if(Build.VERSION.SDK_INT>=35)screen.setOnApplyWindowInsetsListener((v,ins)->{android.graphics.Insets s=ins.getInsets(WindowInsets.Type.systemBars()),k=ins.getInsets(WindowInsets.Type.ime());v.setPadding(s.left,s.top,s.right,Math.max(s.bottom,k.bottom));return WindowInsets.CONSUMED;});
  setContentView(screen);

  // Barra superior
  LinearLayout top=new LinearLayout(this);top.setGravity(Gravity.CENTER_VERTICAL);top.setPadding(dp(16),dp(8),dp(4),dp(8));
  LinearLayout titles=new LinearLayout(this);titles.setOrientation(1);
  TextView title=text("AppIAPoco",20,TEXT);title.setTypeface(Typeface.SERIF);title.setPadding(0,0,0,0);titles.addView(title);
  status=text("",12,MUTED);status.setPadding(0,0,0,0);titles.addView(status);
  top.addView(titles,new LinearLayout.LayoutParams(0,-2,1));
  top.addView(flat("Skills",TEXT,this::skillsMenu));
  top.addView(flat("Nuevo chat",TEXT,this::newChat));
  top.addView(flat("Ajustes",TEXT,()->showSettings(settingsScroll.getVisibility()!=View.VISIBLE)));
  screen.addView(top);

  // Panel de ajustes (motor, modelos, clave USB)
  settingsScroll=new ScrollView(this);settingsScroll.setFillViewport(true);
  root=new LinearLayout(this);root.setOrientation(1);root.setPadding(dp(18),dp(4),dp(18),dp(28));settingsScroll.addView(root);
  screen.addView(settingsScroll,new LinearLayout.LayoutParams(-1,0,1));
  info=text("",13,MUTED);root.addView(info);
  label("01 · Modelo de programación");modelState=text("",15,TEXT);root.addView(modelState);
  download=button("Descargar Qwen3.5 9B (~5,7 GB)",()->downloadFile(0));root.addView(download);
  importBtn=button("Importar otro modelo GGUF",()->pickOne(PICK_MODEL));root.addView(importBtn);
  label("02 · Visión: imágenes, vídeo y PDF");
  root.addView(text("Opcional. Módulo mmproj del mismo modelo; sin él solo se leen archivos de texto. Con imágenes conviene contexto 8192.",13,MUTED));
  visionState=text("",15,TEXT);root.addView(visionState);
  downloadVision=button("Descargar módulo de visión de Qwen3.5 9B",()->downloadFile(1));root.addView(downloadVision);
  importVision=button("Importar módulo de visión (mmproj GGUF)",()->pickOne(PICK_VISION));root.addView(importVision);
  cancelDownload=button("Cancelar descargas",this::cancelDownloads);root.addView(cancelDownload);
  label("03 · Rendimiento");root.addView(text("Ventana de contexto (tokens)",13,MUTED));contexts=choice(new String[]{"2048","4096","8192"},1);
  root.addView(text("Hilos de CPU",13,MUTED));threads=choice(new String[]{"2","4","6"},1);
  Switch think=new Switch(this);think.setText("Razonar antes de responder (más lento)");think.setTextColor(TEXT);think.setChecked(prefs().getBoolean("thinking",false));think.setPadding(0,dp(8),0,dp(8));
  think.setOnCheckedChangeListener((v,c)->prefs().edit().putBoolean("thinking",c).apply());root.addView(think);
  Switch auto=new Switch(this);auto.setText("Iniciar la IA al abrir la app");auto.setTextColor(TEXT);auto.setChecked(prefs().getBoolean("autostart",true));auto.setPadding(0,dp(8),0,dp(8));
  auto.setOnCheckedChangeListener((v,c)->prefs().edit().putBoolean("autostart",c).apply());root.addView(auto);
  root.addView(text("Aceleración (Adreno por OpenCL; si la GPU falla, sigue en CPU)",13,MUTED));
  accel=choice(new String[]{"Automática (la más rápida medida)","Solo CPU","GPU + CPU (16 capas en GPU)","GPU al máximo"},0);
  root.addView(button("Medir CPU vs GPU y elegir la más rápida (2-5 min)",this::benchmark));
  start=button("Iniciar IA local",this::startEngine);root.addView(start);
  stop=button("Detener IA",()->{stopService(new Intent(this,EngineService.class));ready=false;});root.addView(stop);
  state=text("",15,ACCENT);root.addView(state);
  label("04 · Conexión con Kali");root.addView(text("USB de datos + depuración USB autorizada. En Kali abre el agente incluido. API local: 127.0.0.1:18080/v1",13,MUTED));
  keyText=text("Clave API oculta",14,TEXT);root.addView(keyText);
  root.addView(button("Mostrar / ocultar clave USB",()->keyText.setText(keyText.getText().toString().startsWith("Clave API")?EngineService.key(this):"Clave API oculta")));
  root.addView(button("Copiar clave USB",()->{((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Clave local",EngineService.key(this)));toast("Clave copiada");}));

  // Zona de chat
  chatArea=new LinearLayout(this);chatArea.setOrientation(1);
  screen.addView(chatArea,new LinearLayout.LayoutParams(-1,0,1));
  chatScroll=new ScrollView(this);chatScroll.setFillViewport(true);
  chat=new LinearLayout(this);chat.setOrientation(1);chat.setPadding(dp(16),dp(8),dp(16),dp(16));chatScroll.addView(chat);
  chatArea.addView(chatScroll,new LinearLayout.LayoutParams(-1,0,1));
  HorizontalScrollView chipsScroll=new HorizontalScrollView(this);chipsScroll.setHorizontalScrollBarEnabled(false);
  chips=new LinearLayout(this);chips.setPadding(dp(12),0,dp(12),0);chipsScroll.addView(chips);chatArea.addView(chipsScroll);
  LinearLayout bar=new LinearLayout(this);bar.setGravity(Gravity.BOTTOM);bar.setBackground(round(SURFACE,24));bar.setPadding(dp(6),dp(6),dp(6),dp(6));
  LinearLayout.LayoutParams barLp=new LinearLayout.LayoutParams(-1,-2);barLp.setMargins(dp(12),dp(6),dp(12),dp(10));chatArea.addView(bar,barLp);
  attachBtn=roundButton("+",BUBBLE,TEXT,this::pickFiles);bar.addView(attachBtn,new LinearLayout.LayoutParams(dp(42),dp(42)));
  input=new EditText(this);input.setTextColor(TEXT);input.setHintTextColor(MUTED);input.setHint("Escribe a la IA local…");input.setBackgroundColor(Color.TRANSPARENT);input.setMaxLines(6);input.setTextSize(16);input.setPadding(dp(10),dp(8),dp(10),dp(8));
  bar.addView(input,new LinearLayout.LayoutParams(0,-2,1));
  sendBtn=roundButton("↑",ACCENT,Color.WHITE,this::send);bar.addView(sendBtn,new LinearLayout.LayoutParams(dp(42),dp(42)));

  welcome();loadChat();
  if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},9);
  contexts.setSelection(prefs().getInt("ctx",1));accel.setSelection(prefs().getInt("accel",0));threads.setSelection(prefs().getInt("thr",Math.min(2,Math.max(0,Runtime.getRuntime().availableProcessors()/3-1))));
  boolean running=EngineService.process!=null&&EngineService.process.isAlive();
  if(prefs().getBoolean("autostart",true)&&gguf(model())&&!running&&!EngineService.status.equals("Cargando modelo…"))startEngine();
  showSettings(!gguf(model()));
  handleShare(getIntent());
  timer.post(tick);
 }
 private Button roundButton(String s,int bg,int fg,Runnable r){Button b=new Button(this);b.setText(s);b.setTextSize(20);b.setTextColor(fg);b.setPadding(0,0,0,0);b.setMinWidth(0);b.setMinimumWidth(0);b.setMinHeight(0);b.setMinimumHeight(0);GradientDrawable g=new GradientDrawable();g.setShape(GradientDrawable.OVAL);g.setColor(bg);b.setBackground(g);b.setOnClickListener(v->r.run());return b;}
 private void showSettings(boolean s){settingsScroll.setVisibility(s?View.VISIBLE:View.GONE);chatArea.setVisibility(s?View.GONE:View.VISIBLE);}
 @Override protected void onNewIntent(Intent i){super.onNewIntent(i);setIntent(i);handleShare(i);}
 private final Runnable tick=new Runnable(){public void run(){refresh();timer.postDelayed(this,1500);}};
 @Override protected void onDestroy(){timer.removeCallbacks(tick);super.onDestroy();}

 private void refresh(){
  ActivityManager.MemoryInfo m=new ActivityManager.MemoryInfo();getSystemService(ActivityManager.class).getMemoryInfo(m);
  info.setText(String.format(Locale.US,"RAM disponible %.1f / %.1f GiB · Disco %.1f GiB",m.availMem/1073741824.0,m.totalMem/1073741824.0,modelDir.getUsableSpace()/1073741824.0));
  for(int k=0;k<2;k++)if(dl[k]>=0)checkDownload(k);
  boolean running=EngineService.process!=null&&EngineService.process.isAlive();
  if(!running)ready=false;
  if(running&&!healthBusy){healthBusy=true;new Thread(()->{try{JSONObject h=request("GET","/v1/models",null,3000);ready=h.optJSONArray("data")!=null&&h.optJSONArray("data").length()>0;}catch(Exception e){ready=false;}finally{healthBusy=false;}}).start();}
  boolean loading=EngineService.status.equals("Cargando modelo…");
  boolean hasModel=gguf(model()),hasVision=gguf(vision());
  modelState.setText(busy?"Importando…":dl[0]>=0?dlText[0]:hasModel?String.format(Locale.US,"GGUF disponible · %.2f GiB",model().length()/1073741824.0):"No hay modelo instalado");
  visionState.setText(dl[1]>=0?dlText[1]:hasVision?String.format(Locale.US,"Módulo de visión disponible · %.2f GiB",vision().length()/1073741824.0)+(running&&!EngineService.vision?" · reinicia la IA para usarlo":""):"Sin módulo de visión");
  state.setText(ready?"● IA disponible · comprueba USB en Kali":EngineService.status);
  status.setText(ready?"● Local · CPU "+EngineService.engine+(EngineService.vision?" · texto, imágenes, vídeo y PDF":" · solo texto"):loading?"Cargando modelo…":"IA detenida · abre Ajustes");
  status.setTextColor(ready?0xff8fbf7f:MUTED);
  boolean free=!busy&&dl[0]<0&&dl[1]<0&&!running&&!loading;
  start.setEnabled(free&&hasModel);download.setEnabled(free);importBtn.setEnabled(free);downloadVision.setEnabled(free);importVision.setEnabled(free);
  cancelDownload.setEnabled(dl[0]>=0||dl[1]>=0);stop.setEnabled(running||loading);
  sendBtn.setText(chatBusy?"■":"↑");sendBtn.setEnabled(chatBusy||(ready&&preparing==0));sendBtn.setAlpha(sendBtn.isEnabled()?1f:.4f);
 }

 // ---------- descargas e importación de modelos ----------
 private void downloadFile(int k){
  long need=k==0?6500000000L:2000000000L;
  if(modelDir.getUsableSpace()<need){toast(k==0?"Se necesitan al menos 6,5 GB libres":"Se necesitan al menos 2 GB libres");return;}
  new AlertDialog.Builder(this).setTitle(k==0?"Descargar modelo":"Descargar módulo de visión").setMessage("Requiere Internet inicialmente y red no medida. El archivo actual no se reemplaza hasta terminar.").setNegativeButton("Cancelar",null).setPositiveButton("Descargar",(d,w)->{
   try{part(k).delete();DownloadManager.Request r=new DownloadManager.Request(Uri.parse(k==0?MODEL_URL:VISION_URL));r.setTitle(k==0?"Qwen3.5 9B":"Qwen3.5 9B · visión");r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);r.setDestinationUri(Uri.fromFile(part(k)));r.setAllowedOverMetered(false);r.setAllowedOverRoaming(false);dl[k]=getSystemService(DownloadManager.class).enqueue(r);getPreferences(MODE_PRIVATE).edit().putLong(DL_PREF[k],dl[k]).apply();dlText[k]="Descarga iniciada";}
   catch(Exception e){toast(e.toString());}
  }).show();
 }
 private void checkDownload(int k){
  try(Cursor c=getSystemService(DownloadManager.class).query(new DownloadManager.Query().setFilterById(dl[k]))){
   if(c==null||!c.moveToFirst()){clearDownload(k);return;}
   int st=c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));long n=c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)),total=c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
   dlText[k]=String.format(Locale.US,"Descarga · %.2f / %.2f GB",n/1e9,Math.max(total,0)/1e9);
   if(st==DownloadManager.STATUS_SUCCESSFUL){if(gguf(part(k))&&part(k).renameTo(target(k)))toast(k==0?"Modelo descargado":"Módulo de visión descargado");else toast("GGUF inválido o error al mover");clearDownload(k);}
   if(st==DownloadManager.STATUS_FAILED){toast("Descarga fallida: "+c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)));clearDownload(k);}
   if(st==DownloadManager.STATUS_PAUSED)dlText[k]+=" · en espera de red";
  }catch(Exception e){clearDownload(k);toast(e.toString());}
 }
 private void cancelDownloads(){for(int k=0;k<2;k++)if(dl[k]>=0){getSystemService(DownloadManager.class).remove(dl[k]);clearDownload(k);part(k).delete();}}
 private void clearDownload(int k){dl[k]=-1;getPreferences(MODE_PRIVATE).edit().remove(DL_PREF[k]).apply();}
 private void pickOne(int code){Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("*/*");i.addCategory(Intent.CATEGORY_OPENABLE);startActivityForResult(i,code);}
 private void pickFiles(){Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("*/*");i.addCategory(Intent.CATEGORY_OPENABLE);i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);startActivityForResult(i,PICK_FILES);}
 @Override protected void onActivityResult(int code,int result,Intent data){
  super.onActivityResult(code,result,data);if(result!=RESULT_OK||data==null)return;
  if(code==PICK_FILES){List<Uri> us=new ArrayList<>();if(data.getClipData()!=null)for(int i=0;i<data.getClipData().getItemCount();i++)us.add(data.getClipData().getItemAt(i).getUri());else if(data.getData()!=null)us.add(data.getData());addUris(us);return;}
  if(code==PICK_SKILL){Uri u=data.getData();new Thread(()->{try{String t=readText(u);if(t==null)throw new IOException("no es texto");Skill k=parseSkill(t,null);if(!t.startsWith("---"))k.name=name(u).replaceAll("\\.[^.]*$","");runOnUiThread(()->editSkill(null,k.name,k.desc,k.body));}catch(Exception e){runOnUiThread(()->toast("No se pudo importar: "+e.getMessage()));}}).start();return;}
  if(code!=PICK_MODEL&&code!=PICK_VISION)return;
  Uri uri=data.getData();File dest=code==PICK_MODEL?model():vision();busy=true;
  new Thread(()->{File tmp=new File(modelDir,"import.part");
   try(InputStream in=getContentResolver().openInputStream(uri);OutputStream out=new FileOutputStream(tmp)){if(in==null)throw new IOException("Sin acceso al archivo");byte[] b=new byte[1048576];int n;while((n=in.read(b))!=-1)out.write(b,0,n);}
   catch(Exception e){tmp.delete();runOnUiThread(()->toast(e.toString()));busy=false;return;}
   if(!gguf(tmp)||!tmp.renameTo(dest)){tmp.delete();runOnUiThread(()->toast("GGUF inválido o error al guardar"));}else runOnUiThread(()->toast(code==PICK_MODEL?"Modelo importado":"Módulo de visión importado"));busy=false;
  }).start();
 }
 private void startEngine(){
  int a=GPU_LAYERS[accel.getSelectedItemPosition()];
  startEngine(a>=0?a:GPU_LAYERS[1+prefs().getInt("bestMode",0)]);
 }
 private void startEngine(int gpu){
  if(!gguf(model())){toast("Instala un modelo primero");return;}ready=false;
  prefs().edit().putInt("ctx",contexts.getSelectedItemPosition()).putInt("thr",threads.getSelectedItemPosition()).putInt("accel",accel.getSelectedItemPosition()).apply();
  Intent i=new Intent(this,EngineService.class).putExtra("path",model().getAbsolutePath()).putExtra("context",Integer.parseInt(contexts.getSelectedItem().toString())).putExtra("threads",Integer.parseInt(threads.getSelectedItem().toString()));
  if(gguf(vision()))i.putExtra("mmproj",vision().getAbsolutePath());
  i.putExtra("gpu",gpu);
  startForegroundService(i);
 }
 // Prueba real en este móvil: arranca cada modo, mide tokens/s y se queda con el más rápido.
 private void benchmark(){
  if(benching||chatBusy||!gguf(model())){toast("Necesitas el modelo instalado y la IA libre");return;}
  benching=true;toast("Midiendo CPU y GPU… no uses la app mientras tanto");
  new Thread(()->{
   double[] tps=new double[3];int best=-1;
   for(int m=0;m<3;m++){
    final int mode=m;EngineService.status="Midiendo "+MODES[m]+"…";
    runOnUiThread(()->stopService(new Intent(this,EngineService.class)));
    for(int t=0;t<30&&EngineService.process!=null;t++)SystemClock.sleep(500);
    SystemClock.sleep(2500);ready=false;
    runOnUiThread(()->startEngine(GPU_LAYERS[1+mode]));
    long end=SystemClock.uptimeMillis()+300000;tps[m]=-1;
    while(SystemClock.uptimeMillis()<end){
     SystemClock.sleep(2000);
     if(EngineService.process==null&&!EngineService.status.startsWith("Cargando")&&!EngineService.status.startsWith("Midiendo"))break;
     if(!ready)continue;
     if(m>0&&!EngineService.engine.startsWith("GPU"))break;   // la GPU no arrancó: no cuenta
     try{JSONArray msgs=new JSONArray().put(new JSONObject().put("role","user").put("content","Escribe en Python una función que sume dos números."));
      JSONObject body=new JSONObject().put("model","qwen-local").put("messages",msgs).put("max_tokens",64).put("temperature",0).put("chat_template_kwargs",new JSONObject().put("enable_thinking",false));
      JSONObject tm=request("POST","/v1/chat/completions",body,300000).optJSONObject("timings");if(tm!=null)tps[m]=tm.optDouble("predicted_per_second",-1);}catch(Exception ignored){}
     break;
    }
    if(tps[m]>0&&(best<0||tps[m]>tps[best]))best=m;
   }
   int b=best<0?0:best;prefs().edit().putInt("bestMode",b).putInt("accel",0).apply();
   StringBuilder rep=new StringBuilder();for(int m=0;m<3;m++)rep.append(MODES[m]).append(": ").append(tps[m]>0?String.format(Locale.US,"%.1f tok/s",tps[m]):"no disponible").append(m<2?" · ":"");
   String msg="Más rápido: "+MODES[b]+"\n"+rep;
   runOnUiThread(()->{accel.setSelection(0);stopService(new Intent(this,EngineService.class));
    timer.postDelayed(()->{startEngine(GPU_LAYERS[1+b]);benching=false;},3000);
    new AlertDialog.Builder(this).setTitle("Resultado de la medición").setMessage(msg).setPositiveButton("Vale",null).show();});
  }).start();
 }
 private JSONObject request(String method,String path,JSONObject body,int timeout)throws Exception{
  HttpURLConnection c=(HttpURLConnection)new URL("http://127.0.0.1:18080"+path).openConnection();
  try{c.setRequestMethod(method);c.setConnectTimeout(3000);c.setReadTimeout(timeout);c.setRequestProperty("Authorization","Bearer "+EngineService.key(this));
   if(body!=null){c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");try(OutputStream o=c.getOutputStream()){o.write(body.toString().getBytes(StandardCharsets.UTF_8));}}
   int code=c.getResponseCode();if(code!=200)throw new IOException("HTTP "+code);
   try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(out.size()+n>4000000)throw new IOException("Respuesta demasiado grande");out.write(b,0,n);}return new JSONObject(out.toString("UTF-8"));}
  }finally{c.disconnect();}
 }

 // ---------- adjuntos: cualquier archivo, procesado en el móvil ----------
 private void handleShare(Intent i){
  if(i==null||i.getAction()==null)return;List<Uri> us=new ArrayList<>();
  if(Intent.ACTION_SEND.equals(i.getAction())){Uri u=i.getParcelableExtra(Intent.EXTRA_STREAM);if(u!=null)us.add(u);else{String t=i.getStringExtra(Intent.EXTRA_TEXT);if(t!=null)input.append(t);}}
  else if(Intent.ACTION_SEND_MULTIPLE.equals(i.getAction())){ArrayList<Uri> l=i.getParcelableArrayListExtra(Intent.EXTRA_STREAM);if(l!=null)us.addAll(l);}
  else return;
  i.setAction(null);showSettings(false);addUris(us);
 }
 private void addUris(List<Uri> us){
  for(Uri u:us){preparing++;renderChips();
   new Thread(()->{Att a=prepare(u);runOnUiThread(()->{preparing--;pendingAtts.add(a);renderChips();});}).start();}
 }
 private void renderChips(){
  chips.removeAllViews();
  for(Att a:new ArrayList<>(pendingAtts)){
   TextView c=text((a.images.isEmpty()?"":"🖼 ")+a.name+"  ✕",13,TEXT);c.setBackground(round(BUBBLE,14));c.setPadding(dp(12),dp(6),dp(12),dp(6));c.setSingleLine(true);c.setMaxWidth(dp(220));c.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
   c.setOnClickListener(v->{pendingAtts.remove(a);renderChips();});
   LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);lp.setMargins(dp(4),dp(4),dp(4),0);chips.addView(c,lp);
  }
  if(preparing>0){TextView c=text("Procesando "+preparing+"…",13,MUTED);c.setPadding(dp(12),dp(6),dp(12),dp(6));chips.addView(c);}
 }
 private String name(Uri u){
  try(Cursor c=getContentResolver().query(u,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){if(c!=null&&c.moveToFirst()&&c.getString(0)!=null)return c.getString(0);}catch(Exception ignored){}
  String s=u.getLastPathSegment();return s==null?"archivo":s;
 }
 private String size(Uri u){
  try(Cursor c=getContentResolver().query(u,new String[]{OpenableColumns.SIZE},null,null,null)){if(c!=null&&c.moveToFirst()&&!c.isNull(0))return String.format(Locale.US,"%.1f MB",c.getLong(0)/1e6);}catch(Exception ignored){}
  return "tamaño desconocido";
 }
 private Att prepare(Uri u){
  Att a=new Att();a.name=name(u);
  String mime=getContentResolver().getType(u);if(mime==null)mime=URLConnection.guessContentTypeFromName(a.name);if(mime==null)mime="";
  try{
   if(mime.startsWith("image/")){Bitmap b=decode(u,768);if(b==null)throw new IOException("imagen ilegible");a.images.add(jpeg(b));a.note="Imagen adjunta: «"+a.name+"»";}
   else if(mime.startsWith("video/"))video(u,a);
   else if(mime.equals("application/pdf"))pdf(u,a);
   else{String t=readText(u);if(t!=null){a.text=t;a.note="Archivo de texto «"+a.name+"»";}
    else a.note="Archivo «"+a.name+"» ("+(mime.isEmpty()?"tipo desconocido":mime)+", "+size(u)+"). Es binario: su contenido no se puede leer aquí";}
  }catch(Exception e){a.note="No se pudo leer «"+a.name+"»: "+e.getMessage();}
  return a;
 }
 private Bitmap decode(Uri u,int max)throws IOException{
  BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;
  try(InputStream in=getContentResolver().openInputStream(u)){BitmapFactory.decodeStream(in,null,o);}
  int s=1;while(Math.max(o.outWidth,o.outHeight)/(s*2)>=max)s*=2;
  BitmapFactory.Options o2=new BitmapFactory.Options();o2.inSampleSize=s;
  try(InputStream in=getContentResolver().openInputStream(u)){Bitmap b=BitmapFactory.decodeStream(in,null,o2);return b==null?null:fit(b,max);}
 }
 private static Bitmap fit(Bitmap b,int max){int w=b.getWidth(),h=b.getHeight(),m=Math.max(w,h);if(m<=max)return b;float f=max/(float)m;return Bitmap.createScaledBitmap(b,Math.max(1,Math.round(w*f)),Math.max(1,Math.round(h*f)),true);}
 private static String jpeg(Bitmap b){ByteArrayOutputStream o=new ByteArrayOutputStream();b.compress(Bitmap.CompressFormat.JPEG,85,o);return "data:image/jpeg;base64,"+Base64.encodeToString(o.toByteArray(),Base64.NO_WRAP);}
 private void video(Uri u,Att a)throws Exception{
  MediaMetadataRetriever r=new MediaMetadataRetriever();
  try{
   r.setDataSource(this,u);String d=r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);long ms=d==null?0:Long.parseLong(d);
   StringBuilder t=new StringBuilder();int n=ms>0?4:1;
   for(int i=0;i<n;i++){long at=ms*(2L*i+1)/(2L*n);Bitmap f=r.getFrameAtTime(at*1000,MediaMetadataRetriever.OPTION_CLOSEST_SYNC);if(f==null)continue;a.images.add(jpeg(fit(f,448)));t.append(t.length()>0?", ":"").append(String.format(Locale.US,"%.1f s",at/1000.0));}
   if(a.images.isEmpty())throw new IOException("sin fotogramas legibles");
   a.note=String.format(Locale.US,"Vídeo «%s» (%.1f s). Se adjuntan %d fotogramas en %s; el audio no se analiza",a.name,ms/1000.0,a.images.size(),t);
  }finally{r.release();}
 }
 private void pdf(Uri u,Att a)throws Exception{
  try(ParcelFileDescriptor fd=getContentResolver().openFileDescriptor(u,"r");PdfRenderer pr=new PdfRenderer(fd)){
   int n=Math.min(3,pr.getPageCount());
   for(int i=0;i<n;i++)try(PdfRenderer.Page p=pr.openPage(i)){float f=896f/Math.max(p.getWidth(),p.getHeight());Bitmap b=Bitmap.createBitmap(Math.max(1,(int)(p.getWidth()*f)),Math.max(1,(int)(p.getHeight()*f)),Bitmap.Config.ARGB_8888);b.eraseColor(Color.WHITE);p.render(b,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);a.images.add(jpeg(b));}
   a.note="PDF «"+a.name+"» de "+pr.getPageCount()+" páginas; se adjuntan como imagen las "+n+" primeras";
  }
 }
 private String readText(Uri u)throws IOException{
  byte[] buf=new byte[TEXT_LIMIT];int len=0;boolean more;
  try(InputStream in=getContentResolver().openInputStream(u)){if(in==null)throw new IOException("sin acceso");int n;while(len<buf.length&&(n=in.read(buf,len,buf.length-len))>0)len+=n;more=in.read()!=-1;}
  for(int i=0;i<len;i++)if(buf[i]==0)return null;
  String s;
  try{s=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(buf,0,len)).toString();}
  catch(CharacterCodingException e){if(!more)return null;s=new String(buf,0,len,StandardCharsets.UTF_8);}
  return more?s+"\n[… archivo recortado a 16 KB]":s;
 }

 // ---------- chat ----------
 private void newChat(){
  if(chatBusy)return;history.clear();chatFile().delete();welcome();
 }
 private void welcome(){
  chat.removeAllViews();
  TextView hello=text("¿En qué trabajamos hoy?",26,TEXT);hello.setTypeface(Typeface.SERIF);hello.setGravity(Gravity.CENTER);hello.setPadding(0,dp(80),0,dp(8));chat.addView(hello);
  TextView sub=text("Todo se procesa en este móvil. Pulsa + para adjuntar código, imágenes, vídeos, PDF o cualquier archivo.",14,MUTED);sub.setGravity(Gravity.CENTER);chat.addView(sub);
  chat.setTag("vacio");
 }
 private void scrollDown(){chatScroll.post(()->chatScroll.smoothScrollTo(0,chat.getBottom()));}
 private void addUser(String p,List<Att> atts){
  if("vacio".equals(chat.getTag())){chat.removeAllViews();chat.setTag(null);}
  LinearLayout box=new LinearLayout(this);box.setOrientation(1);box.setBackground(round(BUBBLE,18));box.setPadding(dp(14),dp(10),dp(14),dp(10));
  for(Att a:atts){TextView t=text("📎 "+a.name,13,MUTED);t.setPadding(0,0,0,dp(4));box.addView(t);}
  if(!p.isEmpty()){TextView t=text(p,16,TEXT);t.setPadding(0,0,0,0);t.setTextIsSelectable(true);box.addView(t);}
  LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);lp.gravity=Gravity.END;lp.setMargins(dp(48),dp(12),0,dp(4));chat.addView(box,lp);
 }
 private void send(){
  if(chatBusy){cancelled=true;HttpURLConnection c=live;if(c!=null)new Thread(c::disconnect).start();return;}
  String p=input.getText().toString().trim();if(p.isEmpty()&&pendingAtts.isEmpty())return;
  if(!ready){toast("Inicia la IA en Ajustes");showSettings(true);return;}
  if(preparing>0)return;
  List<Att> atts=new ArrayList<>(pendingAtts);pendingAtts.clear();renderChips();input.setText("");
  StringBuilder txt=new StringBuilder(p);List<String> imgs=new ArrayList<>();int dropped=0;
  for(Att a:atts){txt.append("\n\n[").append(a.note).append("]");if(a.text!=null)txt.append("\n```\n").append(a.text).append("\n```");if(EngineService.vision)imgs.addAll(a.images);else dropped+=a.images.size();}
  if(dropped>0){txt.append("\n\n[").append(dropped).append(" imagen(es) no analizadas: falta el módulo de visión]");toast("Para ver imágenes, instala el módulo de visión en Ajustes y reinicia la IA");}
  String full=txt.toString().trim();
  List<Skill> used=selectSkills(p);
  addUser(p,atts);
  if(!used.isEmpty()){StringBuilder n=new StringBuilder("Skills: ");for(Skill k:used)n.append(k==used.get(0)?"":", ").append(k.name);TextView t=text(n.toString(),12,MUTED);t.setGravity(Gravity.END);chat.addView(t,new LinearLayout.LayoutParams(-1,-2));}
  LinearLayout reply=new LinearLayout(this);reply.setOrientation(1);reply.setPadding(0,dp(8),0,dp(4));chat.addView(reply);
  TextView view=text("…",16,TEXT);view.setLineSpacing(0,1.15f);reply.addView(view);scrollDown();
  JSONArray msgs=new JSONArray();
  try{
   msgs.put(new JSONObject().put("role","system").put("content",SYSTEM));
   for(int i=Math.max(0,history.size()-HISTORY_TURNS);i<history.size();i++)msgs.put(history.get(i));
   JSONObject cur=new JSONObject().put("role","user");
   String sent=skillBlock(used)+(full.isEmpty()?"Describe lo adjunto.":full);
   if(imgs.isEmpty())cur.put("content",sent);
   else{JSONArray parts=new JSONArray().put(new JSONObject().put("type","text").put("text",sent));for(String im:imgs)parts.put(new JSONObject().put("type","image_url").put("image_url",new JSONObject().put("url",im)));cur.put("content",parts);}
   msgs.put(cur);
   String hist=full+(imgs.isEmpty()?"":"\n["+imgs.size()+" imagen(es) vistas en este turno]");
   history.add(new JSONObject().put("role","user").put("content",hist.length()>HISTORY_CHARS?hist.substring(0,HISTORY_CHARS)+"…":hist));
  }catch(JSONException e){view.setText("Error: "+e.getMessage());return;}
  chatBusy=true;cancelled=false;refresh();
  new Thread(()->stream(msgs,reply,view)).start();
 }
 private void stream(JSONArray msgs,LinearLayout reply,TextView view){
  HttpURLConnection c=null;StringBuilder sb=new StringBuilder();String error=null;double speed=0;
  try{
   JSONObject body=new JSONObject().put("model","qwen-local").put("messages",msgs).put("stream",true).put("max_tokens",1024).put("temperature",0.2).put("chat_template_kwargs",new JSONObject().put("enable_thinking",prefs().getBoolean("thinking",false)));
   c=(HttpURLConnection)new URL("http://127.0.0.1:18080/v1/chat/completions").openConnection();live=c;
   c.setRequestMethod("POST");c.setConnectTimeout(3000);c.setReadTimeout(600000);c.setDoOutput(true);
   c.setRequestProperty("Authorization","Bearer "+EngineService.key(this));c.setRequestProperty("Content-Type","application/json");c.setRequestProperty("Accept","text/event-stream");
   try(OutputStream o=c.getOutputStream()){o.write(body.toString().getBytes(StandardCharsets.UTF_8));}
   int code=c.getResponseCode();
   if(code!=200){String detail="";try(InputStream es=c.getErrorStream()){if(es!=null){byte[] b=new byte[600];int n=es.read(b);if(n>0)detail=": "+new String(b,0,n,StandardCharsets.UTF_8);}}catch(Exception ignored){}
    throw new IOException("HTTP "+code+detail+(code==400?" (prueba con menos adjuntos o más contexto)":""));}
   try(BufferedReader r=new BufferedReader(new InputStreamReader(c.getInputStream(),StandardCharsets.UTF_8))){
    String line;long last=0;
    while((line=r.readLine())!=null){
     if(!line.startsWith("data:"))continue;String d=line.substring(5).trim();if(d.equals("[DONE]"))break;
     JSONObject obj=new JSONObject(d);JSONObject tm=obj.optJSONObject("timings");if(tm!=null)speed=tm.optDouble("predicted_per_second",speed);
     JSONArray ch=obj.optJSONArray("choices");if(ch==null||ch.length()==0)continue;
     JSONObject delta=ch.getJSONObject(0).optJSONObject("delta");if(delta==null||delta.isNull("content"))continue;
     sb.append(delta.getString("content"));if(sb.length()>200000)break;
     long now=SystemClock.uptimeMillis();if(now-last>120){last=now;String s=sb.toString();runOnUiThread(()->{view.setText(s);scrollDown();});}
    }
   }
  }catch(Exception e){error=cancelled?"detenido por ti":e.getMessage();}
  finally{if(c!=null)c.disconnect();live=null;}
  String s=sb.toString(),err=error;final double tps=speed;
  runOnUiThread(()->{
   reply.removeAllViews();render(reply,s.isEmpty()&&err==null?"Sin respuesta de texto":s);
   if(err!=null){TextView t=text((s.isEmpty()?"":"⚠ ")+"Error: "+err,13,ACCENT);reply.addView(t);}
   if(!s.isEmpty()){
    try{String h=s.replaceAll("(?s)<think>.*?</think>","").trim();history.add(new JSONObject().put("role","assistant").put("content",h.length()>HISTORY_CHARS?h.substring(0,HISTORY_CHARS)+"…":h));}catch(JSONException ignored){}
    addActions(reply,s,tps);
   }else if(!history.isEmpty())history.remove(history.size()-1);
   saveChat();
   chatBusy=false;refresh();scrollDown();
  });
 }

 private void addActions(LinearLayout reply,String s,double tps){
  LinearLayout acts=new LinearLayout(this);acts.setGravity(Gravity.CENTER_VERTICAL);
  acts.addView(flat("Copiar",MUTED,()->{((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Respuesta",s));toast("Copiado");}));
  acts.addView(flat("Compartir",MUTED,()->startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,s),"Compartir respuesta"))));
  if(tps>0)acts.addView(text(String.format(Locale.US,"  %.1f tok/s",tps),12,MUTED));
  reply.addView(acts);
 }
 // ---------- chat guardado en el móvil: sobrevive al cerrar la app ----------
 private File chatFile(){return new File(getFilesDir(),"chat.json");}
 private void saveChat(){
  JSONArray a=new JSONArray();for(JSONObject m:history)a.put(m);String data=a.toString();
  new Thread(()->{File tmp=new File(getFilesDir(),"chat.json.tmp");try(OutputStream o=new FileOutputStream(tmp)){o.write(data.getBytes(StandardCharsets.UTF_8));}catch(IOException e){return;}tmp.renameTo(chatFile());}).start();
 }
 private void loadChat(){
  try{JSONArray a=new JSONArray(new String(java.nio.file.Files.readAllBytes(chatFile().toPath()),StandardCharsets.UTF_8));
   for(int i=0;i<a.length();i++){JSONObject m=a.getJSONObject(i);String c=m.optString("content");history.add(m);
    if("user".equals(m.optString("role")))addUser(c,new ArrayList<>());
    else{LinearLayout reply=new LinearLayout(this);reply.setOrientation(1);reply.setPadding(0,dp(8),0,dp(4));chat.addView(reply);render(reply,c);addActions(reply,c,0);}}
   scrollDown();
  }catch(Exception ignored){}
 }

 // ---------- skills locales: instrucciones reutilizables guardadas en el móvil ----------
 private static class Skill{String name,desc,body;File file;}
 private SharedPreferences prefs(){return getSharedPreferences("app",MODE_PRIVATE);}
 private File skillDir(){File d=new File(getFilesDir(),"skills");d.mkdirs();return d;}
 private List<Skill> skills(){
  List<Skill> out=new ArrayList<>();File[] fs=skillDir().listFiles((d,n)->n.endsWith(".md"));if(fs==null)return out;java.util.Arrays.sort(fs);
  for(File f:fs)try{out.add(parseSkill(new String(java.nio.file.Files.readAllBytes(f.toPath()),StandardCharsets.UTF_8),f));}catch(Exception ignored){}
  return out;
 }
 private static Skill parseSkill(String s,File f){
  Skill k=new Skill();k.file=f;k.body=s.trim();k.desc="";k.name=f==null?"skill":f.getName().replaceAll("\\.md$","");
  if(s.startsWith("---")){int e=s.indexOf("\n---",3);if(e>0){
   for(String l:s.substring(3,e).split("\n")){int c=l.indexOf(':');if(c<0)continue;String key=l.substring(0,c).trim(),v=l.substring(c+1).trim().replaceAll("^[\"']|[\"']$","");if(key.equals("name")&&!v.isEmpty())k.name=v;if(key.equals("description"))k.desc=v;}
   int b=s.indexOf('\n',e+4);k.body=b<0?"":s.substring(b+1).trim();}}
  return k;
 }
 private void saveSkill(Skill old,String name,String desc,String body){
  String slug=name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9áéíóúñü]+","-").replaceAll("^-|-$","");if(slug.isEmpty())slug="skill";
  File f=new File(skillDir(),slug+".md");
  try(Writer w=new OutputStreamWriter(new FileOutputStream(f),StandardCharsets.UTF_8)){w.write("---\nname: "+name.replace("\n"," ")+"\ndescription: "+desc.replace("\n"," ")+"\n---\n"+body.trim()+"\n");}
  catch(IOException e){toast(e.toString());return;}
  if(old!=null&&old.file!=null&&!old.file.equals(f))old.file.delete();
  toast("Skill guardada");
 }
 private List<Skill> selectSkills(String prompt){
  java.util.Set<String> on=prefs().getStringSet("skillsOn",new java.util.HashSet<>());boolean auto=prefs().getBoolean("skillsAuto",true);
  String low=prompt.toLowerCase(Locale.ROOT);List<Skill> out=new ArrayList<>();int autos=0,chars=0;
  for(Skill k:skills()){
   boolean pick=on.contains(k.name);
   if(!pick&&auto&&autos<3)for(String w:(k.name+" "+k.desc).toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+"))if(w.length()>=5&&low.contains(w)){pick=true;autos++;break;}
   if(pick&&chars+k.body.length()<=6000){out.add(k);chars+=k.body.length();}
  }
  return out;
 }
 private String skillBlock(List<Skill> used){
  if(used.isEmpty())return "";StringBuilder b=new StringBuilder("[Sigue estas skills cuando apliquen]");
  for(Skill k:used)b.append("\n\n## ").append(k.name).append("\n").append(k.body);return b.append("\n\n[Mensaje]\n").toString();
 }
 private void skillsMenu(){
  List<Skill> ks=skills();java.util.Set<String> on=new java.util.HashSet<>(prefs().getStringSet("skillsOn",new java.util.HashSet<>()));
  String[] names=new String[ks.size()];boolean[] checked=new boolean[ks.size()];
  for(int i=0;i<ks.size();i++){Skill k=ks.get(i);names[i]=k.name+(k.desc.isEmpty()?"":" — "+k.desc);checked[i]=on.contains(k.name);}
  AlertDialog.Builder b=new AlertDialog.Builder(this).setTitle("Skills · marcadas = siempre activas");
  if(ks.isEmpty())b.setMessage("Aún no hay skills. Crea una, impórtala (.md) o deja que la IA la cree a partir del chat.");
  else b.setMultiChoiceItems(names,checked,(d,w,c)->{if(c)on.add(ks.get(w).name);else on.remove(ks.get(w).name);});
  b.setPositiveButton("Listo",(d,w)->prefs().edit().putStringSet("skillsOn",on).apply());
  b.setNeutralButton("Gestionar",(d,w)->{prefs().edit().putStringSet("skillsOn",on).apply();skillsManage(ks);});
  b.show();
 }
 private void skillsManage(List<Skill> ks){
  boolean auto=prefs().getBoolean("skillsAuto",true);
  List<String> o=new ArrayList<>();o.add("＋ Nueva skill");o.add("✨ Que la IA cree una skill desde este chat");o.add("📥 Importar skill (.md)");o.add((auto?"☑":"☐")+" Usar skills automáticamente según el mensaje");
  for(Skill k:ks)o.add("✎ "+k.name);
  new AlertDialog.Builder(this).setTitle("Gestionar skills").setItems(o.toArray(new String[0]),(d,w)->{
   if(w==0)editSkill(null,"","","");else if(w==1)skillFromChat();else if(w==2)pickOne(PICK_SKILL);
   else if(w==3){prefs().edit().putBoolean("skillsAuto",!auto).apply();toast(!auto?"Selección automática activada":"Selección automática desactivada");}
   else{Skill k=ks.get(w-4);editSkill(k,k.name,k.desc,k.body);}
  }).show();
 }
 private void editSkill(Skill old,String name,String desc,String body){
  LinearLayout f=new LinearLayout(this);f.setOrientation(1);f.setPadding(dp(20),dp(8),dp(20),0);
  EditText n=new EditText(this);n.setHint("Nombre");n.setSingleLine(true);n.setText(name);f.addView(n);
  EditText de=new EditText(this);de.setHint("Cuándo usarla (palabras clave)");de.setText(desc);f.addView(de);
  EditText bo=new EditText(this);bo.setHint("Instrucciones para la IA");bo.setMinLines(6);bo.setGravity(Gravity.TOP);bo.setText(body);f.addView(bo);
  ScrollView sv=new ScrollView(this);sv.addView(f);
  AlertDialog.Builder b=new AlertDialog.Builder(this).setTitle(old==null?"Nueva skill":"Editar skill").setView(sv).setNegativeButton("Cancelar",null)
   .setPositiveButton("Guardar",(d,w)->{String nn=n.getText().toString().trim(),bb=bo.getText().toString().trim();if(nn.isEmpty()||bb.isEmpty()){toast("Falta nombre o instrucciones");return;}saveSkill(old,nn,de.getText().toString().trim(),bb);});
  if(old!=null)b.setNeutralButton("Borrar",(d,w)->{if(old.file!=null&&old.file.delete())toast("Skill borrada");});
  b.show();
 }
 private void skillFromChat(){
  if(history.isEmpty()){toast("Primero conversa: la skill se crea a partir del chat");return;}
  if(!ready||chatBusy){toast("La IA debe estar lista y libre");return;}
  StringBuilder t=new StringBuilder();for(JSONObject m:history)t.append(m.optString("role")).append(": ").append(m.optString("content")).append("\n\n");
  String transcript=t.length()>8000?t.substring(t.length()-8000):t.toString();
  chatBusy=true;refresh();toast("La IA está creando la skill…");
  new Thread(()->{try{
   JSONArray msgs=new JSONArray().put(new JSONObject().put("role","system").put("content","Convierte la conversación en una skill reutilizable: instrucciones concisas y generales para repetir esa tarea en el futuro, sin datos personales. Responde solo con JSON: {\"name\":\"nombre corto\",\"description\":\"cuándo usarla, con palabras clave\",\"instructions\":\"pasos en español\"}."))
    .put(new JSONObject().put("role","user").put("content",transcript));
   JSONObject body=new JSONObject().put("model","qwen-local").put("messages",msgs).put("stream",false).put("max_tokens",900).put("temperature",0.2).put("response_format",new JSONObject().put("type","json_object")).put("chat_template_kwargs",new JSONObject().put("enable_thinking",false));
   String c=request("POST","/v1/chat/completions",body,600000).getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content","");
   int a=c.indexOf('{'),z=c.lastIndexOf('}');if(a<0||z<a)throw new IOException("la IA no devolvió una skill válida");
   JSONObject j=new JSONObject(c.substring(a,z+1));
   runOnUiThread(()->editSkill(null,j.optString("name","Nueva skill"),j.optString("description",""),j.optString("instructions","")));
  }catch(Exception e){runOnUiThread(()->toast("No se pudo crear la skill: "+e.getMessage()));}
  finally{chatBusy=false;runOnUiThread(this::refresh);}}).start();
 }

 // ---------- Markdown básico: bloques de código, **negrita**, `código` y razonamiento ----------
 private static final Pattern INLINE=Pattern.compile("\\*\\*(.+?)\\*\\*|`([^`\\n]+)`");
 private void render(LinearLayout box,String s){
  Matcher th=Pattern.compile("(?s)^\\s*<think>(.*?)(</think>|$)").matcher(s);
  if(th.find()){String thought=th.group(1).trim();s=s.substring(th.end());
   if(!thought.isEmpty()){TextView head=text("▸ Razonamiento",13,MUTED);TextView body=text(thought,13,MUTED);body.setVisibility(View.GONE);body.setTextIsSelectable(true);
    head.setOnClickListener(v->{boolean show=body.getVisibility()!=View.VISIBLE;body.setVisibility(show?View.VISIBLE:View.GONE);head.setText(show?"▾ Razonamiento":"▸ Razonamiento");});box.addView(head);box.addView(body);}}
  String[] parts=s.split("```",-1);
  for(int i=0;i<parts.length;i++){
   if(i%2==0){String t=parts[i].replaceAll("^\\n+|\\n+$","");if(t.isEmpty())continue;TextView v=text("",16,TEXT);v.setLineSpacing(0,1.15f);v.setText(inline(t));v.setTextIsSelectable(true);box.addView(v);}
   else{String code=parts[i];int nl=code.indexOf('\n');String lang=nl>=0?code.substring(0,nl).trim():"";if(nl>=0)code=code.substring(nl+1);code=code.replaceAll("\\n+$","");final String fc=code;
    LinearLayout block=new LinearLayout(this);block.setOrientation(1);block.setBackground(round(CODE,12));
    LinearLayout head=new LinearLayout(this);head.setGravity(Gravity.CENTER_VERTICAL);head.setPadding(dp(12),0,0,0);
    TextView l=text(lang.isEmpty()?"código":lang,12,MUTED);head.addView(l,new LinearLayout.LayoutParams(0,-2,1));
    head.addView(flat("Copiar",MUTED,()->{((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Código",fc));toast("Código copiado");}));
    block.addView(head);
    HorizontalScrollView hs=new HorizontalScrollView(this);TextView cv=text(code,13,0xffe8e6dc);cv.setTypeface(Typeface.MONOSPACE);cv.setPadding(dp(12),0,dp(12),dp(12));cv.setTextIsSelectable(true);hs.addView(cv);block.addView(hs);
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(0,dp(6),0,dp(6));box.addView(block,lp);}
  }
 }
 private CharSequence inline(String t){
  SpannableStringBuilder out=new SpannableStringBuilder();Matcher m=INLINE.matcher(t);int pos=0;
  while(m.find()){out.append(t,pos,m.start());int st=out.length();
   if(m.group(1)!=null){out.append(m.group(1));out.setSpan(new StyleSpan(Typeface.BOLD),st,out.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);}
   else{out.append(m.group(2));out.setSpan(new TypefaceSpan("monospace"),st,out.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);out.setSpan(new android.text.style.BackgroundColorSpan(CODE),st,out.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);}
   pos=m.end();}
  out.append(t,pos,t.length());return out;
 }
}
