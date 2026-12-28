package de.rollo.openreaderremote;

public final class LocalBookmarkRulesTest {
    private static void check(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args){
        check(LocalBookmarkRules.display("Chapter start (phone)",true,10,0).equals("Chapter start"));
        check(LocalBookmarkRules.display("Chapter start (phone) (phone)",true,10,0).equals("Chapter start"));
        check(LocalBookmarkRules.display("Chapter start (phone)",false,10,0).equals("Chapter start (phone)"));
        check(LocalBookmarkRules.display("Old phone label",true,10,0).equals("Old phone label"));
        check(LocalBookmarkRules.display("",true,10,0).equals("Sentence 11"));
        check(LocalBookmarkRules.display(null,false,-1,3).equals("Sentence 4"));
        check(LocalBookmarkRules.display("null (phone)",true,1,0).equals("Sentence 2"));
        check(LocalBookmarkRules.stored(" New label (phone) ",10,0).equals("New label (phone)"));
        check(LocalBookmarkRules.stored("",5,0).equals("Sentence 6 (phone)"));
        StringBuilder longLabel=new StringBuilder();for(int i=0;i<99;i++)longLabel.append("a");longLabel.append("\ud83d\ude00tail");
        String stored=LocalBookmarkRules.stored(longLabel.toString(),0,0);
        check(stored.equals(longLabel.substring(0,99)+" (phone)"));
        check(LocalBookmarkRules.resolve(new String[]{"first","selected","third"},1,"selected")==1);
        check(LocalBookmarkRules.resolve(new String[]{"selected","first","third"},1,"selected")==0);
        check(LocalBookmarkRules.resolve(new String[]{"first","other","third"},1,"selected")==-1);
        check(LocalBookmarkRules.resolve(new String[]{"selected","first","selected"},1,"selected")==-1);
        check(LocalBookmarkRules.resolve(new String[]{"selected","selected"},1,"selected")==1);
        check(LocalBookmarkRules.resolve(null,0,"selected")==-1);
        check(LocalBookmarkRules.mayFetchPc(true,false,false));
        check(!LocalBookmarkRules.mayFetchPc(false,false,false));
        check(!LocalBookmarkRules.mayFetchPc(true,true,false));
        check(!LocalBookmarkRules.mayFetchPc(true,false,true));
        System.out.println("LocalBookmarkRulesTest passed (20 checks)");
    }
}
