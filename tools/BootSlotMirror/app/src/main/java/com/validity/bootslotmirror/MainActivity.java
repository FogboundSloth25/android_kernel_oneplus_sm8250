package com.validity.bootslotmirror;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

public final class MainActivity extends Activity {
    private static final int BG=0xff101116, PANEL=0xff1d1f28, MUTED=0xffb7bacb,
        INK=0xfff3f1ff, VIOLET=0xffc7b5ff, MINT=0xff84e5c4, WARN=0xffffbd91;
    private static final AtomicBoolean BUSY = new AtomicBoolean();
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private final String[] parts={"boot","recovery","dtbo"};
    private final String[] labels={"Boot","Recovery","DTBO"};
    private String current="", dest="", part="boot", mode="flash", fileName="", hash="";
    private String sealed="", next="", outcome="";
    private LinearLayout body;
    private ProgressBar progress;
    private TextView log, status;
    private ScrollView scroll;
    private boolean running;
    private int index;
    private long size;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        scroll=new ScrollView(this);
        scroll.setBackgroundColor(BG);
        scroll.setFillViewport(true);
        scroll.setOnApplyWindowInsetsListener((v,insets)->{
            v.setPadding(0,insets.getSystemWindowInsetTop(),0,insets.getSystemWindowInsetBottom());
            return insets;
        });
        body=box(false);
        body.setPadding(dp(16),dp(14),dp(16),dp(28));
        scroll.addView(body);
        setContentView(scroll);
        render();
        probe();
    }
    private int dp(int x){ return Math.round(x*getResources().getDisplayMetrics().density); }
    private LinearLayout box(boolean row){
        LinearLayout l=new LinearLayout(this);
        l.setOrientation(row?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        l.setBaselineAligned(false);
        l.setGravity(row?Gravity.CENTER_VERTICAL:Gravity.TOP);
        return l;
    }
    private GradientDrawable shape(int color,int r){
        GradientDrawable g=new GradientDrawable();
        g.setColor(color); g.setCornerRadius(dp(r)); return g;
    }
    private void add(LinearLayout parent,View child,int top){
        boolean row=parent.getOrientation()==LinearLayout.HORIZONTAL;
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(row?0:-1,-2,row?1:0);
        p.setMargins(row && parent.getChildCount()>0 ? dp(6):0,dp(top),0,0);
        parent.addView(child,p);
    }
    private TextView text(LinearLayout parent,String value,int sp,int color,int top){
        TextView t=new TextView(this);
        t.setText(value); t.setTextSize(sp); t.setTextColor(color);
        t.setTypeface(Typeface.create(sp>=17?"sans-serif-medium":"sans-serif",0));
        t.setLineSpacing(dp(2),1);
        add(parent,t,top); return t;
    }
    private LinearLayout panel(){
        LinearLayout l=box(false); l.setBackground(shape(PANEL,22));
        l.setPadding(dp(15),dp(14),dp(15),dp(15)); add(body,l,12); return l;
    }
    private Button btn(LinearLayout p,String label,int color,Runnable click){
        Button b=new Button(this);
        b.setStateListAnimator(null);
        b.setGravity(Gravity.CENTER);
        b.setAllCaps(false); b.setText(label); b.setTextSize(14);
        b.setIncludeFontPadding(true);
        b.setTypeface(Typeface.create("sans-serif-medium",0));
        if(p.getOrientation()==LinearLayout.HORIZONTAL){
            b.setMaxLines(2);
            b.setAutoSizeTextTypeUniformWithConfiguration(11,14,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        }
        b.setMinWidth(0); b.setMinimumWidth(0); b.setMinHeight(dp(48)); b.setMinimumHeight(dp(48));
        b.setPadding(dp(6),dp(10),dp(6),dp(10));
        b.setTextColor(color==0?INK:BG);
        b.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x33ffffff),shape(color==0?0xff30323f:color,16),null));
        b.setOnClickListener(v->{ if(!running && !BUSY.get()) click.run(); });
        add(p,b,0);
        if(p.getOrientation()==LinearLayout.HORIZONTAL){
            b.getLayoutParams().height=Math.max(dp(48), (int)(38*getResources().getDisplayMetrics().scaledDensity));
        }else ((LinearLayout.LayoutParams)b.getLayoutParams()).topMargin=dp(10);
        return b;
    }
    
    private File local(String name){return new File(getFilesDir(),name);}
    private File backup(){return local(part+"_"+dest+".bak");}
    private void reset(){fileName="";hash="";sealed="";size=0;}
    private String upper(String s){return s.toUpperCase(Locale.ROOT);}
    private void render(){
        String old=log==null?"":log.getText().toString();
        body.removeAllViews();
        TextView brand=text(body,"VALIDITY    /    ONEPLUS 8T    •    2.2",12,VIOLET,0);
        brand.setLetterSpacing(0.13f);
        text(body,"Slot Switcher",28,INK,4);
        if(!current.isEmpty()){
            text(body,"●  Root     /     Загружен "+upper(current)+(next.isEmpty()?"":"     /     Следующий "+upper(next)),14,MINT,5);
        }
        status=text(body,"",14,MUTED,6);
        status.setVisibility(View.GONE);
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true);
        add(body,progress,4);
        progress.setVisibility(View.GONE);
        if(current.isEmpty()){
            btn(body,"Проверить заново",VIOLET,this::probe);
        } else {
            LinearLayout nav=box(true); add(body,nav,16);
            String[] modes={"flash","mirror","switch"}, names={"Flasher","После OTA","Слоты"};
            for(int i=0;i<3;i++){
                final String m=modes[i];
                btn(nav,names[i],mode.equals(m)?VIOLET:0,()->{
                    if(mode.equals(m))return;
                    mode=m; dest=Images.defaultSlot(mode,current); part="boot"; index=0; reset(); render();
                });
            }
            LinearLayout card=panel();
            if(mode.equals("flash")){
                text(card,"Раздел",18,INK,0);
                LinearLayout row=box(true); add(card,row,10);
                for(int i=0;i<3;i++){
                    final int k=i;
                    btn(row,labels[i],i==index?MINT:0,()->{if(k==index)return;index=k;dest=current;part=parts[k];reset();render();});
                }
                text(card,"Куда записать",14,MUTED,16);
                LinearLayout slots=box(true); add(card,slots,8);
                for(String s:new String[]{"a","b"}){
                    btn(slots,upper(s)+(s.equals(current)?" · активный":""),s.equals(dest)?VIOLET:0,()->{
                        if(dest.equals(s))return;dest=s;reset();render();
                    });
                }
                text(card,part+"_"+dest+"   /   "+Images.capacity(part)/1048576+" МиБ",14,MUTED,12);
                if(dest.equals(current)) text(card,"Активный слот. Несовместимый образ может помешать загрузке.",14,WARN,8);
                LinearLayout image=panel();
                text(image,fileName.isEmpty()?"Образ раздела":fileName,18,INK,0);
                if(hash.isEmpty()) text(image,"Только raw .img для kebab и выбранного раздела. ZIP и sparse не поддерживаются.",14,MUTED,6);
                else {
                    text(image,size+" байт  ·  SHA-256 исходного файла",13,MUTED,6);
                    text(image,hash,12,MINT,4).setTextIsSelectable(true);
                    if(!sealed.equals(hash))text(image,"Для записи дополнен нулями до размера раздела.",13,MUTED,6);
                }
                btn(image,hash.isEmpty()?"Выбрать образ":"Заменить образ",hash.isEmpty()?VIOLET:0,()->{
                    Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);
                    try {startActivityForResult(pick,42);} catch(Exception e){append(e.toString());}
                });
                if(backup().isFile()){
                    btn(image,"Выбрать копию "+part+"_"+dest,0,()->prepare(null));
                    btn(image,"Сохранить копию в файлы",0,()->{
                        Intent save=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/octet-stream")
                            .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,part+"_"+dest+"-backup.img");
                        try {startActivityForResult(save,43);} catch(Exception e){append(e.toString());}
                    });
                }
                if(!sealed.isEmpty()){
                    btn(image,"Проверить без записи",0,()->work("Проверка "+part+"_"+dest,()->{
                        root(Images.command(getFilesDir(),"check",part,current,dest,sealed));
                        outcome="Образ и раздел проверены. Записи не было";
                    }));
                    btn(body,"Прошить "+part+"_"+dest,dest.equals(current)?WARN:VIOLET,this::confirm);
                }
            } else {
                boolean mirror=mode.equals("mirror");
                text(card,mirror?"Копирование boot":"Следующая загрузка",18,INK,0);
                text(card,upper(current)+"    →    "+upper(dest),30,VIOLET,10);
                text(card,mirror?"Только после завершения OTA, до перезагрузки. Новый boot будет целиком заменён текущим, включая ramdisk. Проверь совместимость с обновлением.":"Выбери другой слот для следующей загрузки. Убедись, что в нём установлена рабочая система и обновление завершено. Автоперезагрузки нет.",15,MUTED,8);
                btn(card,mirror?"Копировать boot":"Назначить слот "+upper(dest),VIOLET,this::confirm);
            }
        }
        LinearLayout events=panel();
        text(events,"Журнал",17,INK,0);
        log=text(events,old.isEmpty()?"Ожидание операции":old,12,MUTED,8);
        log.setTypeface(Typeface.MONOSPACE); log.setTextIsSelectable(true);
        btn(events,"Скопировать журнал",0,()->{
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Slot Switcher",log.getText()));
        });
    }

    private void append(String line){log.append("\n"+line);}
    private void report(String line){runOnUiThread(()->{
        append(line);
        if(running && line.length()<88 && !line.contains("SHA-256"))status.setText(line);
    });}
    private interface Job { void run() throws Exception; }
    private void work(String title,Job job){
        if(!BUSY.compareAndSet(false,true)){append("Операция уже выполняется");return;}
        running=true; verifiedWrite=false; outcome="";status.setVisibility(View.VISIBLE);progress.setVisibility(View.VISIBLE);
        status.setText(title); status.setTextColor(VIOLET); log.setText(title);
        scroll.scrollTo(0,0);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        IO.execute(()->{
            String error=null;
            PowerManager.WakeLock lock=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"Validity:Flasher");
            try{lock.acquire(10*60*1000L);job.run();}
            catch(Exception e){error=e.getMessage()==null?e.toString():e.getMessage();}
            finally{if(lock.isHeld()) lock.release();}
            final String result=error;
            runOnUiThread(()->{
                BUSY.set(false);running=false;
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                if(isDestroyed()) return;
                render();
                scroll.post(()->scroll.scrollTo(0,0));
                status.setVisibility(View.VISIBLE);
                if(result!=null){
                    status.setText(result);status.setTextColor(WARN);
                    if(!log.getText().toString().endsWith(result))append(result);
                }else {
                    status.setText("✓  "+(outcome.isEmpty()?"Готово":outcome));status.setTextColor(MINT);
                    if(verifiedWrite){pendingPrompt=true;showIfReady();}
                }
            });
        });
    }
    private String root(String prefix)throws Exception{
        StringBuilder cmd=new StringBuilder(prefix);
        try(BufferedReader r=new BufferedReader(new InputStreamReader(getResources().openRawResource(R.raw.flasher),StandardCharsets.UTF_8))){
            for(String l;(l=r.readLine())!=null;)cmd.append(l).append('\n');
        }
        java.lang.Process p=new ProcessBuilder("su","-c","/system/bin/sh -s").redirectErrorStream(true).start();
        try(OutputStream pipe=p.getOutputStream()){
            pipe.write(("{\n"+cmd+"\n}\n").getBytes(StandardCharsets.UTF_8));
        }
        String slot="",last=""; boolean completed=false;
        try(BufferedReader r=new BufferedReader(new InputStreamReader(p.getInputStream()))){
            for(String l;(l=r.readLine())!=null;){
                if(l.equals("VALIDITY_WRITTEN")){verifiedWrite=true;continue;}
                if(l.equals("VALIDITY_OK")){completed=true;continue;}
                if(l.matches("SLOT=[ab]"))slot=l.substring(5);
                if(l.matches("NEXT=[ab]"))next=l.substring(5);
                if(!l.startsWith("NEXT=") && !l.startsWith("SLOT=")){
                    report(l);
                }
                if(!l.trim().isEmpty())last=l;
            }
        }
        if(p.waitFor()!=0 || !completed) throw new IOException(last.isEmpty()?"Проверь доступ root":last);
        return slot;
    }
    private void probe(){
        work("Проверка root и A/B…",()->{
            String found=root(Images.command(getFilesDir(),"probe","boot","a","b","none"));
            Images.slot(found);current=found;outcome="Слоты проверены";report("Загружен слот "+upper(current));dest=Images.defaultSlot(mode,current);
        });
    }

    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(result!=RESULT_OK || data==null || data.getData()==null)return;
        if(request==42)prepare(data.getData());
        if(request==43)work("Экспорт копии…",()->{
            try(InputStream in=new FileInputStream(backup());
                OutputStream out=getContentResolver().openOutputStream(data.getData(),"wt")){
                if(out==null)throw new IOException("Нет доступа к файлу");
                byte[] buf=new byte[131072];
                for(int n;(n=in.read(buf))>=0;)out.write(buf,0,n);
            }
            report("Сохранено • SHA-256 "+Images.digest(backup()));
        });
    }
    private void prepare(Uri uri){
        work("Проверка образа…",()->{
            reset();
            File stage=local("stage.img");
            String name=backup().getName();
            if(uri!=null){
                name="Образ .img";
                try(Cursor c=getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){
                    if(c!=null && c.moveToFirst() && !c.isNull(0))name=c.getString(0);
                }
            }
            try(InputStream in=uri==null?new FileInputStream(backup()):getContentResolver().openInputStream(uri)){
                if(in==null)throw new IOException("Файл недоступен");
                size=Images.copy(in,stage,part);
            }
            String original=Images.digest(stage);
            String ready=Images.seal(stage,part);
            hash=original;sealed=ready;fileName=name;
            outcome="Образ подготовлен для "+part+"_"+dest;
            report("SHA-256 для записи • "+ready);
            report("Проверено • "+size+" байт");
        });
    }
    private void confirm(){
        boolean change=mode.equals("switch"), flash=mode.equals("flash");
        String target=change?"Слот "+upper(dest):part+"_"+dest;
        String note=change?"Смена слота без перезагрузки. Содержимое разделов не изменится.":
            (flash?fileName+"\n\nПроверь модель и назначение образа. Boot и recovery могут иметь одинаковый заголовок. Короткий образ дополнится нулями.":"Текущий boot заменит boot обновления. Проверка SHA-256 не гарантирует загрузку.")+
            "\n\nСохранится одна копия "+target+" в данных приложения. Не закрывай приложение до завершения.";
        if(flash && current.equals(dest))note="ВНИМАНИЕ • Перезапись загруженного слота "+upper(current)+"\n\n"+note;
        new AlertDialog.Builder(this).setTitle("Подтвердить • "+target).setMessage(note)
            .setNegativeButton("Отмена",null).setPositiveButton(change?"Назначить":"Перезаписать",(d,w)->execute()).show();
    }
    private void execute(){
        work(mode.equals("switch")?"Смена слота":("Подготовка "+part+"_"+dest),()->{
            File stage=local("stage.img"), tmp=local("backup.tmp");
            try{
                String want="none";
                if(!mode.equals("switch")){
                    if(getFilesDir().getUsableSpace()<Images.capacity(part)*2+16777216)throw new IOException("Не хватает места для копии");
                    try(FileOutputStream fresh=new FileOutputStream(tmp)){fresh.getFD().sync();}
                    if(mode.equals("flash")){
                        Images.validate(stage,part);
                        if(!Images.digest(stage).equals(sealed))throw new IOException("Изменился подготовленный файл. Выбери образ заново");
                        want=sealed;
                    }else{
                        try(FileOutputStream fresh=new FileOutputStream(stage)){fresh.getFD().sync();}
                    }
                }
                root(Images.command(getFilesDir(),mode,part,current,dest,want));
                if(mode.equals("switch")){
                    next=dest;outcome="Следующая загрузка • "+upper(dest);
                }else outcome="Проверено • "+part+"_"+dest;
                reset();stage.delete();
            }finally{
                tmp.delete();if(!mode.equals("flash"))stage.delete();
            }
        });
    }
    private boolean verifiedWrite, foreground, pendingPrompt;
    private RebootDialog prompt;

    @Override protected void onResume(){
        super.onResume();
        foreground=true;
        showIfReady();
    }
    @Override protected void onPause(){
        foreground=false;
        if(prompt!=null)prompt.cancelHold();
        super.onPause();
    }
    @Override protected void onDestroy(){
        if(prompt!=null)prompt.dismiss();
        super.onDestroy();
    }
    private void showIfReady(){
        if(!pendingPrompt || !foreground || isFinishing() || isDestroyed() || running)return;
        pendingPrompt=false;
        prompt=new RebootDialog();
        prompt.show();
    }

    private final class RebootDialog extends Dialog implements Runnable {
        private final Button reboot;
        private final ProgressBar bar;
        private final RebootHold hold=new RebootHold();

        RebootDialog(){
            super(MainActivity.this);
            requestWindowFeature(Window.FEATURE_NO_TITLE);
            LinearLayout sheet=box(false);
            sheet.setPadding(dp(22),dp(22),dp(22),dp(16));
            sheet.setBackground(shape(PANEL,24));
            text(sheet,"✓  Запись проверена  ·  "+part+"_"+dest,14,MINT,0);
            text(sheet,"Хотите перезагрузиться?",22,INK,10);
            text(sheet,"Удерживайте кнопку 3 секунды. Отпустите раньше, чтобы отменить.",15,MUTED,8);
            bar=new ProgressBar(MainActivity.this,null,android.R.attr.progressBarStyleHorizontal);
            bar.setMax(RebootHold.DURATION);
            bar.setProgressTintList(android.content.res.ColorStateList.valueOf(VIOLET));
            add(sheet,bar,12);
            reboot=btn(sheet,"Перезагрузиться",VIOLET,()->{});
            reboot.setOnClickListener(null);
            reboot.setOnTouchListener((v,e)->{
                int action=e.getActionMasked();
                boolean inside=e.getX()>=0 && e.getX()<v.getWidth() && e.getY()>=0 && e.getY()<v.getHeight();
                if(e.getPointerCount()!=1 || !inside ||
                        (e.getFlags() & (MotionEvent.FLAG_WINDOW_IS_OBSCURED|MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED))!=0){
                    cancelHold();
                }else if(action==MotionEvent.ACTION_DOWN){
                    cancelHold();
                    hold.start(SystemClock.uptimeMillis());
                    v.setPressed(true);
                    v.postOnAnimation(this);
                }else if(action!=MotionEvent.ACTION_MOVE){
                    cancelHold();
                }
                return true;
            });
            btn(sheet,"Потом",0,this::dismiss);
            ScrollView container=new ScrollView(MainActivity.this);
            container.addView(sheet);
            setContentView(container);
            getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        }
        @Override public void onStart(){
            super.onStart();
            getWindow().setLayout(Math.min(dp(420),getResources().getDisplayMetrics().widthPixels-dp(36)),
                WindowManager.LayoutParams.WRAP_CONTENT);
        }
        void cancelHold(){
            hold.cancel();
            reboot.removeCallbacks(this);
            reboot.setPressed(false);
            reboot.setText("Перезагрузиться");
            bar.setProgress(0);
        }
        @Override public void onWindowFocusChanged(boolean focus){
            super.onWindowFocusChanged(focus);
            if(!focus)cancelHold();
        }
        @Override public void dismiss(){
            cancelHold();
            if(prompt==this)prompt=null;
            super.dismiss();
        }
        @Override public void run(){
            if(!foreground || !isShowing() || !reboot.hasWindowFocus() || !reboot.isPressed()
                    || running || BUSY.get() || isFinishing() || isDestroyed()){
                cancelHold();return;
            }
            int elapsed=hold.elapsed(SystemClock.uptimeMillis());
            if(elapsed<0)return;
            bar.setProgress(elapsed);
            if(elapsed<RebootHold.DURATION){
                reboot.setText("Перезагрузиться  ·  "+(3-elapsed/1000)+" с");
                reboot.postDelayed(this,Math.min(50,RebootHold.DURATION-elapsed));
                return;
            }
            dismiss();
            work("Перезагрузка…",()->{
                java.lang.Process p=new ProcessBuilder("su","-c","/system/bin/reboot")
                    .redirectErrorStream(true).start();
                try(BufferedReader r=new BufferedReader(new InputStreamReader(p.getInputStream()))){
                    for(String line;(line=r.readLine())!=null;)report(line);
                }
                if(p.waitFor()!=0)throw new IOException("Не удалось перезагрузить устройство. Проверьте root.");
                outcome="Запрошена перезагрузка";
            });
        }
    }

    @Override public void onBackPressed(){if(!running)super.onBackPressed();}
}
