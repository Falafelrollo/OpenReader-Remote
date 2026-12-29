package de.rollo.openreaderremote;

/** Session-local countdown. The screen may sleep before the narration does. */
final class ReaderScreenPolicy {
    static final int SYSTEM=0,KEEP_ON=1;
    static int normalize(int mode){return mode==KEEP_ON?KEEP_ON:SYSTEM;}
    static boolean keepOn(int mode,boolean runningRsvp,boolean sleepEnabled){return !sleepEnabled&&(mode==KEEP_ON||runningRsvp);}
    static float playbackSpeed(float normal,boolean enabled,boolean slow){
        float base=Math.max(0.5f,Math.min(3f,normal));
        return enabled&&slow?Math.max(0.5f,Math.round((base-0.2f)*10f)/10f):base;
    }
    static boolean blocked(boolean interactive,boolean keyguard){return !interactive||keyguard;}
    static final int MINUTES_STEP=5,MAX_MINUTES=120,MINUTE_CHOICES=MAX_MINUTES/MINUTES_STEP;
    static int minutes(int value){int bounded=Math.max(MINUTES_STEP,Math.min(MAX_MINUTES,value));return ((bounded+MINUTES_STEP/2)/MINUTES_STEP)*MINUTES_STEP;}
    static int minuteIndex(int mins){return minutes(mins)/MINUTES_STEP;}
    static int fromMinuteIndex(int index){return Math.max(1,Math.min(MINUTE_CHOICES,index))*MINUTES_STEP;}
    static boolean canToggleSleep(boolean hasBook,boolean finished,boolean changingVoice,boolean enabled){
        return hasBook&&!changingVoice&&(!finished||enabled);
    }
    static final int NONE=0,PAUSE=1,RESUME=2;
    static final class Timer {
        private static final int OFF=0,COUNTING=1,WAIT_SCREEN_OFF=2,WAIT_UNLOCK=3,SUSPENDED=4;
        private int state=OFF,duration=5;
        private long deadline;
        private boolean wasBlocked;
        boolean enabled(){return state!=OFF;}
        boolean counting(){return state==COUNTING;}
        boolean waiting(){return state==WAIT_SCREEN_OFF||state==WAIT_UNLOCK;}
        boolean suspended(){return state==SUSPENDED;}
        int remaining(long now){return counting()?(int)Math.max(1,(deadline-now+59999)/60000):0;}
        void start(long now,int mins,boolean blocked){duration=minutes(mins);restart(now,blocked);}
        void restart(long now,boolean blocked){state=COUNTING;deadline=now+duration*60000L;wasBlocked=blocked;}
        void duration(long now,int mins,boolean blocked){duration=minutes(mins);if(counting())restart(now,blocked);}
        boolean cancel(){boolean previous=enabled();state=OFF;return previous;}
        boolean suspend(){if(!enabled()||suspended())return false;state=SUSPENDED;return true;}
        int update(long now,boolean blocked,boolean wantsPlayback){
            if(counting()){
                if(wasBlocked&&!blocked){restart(now,false);return NONE;}
                wasBlocked=blocked;
                if(now>=deadline){
                    if(!wantsPlayback){suspend();return NONE;}
                    state=blocked?WAIT_UNLOCK:WAIT_SCREEN_OFF;return PAUSE;
                }
            }else if(state==WAIT_SCREEN_OFF&&blocked){state=WAIT_UNLOCK;}
            else if(state==WAIT_UNLOCK&&!blocked){restart(now,false);return RESUME;}
            return NONE;
        }
    }
}
