package de.rollo.openreaderremote;
public class UpdateCheckpointTest {
    private static void yes(boolean condition,String name){if(!condition)throw new AssertionError(name);}
    public static void main(String[] args){
        String doc=new String(new char[64]).replace('\0','a'),other=new String(new char[64]).replace('\0','b');
        String base="https://example.ts.net";
        yes(UpdateCheckpoint.choose(34,33,base,doc,123,base,doc,400)==-1,"cancelled or not installed");
        yes(UpdateCheckpoint.choose(34,34,base,doc,123,base,doc,400)==123,"exact updated sentence");
        yes(UpdateCheckpoint.choose(34,35,base,doc,123,base,doc,400)==123,"newer update");
        yes(UpdateCheckpoint.choose(34,34,base,doc,123,base,other,400)==-1,"other book");
        yes(UpdateCheckpoint.choose(34,34,base,doc,123,"https://other.ts.net",doc,400)==-1,"other PC");
        yes(UpdateCheckpoint.choose(34,34,base,doc,400,base,doc,400)==-1,"out of range");
        yes(UpdateCheckpoint.choose(34,34,base,doc,-1,base,doc,400)==-1,"negative");
        yes(UpdateCheckpoint.choose(34,34,base,doc,0,base,doc,400)==0,"first sentence");
        yes(!UpdateCheckpoint.valid(0,base,doc,1),"invalid version");
        System.out.println("Update checkpoint tests passed");
    }
}
