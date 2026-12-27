package de.rollo.openreaderremote;

/** Alignment is based on the audible sentence, not download or UI timing. */
final class ReaderFollowMode {
    static boolean pinned(boolean following,boolean top){return following&&top;}
    static boolean shouldAlign(boolean following,boolean top,boolean jump,int index,int first,int last){
        return following&&index>=0&&(top||jump||index<first||index>=last-1);
    }
    static int offset(boolean following,boolean top,int natural){return pinned(following,top)?0:natural;}
    // A non-selectable spacer lets the final sentence align at the top even
    // when nothing follows it; manual browsing and natural mode need no spacer.
    static int spacerHeight(boolean following,boolean top,int viewport){return pinned(following,top)?Math.max(0,viewport):0;}
}
