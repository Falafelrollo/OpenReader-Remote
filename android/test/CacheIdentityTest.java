package de.rollo.openreaderremote;
public final class CacheIdentityTest {
    private static void yes(boolean value){if(!value)throw new AssertionError("cache identity");}
    private static void reject(Runnable action){try{action.run();throw new AssertionError("Unverified reuse");}catch(IllegalArgumentException expected){}}
    public static void main(String[] args){
        String original=CacheIdentity.raw("https://pc.example.ts.net","old-key");
        String rotated=CacheIdentity.raw("https://pc.example.ts.net","new-key");
        String renamed=CacheIdentity.raw("https://renamed.example.ts.net","new-key");
        String pc=WordTiming.digest("pc"),other=WordTiming.digest("other");
        yes(original.equals(CacheIdentity.raw("https://pc.example.ts.net/","old-key")));
        yes(!rotated.equals(original)&&!renamed.equals(rotated));
        yes(CacheIdentity.resolve(rotated,"invalid").equals(rotated));
        yes(CacheIdentity.chosen(rotated,"",original,true,pc,pc,"").equals(original));
        yes(CacheIdentity.chosen(renamed,"",original,true,pc,pc,"").equals(original));
        reject(()->CacheIdentity.chosen(renamed,"",original,true,pc,other,""));
        reject(()->CacheIdentity.chosen(renamed,"",original,true,"",pc,""));
        reject(()->CacheIdentity.chosen(renamed,"",original,true,pc,"",""));
        yes(CacheIdentity.chosen(renamed,"",original,false,pc,other,"").equals(renamed));
        yes(CacheIdentity.chosen(renamed,original,original,false,pc,other,pc).equals(renamed));
        yes(CacheIdentity.resolve(renamed,original).equals(original));
        yes(CacheIdentity.chosen(rotated,original,renamed,false,other,pc,pc).equals(original)); // return to a separately verified PC
        yes(CacheIdentity.chosen(rotated,original,renamed,false,other,other,pc).equals(rotated));
        System.out.println("Pairing rotation and independently verified same-PC cache identity checks passed");
    }
}
