package de.rollo.openreaderremote;

/** Stored legacy phone labels keep their suffix, independent from visible origin. */
final class LocalBookmarkRules {
    private static final String PHONE_SUFFIX=" (phone)";
    static String fallback(int ordinal,int index){return "Sentence "+((long)(ordinal>=0?ordinal:Math.max(index,0))+1);}
    private static String withoutSuffix(String label){
        String value=label==null?"":label.trim();
        while(value.endsWith(PHONE_SUFFIX))value=value.substring(0,value.length()-PHONE_SUFFIX.length()).trim();
        return value;
    }
    static String display(String label,boolean local,int ordinal,int index){
        String value=local?withoutSuffix(label):(label==null?"":label.trim());
        return value.isEmpty()||"null".equals(value)?fallback(ordinal,index):value;
    }
    static String stored(String input,int ordinal,int index){
        String value=display(input,true,ordinal,index);
        if(value.length()>100){
            int end=100;if(Character.isHighSurrogate(value.charAt(end-1)))end--;
            value=value.substring(0,end);
        }
        return value+PHONE_SUFFIX;
    }
    /** Prefer the unchanged original row; if it moved, accept only an unambiguous exact match. */
    static int resolve(String[] rows,int originalIndex,String expected){
        if(rows==null||expected==null)return -1;
        if(originalIndex>=0&&originalIndex<rows.length&&expected.equals(rows[originalIndex]))return originalIndex;
        int found=-1;
        for(int i=0;i<rows.length;i++)if(expected.equals(rows[i])){
            if(found>=0)return -1;
            found=i;
        }
        return found;
    }
    static boolean mayFetchPc(boolean connected,boolean apiOffline,boolean cacheOffline){return connected&&!apiOffline&&!cacheOffline;}
}
