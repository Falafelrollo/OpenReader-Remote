package de.rollo.openreaderremote;

/** Single-book worker. A rescan obtains a fresh bridge token; completed PC
 * corrections are reused and matching phone records are replaced atomically. */
final class RefreshQueueJob {
    enum Render { PHONE, PC_ONLY, DEFERRED }
    interface Source {
        void preview(PronunciationRefreshPlan plan)throws Exception;
        Render render(PronunciationRefreshPlan plan,int ordinal)throws Exception;
    }
    interface Control {
        boolean proceed();
        void progress(boolean scanning,int done,int total,int phone);
        void awaitPlayback(int done,int total,int phone)throws InterruptedException;
    }
    static final class Result {
        final boolean complete;final int done,total,phone;
        Result(boolean complete,int done,int total,int phone){this.complete=complete;this.done=done;this.total=total;this.phone=phone;}
    }
    static boolean waitForPc(int status,String message){
        if(status==504&&message!=null&&message.startsWith("Pronunciation correction took too long."))return false;
        return DownloadRetryPolicy.waitForPc(status,message);
    }
    static int percent(int done,int total){return total<=0?0:(int)Math.min(100,Math.max(0,100L*done/total));}
    static Result run(Source source,Control control)throws Exception{
        PronunciationRefreshPlan plan=new PronunciationRefreshPlan();
        control.progress(true,0,0,0);
        while(!plan.complete&&control.proceed()){
            source.preview(plan);
            control.progress(true,plan.offset,plan.count,0);
        }
        if(!plan.complete||!control.proceed())return new Result(false,0,0,0);
        java.util.List<Integer> affected=plan.ordinals();
        int done=0,phone=0,total=affected.size();
        control.progress(false,0,total,0);
        java.util.List<Integer> pending=new java.util.ArrayList<>(affected);
        while(!pending.isEmpty()&&control.proceed()){
            boolean advanced=false;
            java.util.Iterator<Integer> it=pending.iterator();
            while(it.hasNext()&&control.proceed()){
                Render result=source.render(plan,it.next());
                if(result==Render.DEFERRED)continue;
                it.remove();advanced=true;if(result==Render.PHONE)phone++;
                control.progress(false,++done,total,phone);
            }
            if(!pending.isEmpty()&&control.proceed()&&!advanced)control.awaitPlayback(done,total,phone);
        }
        return new Result(pending.isEmpty()&&control.proceed(),done,total,phone);
    }
}
