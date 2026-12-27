package de.rollo.openreaderremote;

/** A checkpoint is only eligible after the intended update and for the same book/PC. */
final class UpdateCheckpoint {
    static boolean valid(long target,String base,String doc,int ordinal){
        return target>0&&target<=2100000000L&&base!=null&&!base.isEmpty()&&doc!=null&&doc.matches("[a-f0-9]{64}")&&ordinal>=0;
    }
    static int choose(long target,long installed,String savedBase,String savedDoc,int ordinal,String base,String doc,int count){
        return valid(target,savedBase,savedDoc,ordinal)&&installed>=target&&savedBase.equals(base)&&savedDoc.equals(doc)&&count>ordinal?ordinal:-1;
    }
}
