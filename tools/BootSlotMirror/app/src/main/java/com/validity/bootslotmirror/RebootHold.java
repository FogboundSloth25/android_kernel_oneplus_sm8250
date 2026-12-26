package com.validity.bootslotmirror;

final class RebootHold {
    static final int DURATION=3000;
    private long started=-1;
    void start(long now){started=now;}
    void cancel(){started=-1;}
    int elapsed(long now){
        if(started<0)return -1;
        long ms=now-started;
        if(ms>=DURATION){cancel();return DURATION;}
        return (int)ms;
    }
}
