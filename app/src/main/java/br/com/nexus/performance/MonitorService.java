package br.com.nexus.performance;

import android.app.ActivityManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONObject;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MonitorService extends Service {
    public static volatile boolean running=false;
    private static final String CHANNEL="nexus_monitor";
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private WindowManager wm;
    private WindowManager.LayoutParams position;
    private LinearLayout overlay;
    private TextView fpsText,ramText,detail;
    private boolean showFps,showRam,collecting=false,closed=false;
    private int target=60,generation=0;
    private String pkg="",manualLayer="";
    private final FrameSampler sampler=new FrameSampler();
    private String currentLayer="";
    private long nextLayerCheck=0;

    private int dp(float v){return Math.round(v*getResources().getDisplayMetrics().density);}
    @Override public IBinder onBind(Intent intent){return null;}
    @Override public void onCreate(){
        super.onCreate();
        wm=(WindowManager)getSystemService(WINDOW_SERVICE);
        NotificationManager manager=getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL,"Monitor de desempenho",NotificationManager.IMPORTANCE_LOW));
    }
    private Notification notification(){
        PendingIntent open=PendingIntent.getActivity(this,1,new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent stop=PendingIntent.getService(this,2,new Intent(this,MonitorService.class).setAction("STOP"),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.ic_nexus).setContentTitle("Nexus • Monitor ativo").setContentText("FPS e RAM sob demanda").setContentIntent(open).setOngoing(true).addAction(new Notification.Action.Builder(null,"Parar",stop).build()).build();
    }
    @Override public int onStartCommand(Intent intent,int flags,int startId){
        if(intent==null||"STOP".equals(intent.getAction())){stopSelf();return START_NOT_STICKY;}
        if(!Settings.canDrawOverlays(this)){stopSelf();return START_NOT_STICKY;}
        startForeground(37,notification());
        showRam=intent.getBooleanExtra("ram",true);
        showFps=intent.getBooleanExtra("fps",true);
        pkg=intent.getStringExtra("package");if(pkg==null)pkg="";
        manualLayer=intent.getStringExtra("layer");if(manualLayer==null)manualLayer="";
        target=intent.getIntExtra("target",60);if(target!=30&&target!=45&&target!=60)target=60;
        if(!showRam&&!showFps){stopSelf();return START_NOT_STICKY;}
        generation++;
        // Reset worker-owned state on its own thread; an older sample is ignored by generation.
        worker.execute(()->{currentLayer="";nextLayerCheck=0;sampler.reset();});
        try{if(overlay==null)buildOverlay();}catch(RuntimeException e){stopSelf();return START_NOT_STICKY;}
        fpsText.setVisibility(showFps?View.VISIBLE:View.GONE);
        ramText.setVisibility(showRam?View.VISIBLE:View.GONE);
        detail.setVisibility(showFps?View.VISIBLE:View.GONE);
        fpsText.setText("FPS — / "+target);detail.setText("Aguardando jogo");
        running=true;
        main.removeCallbacks(tick);main.post(tick);
        return START_NOT_STICKY;
    }
    private TextView label(String s,int color,int size){
        TextView t=new TextView(this);t.setText(s);t.setTextColor(color);t.setTextSize(size);t.setTypeface(Typeface.MONOSPACE,Typeface.BOLD);return t;
    }
    private void buildOverlay(){
        overlay=new LinearLayout(this);overlay.setOrientation(LinearLayout.VERTICAL);overlay.setPadding(dp(9),dp(5),dp(9),dp(5));
        GradientDrawable bg=new GradientDrawable();bg.setColor(0xE6090C12);bg.setCornerRadius(dp(10));bg.setStroke(dp(1),0xFF4ADE80);overlay.setBackground(bg);
        LinearLayout header=new LinearLayout(this);header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title=label("NEXUS",0xFF4ADE80,11);header.addView(title,new LinearLayout.LayoutParams(0,dp(26),1));
        TextView close=label("×",Color.WHITE,19);close.setGravity(Gravity.CENTER);close.setContentDescription("Fechar monitor");header.addView(close,new LinearLayout.LayoutParams(dp(32),dp(30)));close.setOnClickListener(v->stopSelf());
        overlay.addView(header);
        fpsText=label("FPS —",0xFF4ADE80,15);ramText=label("RAM —",Color.WHITE,14);detail=label("",0xFFB5C2CF,9);
        detail.setMaxLines(2);overlay.addView(fpsText);overlay.addView(ramText);overlay.addView(detail);
        position=new WindowManager.LayoutParams(dp(168),WindowManager.LayoutParams.WRAP_CONTENT,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,PixelFormat.TRANSLUCENT);
        position.gravity=Gravity.TOP|Gravity.LEFT;position.x=dp(8);position.y=dp(54);
        title.setOnTouchListener(new View.OnTouchListener(){
            float x,y;int sx,sy;
            @Override public boolean onTouch(View v,MotionEvent event){
                if(event.getAction()==MotionEvent.ACTION_DOWN){x=event.getRawX();y=event.getRawY();sx=position.x;sy=position.y;return true;}
                if(event.getAction()==MotionEvent.ACTION_MOVE){android.util.DisplayMetrics m=getResources().getDisplayMetrics();position.x=Math.max(0,Math.min(Math.max(0,m.widthPixels-overlay.getWidth()),sx+Math.round(event.getRawX()-x)));position.y=Math.max(0,Math.min(Math.max(0,m.heightPixels-overlay.getHeight()),sy+Math.round(event.getRawY()-y)));try{wm.updateViewLayout(overlay,position);}catch(Exception ignored){}return true;}
                if(event.getAction()==MotionEvent.ACTION_UP){v.performClick();return true;}return true;
            }
        });
        wm.addView(overlay,position);
    }
    private final Runnable tick=new Runnable(){@Override public void run(){
        if(closed||overlay==null)return;
        if(!Settings.canDrawOverlays(MonitorService.this)){stopSelf();return;}
        if(showRam){
            ActivityManager.MemoryInfo m=new ActivityManager.MemoryInfo();
            ((ActivityManager)getSystemService(ACTIVITY_SERVICE)).getMemoryInfo(m);
            ramText.setText(String.format(Locale.US,"RAM %.0f / %.0f MB",m.availMem/1048576.0,m.totalMem/1048576.0));
        }
        if(showFps&&!collecting){
            collecting=true;final int token=generation;final String game=pkg,layer=manualLayer;
            worker.execute(()->{
                FrameSampler.Reading reading;
                try{reading=readFrames(game,layer);}catch(Exception e){currentLayer="";nextLayerCheck=0;sampler.reset();reading=new FrameSampler.Reading(null,"Shizuku / dados indisponíveis");}
                final FrameSampler.Reading value=reading;
                main.post(()->{
                    collecting=false;if(closed||token!=generation||!showFps)return;
                    if(value.fps==null){fpsText.setText("FPS — / "+target);fpsText.setTextColor(0xFFB5C2CF);}
                    else{fpsText.setText(String.format(Locale.US,"FPS %.0f / %d",value.fps,target));fpsText.setTextColor(value.fps>=target*0.95?0xFF4ADE80:0xFFFFCC80);}
                    detail.setText(value.status);
                });
            });
        }
        main.postDelayed(this,1000);
    }};
    private FrameSampler.Reading readFrames(String game,String manual)throws Exception{
        if(!FrameSampler.validPackage(game))return new FrameSampler.Reading(null,"Selecione um jogo");
        long now=SystemClock.elapsedRealtime();
        if(currentLayer.isEmpty()||now>=nextLayerCheck){
            nextLayerCheck=now+5000;
            JSONObject r=RemoteShell.run("dumpsys -t 2 SurfaceFlinger --list");
            if(r.getInt("code")!=0){currentLayer="";sampler.reset();return new FrameSampler.Reading(null,"SurfaceFlinger indisponível");}
            String list=r.optString("output");
            List<String> candidates=FrameSampler.layers(list,game);
            String chosen="";
            if(!manual.isEmpty()){
                for(String l:candidates)if(l.equals(manual)){chosen=l;break;}
            }else if(candidates.size()==1)chosen=candidates.get(0);
            if(chosen.isEmpty()){
                currentLayer="";sampler.reset();
                return new FrameSampler.Reading(null,candidates.size()>1?"Várias superfícies; escolha uma":"Abra o jogo / sem superfície");
            }
            if(!chosen.equals(currentLayer)){currentLayer=chosen;sampler.reset();}
        }
        JSONObject data=RemoteShell.run("dumpsys -t 2 SurfaceFlinger --latency "+FrameSampler.quote(currentLayer));
        if(data.getInt("code")!=0){currentLayer="";sampler.reset();return new FrameSampler.Reading(null,"FPS indisponível");}
        return sampler.sample(data.optString("output"),System.nanoTime());
    }
    @Override public void onDestroy(){
        closed=true;running=false;main.removeCallbacksAndMessages(null);worker.shutdownNow();
        if(overlay!=null){try{wm.removeView(overlay);}catch(Exception ignored){}overlay=null;}
        stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy();
    }
}
