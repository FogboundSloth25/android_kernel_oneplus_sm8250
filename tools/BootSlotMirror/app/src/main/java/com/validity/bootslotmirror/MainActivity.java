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
    private LinearLayout body;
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
        body.setPadding(dp(20),dp(18),dp(20),dp(32));
        scroll.addView(body);
        setContentView(scroll);
        render();
        probe();
    }
    private int dp(int x){ return Math.round(x*getResources().getDisplayMetrics().density); }
    private LinearLayout box(boolean row){
        LinearLayout l=new LinearLayout(this);
        l.setOrientation(row?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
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
        l.setPadding(dp(16),dp(16),dp(16),dp(16)); add(body,l,14); return l;
    }
    private Button btn(LinearLayout p,String label,int color,Runnable click){
        Button b=new Button(this);
        b.setAllCaps(false); b.setText(label); b.setTextSize(14);
        b.setMinWidth(0); b.setMinimumWidth(0); b.setMinHeight(dp(48)); b.setMinimumHeight(dp(48));
        b.setPadding(dp(6),dp(10),dp(6),dp(10));
        b.setTextColor(color==0?INK:BG);
        b.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x33ffffff),shape(color==0?0xff30323f:color,16),null));
        b.setOnClickListener(v->{ if(!running && !BUSY.get()) click.run(); });
        add(p,b,10); return b;
    }
    private String other(){return "a".equals(current)?"b":"a";}
    private File local(String name){return new File(getFilesDir(),name);}
    private File backup(){return local(part+"_"+dest+".bak");}
    private void reset(){fileName="";hash="";size=0;}
    private String upper(String s){return s.toUpperCase(Locale.ROOT);}
    private void render(){
        String old=log==null?"":log.getText().toString();
        body.removeAllViews();
        TextView brand=text(body,"VALIDITY   /   ONEPLUS 8T",12,VIOLET,0);
        brand.setLetterSpacing(0.13f);
        text(body,"Slot Switcher",32,INK,4);
        status=text(body,current.isEmpty()?"Проверка устройства…":"●  Root доступен   ·   Загружен слот "+upper(current),14,MINT,6);
        if(current.isEmpty()){
            btn(body,"Проверить заново",VIOLET,this::probe);
        } else {
            LinearLayout nav=box(true); add(body,nav,10);
            String[] modes={"flash","mirror","switch"}, names={"Flasher","После OTA","Слоты"};
            for(int i=0;i<3;i++){
                final String m=modes[i];
                btn(nav,names[i],mode.equals(m)?VIOLET:0,()->{
                    mode=m; dest=other(); part="boot"; index=0; reset(); render();
                });
            }
            LinearLayout card=panel();
            if(mode.equals("flash")){
                text(card,"Раздел",18,INK,0);
                LinearLayout row=box(true); add(card,row,0);
                for(int i=0;i<3;i++){
                    final int k=i;
                    btn(row,labels[i],i==index?MINT:0,()->{index=k;part=parts[k];reset();render();});
                }
                text(card,"Слот назначения",14,MUTED,16);
                LinearLayout slots=box(true); add(card,slots,0);
                for(String s:new String[]{"a","b"}){
                    btn(slots,upper(s)+(s.equals(current)?" · текущий":""),s.equals(dest)?VIOLET:0,()->{
                        dest=s;reset();render();
                    });
                }
                text(card,part+"_"+dest+"   /   "+Images.capacity(part)/1048576+" МиБ",14,MUTED,12);
                if(dest.equals(current)) text(card,"Выбран текущий слот. Ошибка может помешать загрузке.",14,WARN,8);
                LinearLayout image=panel();
                text(image,fileName.isEmpty()?"Образ раздела":fileName,18,INK,0);
                if(hash.isEmpty()) text(image,"Только raw .img для kebab и выбранного раздела. ZIP и sparse не поддерживаются.",14,MUTED,6);
                else {
                    text(image,size+" байт  ·  SHA-256 исходного файла",13,MUTED,6);
                    text(image,hash,12,MINT,4).setTextIsSelectable(true);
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
                if(!hash.isEmpty()) btn(body,"Проверить и прошить "+part+"_"+dest,VIOLET,this::confirm);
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
    }

    private void append(String line){log.append("\n"+line);}
    private void report(String line){runOnUiThread(()->append(line));}
    private interface Job { void run() throws Exception; }
    private void work(String title,Job job){
        if(!BUSY.compareAndSet(false,true)){append("Операция уже выполняется");return;}
        running=true; status.setText(title); status.setTextColor(VIOLET); log.setText(title);
        scroll.post(()->scroll.fullScroll(View.FOCUS_DOWN));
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
                if(result!=null){status.setText("Ошибка  ·  "+result);status.setTextColor(WARN);append(result);}
                else if(!current.isEmpty())status.setText("✓  Готово   ·   Root   ·   Слот "+upper(current));
            });
        });
    }
    private String root(String prefix)throws Exception{
        StringBuilder cmd=new StringBuilder(prefix);
        try(BufferedReader r=new BufferedReader(new InputStreamReader(getResources().openRawResource(R.raw.flasher),StandardCharsets.UTF_8))){
            for(String l;(l=r.readLine())!=null;)cmd.append(l).append('\n');
        }
        java.lang.Process p=new ProcessBuilder("su","-c",cmd.toString()).redirectErrorStream(true).start();
        String slot="",last="";
        try(BufferedReader r=new BufferedReader(new InputStreamReader(p.getInputStream()))){
            for(String l;(l=r.readLine())!=null;){
                if(l.matches("SLOT=[ab]"))slot=l.substring(5);
                report(l); last=l;
            }
        }
        if(p.waitFor()!=0) throw new IOException(last.isEmpty()?"Проверь доступ root":last);
        return slot;
    }
    private void probe(){
        work("Проверка root и A/B…",()->{
            String found=root(Images.command(getFilesDir(),"probe","boot","a","b","none"));
            Images.slot(found);current=found;dest=other();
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
            hash=Images.digest(stage);fileName=name;
            report("Проверено • "+size+" байт");
        });
    }
    private void confirm(){
        boolean change=mode.equals("switch"), flash=mode.equals("flash");
        String target=change?"Слот "+upper(dest):part+"_"+dest;
        String note=change?"Смена слота без перезагрузки. Содержимое разделов не изменится.":
            (flash?fileName+"\n\nПроверь модель и назначение образа. Boot и recovery могут иметь одинаковый заголовок. Короткий образ дополнится нулями.":"Текущий boot заменит boot обновления. Проверка SHA-256 не гарантирует загрузку.")+
            "\n\nСохранится одна копия "+target+" в данных приложения. Не закрывай приложение до завершения.";
        new AlertDialog.Builder(this).setTitle("Подтвердить • "+target).setMessage(note)
            .setNegativeButton("Отмена",null).setPositiveButton(change?"Назначить":"Перезаписать",(d,w)->execute()).show();
    }
    private void execute(){
        work("Выполняется • "+mode,()->{
            File stage=local("stage.img"), tmp=local("backup.tmp");
            try{
                String want="none";
                if(!mode.equals("switch")){
                    if(getFilesDir().getUsableSpace()<Images.capacity(part)*2+16777216)throw new IOException("Не хватает места для копии");
                    try(FileOutputStream fresh=new FileOutputStream(tmp)){fresh.getFD().sync();}
                    if(mode.equals("flash")){
                        if(!Images.digest(stage).equals(hash))throw new IOException("Файл изменился");
                        Images.validate(stage,part);
                        try(RandomAccessFile r=new RandomAccessFile(stage,"rw")){r.setLength(Images.capacity(part));}
                        want=Images.digest(stage);
                    }else{
                        try(FileOutputStream fresh=new FileOutputStream(stage)){fresh.getFD().sync();}
                    }
                }
                root(Images.command(getFilesDir(),mode,part,current,dest,want));
            }finally{
                reset();stage.delete();tmp.delete();
            }
        });
    }
    @Override public void onBackPressed(){if(!running)super.onBackPressed();}
}
