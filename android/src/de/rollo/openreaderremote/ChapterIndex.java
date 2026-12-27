package de.rollo.openreaderremote;

/** Identify the latest known chapter start at or before the audible sentence. */
final class ChapterIndex {
    static int current(int[] starts,int ordinal){
        if(starts==null||ordinal<0)return -1;
        int best=-1,highest=-1;
        for(int i=0;i<starts.length;i++){
            int at=starts[i];
            // Prefer a later list row for equal starts (e.g. volume then chapter).
            if(at>=0&&at<=ordinal&&at>=highest){best=i;highest=at;}
        }
        return best;
    }
}
