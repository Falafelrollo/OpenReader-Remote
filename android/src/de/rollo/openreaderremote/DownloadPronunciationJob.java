package de.rollo.openreaderremote;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Before a normal transfer, prepare corrected PC clips for missing sentences
 * in its exact render/range. Never replace existing phone audio here. */
final class DownloadPronunciationJob {
    enum Result { COMPLETE, PAUSED, UNSUPPORTED }
    interface Source {
        boolean preview(PronunciationRefreshPlan plan)throws Exception;
        boolean missing(int ordinal)throws Exception;
        void correct(PronunciationRefreshPlan plan,int ordinal)throws Exception;
    }
    interface Control {
        boolean proceed();
        void progress(boolean scanning,int done,int total);
    }
    static boolean unsupported(int status,String message){
        return status==404||status==405||
            status==409&&message!=null&&(message.equals("Selective refresh requires compatible local Kokoro Desktop support.")||
            message.equals("Selective refresh requires a compatible OpenReader Desktop update."));
    }
    static Result run(Source source,Control control,String scope,int count,int start,int end)throws Exception{
        if(!StoredAudio.validScope(scope)||count<=0||start<0||start>=end||end>count)throw new IOException("Invalid download identity.");
        PronunciationRefreshPlan plan=new PronunciationRefreshPlan();
        control.progress(true,0,0);
        while(!plan.complete&&control.proceed()){
            if(!source.preview(plan)){
                if(plan.offset==0&&plan.token.isEmpty()&&plan.count<0)return Result.UNSUPPORTED;
                throw new IOException("Pronunciation preview became unavailable");
            }
            if(!scope.equals(plan.scope)||count!=plan.count)throw new IOException("Book or voice changed. Choose the download again.");
            control.progress(true,plan.offset,plan.count);
        }
        if(!plan.complete||!control.proceed())return Result.PAUSED;
        List<Integer> affected=new ArrayList<>();
        for(int ordinal:plan.ordinals()){
            if(!control.proceed())return Result.PAUSED;
            if(ordinal>=start&&ordinal<end&&source.missing(ordinal))affected.add(ordinal);
        }
        int done=0;
        control.progress(false,0,affected.size());
        for(int ordinal:affected){
            if(!control.proceed())return Result.PAUSED;
            if(source.missing(ordinal))source.correct(plan,ordinal);
            control.progress(false,++done,affected.size());
        }
        return control.proceed()?Result.COMPLETE:Result.PAUSED;
    }
}
